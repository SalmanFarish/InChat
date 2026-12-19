package com.example.inchat.data.repository

import android.util.Log
import com.example.inchat.InChatApplication
import com.example.inchat.crypto.EncryptedMediaEnvelope
import com.example.inchat.crypto.SimpleE2eeKeyManager
import com.example.inchat.data.local.LocalChatDatabase
import com.example.inchat.data.local.toCachedEntity
import com.example.inchat.data.media.EncryptedMediaCache
import com.example.inchat.data.media.toAttachment
import com.example.inchat.data.model.Message
import com.example.inchat.data.model.ReplyTo
import com.example.inchat.notification.MessageNotificationDismissal
import com.example.inchat.ui.chat.DisappearingMessagesStore
import com.example.inchat.ui.chat.DisappearingTimer
import com.example.inchat.ui.chat.PinnedMessageStore
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ServerValue
import com.google.firebase.database.ValueEventListener
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/**
 * Fast, RTDB-direct E2EE transport using P-256 ECDH + AES-256-GCM.
 *
 * Messages are encrypted in memory (< 1 ms) and written directly to
 * `chats/{chatId}/messages/{messageId}` so Firebase RTDB delivers them
 * in ~150 ms without WorkManager hops, one-time prekey claims, or
 * multi-device mailbox queues.
 */
internal object DirectE2eeMessageService {

    private const val TAG = "DirectE2eeService"
    private const val E2EE_VERSION = 1L
    private const val LIVE_MESSAGE_LIMIT = 100

    private val database by lazy { FirebaseDatabase.getInstance() }
    private val localMessageDao by lazy {
        LocalChatDatabase.getInstance(InChatApplication.instance).messageDao()
    }
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lastDeliveredTimestampByChat = ConcurrentHashMap<String, Long>()
    private val reactionMutexes = ConcurrentHashMap<String, Mutex>()
    private val requestNodeVerifiedChats = ConcurrentHashMap.newKeySet<String>()

    private fun parseReactionsJson(reactionsJson: String?): Map<String, String> {
        if (reactionsJson.isNullOrBlank()) return emptyMap()
        return runCatching {
            val json = JSONObject(reactionsJson)
            buildMap {
                val keys = json.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val value = json.optString(key)
                    if (value.isNotBlank()) put(key, value)
                }
            }
        }.getOrDefault(emptyMap())
    }

    private fun reactionsToJson(reactions: Map<String, String>): String =
        JSONObject().apply {
            reactions.forEach { (uid, reaction) -> put(uid, reaction) }
        }.toString()

    private fun reactionsSignature(reactions: Map<String, String>): String {
        if (reactions.isEmpty()) return ""
        return reactions.entries
            .sortedBy { it.key }
            .joinToString(",") { "${it.key}=${it.value}" }
    }

    suspend fun toggleDirectReaction(
        chatId: String,
        messageId: String,
        currentUserId: String,
        peerUserId: String,
        reaction: String,
    ): Result<Boolean> = toggleReactionInternal(
        chatId = chatId,
        messageId = messageId,
        currentUserId = currentUserId,
        reaction = reaction,
        keyProvider = {
            SimpleE2eeKeyManager.ensureMyPublicKeyPublished(currentUserId)
            SimpleE2eeKeyManager.getDirectChatKey(
                myUid = currentUserId,
                peerUid = peerUserId,
                chatId = chatId,
            )
        },
    )

    suspend fun toggleGroupReaction(
        groupId: String,
        messageId: String,
        currentUserId: String,
        memberUids: List<String>,
        reaction: String,
    ): Result<Boolean> = toggleReactionInternal(
        chatId = groupId,
        messageId = messageId,
        currentUserId = currentUserId,
        reaction = reaction,
        keyProvider = {
            SimpleE2eeKeyManager.getOrCreateGroupKey(
                myUid = currentUserId,
                groupId = groupId,
                memberUids = memberUids,
            )
        },
    )

    private suspend fun toggleReactionInternal(
        chatId: String,
        messageId: String,
        currentUserId: String,
        reaction: String,
        keyProvider: suspend () -> javax.crypto.SecretKey,
    ): Result<Boolean> {
        if (chatId.isBlank() || messageId.isBlank() || currentUserId.isBlank()) {
            return Result.failure(IllegalArgumentException("Invalid reaction target."))
        }
        if (reaction !in ChatRepository.SUPPORTED_REACTIONS) {
            return Result.failure(IllegalArgumentException("Unsupported reaction."))
        }
        val mutex = reactionMutexes.getOrPut("$chatId:$messageId") { Mutex() }
        return mutex.withLock {
            val existing = withContext(Dispatchers.IO) {
                localMessageDao.getMessage(currentUserId, chatId, messageId)
            } ?: return@withLock Result.failure(IllegalStateException("Message not found."))
            if (existing.isPending || existing.systemEvent.isNotBlank()) {
                return@withLock Result.failure(IllegalStateException("Reactions are unavailable for this message."))
            }

            val previousReactions = parseReactionsJson(existing.reactionsJson)
            val isRemoving = previousReactions[currentUserId] == reaction
            val nextReactions = previousReactions.toMutableMap().apply {
                if (isRemoving) {
                    remove(currentUserId)
                } else {
                    put(currentUserId, reaction)
                }
            }
            withContext(Dispatchers.IO) {
                localMessageDao.updateMessageReactions(
                    ownerUserId = currentUserId,
                    chatId = chatId,
                    messageId = messageId,
                    reactionsJson = reactionsToJson(nextReactions),
                )
            }

            try {
                withContext(NonCancellable + Dispatchers.IO) {
                    val reactionRef = database.getReference("chats")
                        .child(chatId)
                        .child("reactions")
                        .child(messageId)
                        .child(currentUserId)
                    if (isRemoving) {
                        reactionRef.removeValue().await()
                    } else {
                        val key = keyProvider()
                        val encrypted = SimpleE2eeKeyManager.encryptReaction(
                            key = key,
                            chatId = chatId,
                            messageId = messageId,
                            reactorUid = currentUserId,
                            emoji = reaction,
                        )
                        reactionRef.setValue(
                            mapOf(
                                "ciphertext" to encrypted.ciphertextBase64,
                                "nonce" to encrypted.nonceBase64,
                                "e2eeVersion" to E2EE_VERSION,
                                "timestamp" to ServerValue.TIMESTAMP,
                            ),
                        ).await()
                    }
                }
                Result.success(!isRemoving)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                withContext(NonCancellable + Dispatchers.IO) {
                    runCatching {
                        localMessageDao.updateMessageReactions(
                            ownerUserId = currentUserId,
                            chatId = chatId,
                            messageId = messageId,
                            reactionsJson = reactionsToJson(previousReactions),
                        )
                    }
                }
                Log.w(TAG, "Reaction update failed for $messageId in $chatId", error)
                Result.failure(error)
            }
        }
    }

    suspend fun markDelivered(
        chatId: String,
        currentUserId: String,
        latestIncomingTimestamp: Long,
    ) {
        if (chatId.isBlank() || currentUserId.isBlank() || latestIncomingTimestamp <= 0L) return
        val cacheKey = "$currentUserId:$chatId"
        val previous = lastDeliveredTimestampByChat[cacheKey] ?: 0L
        if (latestIncomingTimestamp <= previous) return
        lastDeliveredTimestampByChat[cacheKey] = latestIncomingTimestamp

        runCatching {
            database.getReference("chats")
                .child(chatId)
                .child("deliveredBy")
                .child(currentUserId)
                .setValue(ServerValue.TIMESTAMP)
                .await()
        }.onFailure { error ->
            if ((lastDeliveredTimestampByChat[cacheKey] ?: 0L) == latestIncomingTimestamp) {
                lastDeliveredTimestampByChat[cacheKey] = previous
            }
            Log.w(TAG, "Could not update deliveredBy for $chatId", error)
        }
    }

    suspend fun sendDirectMessage(
        chatId: String,
        messageId: String,
        text: String,
        senderId: String,
        senderNickname: String,
        receiverId: String,
        replyTo: ReplyTo? = null,
        sentAtMillis: Long = FirebaseServerClock.now(),
        onQueued: () -> Unit = {},
        mediaEnvelope: EncryptedMediaEnvelope? = null,
        forwarded: Boolean = false,
    ): Result<Unit> {
        return try {
            val pendingMessage = Message(
                id = messageId,
                senderId = senderId,
                senderNickname = senderNickname,
                text = text,
                timestamp = sentAtMillis,
                replyTo = replyTo,
                forwarded = forwarded,
                attachment = mediaEnvelope?.toAttachment(),
            )
            withContext(Dispatchers.IO) {
                localMessageDao.upsertMessages(
                    listOf(pendingMessage.toCachedEntity(senderId, chatId, isPending = true)),
                )
            }
            onQueued()

            withContext(NonCancellable + Dispatchers.IO) {
                val (isBlocked, sharedKey) = coroutineScope {
                    val blockedDeferred = async {
                        runCatching {
                            val moderationRepo = ModerationRepository()
                            moderationRepo.isUserBlocked(senderId, receiverId) ||
                                moderationRepo.isUserBlocked(receiverId, senderId)
                        }.getOrDefault(false)
                    }
                    val keyDeferred = async {
                        SimpleE2eeKeyManager.ensureMyPublicKeyPublished(senderId)
                        SimpleE2eeKeyManager.getDirectChatKey(
                            myUid = senderId,
                            peerUid = receiverId,
                            chatId = chatId,
                        )
                    }
                    blockedDeferred.await() to keyDeferred.await()
                }
                if (isBlocked) {
                    runCatching { localMessageDao.deleteMessage(senderId, chatId, messageId) }
                    return@withContext Result.failure(
                        IllegalStateException("Messages cannot be sent because this user is blocked.")
                    )
                }

                val encrypted = if (mediaEnvelope != null) {
                    SimpleE2eeKeyManager.encryptMediaEnvelope(
                        key = sharedKey,
                        chatId = chatId,
                        messageId = messageId,
                        senderId = senderId,
                        senderNickname = senderNickname,
                        media = mediaEnvelope,
                        caption = text,
                        replyTo = replyTo,
                        forwarded = forwarded,
                    )
                } else {
                    SimpleE2eeKeyManager.encryptText(
                        key = sharedKey,
                        chatId = chatId,
                        messageId = messageId,
                        senderId = senderId,
                        senderNickname = senderNickname,
                        text = text,
                        replyTo = replyTo,
                        forwarded = forwarded,
                    )
                }

                val messageData = mapOf(
                    "senderId" to senderId,
                    "senderNickname" to senderNickname,
                    "ciphertext" to encrypted.ciphertextBase64,
                    "nonce" to encrypted.nonceBase64,
                    "e2eeVersion" to E2EE_VERSION,
                    "timestamp" to ServerValue.TIMESTAMP,
                )
                // Ensure the first message in a new direct chat creates a pending
                // request BEFORE writing the message so the recipient sees it in
                // Message Requests immediately (and never gets auto-accepted).
                val requestCacheKey = "$senderId:$chatId"
                if (requestCacheKey !in requestNodeVerifiedChats) {
                    val reqResult = ChatRequestRepository(database = database)
                        .markPendingOnFirstMessageIfNeeded(
                            currentUserId = senderId,
                            otherUserId = receiverId,
                        )
                    if (reqResult.isSuccess) {
                        requestNodeVerifiedChats.add(requestCacheKey)
                    }
                }
                database.getReference("chats")
                    .child(chatId)
                    .child("messages")
                    .child(messageId)
                    .setValue(messageData)
                    .await()

                localMessageDao.markMessageSent(senderId, chatId, messageId)

                // Run sender inbox preview update and FCM push concurrently.
                ioScope.launch {
                    launch {
                        runCatching {
                            updateDirectInboxSummaries(
                                chatId = chatId,
                                senderId = senderId,
                            )
                        }.onFailure { error ->
                            Log.w(TAG, "Inbox summary update failed for $chatId", error)
                        }
                    }
                    launch {
                        CloudflareNotificationRepository()
                            .notifyDirectE2eeMessage(chatId = chatId, messageId = messageId)
                            .onFailure { error ->
                                Log.w(TAG, "FCM notification dispatch failed for $chatId", error)
                            }
                    }
                }
                Result.success(Unit)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Log.e(TAG, "Direct E2EE send failed for $messageId", error)
            Result.failure(error)
        }
    }

    private suspend fun updateDirectInboxSummaries(
        chatId: String,
        senderId: String,
    ) {
        val now = ServerValue.TIMESTAMP
        val senderUpdate = mapOf(
            "lastMessage" to "Encrypted message",
            "lastTimestamp" to now,
            "lastSenderId" to senderId,
            "unreadCount" to 0L,
        )
        database.getReference("userChats")
            .child(senderId)
            .child(chatId)
            .updateChildren(senderUpdate)
            .await()
    }

    suspend fun deleteMessageForEveryone(
        chatId: String,
        messageId: String,
        senderId: String,
    ): Result<Unit> = deleteMessagesForEveryone(
        chatId = chatId,
        messageIds = listOf(messageId),
        senderId = senderId,
    )

    suspend fun deleteMessagesForEveryone(
        chatId: String,
        messageIds: Collection<String>,
        senderId: String,
    ): Result<Unit> {
        val ids = messageIds.filter { it.isNotBlank() }.distinct()
        if (chatId.isBlank() || ids.isEmpty() || senderId.isBlank()) {
            return Result.failure(IllegalArgumentException("Invalid delete request."))
        }
        return try {
            val updates = HashMap<String, Any?>(ids.size * 4)
            for (messageId in ids) {
                updates["messages/$messageId/deleted"] = true
                updates["messages/$messageId/ciphertext"] = ""
                updates["messages/$messageId/nonce"] = ""
                updates["reactions/$messageId"] = null
            }
            withContext(Dispatchers.IO) {
                database.getReference("chats")
                    .child(chatId)
                    .updateChildren(updates)
                    .await()
                for (messageId in ids) {
                    localMessageDao.deleteMessage(senderId, chatId, messageId)
                    MessageNotificationDismissal.onMessageDeleted(
                        context = InChatApplication.instance,
                        recipientUserId = senderId,
                        chatId = chatId,
                        messageId = messageId,
                    )
                }
            }
            ioScope.launch {
                val notificationRepo = CloudflareNotificationRepository()
                for (messageId in ids) {
                    launch {
                        notificationRepo
                            .notifyDirectE2eeMessageDeleted(chatId = chatId, messageId = messageId)
                            .onFailure { error ->
                                Log.w(TAG, "Delete FCM notification dispatch failed for $chatId/$messageId", error)
                            }
                    }
                }
            }
            Result.success(Unit)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Log.e(TAG, "Delete for everyone failed for ${ids.size} message(s) in $chatId", error)
            Result.failure(error)
        }
    }

    fun observeAndSyncDirectMessages(
        chatId: String,
        currentUserId: String,
        peerUserId: String,
        otherUserNickname: String,
        limit: Int = LIVE_MESSAGE_LIMIT,
        includeReactions: Boolean = true,
    ): Flow<List<Message>> = callbackFlow {
        val ref = database.getReference("chats")
            .child(chatId)
            .child("messages")
            .orderByChild("timestamp")
            .limitToLast(limit)

        val reactionsRef = database.getReference("chats")
            .child(chatId)
            .child("reactions")

        val clearedAtRef = database.getReference("conversationPreferences")
            .child(currentUserId)
            .child(chatId)
            .child("clearedAt")
        val hiddenIdsRef = database.getReference("userMessageVisibility")
            .child(currentUserId)
            .child(chatId)
            .child("hiddenMessageIds")

        val cachedClearedAt = AtomicLong(0L)
        val cachedHiddenIds = AtomicReference<Set<String>>(emptySet())
        val lastDecryptedList = AtomicReference<List<Message>>(emptyList())
        val decryptedCache = ConcurrentHashMap<String, Pair<String, Message>>()
        val decryptedReactionCache = ConcurrentHashMap<String, Pair<String, String>>()
        val upsertedSignatures = ConcurrentHashMap<String, String>()
        var latestMessagesSnapshot: DataSnapshot? = null
        var latestReactionsSnapshot: DataSnapshot? = null
        val syncMutex = Mutex()

        fun emitVisibleLocked(list: List<Message>) {
            val clearedAt = cachedClearedAt.get()
            val hiddenIds = cachedHiddenIds.get()
            val visibleList = list.filter { msg ->
                msg.id !in hiddenIds && (clearedAt <= 0L || msg.timestamp > clearedAt)
            }
            trySend(visibleList)
        }

        val clearedAtListener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                cachedClearedAt.set(snapshot.getValue(Long::class.java) ?: 0L)
                ioScope.launch {
                    syncMutex.withLock {
                        val current = lastDecryptedList.get()
                        if (current.isNotEmpty()) emitVisibleLocked(current)
                    }
                }
            }
            override fun onCancelled(error: DatabaseError) = Unit
        }
        val hiddenIdsListener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                cachedHiddenIds.set(
                    snapshot.children
                        .filter { it.getValue(Boolean::class.java) == true }
                        .mapNotNull { it.key }
                        .toSet(),
                )
                ioScope.launch {
                    syncMutex.withLock {
                        val current = lastDecryptedList.get()
                        if (current.isNotEmpty()) emitVisibleLocked(current)
                    }
                }
            }
            override fun onCancelled(error: DatabaseError) = Unit
        }
        clearedAtRef.addValueEventListener(clearedAtListener)
        hiddenIdsRef.addValueEventListener(hiddenIdsListener)

        suspend fun reconcileAndEmitLocked() {
            val snapshot = latestMessagesSnapshot ?: return
            val decryptedList = mutableListOf<Message>()
            val deletedIds = mutableListOf<String>()
            val toUpsert = mutableListOf<Message>()
            val baseSignatureById = HashMap<String, String>()
            var key = runCatching {
                SimpleE2eeKeyManager.getDirectChatKey(
                    myUid = currentUserId,
                    peerUid = peerUserId,
                    chatId = chatId,
                )
            }.getOrNull()

            val reactionsByMsg = mutableMapOf<String, Map<String, String>>()
            val reactionsSnapshot = latestReactionsSnapshot
            if (reactionsSnapshot != null) {
                for (msgSnap in reactionsSnapshot.children) {
                    val msgId = msgSnap.key ?: continue
                    val userMap = mutableMapOf<String, String>()
                    for (userSnap in msgSnap.children) {
                        val reactorUid = userSnap.key ?: continue
                        val version = userSnap.child("e2eeVersion").getValue(Long::class.java) ?: 0L
                        val ct = userSnap.child("ciphertext").getValue(String::class.java)
                        val nonce = userSnap.child("nonce").getValue(String::class.java)
                        if (version == E2EE_VERSION && !ct.isNullOrBlank() && !nonce.isNullOrBlank()) {
                            val rCacheKey = "$msgId|$reactorUid"
                            val rSig = "$version|$ct|$nonce"
                            val cachedReaction = decryptedReactionCache[rCacheKey]
                            val emoji = if (cachedReaction != null && cachedReaction.first == rSig) {
                                cachedReaction.second
                            } else {
                                var decryptedEmoji = key?.let { k ->
                                    runCatching {
                                        SimpleE2eeKeyManager.decryptReaction(
                                            key = k,
                                            chatId = chatId,
                                            messageId = msgId,
                                            reactorUid = reactorUid,
                                            ciphertextBase64 = ct,
                                            nonceBase64 = nonce,
                                        )
                                    }.getOrNull()
                                }
                                if (decryptedEmoji == null) {
                                    val refreshedKey = runCatching {
                                        SimpleE2eeKeyManager.getDirectChatKey(
                                            myUid = currentUserId,
                                            peerUid = peerUserId,
                                            chatId = chatId,
                                            forceRefreshPeerKey = true,
                                        )
                                    }.getOrNull()
                                    if (refreshedKey != null) {
                                        key = refreshedKey
                                        decryptedEmoji = runCatching {
                                            SimpleE2eeKeyManager.decryptReaction(
                                                key = refreshedKey,
                                                chatId = chatId,
                                                messageId = msgId,
                                                reactorUid = reactorUid,
                                                ciphertextBase64 = ct,
                                                nonceBase64 = nonce,
                                            )
                                        }.getOrNull()
                                    }
                                }
                                if (!decryptedEmoji.isNullOrBlank() && decryptedEmoji in ChatRepository.SUPPORTED_REACTIONS) {
                                    decryptedReactionCache[rCacheKey] = rSig to decryptedEmoji
                                    decryptedEmoji
                                } else {
                                    null
                                }
                            }
                            if (!emoji.isNullOrBlank()) {
                                userMap[reactorUid] = emoji
                            }
                        } else {
                            val plainEmoji = userSnap.child("emoji").getValue(String::class.java)
                            if (!plainEmoji.isNullOrBlank() && plainEmoji in ChatRepository.SUPPORTED_REACTIONS) {
                                userMap[reactorUid] = plainEmoji
                            }
                        }
                    }
                    if (userMap.isNotEmpty()) {
                        reactionsByMsg[msgId] = userMap
                    }
                }
            }

            for (child in snapshot.children) {
                val msgId = child.key ?: continue
                if (child.child("deleted").getValue(Boolean::class.java) == true) {
                    deletedIds.add(msgId)
                    decryptedCache.remove(msgId)
                    upsertedSignatures.remove(msgId)
                    continue
                }
                val senderId = child.child("senderId").getValue(String::class.java) ?: continue
                val senderNick = child.child("senderNickname").getValue(String::class.java)
                    ?: if (senderId == currentUserId) "You" else otherUserNickname
                val ts = child.child("timestamp").getValue(Long::class.java) ?: 0L
                val version = child.child("e2eeVersion").getValue(Long::class.java) ?: 0L
                val ct = child.child("ciphertext").getValue(String::class.java)
                val nonce = child.child("nonce").getValue(String::class.java)
                val systemEvent = child.child("systemEvent").getValue(String::class.java).orEmpty()

                val baseSignature = "$version|$ct|$nonce|$ts|$systemEvent"
                val cached = decryptedCache[msgId]
                val baseMsg = if (cached != null && cached.first == baseSignature) {
                    cached.second
                } else {
                    var resolvedMsg: Message? = null
                    if (version == E2EE_VERSION && !ct.isNullOrBlank() && !nonce.isNullOrBlank()) {
                        var decoded = key?.let { k ->
                            runCatching {
                                SimpleE2eeKeyManager.decryptText(
                                    key = k,
                                    chatId = chatId,
                                    messageId = msgId,
                                    senderId = senderId,
                                    ciphertextBase64 = ct,
                                    nonceBase64 = nonce,
                                )
                            }.getOrNull()
                        }
                        if (decoded == null) {
                            // Peer may have published a new key; refresh once
                            val refreshedKey = runCatching {
                                SimpleE2eeKeyManager.getDirectChatKey(
                                    myUid = currentUserId,
                                    peerUid = peerUserId,
                                    chatId = chatId,
                                    forceRefreshPeerKey = true,
                                )
                            }.getOrNull()
                            if (refreshedKey != null) {
                                key = refreshedKey
                                decoded = runCatching {
                                    SimpleE2eeKeyManager.decryptText(
                                        key = refreshedKey,
                                        chatId = chatId,
                                        messageId = msgId,
                                        senderId = senderId,
                                        ciphertextBase64 = ct,
                                        nonceBase64 = nonce,
                                    )
                                }.getOrNull()
                            }
                        }
                        if (decoded != null) {
                            val resolvedSystemEvent = when (decoded.controlType) {
                                "disappearing_timer" -> {
                                    DisappearingMessagesStore.applySyncedTimer(
                                        context = InChatApplication.instance,
                                        ownerUid = currentUserId,
                                        chatId = chatId,
                                        timer = DisappearingTimer.fromDurationMs(decoded.controlTimerMs),
                                        changedAtMs = ts,
                                    )
                                    "disappearing_messages"
                                }
                                "pin_message" -> {
                                    PinnedMessageStore.applySyncedPin(
                                        userId = currentUserId,
                                        chatId = chatId,
                                        targetMessageId = decoded.controlTargetMessageId.orEmpty(),
                                        updatedAtMs = ts,
                                    )
                                    "pin_message"
                                }
                                else -> systemEvent
                            }
                            resolvedMsg = Message(
                                id = msgId,
                                senderId = senderId,
                                senderNickname = if (senderId == currentUserId) "You" else senderNick,
                                text = decoded.text,
                                timestamp = ts,
                                replyTo = decoded.replyTo,
                                forwarded = decoded.forwarded,
                                attachment = decoded.media?.toAttachment(),
                                systemEvent = resolvedSystemEvent,
                            )
                        }
                    } else {
                        // Legacy plaintext fallback if any old message exists
                        val plainText = child.child("text").getValue(String::class.java)
                        if (!plainText.isNullOrBlank() || systemEvent.isNotBlank()) {
                            resolvedMsg = Message(
                                id = msgId,
                                senderId = senderId,
                                senderNickname = if (senderId == currentUserId) "You" else senderNick,
                                text = plainText.orEmpty(),
                                timestamp = ts,
                                systemEvent = systemEvent,
                            )
                        }
                    }

                    if (resolvedMsg != null) {
                        decryptedCache[msgId] = baseSignature to resolvedMsg
                        resolvedMsg
                    } else {
                        null
                    }
                }

                if (baseMsg != null) {
                    val msgReactions = if (baseMsg.systemEvent.isBlank()) {
                        reactionsByMsg[msgId].orEmpty()
                    } else {
                        emptyMap()
                    }
                    val finalMsg = if (msgReactions.isEmpty()) baseMsg else baseMsg.copy(reactions = msgReactions)
                    baseSignatureById[msgId] = "$baseSignature|${reactionsSignature(msgReactions)}"
                    decryptedList.add(finalMsg)
                } else if (version == E2EE_VERSION && !ct.isNullOrBlank() && !nonce.isNullOrBlank()) {
                    // Show an in-memory placeholder without caching so future key updates can retry.
                    decryptedList.add(
                        Message(
                            id = msgId,
                            senderId = senderId,
                            senderNickname = if (senderId == currentUserId) "You" else senderNick,
                            text = "Unable to decrypt message",
                            timestamp = ts,
                            systemEvent = systemEvent,
                        )
                    )
                }
            }

            if (deletedIds.isNotEmpty()) {
                for (deletedId in deletedIds) {
                    runCatching {
                        localMessageDao.deleteMessage(currentUserId, chatId, deletedId)
                    }
                    runCatching {
                        MessageNotificationDismissal.onMessageDeleted(
                            context = InChatApplication.instance,
                            recipientUserId = currentUserId,
                            chatId = chatId,
                            messageId = deletedId,
                        )
                    }
                }
                ioScope.launch {
                    kotlinx.coroutines.delay(350L)
                    for (deletedId in deletedIds) {
                        runCatching {
                            EncryptedMediaCache.deleteMedia(InChatApplication.instance, deletedId)
                        }
                    }
                }
            }

            lastDecryptedList.set(decryptedList)
            if (decryptedList.isNotEmpty()) {
                val clearedAt = cachedClearedAt.get()
                val hiddenIds = cachedHiddenIds.get()
                val visibleList = decryptedList.filter { msg ->
                    msg.id !in hiddenIds && (clearedAt <= 0L || msg.timestamp > clearedAt)
                }
                for (msg in visibleList) {
                    val sig = baseSignatureById[msg.id] ?: continue
                    if (upsertedSignatures[msg.id] != sig) {
                        toUpsert.add(msg)
                        upsertedSignatures[msg.id] = sig
                    }
                }
                if (toUpsert.isNotEmpty()) {
                    runCatching {
                        val entities = toUpsert.map { msg ->
                            val entity = msg.toCachedEntity(currentUserId, chatId, isPending = false)
                            if (includeReactions) {
                                entity
                            } else {
                                val existingReactions = localMessageDao
                                    .getMessage(currentUserId, chatId, msg.id)
                                    ?.reactionsJson
                                if (existingReactions.isNullOrBlank()) entity else entity.copy(reactionsJson = existingReactions)
                            }
                        }
                        localMessageDao.upsertMessages(entities)
                    }
                }
                val latestIncomingTs = decryptedList
                    .asSequence()
                    .filter { it.senderId != currentUserId && it.timestamp > 0L }
                    .maxOfOrNull { it.timestamp }
                    ?: 0L
                if (latestIncomingTs > 0L) {
                    markDelivered(chatId, currentUserId, latestIncomingTs)
                }
                trySend(visibleList)
            } else {
                trySend(decryptedList)
            }
        }

        val reactionsListener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                ioScope.launch {
                    syncMutex.withLock {
                        latestReactionsSnapshot = snapshot
                        reconcileAndEmitLocked()
                    }
                }
            }

            override fun onCancelled(error: DatabaseError) {
                Log.w(TAG, "Direct reactions listener cancelled for $chatId", error.toException())
            }
        }

        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                ioScope.launch {
                    syncMutex.withLock {
                        latestMessagesSnapshot = snapshot
                        reconcileAndEmitLocked()
                    }
                }
            }

            override fun onCancelled(error: DatabaseError) {
                Log.w(TAG, "Direct message listener cancelled for $chatId", error.toException())
            }
        }

        if (includeReactions) {
            reactionsRef.addValueEventListener(reactionsListener)
        }
        ref.addValueEventListener(listener)
        awaitClose {
            ref.removeEventListener(listener)
            if (includeReactions) {
                reactionsRef.removeEventListener(reactionsListener)
            }
            clearedAtRef.removeEventListener(clearedAtListener)
            hiddenIdsRef.removeEventListener(hiddenIdsListener)
        }
    }

    suspend fun syncDirectMessagesOnce(
        chatId: String,
        currentUserId: String,
        peerUserId: String,
        otherUserNickname: String,
        limit: Int = 25,
    ): List<Message> = withContext(Dispatchers.IO) {
        if (chatId.isBlank() || currentUserId.isBlank() || peerUserId.isBlank()) return@withContext emptyList()
        val snapshot = kotlinx.coroutines.withTimeoutOrNull(5_000L) {
            runCatching {
                database.getReference("chats")
                    .child(chatId)
                    .child("messages")
                    .orderByChild("timestamp")
                    .limitToLast(limit)
                    .get()
                    .await()
            }.getOrNull()
        } ?: return@withContext emptyList()

        val clearedAt = kotlinx.coroutines.withTimeoutOrNull(1_500L) {
            runCatching {
                database.getReference("conversationPreferences")
                    .child(currentUserId)
                    .child(chatId)
                    .child("clearedAt")
                    .get()
                    .await()
                    .getValue(Long::class.java) ?: 0L
            }.getOrDefault(0L)
        } ?: 0L

        var key = runCatching {
            SimpleE2eeKeyManager.getDirectChatKey(
                myUid = currentUserId,
                peerUid = peerUserId,
                chatId = chatId,
            )
        }.getOrNull()

        val decryptedList = mutableListOf<Message>()
        val deletedIds = mutableListOf<String>()
        for (child in snapshot.children) {
            val msgId = child.key ?: continue
            if (child.child("deleted").getValue(Boolean::class.java) == true) {
                deletedIds.add(msgId)
                continue
            }
            val senderId = child.child("senderId").getValue(String::class.java) ?: continue
            val senderNick = child.child("senderNickname").getValue(String::class.java).orEmpty()
            val ts = child.child("timestamp").getValue(Long::class.java) ?: 0L
            if (clearedAt > 0L && ts <= clearedAt) continue
            val version = child.child("e2eeVersion").getValue(Long::class.java) ?: 0L
            val ct = child.child("ciphertext").getValue(String::class.java)
            val nonce = child.child("nonce").getValue(String::class.java)
            val systemEvent = child.child("systemEvent").getValue(String::class.java).orEmpty()

            if (version == E2EE_VERSION && !ct.isNullOrBlank() && !nonce.isNullOrBlank()) {
                var decoded = key?.let { k ->
                    runCatching {
                        SimpleE2eeKeyManager.decryptText(
                            key = k,
                            chatId = chatId,
                            messageId = msgId,
                            senderId = senderId,
                            ciphertextBase64 = ct,
                            nonceBase64 = nonce,
                        )
                    }.getOrNull()
                }
                if (decoded == null) {
                    val refreshedKey = runCatching {
                        SimpleE2eeKeyManager.getDirectChatKey(
                            myUid = currentUserId,
                            peerUid = peerUserId,
                            chatId = chatId,
                            forceRefreshPeerKey = true,
                        )
                    }.getOrNull()
                    if (refreshedKey != null) {
                        key = refreshedKey
                        decoded = runCatching {
                            SimpleE2eeKeyManager.decryptText(
                                key = refreshedKey,
                                chatId = chatId,
                                messageId = msgId,
                                senderId = senderId,
                                ciphertextBase64 = ct,
                                nonceBase64 = nonce,
                            )
                        }.getOrNull()
                    }
                }
                if (decoded != null) {
                    val resolvedSystemEvent = when (decoded.controlType) {
                        "disappearing_timer" -> {
                            DisappearingMessagesStore.applySyncedTimer(
                                context = InChatApplication.instance,
                                ownerUid = currentUserId,
                                chatId = chatId,
                                timer = DisappearingTimer.fromDurationMs(decoded.controlTimerMs),
                                changedAtMs = ts,
                            )
                            "disappearing_messages"
                        }
                        "pin_message" -> {
                            PinnedMessageStore.applySyncedPin(
                                userId = currentUserId,
                                chatId = chatId,
                                targetMessageId = decoded.controlTargetMessageId.orEmpty(),
                                updatedAtMs = ts,
                            )
                            "pin_message"
                        }
                        else -> systemEvent
                    }
                    decryptedList.add(
                        Message(
                            id = msgId,
                            senderId = senderId,
                            senderNickname = if (senderId == currentUserId) "You" else otherUserNickname,
                            text = decoded.text,
                            timestamp = ts,
                            replyTo = decoded.replyTo,
                            forwarded = decoded.forwarded,
                            attachment = decoded.media?.toAttachment(),
                            systemEvent = resolvedSystemEvent,
                        )
                    )
                }
            } else {
                val plainText = child.child("text").getValue(String::class.java)
                if (!plainText.isNullOrBlank() || systemEvent.isNotBlank()) {
                    decryptedList.add(
                        Message(
                            id = msgId,
                            senderId = senderId,
                            senderNickname = if (senderId == currentUserId) "You" else senderNick,
                            text = plainText.orEmpty(),
                            timestamp = ts,
                            systemEvent = systemEvent,
                        )
                    )
                }
            }
        }

        if (deletedIds.isNotEmpty()) {
            for (deletedId in deletedIds) {
                runCatching { localMessageDao.deleteMessage(currentUserId, chatId, deletedId) }
                runCatching {
                    MessageNotificationDismissal.onMessageDeleted(
                        context = InChatApplication.instance,
                        recipientUserId = currentUserId,
                        chatId = chatId,
                        messageId = deletedId,
                    )
                }
            }
        }

        if (decryptedList.isNotEmpty()) {
            runCatching {
                localMessageDao.upsertMessages(
                    decryptedList.map { it.toCachedEntity(currentUserId, chatId, isPending = false) },
                )
            }
            val latestIncomingTs = decryptedList
                .asSequence()
                .filter { it.senderId != currentUserId && it.timestamp > 0L }
                .maxOfOrNull { it.timestamp }
                ?: 0L
            if (latestIncomingTs > 0L) {
                ioScope.launch { markDelivered(chatId, currentUserId, latestIncomingTs) }
            }
        }
        decryptedList
    }

    suspend fun syncGroupMessagesOnce(
        groupId: String,
        currentUserId: String,
        memberUids: List<String>,
        limit: Int = 25,
    ): List<Message> = withContext(Dispatchers.IO) {
        if (groupId.isBlank() || currentUserId.isBlank()) return@withContext emptyList()
        val snapshot = kotlinx.coroutines.withTimeoutOrNull(5_000L) {
            runCatching {
                database.getReference("chats")
                    .child(groupId)
                    .child("messages")
                    .orderByChild("timestamp")
                    .limitToLast(limit)
                    .get()
                    .await()
            }.getOrNull()
        } ?: return@withContext emptyList()

        val clearedAt = kotlinx.coroutines.withTimeoutOrNull(1_500L) {
            runCatching {
                database.getReference("conversationPreferences")
                    .child(currentUserId)
                    .child(groupId)
                    .child("clearedAt")
                    .get()
                    .await()
                    .getValue(Long::class.java) ?: 0L
            }.getOrDefault(0L)
        } ?: 0L

        val groupKey = runCatching {
            SimpleE2eeKeyManager.getOrCreateGroupKey(
                myUid = currentUserId,
                groupId = groupId,
                memberUids = memberUids,
            )
        }.getOrNull()

        val decryptedList = mutableListOf<Message>()
        val deletedIds = mutableListOf<String>()
        for (child in snapshot.children) {
            val msgId = child.key ?: continue
            if (child.child("deleted").getValue(Boolean::class.java) == true) {
                deletedIds.add(msgId)
                continue
            }
            val senderId = child.child("senderId").getValue(String::class.java) ?: continue
            val senderNick = child.child("senderNickname").getValue(String::class.java).orEmpty()
            val ts = child.child("timestamp").getValue(Long::class.java) ?: 0L
            if (clearedAt > 0L && ts <= clearedAt) continue
            val version = child.child("e2eeVersion").getValue(Long::class.java) ?: 0L
            val ct = child.child("ciphertext").getValue(String::class.java)
            val nonce = child.child("nonce").getValue(String::class.java)
            val systemEvent = child.child("systemEvent").getValue(String::class.java).orEmpty()

            if (version == E2EE_VERSION && !ct.isNullOrBlank() && !nonce.isNullOrBlank() && groupKey != null) {
                val decoded = runCatching {
                    SimpleE2eeKeyManager.decryptText(
                        key = groupKey,
                        chatId = groupId,
                        messageId = msgId,
                        senderId = senderId,
                        ciphertextBase64 = ct,
                        nonceBase64 = nonce,
                    )
                }.getOrNull()
                if (decoded != null) {
                    val resolvedSystemEvent = when (decoded.controlType) {
                        "disappearing_timer" -> {
                            DisappearingMessagesStore.applySyncedTimer(
                                context = InChatApplication.instance,
                                ownerUid = currentUserId,
                                chatId = groupId,
                                timer = DisappearingTimer.fromDurationMs(decoded.controlTimerMs),
                                changedAtMs = ts,
                            )
                            "disappearing_messages"
                        }
                        "pin_message" -> {
                            PinnedMessageStore.applySyncedPin(
                                userId = currentUserId,
                                chatId = groupId,
                                targetMessageId = decoded.controlTargetMessageId.orEmpty(),
                                updatedAtMs = ts,
                            )
                            "pin_message"
                        }
                        else -> systemEvent
                    }
                    decryptedList.add(
                        Message(
                            id = msgId,
                            senderId = senderId,
                            senderNickname = if (senderId == currentUserId) "You" else senderNick,
                            text = decoded.text,
                            timestamp = ts,
                            replyTo = decoded.replyTo,
                            forwarded = decoded.forwarded,
                            attachment = decoded.media?.toAttachment(),
                            systemEvent = resolvedSystemEvent,
                        )
                    )
                }
            } else {
                val plainText = child.child("text").getValue(String::class.java)
                if (!plainText.isNullOrBlank() || systemEvent.isNotBlank()) {
                    decryptedList.add(
                        Message(
                            id = msgId,
                            senderId = senderId,
                            senderNickname = if (senderId == currentUserId) "You" else senderNick,
                            text = plainText.orEmpty(),
                            timestamp = ts,
                            systemEvent = systemEvent,
                        )
                    )
                }
            }
        }

        if (deletedIds.isNotEmpty()) {
            for (deletedId in deletedIds) {
                runCatching { localMessageDao.deleteMessage(currentUserId, groupId, deletedId) }
                runCatching {
                    MessageNotificationDismissal.onMessageDeleted(
                        context = InChatApplication.instance,
                        recipientUserId = currentUserId,
                        chatId = groupId,
                        messageId = deletedId,
                    )
                }
            }
        }

        if (decryptedList.isNotEmpty()) {
            runCatching {
                localMessageDao.upsertMessages(
                    decryptedList.map { it.toCachedEntity(currentUserId, groupId, isPending = false) },
                )
            }
            val latestIncomingTs = decryptedList
                .asSequence()
                .filter { it.senderId != currentUserId && it.timestamp > 0L }
                .maxOfOrNull { it.timestamp }
                ?: 0L
            if (latestIncomingTs > 0L) {
                ioScope.launch { markDelivered(groupId, currentUserId, latestIncomingTs) }
            }
        }
        decryptedList
    }

    suspend fun sendGroupMessage(
        groupId: String,
        messageId: String,
        text: String,
        senderId: String,
        senderNickname: String,
        memberUids: List<String>,
        replyTo: ReplyTo? = null,
        sentAtMillis: Long = FirebaseServerClock.now(),
        onQueued: () -> Unit = {},
        mediaEnvelope: EncryptedMediaEnvelope? = null,
        forwarded: Boolean = false,
    ): Result<Unit> {
        return try {
            val pendingMessage = Message(
                id = messageId,
                senderId = senderId,
                senderNickname = senderNickname,
                text = text,
                timestamp = sentAtMillis,
                replyTo = replyTo,
                forwarded = forwarded,
                attachment = mediaEnvelope?.toAttachment(),
            )
            withContext(Dispatchers.IO) {
                localMessageDao.upsertMessages(
                    listOf(pendingMessage.toCachedEntity(senderId, groupId, isPending = true)),
                )
            }
            onQueued()

            withContext(NonCancellable + Dispatchers.IO) {
                if (SimpleE2eeKeyManager.hasLocalGroupKey(senderId, groupId)) {
                    runCatching {
                        kotlinx.coroutines.withTimeoutOrNull(2_000L) {
                            SimpleE2eeKeyManager.ensureMyPublicKeyPublished(senderId)
                        }
                    }
                } else {
                    SimpleE2eeKeyManager.ensureMyPublicKeyPublished(senderId)
                }
                val groupKey = SimpleE2eeKeyManager.getOrCreateGroupKey(
                    myUid = senderId,
                    groupId = groupId,
                    memberUids = memberUids,
                )
                val encrypted = if (mediaEnvelope != null) {
                    SimpleE2eeKeyManager.encryptMediaEnvelope(
                        key = groupKey,
                        chatId = groupId,
                        messageId = messageId,
                        senderId = senderId,
                        senderNickname = senderNickname,
                        media = mediaEnvelope,
                        caption = text,
                        replyTo = replyTo,
                        forwarded = forwarded,
                    )
                } else {
                    SimpleE2eeKeyManager.encryptText(
                        key = groupKey,
                        chatId = groupId,
                        messageId = messageId,
                        senderId = senderId,
                        senderNickname = senderNickname,
                        text = text,
                        replyTo = replyTo,
                        forwarded = forwarded,
                    )
                }
                val messageData = mapOf(
                    "senderId" to senderId,
                    "senderNickname" to senderNickname,
                    "ciphertext" to encrypted.ciphertextBase64,
                    "nonce" to encrypted.nonceBase64,
                    "e2eeVersion" to E2EE_VERSION,
                    "timestamp" to ServerValue.TIMESTAMP,
                )
                database.getReference("chats")
                    .child(groupId)
                    .child("messages")
                    .child(messageId)
                    .setValue(messageData)
                    .await()

                localMessageDao.markMessageSent(senderId, groupId, messageId)

                ioScope.launch {
                    launch {
                        runCatching {
                            val safeNick = senderNickname.trim().ifBlank { "Member" }.take(20)
                            database.getReference("userChats")
                                .child(senderId)
                                .child(groupId)
                                .updateChildren(
                                    mapOf(
                                        "lastMessage" to "Encrypted message",
                                        "lastTimestamp" to ServerValue.TIMESTAMP,
                                        "lastSenderId" to senderId,
                                        "lastSenderNickname" to safeNick,
                                        "unreadCount" to 0L,
                                    ),
                                )
                                .await()
                        }
                    }
                    launch {
                        CloudflareNotificationRepository()
                            .notifyDirectE2eeMessage(chatId = groupId, messageId = messageId)
                            .onFailure { error ->
                                Log.w(TAG, "Group FCM notification dispatch failed for $groupId", error)
                            }
                    }
                }
            }
            Result.success(Unit)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Log.e(TAG, "Group E2EE send failed for $messageId", error)
            Result.failure(error)
        }
    }

    fun observeAndSyncGroupMessages(
        groupId: String,
        currentUserId: String,
        memberUids: List<String>,
        limit: Int = LIVE_MESSAGE_LIMIT,
        includeReactions: Boolean = true,
    ): Flow<List<Message>> = callbackFlow {
        val ref = database.getReference("chats")
            .child(groupId)
            .child("messages")
            .orderByChild("timestamp")
            .limitToLast(limit)

        val reactionsRef = database.getReference("chats")
            .child(groupId)
            .child("reactions")

        val clearedAtRef = database.getReference("conversationPreferences")
            .child(currentUserId)
            .child(groupId)
            .child("clearedAt")
        val hiddenIdsRef = database.getReference("userMessageVisibility")
            .child(currentUserId)
            .child(groupId)
            .child("hiddenMessageIds")

        val cachedClearedAt = AtomicLong(0L)
        val cachedHiddenIds = AtomicReference<Set<String>>(emptySet())
        val lastDecryptedList = AtomicReference<List<Message>>(emptyList())
        val decryptedCache = ConcurrentHashMap<String, Pair<String, Message>>()
        val decryptedReactionCache = ConcurrentHashMap<String, Pair<String, String>>()
        val upsertedSignatures = ConcurrentHashMap<String, String>()
        var latestMessagesSnapshot: DataSnapshot? = null
        var latestReactionsSnapshot: DataSnapshot? = null
        val syncMutex = Mutex()

        fun emitVisibleLocked(list: List<Message>) {
            val clearedAt = cachedClearedAt.get()
            val hiddenIds = cachedHiddenIds.get()
            val visibleList = list.filter { msg ->
                msg.id !in hiddenIds && (clearedAt <= 0L || msg.timestamp > clearedAt)
            }
            trySend(visibleList)
        }

        val clearedAtListener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                cachedClearedAt.set(snapshot.getValue(Long::class.java) ?: 0L)
                ioScope.launch {
                    syncMutex.withLock {
                        val current = lastDecryptedList.get()
                        if (current.isNotEmpty()) emitVisibleLocked(current)
                    }
                }
            }
            override fun onCancelled(error: DatabaseError) = Unit
        }
        val hiddenIdsListener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                cachedHiddenIds.set(
                    snapshot.children
                        .filter { it.getValue(Boolean::class.java) == true }
                        .mapNotNull { it.key }
                        .toSet(),
                )
                ioScope.launch {
                    syncMutex.withLock {
                        val current = lastDecryptedList.get()
                        if (current.isNotEmpty()) emitVisibleLocked(current)
                    }
                }
            }
            override fun onCancelled(error: DatabaseError) = Unit
        }
        clearedAtRef.addValueEventListener(clearedAtListener)
        hiddenIdsRef.addValueEventListener(hiddenIdsListener)

        suspend fun reconcileAndEmitLocked() {
            val snapshot = latestMessagesSnapshot ?: return
            val groupKey = runCatching {
                SimpleE2eeKeyManager.getOrCreateGroupKey(
                    myUid = currentUserId,
                    groupId = groupId,
                    memberUids = memberUids,
                )
            }.getOrNull()

            val reactionsByMsg = mutableMapOf<String, Map<String, String>>()
            val reactionsSnapshot = latestReactionsSnapshot
            if (reactionsSnapshot != null) {
                for (msgSnap in reactionsSnapshot.children) {
                    val msgId = msgSnap.key ?: continue
                    val userMap = mutableMapOf<String, String>()
                    for (userSnap in msgSnap.children) {
                        val reactorUid = userSnap.key ?: continue
                        val version = userSnap.child("e2eeVersion").getValue(Long::class.java) ?: 0L
                        val ct = userSnap.child("ciphertext").getValue(String::class.java)
                        val nonce = userSnap.child("nonce").getValue(String::class.java)
                        if (version == E2EE_VERSION && !ct.isNullOrBlank() && !nonce.isNullOrBlank() && groupKey != null) {
                            val rCacheKey = "$msgId|$reactorUid"
                            val rSig = "$version|$ct|$nonce"
                            val cachedReaction = decryptedReactionCache[rCacheKey]
                            val emoji = if (cachedReaction != null && cachedReaction.first == rSig) {
                                cachedReaction.second
                            } else {
                                val decryptedEmoji = runCatching {
                                    SimpleE2eeKeyManager.decryptReaction(
                                        key = groupKey,
                                        chatId = groupId,
                                        messageId = msgId,
                                        reactorUid = reactorUid,
                                        ciphertextBase64 = ct,
                                        nonceBase64 = nonce,
                                    )
                                }.getOrNull()
                                if (!decryptedEmoji.isNullOrBlank() && decryptedEmoji in ChatRepository.SUPPORTED_REACTIONS) {
                                    decryptedReactionCache[rCacheKey] = rSig to decryptedEmoji
                                    decryptedEmoji
                                } else {
                                    null
                                }
                            }
                            if (!emoji.isNullOrBlank()) {
                                userMap[reactorUid] = emoji
                            }
                        } else {
                            val plainEmoji = userSnap.child("emoji").getValue(String::class.java)
                            if (!plainEmoji.isNullOrBlank() && plainEmoji in ChatRepository.SUPPORTED_REACTIONS) {
                                userMap[reactorUid] = plainEmoji
                            }
                        }
                    }
                    if (userMap.isNotEmpty()) {
                        reactionsByMsg[msgId] = userMap
                    }
                }
            }

            val decryptedList = mutableListOf<Message>()
            val deletedIds = mutableListOf<String>()
            val toUpsert = mutableListOf<Message>()
            val baseSignatureById = HashMap<String, String>()
            for (child in snapshot.children) {
                val msgId = child.key ?: continue
                if (child.child("deleted").getValue(Boolean::class.java) == true) {
                    deletedIds.add(msgId)
                    decryptedCache.remove(msgId)
                    upsertedSignatures.remove(msgId)
                    continue
                }
                val senderId = child.child("senderId").getValue(String::class.java) ?: continue
                val senderNick = child.child("senderNickname").getValue(String::class.java).orEmpty()
                val ts = child.child("timestamp").getValue(Long::class.java) ?: 0L
                val version = child.child("e2eeVersion").getValue(Long::class.java) ?: 0L
                val ct = child.child("ciphertext").getValue(String::class.java)
                val nonce = child.child("nonce").getValue(String::class.java)
                val systemEvent = child.child("systemEvent").getValue(String::class.java).orEmpty()

                val baseSignature = "$version|$ct|$nonce|$ts|$systemEvent"
                val cached = decryptedCache[msgId]
                val baseMsg = if (cached != null && cached.first == baseSignature) {
                    cached.second
                } else {
                    var resolvedMsg: Message? = null
                    if (version == E2EE_VERSION && !ct.isNullOrBlank() && !nonce.isNullOrBlank() && groupKey != null) {
                        val decoded = runCatching {
                            SimpleE2eeKeyManager.decryptText(
                                key = groupKey,
                                chatId = groupId,
                                messageId = msgId,
                                senderId = senderId,
                                ciphertextBase64 = ct,
                                nonceBase64 = nonce,
                            )
                        }.getOrNull()
                        if (decoded != null) {
                            val resolvedSystemEvent = when (decoded.controlType) {
                                "disappearing_timer" -> {
                                    DisappearingMessagesStore.applySyncedTimer(
                                        context = InChatApplication.instance,
                                        ownerUid = currentUserId,
                                        chatId = groupId,
                                        timer = DisappearingTimer.fromDurationMs(decoded.controlTimerMs),
                                        changedAtMs = ts,
                                    )
                                    "disappearing_messages"
                                }
                                "pin_message" -> {
                                    PinnedMessageStore.applySyncedPin(
                                        userId = currentUserId,
                                        chatId = groupId,
                                        targetMessageId = decoded.controlTargetMessageId.orEmpty(),
                                        updatedAtMs = ts,
                                    )
                                    "pin_message"
                                }
                                else -> systemEvent
                            }
                            resolvedMsg = Message(
                                id = msgId,
                                senderId = senderId,
                                senderNickname = if (senderId == currentUserId) "You" else senderNick,
                                text = decoded.text,
                                timestamp = ts,
                                replyTo = decoded.replyTo,
                                forwarded = decoded.forwarded,
                                attachment = decoded.media?.toAttachment(),
                                systemEvent = resolvedSystemEvent,
                            )
                        }
                    } else {
                        val plainText = child.child("text").getValue(String::class.java)
                        if (!plainText.isNullOrBlank() || systemEvent.isNotBlank()) {
                            resolvedMsg = Message(
                                id = msgId,
                                senderId = senderId,
                                senderNickname = if (senderId == currentUserId) "You" else senderNick,
                                text = plainText.orEmpty(),
                                timestamp = ts,
                                systemEvent = systemEvent,
                            )
                        }
                    }

                    if (resolvedMsg != null) {
                        decryptedCache[msgId] = baseSignature to resolvedMsg
                        resolvedMsg
                    } else {
                        null
                    }
                }

                if (baseMsg != null) {
                    val msgReactions = if (baseMsg.systemEvent.isBlank()) {
                        reactionsByMsg[msgId].orEmpty()
                    } else {
                        emptyMap()
                    }
                    val finalMsg = if (msgReactions.isEmpty()) baseMsg else baseMsg.copy(reactions = msgReactions)
                    baseSignatureById[msgId] = "$baseSignature|${reactionsSignature(msgReactions)}"
                    decryptedList.add(finalMsg)
                } else if (version == E2EE_VERSION && !ct.isNullOrBlank() && !nonce.isNullOrBlank()) {
                    // Show an in-memory placeholder without caching so future key updates can retry.
                    decryptedList.add(
                        Message(
                            id = msgId,
                            senderId = senderId,
                            senderNickname = if (senderId == currentUserId) "You" else senderNick,
                            text = "Unable to decrypt message",
                            timestamp = ts,
                            systemEvent = systemEvent,
                        )
                    )
                }
            }

            if (deletedIds.isNotEmpty()) {
                for (deletedId in deletedIds) {
                    runCatching {
                        localMessageDao.deleteMessage(currentUserId, groupId, deletedId)
                    }
                    runCatching {
                        MessageNotificationDismissal.onMessageDeleted(
                            context = InChatApplication.instance,
                            recipientUserId = currentUserId,
                            chatId = groupId,
                            messageId = deletedId,
                        )
                    }
                }
                ioScope.launch {
                    kotlinx.coroutines.delay(350L)
                    for (deletedId in deletedIds) {
                        runCatching {
                            EncryptedMediaCache.deleteMedia(InChatApplication.instance, deletedId)
                        }
                    }
                }
            }

            lastDecryptedList.set(decryptedList)
            if (decryptedList.isNotEmpty()) {
                val clearedAt = cachedClearedAt.get()
                val hiddenIds = cachedHiddenIds.get()
                val visibleList = decryptedList.filter { msg ->
                    msg.id !in hiddenIds && (clearedAt <= 0L || msg.timestamp > clearedAt)
                }
                for (msg in visibleList) {
                    val sig = baseSignatureById[msg.id] ?: continue
                    if (upsertedSignatures[msg.id] != sig) {
                        toUpsert.add(msg)
                        upsertedSignatures[msg.id] = sig
                    }
                }
                if (toUpsert.isNotEmpty()) {
                    runCatching {
                        val entities = toUpsert.map { msg ->
                            val entity = msg.toCachedEntity(currentUserId, groupId, isPending = false)
                            if (includeReactions) {
                                entity
                            } else {
                                val existingReactions = localMessageDao
                                    .getMessage(currentUserId, groupId, msg.id)
                                    ?.reactionsJson
                                if (existingReactions.isNullOrBlank()) entity else entity.copy(reactionsJson = existingReactions)
                            }
                        }
                        localMessageDao.upsertMessages(entities)
                    }
                }
                val latestIncomingTs = decryptedList
                    .asSequence()
                    .filter { it.senderId != currentUserId && it.timestamp > 0L }
                    .maxOfOrNull { it.timestamp }
                    ?: 0L
                if (latestIncomingTs > 0L) {
                    markDelivered(groupId, currentUserId, latestIncomingTs)
                }
                trySend(visibleList)
            } else {
                trySend(decryptedList)
            }
        }

        val reactionsListener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                ioScope.launch {
                    syncMutex.withLock {
                        latestReactionsSnapshot = snapshot
                        reconcileAndEmitLocked()
                    }
                }
            }

            override fun onCancelled(error: DatabaseError) {
                Log.w(TAG, "Group reactions listener cancelled for $groupId", error.toException())
            }
        }

        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                ioScope.launch {
                    syncMutex.withLock {
                        latestMessagesSnapshot = snapshot
                        reconcileAndEmitLocked()
                    }
                }
            }

            override fun onCancelled(error: DatabaseError) {
                Log.w(TAG, "Group message listener cancelled for $groupId", error.toException())
            }
        }

        if (includeReactions) {
            reactionsRef.addValueEventListener(reactionsListener)
        }
        ref.addValueEventListener(listener)
        awaitClose {
            ref.removeEventListener(listener)
            if (includeReactions) {
                reactionsRef.removeEventListener(reactionsListener)
            }
            clearedAtRef.removeEventListener(clearedAtListener)
            hiddenIdsRef.removeEventListener(hiddenIdsListener)
        }
    }
}
