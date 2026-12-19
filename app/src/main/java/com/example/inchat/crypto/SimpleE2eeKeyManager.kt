package com.example.inchat.crypto

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.example.inchat.InChatApplication
import com.example.inchat.data.model.ReplyTo
import com.google.firebase.database.FirebaseDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.nio.charset.StandardCharsets
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.PublicKey
import java.security.SecureRandom
import java.security.spec.ECGenParameterSpec
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.KeyGenerator
import javax.crypto.Mac
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Fast, stateless-session E2EE key manager using P-256 ECDH + HKDF-SHA256 + AES-256-GCM.
 *
 * No one-time prekeys, no ratchets, and no multi-step claim indices:
 * - Each user publishes one X.509 P-256 public key at users/{uid}/e2eePublicKey.
 * - 1:1 chats derive a deterministic 256-bit AES-GCM key from ECDH(myPriv, peerPub)
 *   and cache it in memory (< 0.5 ms per encrypt/decrypt).
 * - Group chats use a per-group 256-bit AES-GCM key wrapped for each member.
 */
internal object SimpleE2eeKeyManager {

    private const val PREFS_NAME = "inchat_simple_e2ee_keys"
    private const val KEYSTORE_ALIAS = "com.example.inchat.simple-e2ee.wrap.v1"
    private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    private const val AES_GCM = "AES/GCM/NoPadding"
    private const val GCM_TAG_BITS = 128
    private const val GCM_NONCE_BYTES = 12
    private const val EC_CURVE = "secp256r1"
    private const val BASE64_FLAGS = Base64.NO_WRAP

    private val database by lazy { FirebaseDatabase.getInstance() }
    private val keyStoreMutex = Mutex()
    private val identityMutex = Mutex()
    private val peerFetchLocks = ConcurrentHashMap<String, Mutex>()

    @Volatile
    private var cachedWrapKey: SecretKey? = null

    private val localKeyPairCache = ConcurrentHashMap<String, KeyPair>()
    private val publishedPublicKeys = ConcurrentHashMap<String, String>()
    private val syncedKeyBackupUids = ConcurrentHashMap.newKeySet<String>()
    private val peerPublicKeyCache = ConcurrentHashMap<String, String>()
    private val directSharedKeyCache = ConcurrentHashMap<String, SecretKey>()
    private val groupKeyCache = ConcurrentHashMap<String, SecretKey>()
    private val secureRandom = SecureRandom()

    private fun prefs() =
        InChatApplication.instance.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private fun getOrCreateWrapKey(): SecretKey {
        cachedWrapKey?.let { return it }
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val key = if (keyStore.containsAlias(KEYSTORE_ALIAS)) {
            keyStore.getKey(KEYSTORE_ALIAS, null) as SecretKey
        } else {
            val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
            generator.init(
                KeyGenParameterSpec.Builder(
                    KEYSTORE_ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
                )
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .setRandomizedEncryptionRequired(true)
                    .build(),
            )
            generator.generateKey()
        }
        cachedWrapKey = key
        return key
    }

    private fun wrapBytes(plain: ByteArray): Pair<String, String> {
        val cipher = Cipher.getInstance(AES_GCM)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateWrapKey())
        val iv = cipher.iv
        val ct = cipher.doFinal(plain)
        return Base64.encodeToString(ct, BASE64_FLAGS) to Base64.encodeToString(iv, BASE64_FLAGS)
    }

    private fun unwrapBytes(cipherBase64: String, ivBase64: String): ByteArray {
        val cipher = Cipher.getInstance(AES_GCM)
        val iv = Base64.decode(ivBase64, BASE64_FLAGS)
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateWrapKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
        return cipher.doFinal(Base64.decode(cipherBase64, BASE64_FLAGS))
    }

    suspend fun getOrCreateMyKeyPair(uid: String): KeyPair {
        localKeyPairCache[uid]?.let { return it }
        return identityMutex.withLock {
            localKeyPairCache[uid]?.let { return@withLock it }
            withContext(Dispatchers.IO) {
                val p = prefs()
                val pubB64 = p.getString("pub_$uid", null)
                val privCt = p.getString("priv_ct_$uid", null)
                val privIv = p.getString("priv_iv_$uid", null)
                if (!pubB64.isNullOrBlank() && !privCt.isNullOrBlank() && !privIv.isNullOrBlank()) {
                    val decoded = runCatching {
                        val kf = KeyFactory.getInstance("EC")
                        val pub = kf.generatePublic(X509EncodedKeySpec(Base64.decode(pubB64, BASE64_FLAGS)))
                        val privBytes = unwrapBytes(privCt, privIv)
                        val priv = kf.generatePrivate(PKCS8EncodedKeySpec(privBytes))
                        KeyPair(pub, priv)
                    }.getOrNull()
                    if (decoded != null) {
                        localKeyPairCache[uid] = decoded
                        return@withContext decoded
                    }
                }

                // Recover existing keypair silently from Firebase RTDB so a new device/reinstall
                // can still decrypt the last 7 days of messages even without a manual backup.
                var serverHasNoBackup = false
                val recovered = runCatching {
                    withTimeoutOrNull(4_000L) {
                        val snap = database.getReference("privateUsers")
                            .child(uid)
                            .child("e2eeKeyBackup")
                            .get()
                            .await()
                        val remotePubB64 = snap.child("pub").getValue(String::class.java)
                        val remotePrivB64 = snap.child("priv").getValue(String::class.java)
                        if (!remotePubB64.isNullOrBlank() && !remotePrivB64.isNullOrBlank()) {
                            val kf = KeyFactory.getInstance("EC")
                            val pub = kf.generatePublic(X509EncodedKeySpec(Base64.decode(remotePubB64, BASE64_FLAGS)))
                            val priv = kf.generatePrivate(PKCS8EncodedKeySpec(Base64.decode(remotePrivB64, BASE64_FLAGS)))
                            KeyPair(pub, priv)
                        } else {
                            serverHasNoBackup = true
                            null
                        }
                    }
                }.getOrNull()
                if (recovered != null) {
                    val recPubB64 = Base64.encodeToString(recovered.public.encoded, BASE64_FLAGS)
                    val (recPrivCt, recPrivIv) = keyStoreMutex.withLock { wrapBytes(recovered.private.encoded) }
                    p.edit()
                        .putString("pub_$uid", recPubB64)
                        .putString("priv_ct_$uid", recPrivCt)
                        .putString("priv_iv_$uid", recPrivIv)
                        .apply()
                    localKeyPairCache[uid] = recovered
                    syncedKeyBackupUids.add(uid)
                    return@withContext recovered
                }

                val kpg = KeyPairGenerator.getInstance("EC")
                kpg.initialize(ECGenParameterSpec(EC_CURVE), secureRandom)
                val kp = kpg.generateKeyPair()
                val newPubB64 = Base64.encodeToString(kp.public.encoded, BASE64_FLAGS)
                val (newPrivCt, newPrivIv) = keyStoreMutex.withLock { wrapBytes(kp.private.encoded) }
                p.edit()
                    .putString("pub_$uid", newPubB64)
                    .putString("priv_ct_$uid", newPrivCt)
                    .putString("priv_iv_$uid", newPrivIv)
                    .apply()
                localKeyPairCache[uid] = kp
                // Only upload the new keypair if we confirmed no backup exists on the server;
                // never overwrite a real backup after an offline/timed-out read.
                if (serverHasNoBackup) {
                    syncKeyBackupToFirebase(uid, kp)
                }
                kp
            }
        }
    }

    private suspend fun syncKeyBackupToFirebase(uid: String, kp: KeyPair) {
        if (uid.isBlank()) return
        val pubB64 = Base64.encodeToString(kp.public.encoded, BASE64_FLAGS)
        val privB64 = Base64.encodeToString(kp.private.encoded, BASE64_FLAGS)
        runCatching {
            database.getReference("privateUsers")
                .child(uid)
                .child("e2eeKeyBackup")
                .setValue(mapOf("pub" to pubB64, "priv" to privB64))
                .await()
            syncedKeyBackupUids.add(uid)
        }
    }

    suspend fun ensureMyPublicKeyPublished(uid: String): String {
        val kp = getOrCreateMyKeyPair(uid)
        if (!syncedKeyBackupUids.contains(uid)) {
            syncKeyBackupToFirebase(uid, kp)
        }
        val pubB64 = Base64.encodeToString(kp.public.encoded, BASE64_FLAGS)
        if (publishedPublicKeys[uid] == pubB64) return pubB64

        val ref = database.getReference("users").child(uid).child("e2eePublicKey")
        val existing = runCatching { ref.get().await().getValue(String::class.java) }.getOrNull()
        if (existing != pubB64) {
            ref.setValue(pubB64).await()
        }
        publishedPublicKeys[uid] = pubB64
        return pubB64
    }

    suspend fun getPeerPublicKeyBase64(peerUid: String, forceRefresh: Boolean = false): String {
        if (!forceRefresh) {
            peerPublicKeyCache[peerUid]?.let { return it }
            prefs().getString("peer_pub_$peerUid", null)?.let { saved ->
                peerPublicKeyCache[peerUid] = saved
                return saved
            }
        }
        val lock = peerFetchLocks.getOrPut(peerUid) { Mutex() }
        return lock.withLock {
            if (!forceRefresh) {
                peerPublicKeyCache[peerUid]?.let { return@withLock it }
            }
            val remote = database.getReference("users")
                .child(peerUid)
                .child("e2eePublicKey")
                .get()
                .await()
                .getValue(String::class.java)
                ?.trim()
                .orEmpty()
            require(remote.isNotBlank()) {
                "Recipient has not published an encryption key yet. Ask them to open InChat once."
            }
            peerPublicKeyCache[peerUid] = remote
            prefs().edit().putString("peer_pub_$peerUid", remote).apply()
            remote
        }
    }

    private fun decodePublicKey(pubB64: String): PublicKey {
        val bytes = Base64.decode(pubB64, BASE64_FLAGS)
        return KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(bytes))
    }

    private fun deriveSharedAesKey(
        myPrivateKey: PrivateKey,
        peerPublicKey: PublicKey,
        saltContext: String,
        info: String,
    ): SecretKey {
        val ka = KeyAgreement.getInstance("ECDH")
        ka.init(myPrivateKey)
        ka.doPhase(peerPublicKey, true)
        val sharedSecret = ka.generateSecret()

        // HKDF-Extract (HMAC-SHA256)
        val extractMac = Mac.getInstance("HmacSHA256")
        extractMac.init(SecretKeySpec(saltContext.toByteArray(StandardCharsets.UTF_8), "HmacSHA256"))
        val prk = extractMac.doFinal(sharedSecret)

        // HKDF-Expand (32 bytes = AES-256)
        val expandMac = Mac.getInstance("HmacSHA256")
        expandMac.init(SecretKeySpec(prk, "HmacSHA256"))
        expandMac.update(info.toByteArray(StandardCharsets.UTF_8))
        expandMac.update(0x01.toByte())
        val okm = expandMac.doFinal().copyOf(32)
        return SecretKeySpec(okm, "AES")
    }

    suspend fun getDirectChatKey(
        myUid: String,
        peerUid: String,
        chatId: String,
        forceRefreshPeerKey: Boolean = false,
    ): SecretKey {
        val peerPubB64 = getPeerPublicKeyBase64(peerUid, forceRefresh = forceRefreshPeerKey)
        val cacheKey = "$myUid:$chatId:$peerPubB64"
        directSharedKeyCache[cacheKey]?.let { return it }

        val myPair = getOrCreateMyKeyPair(myUid)
        val peerPub = decodePublicKey(peerPubB64)
        val derived = deriveSharedAesKey(
            myPrivateKey = myPair.private,
            peerPublicKey = peerPub,
            saltContext = chatId,
            info = "inchat-direct-e2ee-v1",
        )
        directSharedKeyCache[cacheKey] = derived
        return derived
    }

    data class EncryptedPayload(
        val ciphertextBase64: String,
        val nonceBase64: String,
    )

    fun encryptText(
        key: SecretKey,
        chatId: String,
        messageId: String,
        senderId: String,
        senderNickname: String,
        text: String,
        replyTo: ReplyTo? = null,
        forwarded: Boolean = false,
    ): EncryptedPayload {
        val encoded = EncryptedMessageContentCodec.encode(
            text = text,
            replyTo = replyTo,
            currentUserId = senderId,
            currentUserNickname = senderNickname,
            forwarded = forwarded,
        )
        return encryptEncodedContent(key, chatId, messageId, senderId, encoded)
    }

    fun encryptMediaEnvelope(
        key: SecretKey,
        chatId: String,
        messageId: String,
        senderId: String,
        senderNickname: String,
        media: EncryptedMediaEnvelope,
        caption: String = "",
        replyTo: ReplyTo? = null,
        forwarded: Boolean = false,
    ): EncryptedPayload {
        val encoded = EncryptedMessageContentCodec.encodeMedia(
            media = media,
            caption = caption,
            replyTo = replyTo,
            currentUserId = senderId,
            currentUserNickname = senderNickname,
            forwarded = forwarded,
        )
        return encryptEncodedContent(key, chatId, messageId, senderId, encoded)
    }

    private fun encryptEncodedContent(
        key: SecretKey,
        chatId: String,
        messageId: String,
        senderId: String,
        encoded: String,
    ): EncryptedPayload {
        val iv = ByteArray(GCM_NONCE_BYTES).also { secureRandom.nextBytes(it) }
        val cipher = Cipher.getInstance(AES_GCM)
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        cipher.updateAAD("$chatId|$messageId|$senderId".toByteArray(StandardCharsets.UTF_8))
        val ct = cipher.doFinal(encoded.toByteArray(StandardCharsets.UTF_8))
        return EncryptedPayload(
            ciphertextBase64 = Base64.encodeToString(ct, BASE64_FLAGS),
            nonceBase64 = Base64.encodeToString(iv, BASE64_FLAGS),
        )
    }

    fun decryptText(
        key: SecretKey,
        chatId: String,
        messageId: String,
        senderId: String,
        ciphertextBase64: String,
        nonceBase64: String,
    ): DecodedEncryptedMessageContent {
        val iv = Base64.decode(nonceBase64, BASE64_FLAGS)
        val ct = Base64.decode(ciphertextBase64, BASE64_FLAGS)
        val cipher = Cipher.getInstance(AES_GCM)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        cipher.updateAAD("$chatId|$messageId|$senderId".toByteArray(StandardCharsets.UTF_8))
        val plain = cipher.doFinal(ct)
        val decoded = String(plain, StandardCharsets.UTF_8)
        return EncryptedMessageContentCodec.decode(decoded)
    }

    fun encryptReaction(
        key: SecretKey,
        chatId: String,
        messageId: String,
        reactorUid: String,
        emoji: String,
    ): EncryptedPayload {
        val encoded = EncryptedMessageContentCodec.encodeReaction(emoji)
        val iv = ByteArray(GCM_NONCE_BYTES).also { secureRandom.nextBytes(it) }
        val cipher = Cipher.getInstance(AES_GCM)
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        cipher.updateAAD("$chatId|$messageId|$reactorUid|reaction".toByteArray(StandardCharsets.UTF_8))
        val ct = cipher.doFinal(encoded.toByteArray(StandardCharsets.UTF_8))
        return EncryptedPayload(
            ciphertextBase64 = Base64.encodeToString(ct, BASE64_FLAGS),
            nonceBase64 = Base64.encodeToString(iv, BASE64_FLAGS),
        )
    }

    fun decryptReaction(
        key: SecretKey,
        chatId: String,
        messageId: String,
        reactorUid: String,
        ciphertextBase64: String,
        nonceBase64: String,
    ): String? {
        val iv = Base64.decode(nonceBase64, BASE64_FLAGS)
        val ct = Base64.decode(ciphertextBase64, BASE64_FLAGS)
        val cipher = Cipher.getInstance(AES_GCM)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        cipher.updateAAD("$chatId|$messageId|$reactorUid|reaction".toByteArray(StandardCharsets.UTF_8))
        val plain = cipher.doFinal(ct)
        return EncryptedMessageContentCodec.decodeReaction(String(plain, StandardCharsets.UTF_8))
    }

    /** Group symmetric AES-256 key (cached in memory + Keystore-wrapped prefs). */
    suspend fun getOrCreateGroupKey(
        myUid: String,
        groupId: String,
        memberUids: List<String>,
    ): SecretKey {
        val groupCacheKey = "$myUid:$groupId"
        groupKeyCache[groupCacheKey]?.let { return it }

        // Check local prefs first
        val p = prefs()
        val ct = p.getString("grp_ct_${myUid}_$groupId", null)
        val iv = p.getString("grp_iv_${myUid}_$groupId", null)
        if (!ct.isNullOrBlank() && !iv.isNullOrBlank()) {
            val localKey = runCatching {
                SecretKeySpec(unwrapBytes(ct, iv), "AES")
            }.getOrNull()
            if (localKey != null) {
                groupKeyCache[groupCacheKey] = localKey
                return localKey
            }
        }

        // Check if another member already distributed a wrapped key for us in RTDB
        val myWrappedRef = database.getReference("chats")
            .child(groupId)
            .child("e2eeKeys")
            .child(myUid)
        val snapshot = runCatching { myWrappedRef.get().await() }.getOrNull()
        val wrappedCt = snapshot?.child("ct")?.getValue(String::class.java)
        val wrappedIv = snapshot?.child("iv")?.getValue(String::class.java)
        val senderUid = snapshot?.child("fromUid")?.getValue(String::class.java)
        if (!wrappedCt.isNullOrBlank() && !wrappedIv.isNullOrBlank() && !senderUid.isNullOrBlank()) {
            suspend fun tryUnwrap(forceRefreshSenderKey: Boolean): SecretKey? = runCatching {
                val senderPubB64 = getPeerPublicKeyBase64(senderUid, forceRefresh = forceRefreshSenderKey)
                val myPair = getOrCreateMyKeyPair(myUid)
                val wrapKey = deriveSharedAesKey(
                    myPrivateKey = myPair.private,
                    peerPublicKey = decodePublicKey(senderPubB64),
                    saltContext = groupId,
                    info = "inchat-group-wrap-v1",
                )
                val cipher = Cipher.getInstance(AES_GCM)
                cipher.init(
                    Cipher.DECRYPT_MODE,
                    wrapKey,
                    GCMParameterSpec(GCM_TAG_BITS, Base64.decode(wrappedIv, BASE64_FLAGS)),
                )
                cipher.updateAAD("$groupId|$myUid|$senderUid".toByteArray(StandardCharsets.UTF_8))
                val rawGroupKey = cipher.doFinal(Base64.decode(wrappedCt, BASE64_FLAGS))
                SecretKeySpec(rawGroupKey, "AES")
            }.getOrNull()

            val unwrappedGroupKey = tryUnwrap(forceRefreshSenderKey = false)
                ?: tryUnwrap(forceRefreshSenderKey = true)
            if (unwrappedGroupKey != null) {
                saveGroupKeyLocally(myUid, groupId, unwrappedGroupKey)
                return unwrappedGroupKey
            }
        }

        // Generate a fresh 256-bit group AES key and distribute to all members who have public keys
        val raw = ByteArray(32).also { secureRandom.nextBytes(it) }
        val groupKey = SecretKeySpec(raw, "AES")
        val myPair = getOrCreateMyKeyPair(myUid)
        val updates = mutableMapOf<String, Any>()
        val targets = (memberUids + myUid).distinct()
        for (memberUid in targets) {
            val memberPubB64 = runCatching { getPeerPublicKeyBase64(memberUid) }.getOrNull()
                ?: if (memberUid == myUid) ensureMyPublicKeyPublished(myUid) else null
            if (!memberPubB64.isNullOrBlank()) {
                val wrapKey = deriveSharedAesKey(
                    myPrivateKey = myPair.private,
                    peerPublicKey = decodePublicKey(memberPubB64),
                    saltContext = groupId,
                    info = "inchat-group-wrap-v1",
                )
                val memberIv = ByteArray(GCM_NONCE_BYTES).also { secureRandom.nextBytes(it) }
                val cipher = Cipher.getInstance(AES_GCM)
                cipher.init(Cipher.ENCRYPT_MODE, wrapKey, GCMParameterSpec(GCM_TAG_BITS, memberIv))
                cipher.updateAAD("$groupId|$memberUid|$myUid".toByteArray(StandardCharsets.UTF_8))
                val memberCt = cipher.doFinal(raw)
                updates[memberUid] = mapOf(
                    "ct" to Base64.encodeToString(memberCt, BASE64_FLAGS),
                    "iv" to Base64.encodeToString(memberIv, BASE64_FLAGS),
                    "fromUid" to myUid,
                )
            }
        }
        if (updates.isNotEmpty()) {
            database.getReference("chats").child(groupId).child("e2eeKeys").updateChildren(updates).await()
        }
        saveGroupKeyLocally(myUid, groupId, groupKey)
        return groupKey
    }

    private suspend fun saveGroupKeyLocally(myUid: String, groupId: String, key: SecretKey) {
        groupKeyCache["$myUid:$groupId"] = key
        val (ct, iv) = keyStoreMutex.withLock { wrapBytes(key.encoded) }
        prefs().edit()
            .putString("grp_ct_${myUid}_$groupId", ct)
            .putString("grp_iv_${myUid}_$groupId", iv)
            .apply()
    }

    fun hasLocalGroupKey(myUid: String, groupId: String): Boolean {
        if (myUid.isBlank() || groupId.isBlank()) return false
        if (groupKeyCache.containsKey("$myUid:$groupId")) return true
        val p = prefs()
        return !p.getString("grp_ct_${myUid}_$groupId", null).isNullOrBlank() &&
            !p.getString("grp_iv_${myUid}_$groupId", null).isNullOrBlank()
    }

    fun hasLocalKeyPair(uid: String): Boolean {
        if (uid.isBlank()) return false
        if (localKeyPairCache.containsKey(uid)) return true
        val p = prefs()
        return !p.getString("pub_$uid", null).isNullOrBlank() &&
            !p.getString("priv_ct_$uid", null).isNullOrBlank() &&
            !p.getString("priv_iv_$uid", null).isNullOrBlank()
    }

    suspend fun exportKeysForBackup(uid: String): Pair<Pair<String, ByteArray>?, Map<String, ByteArray>> {
        return withContext(Dispatchers.IO) {
            val kp = getOrCreateMyKeyPair(uid)
            val pubB64 = Base64.encodeToString(kp.public.encoded, BASE64_FLAGS)
            val identityPair = pubB64 to kp.private.encoded

            val p = prefs()
            val prefixCt = "grp_ct_${uid}_"
            val groupKeys = mutableMapOf<String, ByteArray>()
            for ((keyName, value) in p.all) {
                if (!keyName.startsWith(prefixCt)) continue
                val groupId = keyName.removePrefix(prefixCt)
                val ct = value as? String ?: continue
                val iv = p.getString("grp_iv_${uid}_$groupId", null) ?: continue
                val rawBytes = runCatching {
                    keyStoreMutex.withLock { unwrapBytes(ct, iv) }
                }.getOrNull() ?: continue
                if (rawBytes.size == 32) {
                    groupKeys[groupId] = rawBytes
                }
            }
            identityPair to groupKeys
        }
    }

    suspend fun importKeysFromBackup(
        uid: String,
        pubB64: String,
        privBytes: ByteArray,
        groupKeys: Map<String, ByteArray>,
    ) {
        identityMutex.withLock {
            withContext(Dispatchers.IO) {
                val kf = KeyFactory.getInstance("EC")
                val pub = kf.generatePublic(X509EncodedKeySpec(Base64.decode(pubB64, BASE64_FLAGS)))
                val priv = kf.generatePrivate(PKCS8EncodedKeySpec(privBytes))
                val kp = KeyPair(pub, priv)
                val canonicalPubB64 = Base64.encodeToString(kp.public.encoded, BASE64_FLAGS)
                val (privCt, privIv) = keyStoreMutex.withLock { wrapBytes(kp.private.encoded) }

                val editor = prefs().edit()
                    .putString("pub_$uid", canonicalPubB64)
                    .putString("priv_ct_$uid", privCt)
                    .putString("priv_iv_$uid", privIv)

                groupKeys.forEach { (groupId, rawKeyBytes) ->
                    if (groupId.isNotBlank() && rawKeyBytes.size == 32) {
                        val (grpCt, grpIv) = keyStoreMutex.withLock { wrapBytes(rawKeyBytes) }
                        editor.putString("grp_ct_${uid}_$groupId", grpCt)
                        editor.putString("grp_iv_${uid}_$groupId", grpIv)
                        groupKeyCache["$uid:$groupId"] = SecretKeySpec(rawKeyBytes, "AES")
                    }
                }
                editor.apply()

                localKeyPairCache[uid] = kp
                publishedPublicKeys.remove(uid)
                syncedKeyBackupUids.remove(uid)
                directSharedKeyCache.keys.removeAll { it.startsWith("$uid:") }
            }
        }
        runCatching { ensureMyPublicKeyPublished(uid) }
    }
}
