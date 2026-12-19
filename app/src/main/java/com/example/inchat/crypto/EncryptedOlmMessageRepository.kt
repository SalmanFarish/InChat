package com.example.inchat.crypto

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import com.google.firebase.auth.FirebaseAuth

/**
 * Reads encrypted_olm_messages and decrypts text only in process memory on an IO dispatcher.
 *
 * The existing plaintext ChatRepository is not used for encrypted Olm message bodies.
 * Live direct sending commits its sender-owned rows with the complete durable outbox.
 */
internal class EncryptedOlmMessageRepository(
    private val dao: EncryptedOlmMessageDao,
    private val vault: EncryptedOlmMessageVault = EncryptedOlmMessageVault(),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val authenticatedUserId: () -> String? = { FirebaseAuth.getInstance().currentUser?.uid },
) {
    fun observeMessages(
        ownerUserId: String,
        conversationId: String,
    ): Flow<List<DecryptedOlmMessage>> {
        validateScope(ownerUserId, conversationId)
        return dao.observeMessages(ownerUserId, conversationId)
            .map { encryptedRows ->
                requireAuthenticatedOwner(ownerUserId)
                val decrypted = encryptedRows.map(::decryptCached)
                requireAuthenticatedOwner(ownerUserId)
                decrypted
            }
            .flowOn(ioDispatcher)
    }

    fun observeLatestMessage(
        ownerUserId: String,
        conversationId: String,
    ): Flow<DecryptedOlmMessage?> {
        validateScope(ownerUserId, conversationId)
        return dao.observeLatestMessage(ownerUserId, conversationId)
            .map { encryptedRow ->
                requireAuthenticatedOwner(ownerUserId)
                val decrypted = encryptedRow?.let(::decryptCached)
                requireAuthenticatedOwner(ownerUserId)
                decrypted
            }
            .flowOn(ioDispatcher)
    }

    private fun decryptCached(row: EncryptedOlmMessageEntity): DecryptedOlmMessage {
        val cacheKey = "${row.ownerUserId}:${row.conversationId}:${row.messageId}:" +
            "${row.contentEncryptionVersion}:${row.textNonceBase64}:${row.textCiphertextBase64}"
        synchronized(DECRYPT_CACHE_LOCK) {
            DECRYPT_CACHE[cacheKey]?.let { return it }
        }
        val decrypted = vault.decrypt(row)
        synchronized(DECRYPT_CACHE_LOCK) {
            DECRYPT_CACHE[cacheKey] = decrypted
        }
        return decrypted
    }

    suspend fun getMessage(
        ownerUserId: String,
        conversationId: String,
        messageId: String,
    ): DecryptedOlmMessage? {
        validateScope(ownerUserId, conversationId)
        require(MESSAGE_ID_PATTERN.matches(messageId)) {
            "Encrypted message ID has an invalid format"
        }
        return withContext(ioDispatcher) {
            val row = dao.getMessage(ownerUserId, conversationId, messageId)
            requireAuthenticatedOwner(ownerUserId)
            val decrypted = row?.let(vault::decrypt)
            requireAuthenticatedOwner(ownerUserId)
            decrypted
        }
    }

    /** Delete one encrypted message only from this authenticated installation's local history. */
    suspend fun deleteMessageForMe(
        ownerUserId: String,
        conversationId: String,
        messageId: String,
    ): Int = withContext(ioDispatcher) {
        validateScope(ownerUserId, conversationId)
        require(MESSAGE_ID_PATTERN.matches(messageId)) {
            "Encrypted message ID has an invalid format"
        }
        requireAuthenticatedOwner(ownerUserId)
        val deleted = dao.deleteMessageForOwner(ownerUserId, conversationId, messageId)
        requireAuthenticatedOwner(ownerUserId)
        deleted
    }

    /** Clear only this account's encrypted local history for one direct conversation. */
    suspend fun deleteConversationForMe(
        ownerUserId: String,
        conversationId: String,
    ): Int = withContext(ioDispatcher) {
        validateScope(ownerUserId, conversationId)
        requireAuthenticatedOwner(ownerUserId)
        val deleted = dao.deleteConversationForOwner(ownerUserId, conversationId)
        requireAuthenticatedOwner(ownerUserId)
        deleted
    }

    /**
     * Encrypt a sender-owned message without writing it yet. The encrypted entity
     * can then be committed atomically with its complete durable device fan-out.
     */
    suspend fun prepareOutgoingMessage(message: DecryptedOlmMessage): EncryptedOlmMessageEntity =
        withContext(ioDispatcher) {
            validateOutgoingMessage(message)
            requireAuthenticatedOwner(message.ownerUserId)
            val encrypted = vault.encrypt(message)
            requireAuthenticatedOwner(message.ownerUserId)
            encrypted
        }

    /** Verify a replayed pending intent against its already committed encrypted local copy. */
    suspend fun verifyExistingOutgoingMessage(
        ownerUserId: String,
        conversationId: String,
        conversationPeerUserId: String,
        messageId: String,
        senderDeviceId: String,
        sentAtMillis: Long,
        text: String,
    ) = withContext(ioDispatcher) {
        validateScope(ownerUserId, conversationId)
        require(conversationId == OlmAuthenticatedMessagePayloadCodec.directConversationId(
            ownerUserId,
            conversationPeerUserId,
        )) { "Pending outgoing message peer does not match its conversation" }
        require(MESSAGE_ID_PATTERN.matches(messageId) && sentAtMillis >= 0L) {
            "Pending outgoing message identity is invalid"
        }
        require(DEVICE_ID_PATTERN.matches(senderDeviceId) && text.isNotBlank()) {
            "Pending outgoing message content or sender device is invalid"
        }
        requireAuthenticatedOwner(ownerUserId)
        val existing = dao.getMessage(ownerUserId, conversationId, messageId)
            ?: error("Committed direct message is missing its encrypted sender-local copy")
        val decrypted = vault.decrypt(existing)
        require(
            decrypted.ownerUserId == ownerUserId &&
                decrypted.conversationId == conversationId &&
                decrypted.conversationPeerUserId == conversationPeerUserId &&
                decrypted.messageId == messageId &&
                decrypted.senderUserId == ownerUserId &&
                decrypted.senderDeviceId == senderDeviceId &&
                decrypted.recipientUserId == conversationPeerUserId &&
                decrypted.sentAtMillis == sentAtMillis &&
                decrypted.recipientDeviceId.isNotBlank() &&
                decrypted.text == text
        ) { "Pending direct message does not match its committed encrypted local copy" }
        requireAuthenticatedOwner(ownerUserId)
    }

    /** Verify the committed local copy by decrypting it and comparing all metadata and text. */
    suspend fun verifyOutgoingMessage(message: DecryptedOlmMessage) = withContext(ioDispatcher) {
        validateOutgoingMessage(message)
        val existing = dao.getMessage(
            message.ownerUserId,
            message.conversationId,
            message.messageId,
        ) ?: error("Committed direct message is missing its encrypted sender-local copy")
        requireAuthenticatedOwner(message.ownerUserId)
        val decrypted = vault.decrypt(existing)
        require(decrypted.copy(recipientDeviceId = message.recipientDeviceId) == message) {
            "Outgoing encrypted message ID is already bound to different content or metadata"
        }
        requireAuthenticatedOwner(message.ownerUserId)
    }

    private fun validateOutgoingMessage(message: DecryptedOlmMessage) {
        validateScope(message.ownerUserId, message.conversationId)
        require(message.isOutgoing) {
            "Outgoing encrypted message owner must match the authenticated sender"
        }
        require(message.recipientUserId == message.conversationPeerUserId) {
            "Outgoing direct message recipient must match the conversation peer"
        }
        require(message.senderUserId != message.recipientUserId) {
            "An outgoing direct message must target another account"
        }
    }

    /**
     * Legacy standalone storage primitive retained for controlled recovery and tests.
     * Live direct sends must use prepareOutgoingMessage and commit the resulting
     * encrypted row atomically with the complete durable Olm outbox.
     */
    suspend fun saveOutgoingMessage(message: DecryptedOlmMessage) = withContext(ioDispatcher) {
        validateScope(message.ownerUserId, message.conversationId)
        require(message.isOutgoing) {
            "Outgoing encrypted message owner must match the authenticated sender"
        }
        require(message.recipientUserId == message.conversationPeerUserId) {
            "Outgoing direct message recipient must match the conversation peer"
        }
        require(message.senderUserId != message.recipientUserId) {
            "An outgoing direct message must target another account"
        }
        requireAuthenticatedOwner(message.ownerUserId)

        val encrypted = vault.encrypt(message)
        val inserted = dao.insertMessageIfAbsent(encrypted)
        requireAuthenticatedOwner(message.ownerUserId)
        if (inserted == -1L) {
            // A replay with identical authenticated metadata and plaintext is safe.
            // A reused ID with different content or routing must fail closed.
            val existing = dao.getMessage(
                message.ownerUserId,
                message.conversationId,
                message.messageId,
            ) ?: error("Encrypted outgoing message disappeared after an insert conflict")
            val decrypted = vault.decrypt(existing)
            require(
                decrypted.copy(text = "") == message.copy(text = "") &&
                    decrypted.text == message.text
            ) {
                "Outgoing encrypted message ID is already bound to different content or metadata"
            }
        }
        requireAuthenticatedOwner(message.ownerUserId)
    }

    private fun validateScope(ownerUserId: String, conversationId: String) {
        require(ACCOUNT_ID_PATTERN.matches(ownerUserId)) {
            "Encrypted message owner account ID has an invalid format"
        }
        requireAuthenticatedOwner(ownerUserId)
        require(
            conversationId.length in 3..MAX_CONVERSATION_ID_LENGTH &&
                CONVERSATION_ID_PATTERN.matches(conversationId),
        ) {
            "Encrypted message conversation ID has an invalid format"
        }
    }

    private fun requireAuthenticatedOwner(ownerUserId: String) {
        require(authenticatedUserId() == ownerUserId) {
            "Encrypted messages can only be read by their authenticated owner account"
        }
    }

    suspend fun searchRecentMessages(
        ownerUserId: String,
        query: String,
        limit: Int = 25,
    ): List<DecryptedOlmMessage> {
        require(ACCOUNT_ID_PATTERN.matches(ownerUserId)) {
            "Encrypted message owner account ID has an invalid format"
        }
        val needle = query.trim()
        if (needle.isEmpty()) return emptyList()
        return withContext(ioDispatcher) {
            requireAuthenticatedOwner(ownerUserId)
            val rows = dao.getRecentMessagesForOwner(ownerUserId, limit = 250)
            rows.asSequence()
                .mapNotNull { row -> runCatching { decryptCached(row) }.getOrNull() }
                .filter { msg ->
                    val body = EncryptedMessageContentCodec.decode(msg.text).text
                    body.contains(needle, ignoreCase = true)
                }
                .take(limit)
                .toList()
        }
    }

    private companion object {
        const val MAX_CONVERSATION_ID_LENGTH = 260
        const val DECRYPT_CACHE_LIMIT = 1000
        val ACCOUNT_ID_PATTERN = Regex("[A-Za-z0-9_-]{1,128}")
        val MESSAGE_ID_PATTERN = Regex("[A-Za-z0-9_-]{1,128}")
        val DEVICE_ID_PATTERN = Regex("[A-Za-z0-9_-]{1,64}")
        val CONVERSATION_ID_PATTERN = Regex("[A-Za-z0-9_-]{3,260}")
        val DECRYPT_CACHE_LOCK = Any()
        val DECRYPT_CACHE = object : LinkedHashMap<String, DecryptedOlmMessage>(128, 0.75f, true) {
            override fun removeEldestEntry(
                eldest: MutableMap.MutableEntry<String, DecryptedOlmMessage>?,
            ): Boolean = size > DECRYPT_CACHE_LIMIT
        }
    }
}
