package com.example.inchat.data.repository

import android.content.Context
import android.net.Uri
import com.example.inchat.InChatApplication
import com.example.inchat.crypto.EncryptedMediaEnvelope
import com.example.inchat.crypto.MediaEnvelopeCrypto
import com.example.inchat.data.local.LocalChatDatabase
import com.example.inchat.data.local.toCachedEntity
import com.example.inchat.data.local.toMessage
import com.example.inchat.data.media.EncryptedMediaCache
import com.example.inchat.data.media.MediaPreprocessor
import com.example.inchat.data.media.toAttachment
import com.example.inchat.data.media.toMediaEnvelope
import com.example.inchat.data.model.Message
import com.example.inchat.data.model.ReplyTo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.util.UUID

/**
 * Local-only Saved Messages store backed by Room (`cached_messages`) so all saved
 * notes and forwarded messages are automatically included in Google Drive backups.
 */
internal object SavedMessagesRepository {

    private const val SAVED_CHAT_PREFIX = "saved_"

    fun savedChatId(uid: String): String = "${SAVED_CHAT_PREFIX}$uid"

    private fun dao() = LocalChatDatabase.getInstance(InChatApplication.instance).messageDao()

    fun observeMessages(uid: String): Flow<List<Message>> {
        if (uid.isBlank()) return flowOf(emptyList())
        return dao().observeMessages(uid, savedChatId(uid))
            .map { entities -> entities.map { it.toMessage() } }
    }

    fun observeLatestMessage(uid: String): Flow<Message?> {
        if (uid.isBlank()) return flowOf(null)
        return dao().observeLatestMessage(uid, savedChatId(uid))
            .map { it?.toMessage() }
    }

    suspend fun saveTextMessage(
        uid: String,
        text: String,
        replyTo: ReplyTo? = null,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val cleanText = text.trim()
        if (uid.isBlank() || cleanText.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("Message cannot be empty."))
        }
        val msg = Message(
            id = UUID.randomUUID().toString(),
            senderId = uid,
            senderNickname = "You",
            text = cleanText,
            timestamp = System.currentTimeMillis(),
            replyTo = replyTo,
        )
        runCatching {
            dao().upsertMessage(
                msg.toCachedEntity(
                    ownerUserId = uid,
                    chatId = savedChatId(uid),
                    isPending = false,
                )
            )
        }
    }

    suspend fun saveForwardedMessage(
        context: Context,
        uid: String,
        message: Message,
        forwarded: Boolean = false,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        if (uid.isBlank()) {
            return@withContext Result.failure(IllegalStateException("You are not signed in."))
        }
        val attachment = message.attachment
        if (attachment?.viewOnce == true) {
            return@withContext Result.failure(IllegalArgumentException("View-once media cannot be saved."))
        }
        if (attachment != null) {
            val env = attachment.toMediaEnvelope()
            val cached = env?.let { EncryptedMediaCache.getCachedIfPresent(context.applicationContext, it) }
            if (env == null || cached == null) {
                return@withContext Result.failure(
                    IllegalStateException("Download this media first before saving it.")
                )
            }
        }
        if (message.text.isBlank() && attachment == null) {
            return@withContext Result.failure(IllegalArgumentException("This message has no content to save."))
        }

        val saved = Message(
            id = UUID.randomUUID().toString(),
            senderId = uid,
            senderNickname = "You",
            text = message.text,
            timestamp = System.currentTimeMillis(),
            forwarded = forwarded,
            attachment = attachment,
        )
        runCatching {
            dao().upsertMessage(
                saved.toCachedEntity(
                    ownerUserId = uid,
                    chatId = savedChatId(uid),
                    isPending = false,
                )
            )
        }
    }

    suspend fun saveLocalMediaMessage(
        context: Context,
        uid: String,
        uri: Uri,
        caption: String = "",
    ): Result<Unit> = withContext(Dispatchers.IO) {
        if (uid.isBlank()) {
            return@withContext Result.failure(IllegalStateException("You are not signed in."))
        }
        val appContext = context.applicationContext
        val prepared = MediaPreprocessor.prepareFromUri(appContext, uri)
            .getOrElse { return@withContext Result.failure(it) }
        val encrypted = runCatching { MediaEnvelopeCrypto.encrypt(prepared.bytes) }
            .getOrElse { return@withContext Result.failure(it) }
        val mediaId = "saved_${UUID.randomUUID()}"
        val envelope = EncryptedMediaEnvelope(
            kind = prepared.kind,
            mediaId = mediaId,
            mediaKey = encrypted.mediaKeyBase64,
            nonce = encrypted.nonceBase64,
            ciphertextHash = encrypted.ciphertextSha256Hex,
            mimeType = prepared.mimeType,
            sizeBytes = prepared.bytes.size.toLong(),
            durationMs = prepared.durationMs,
            width = prepared.width,
            height = prepared.height,
            thumbBase64 = prepared.thumbBase64,
            viewOnce = false,
        )
        runCatching {
            EncryptedMediaCache.saveDecryptedCopy(
                context = appContext,
                mediaId = mediaId,
                mimeType = prepared.mimeType,
                plaintextBytes = prepared.bytes,
            )
            val saved = Message(
                id = UUID.randomUUID().toString(),
                senderId = uid,
                senderNickname = "You",
                text = caption.trim(),
                timestamp = System.currentTimeMillis(),
                attachment = envelope.toAttachment(),
            )
            dao().upsertMessage(
                saved.toCachedEntity(
                    ownerUserId = uid,
                    chatId = savedChatId(uid),
                    isPending = false,
                )
            )
        }
    }

    suspend fun editMessage(
        uid: String,
        messageId: String,
        newText: String,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val cleanText = newText.trim()
        if (uid.isBlank() || messageId.isBlank() || cleanText.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("Invalid edit."))
        }
        runCatching {
            dao().updateMessageText(
                ownerUserId = uid,
                chatId = savedChatId(uid),
                messageId = messageId,
                text = cleanText,
            )
        }
    }

    suspend fun deleteMessages(
        uid: String,
        messageIds: Set<String>,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        if (uid.isBlank() || messageIds.isEmpty()) {
            return@withContext Result.success(Unit)
        }
        val chatId = savedChatId(uid)
        val appContext = InChatApplication.instance
        runCatching {
            messageIds.forEach { messageId ->
                val existing = dao().getMessage(uid, chatId, messageId)?.toMessage()
                val env = existing?.attachment?.toMediaEnvelope()
                if (env != null && env.mediaId.startsWith(SAVED_CHAT_PREFIX)) {
                    EncryptedMediaCache.deleteMedia(appContext, env.mediaId, env.mimeType)
                }
                dao().deleteMessage(
                    ownerUserId = uid,
                    chatId = chatId,
                    messageId = messageId,
                )
            }
        }
    }

    suspend fun clearAll(uid: String): Result<Unit> = withContext(Dispatchers.IO) {
        if (uid.isBlank()) return@withContext Result.success(Unit)
        val chatId = savedChatId(uid)
        val appContext = InChatApplication.instance
        runCatching {
            val existing = dao().observeMessages(uid, chatId).first().map { it.toMessage() }
            existing.forEach { msg ->
                val env = msg.attachment?.toMediaEnvelope()
                if (env != null && env.mediaId.startsWith(SAVED_CHAT_PREFIX)) {
                    EncryptedMediaCache.deleteMedia(appContext, env.mediaId, env.mimeType)
                }
            }
            dao().clearChatMessages(uid, chatId)
        }
    }

    suspend fun toggleReaction(
        uid: String,
        messageId: String,
        reaction: String,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        if (uid.isBlank() || messageId.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("Invalid message."))
        }
        val chatId = savedChatId(uid)
        runCatching {
            val existing = dao().getMessage(uid, chatId, messageId)
                ?: return@runCatching
            val msg = existing.toMessage()
            val updated = msg.reactions.toMutableMap()
            if (updated[uid] == reaction) {
                updated.remove(uid)
            } else {
                updated[uid] = reaction
            }
            val json = JSONObject().apply {
                updated.forEach { (k, v) -> put(k, v) }
            }.toString()
            dao().updateMessageReactions(
                ownerUserId = uid,
                chatId = chatId,
                messageId = messageId,
                reactionsJson = json,
            )
        }
    }
}
