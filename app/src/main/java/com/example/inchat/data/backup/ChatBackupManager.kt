package com.example.inchat.data.backup

import android.content.Context
import android.util.Base64
import com.example.inchat.crypto.SimpleE2eeKeyManager
import com.example.inchat.data.local.CachedMessageEntity
import com.example.inchat.data.local.LocalChatDatabase
import com.example.inchat.ui.chat.ChatViewModel
import com.example.inchat.ui.chat.GroupChatViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

data class BackupUploadSummary(
    val fileId: String,
    val messageCount: Int,
    val groupKeyCount: Int,
    val sizeBytes: Long,
    val timestampMillis: Long,
)

data class BackupRestoreSummary(
    val messageCount: Int,
    val groupKeyCount: Int,
)

internal object ChatBackupManager {

    private const val PAYLOAD_VERSION = 1

    suspend fun createAndUploadBackup(
        context: Context,
        uid: String,
        pin: String = "",
        accessToken: String,
        onStep: (String) -> Unit = {},
    ): BackupUploadSummary {
        onStep("Preparing keys and messages…")
        val (identityPair, groupKeys) = SimpleE2eeKeyManager.exportKeysForBackup(uid)
        val identity = identityPair
            ?: throw IllegalStateException("Encryption keypair is not available yet.")

        val dao = LocalChatDatabase.getInstance(context.applicationContext).messageDao()
        val messages = withContext(Dispatchers.IO) {
            dao.getAllSettledMessages(uid)
        }

        val payloadJson = withContext(Dispatchers.Default) {
            serializePayload(
                uid = uid,
                pubB64 = identity.first,
                privBytes = identity.second,
                groupKeys = groupKeys,
                messages = messages,
            )
        }

        onStep("Encrypting backup…")
        val encryptedBytes = withContext(Dispatchers.Default) {
            if (pin.isNotBlank()) {
                EncryptedBackupCrypto.encrypt(payloadJson, pin, uid)
            } else {
                EncryptedBackupCrypto.encryptSeamless(payloadJson, uid)
            }
        }

        onStep("Uploading to Google Drive…")
        val uploaded = GoogleDriveBackupClient.uploadBackup(
            accessToken = accessToken,
            uid = uid,
            encryptedBytes = encryptedBytes,
        )

        val now = if (uploaded.modifiedTimeMillis > 0L) {
            uploaded.modifiedTimeMillis
        } else {
            System.currentTimeMillis()
        }
        BackupPreferences.recordBackupSuccess(
            context = context,
            uid = uid,
            timestampMillis = now,
            messageCount = messages.size,
            sizeBytes = encryptedBytes.size.toLong(),
        )
        if (pin.isNotBlank() && BackupPreferences.load(context, uid).schedule != BackupSchedule.OFF) {
            BackupPreferences.savePinForAutoBackup(context, uid, pin)
        } else if (pin.isBlank()) {
            BackupPreferences.clearStoredAutoPin(context, uid)
        }

        return BackupUploadSummary(
            fileId = uploaded.id,
            messageCount = messages.size,
            groupKeyCount = groupKeys.size,
            sizeBytes = encryptedBytes.size.toLong(),
            timestampMillis = now,
        )
    }

    suspend fun inspectDriveBackup(
        uid: String,
        accessToken: String,
    ): DriveBackupFile? = GoogleDriveBackupClient.findBackup(accessToken, uid)

    suspend fun restoreFromDrive(
        context: Context,
        uid: String,
        pin: String = "",
        accessToken: String,
        preDownloadedBytes: ByteArray? = null,
        remoteFileHint: DriveBackupFile? = null,
        onStep: (String) -> Unit = {},
    ): BackupRestoreSummary {
        val remoteFile: DriveBackupFile
        val encryptedBytes: ByteArray
        if (preDownloadedBytes != null && remoteFileHint != null) {
            remoteFile = remoteFileHint
            encryptedBytes = preDownloadedBytes
        } else {
            onStep("Locating backup in Google Drive…")
            remoteFile = remoteFileHint ?: GoogleDriveBackupClient.findBackup(accessToken, uid)
                ?: throw IllegalStateException("No InChat backup was found in this Google Drive account.")

            onStep("Downloading encrypted backup…")
            encryptedBytes = preDownloadedBytes
                ?: GoogleDriveBackupClient.downloadBackup(accessToken, remoteFile.id)
        }

        onStep("Decrypting backup…")
        val plainJson = withContext(Dispatchers.Default) {
            try {
                EncryptedBackupCrypto.decrypt(encryptedBytes, pin, uid)
            } catch (e: InvalidBackupPinException) {
                throw InvalidBackupPinException(
                    message = e.message ?: "Incorrect backup PIN. Please check your PIN and try again.",
                    cachedEncryptedBytes = encryptedBytes,
                )
            }
        }

        val root = JSONObject(plainJson)
        val backupUid = root.optString("uid")
        if (backupUid != uid) {
            throw CorruptBackupException("This backup belongs to a different InChat account.")
        }

        val pubB64 = root.optString("identityPublicKey")
        val privB64 = root.optString("identityPrivateKey")
        if (pubB64.isBlank() || privB64.isBlank()) {
            throw CorruptBackupException("Backup is missing the encryption identity key.")
        }
        val privBytes = Base64.decode(privB64, Base64.NO_WRAP)

        val groupKeysObj = root.optJSONObject("groupKeys")
        val groupKeys = buildMap {
            if (groupKeysObj != null) {
                val keys = groupKeysObj.keys()
                while (keys.hasNext()) {
                    val groupId = keys.next()
                    val keyB64 = groupKeysObj.optString(groupId)
                    if (keyB64.isNotBlank()) {
                        put(groupId, Base64.decode(keyB64, Base64.NO_WRAP))
                    }
                }
            }
        }

        onStep("Restoring encryption keys…")
        SimpleE2eeKeyManager.importKeysFromBackup(
            uid = uid,
            pubB64 = pubB64,
            privBytes = privBytes,
            groupKeys = groupKeys,
        )

        val messagesArray = root.optJSONArray("messages") ?: JSONArray()
        val restoredMessages = ArrayList<CachedMessageEntity>(messagesArray.length())
        for (i in 0 until messagesArray.length()) {
            val item = messagesArray.optJSONObject(i) ?: continue
            restoredMessages.add(
                CachedMessageEntity(
                    ownerUserId = uid,
                    chatId = item.optString("chatId"),
                    messageId = item.optString("messageId"),
                    senderId = item.optString("senderId"),
                    senderNickname = item.optString("senderNickname"),
                    text = item.optString("text"),
                    timestamp = item.optLong("timestamp", 0L),
                    replyMessageId = item.optString("replyMessageId"),
                    replySenderId = item.optString("replySenderId"),
                    replySenderNickname = item.optString("replySenderNickname"),
                    replyText = item.optString("replyText"),
                    reactionsJson = item.optString("reactionsJson", "{}"),
                    edited = item.optBoolean("edited", false),
                    attachmentType = item.optString("attachmentType"),
                    attachmentStorageKey = item.optString("attachmentStorageKey"),
                    attachmentFileName = item.optString("attachmentFileName"),
                    attachmentMimeType = item.optString("attachmentMimeType"),
                    attachmentSizeBytes = item.optLong("attachmentSizeBytes", 0L),
                    attachmentViewedAt = item.optLong("attachmentViewedAt", 0L),
                    isPending = false,
                    systemEvent = item.optString("systemEvent"),
                )
            )
        }

        onStep("Restoring ${restoredMessages.size} messages…")
        val dao = LocalChatDatabase.getInstance(context.applicationContext).messageDao()
        withContext(Dispatchers.IO) {
            restoredMessages.chunked(500).forEach { batch ->
                dao.upsertMessages(batch)
            }
        }

        ChatViewModel.clearTimelineCacheForUser(uid)
        GroupChatViewModel.clearTimelineCacheForUser(uid)
        BackupPreferences.markRestorePromptDismissed(context, uid)
        BackupPreferences.recordBackupSuccess(
            context = context,
            uid = uid,
            timestampMillis = if (remoteFile.modifiedTimeMillis > 0L) {
                remoteFile.modifiedTimeMillis
            } else {
                System.currentTimeMillis()
            },
            messageCount = restoredMessages.size,
            sizeBytes = remoteFile.sizeBytes,
        )

        return BackupRestoreSummary(
            messageCount = restoredMessages.size,
            groupKeyCount = groupKeys.size,
        )
    }

    suspend fun deleteDriveBackup(
        context: Context,
        uid: String,
        accessToken: String,
    ) {
        val existing = GoogleDriveBackupClient.findBackup(accessToken, uid)
        if (existing != null) {
            GoogleDriveBackupClient.deleteBackup(accessToken, existing.id)
        }
        BackupPreferences.clearBackupMetadata(context, uid)
    }

    private fun serializePayload(
        uid: String,
        pubB64: String,
        privBytes: ByteArray,
        groupKeys: Map<String, ByteArray>,
        messages: List<CachedMessageEntity>,
    ): String {
        val groupKeysJson = JSONObject().apply {
            groupKeys.forEach { (groupId, bytes) ->
                put(groupId, Base64.encodeToString(bytes, Base64.NO_WRAP))
            }
        }
        val messagesJson = JSONArray()
        for (msg in messages) {
            messagesJson.put(
                JSONObject().apply {
                    put("chatId", msg.chatId)
                    put("messageId", msg.messageId)
                    put("senderId", msg.senderId)
                    put("senderNickname", msg.senderNickname)
                    put("text", msg.text)
                    put("timestamp", msg.timestamp)
                    put("replyMessageId", msg.replyMessageId)
                    put("replySenderId", msg.replySenderId)
                    put("replySenderNickname", msg.replySenderNickname)
                    put("replyText", msg.replyText)
                    put("reactionsJson", msg.reactionsJson)
                    put("edited", msg.edited)
                    put("attachmentType", msg.attachmentType)
                    put("attachmentStorageKey", msg.attachmentStorageKey)
                    put("attachmentFileName", msg.attachmentFileName)
                    put("attachmentMimeType", msg.attachmentMimeType)
                    put("attachmentSizeBytes", msg.attachmentSizeBytes)
                    put("attachmentViewedAt", msg.attachmentViewedAt)
                    put("systemEvent", msg.systemEvent)
                }
            )
        }
        return JSONObject().apply {
            put("version", PAYLOAD_VERSION)
            put("uid", uid)
            put("createdAtMillis", System.currentTimeMillis())
            put("identityPublicKey", pubB64)
            put("identityPrivateKey", Base64.encodeToString(privBytes, Base64.NO_WRAP))
            put("groupKeys", groupKeysJson)
            put("messages", messagesJson)
        }.toString()
    }
}
