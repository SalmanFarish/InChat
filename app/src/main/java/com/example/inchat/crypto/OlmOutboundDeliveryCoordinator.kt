package com.example.inchat.crypto

import android.util.Log
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/**
 * Builds and durably hands off one isolated direct-text message to every
 * recipient device and every other published device owned by the sender.
 *
 * This coordinator deliberately has no dependency on ChatRepository,
 * GroupChatRepository, the ordinary Firebase chats tree, or message UI state.
 * Version-2 authenticated payloads bind the direct conversation ID; group delivery must
 * wait for a separately authenticated conversation schema.
 */
internal class OlmOutboundDeliveryCoordinator(
    private val preparer: OlmFirstMessagePreparer,
    private val queue: OlmDeliveryQueue,
    private val trustVerifier: OlmDeviceTrustVerifier,
    private val scheduleDelivery: (ownerUserId: String, senderDeviceId: String) -> Unit,
    private val senderMessageRepository: EncryptedOlmMessageRepository? = null,
) {
    /**
     * Finish a pending retry whose immutable outbox commit already exists.
     * This is deliberately callable before fetching Firebase device directories.
     */
    suspend fun completeCommittedPendingDirectMessage(
        senderUserId: String,
        senderDeviceId: String,
        recipientUserId: String,
        messageId: String,
        conversationId: String,
        sentAtMillis: Long,
        text: String,
        pendingIntent: EncryptedDirectPendingMessageEntity,
    ): Boolean {
        val commit = DirectOutgoingMessageCommit(
            ownerUserId = senderUserId,
            conversationId = conversationId,
            conversationPeerUserId = recipientUserId,
            messageId = messageId,
            senderDeviceId = senderDeviceId,
            sentAtMillis = sentAtMillis,
            recipientDeviceCount = 1,
        )
        if (!queue.hasDirectMessageCommit(commit)) return false
        val messages = requireNotNull(senderMessageRepository) {
            "Encrypted message repository is required to recover a committed pending direct message"
        }
        messages.verifyExistingOutgoingMessage(
            ownerUserId = senderUserId,
            conversationId = conversationId,
            conversationPeerUserId = recipientUserId,
            messageId = messageId,
            senderDeviceId = senderDeviceId,
            sentAtMillis = sentAtMillis,
            text = text,
        )
        check(queue.completePendingDirectMessageIfCommitted(commit, pendingIntent)) {
            "Committed direct-message recovery lost its durable commit marker"
        }
        scheduleDelivery(senderUserId, senderDeviceId)
        return true
    }

    /**
     * Prepare every independently encrypted copy before inserting any outbox
     * row. The queue store inserts the complete batch in one transaction.
     *
     * Scheduling is requested even when the batch was already present. This
     * makes an idempotent producer replay repair the narrow crash window where
     * the Room transaction committed but WorkManager scheduling did not.
     */
    suspend fun enqueueDirectTextMessage(
        senderUserId: String,
        senderDeviceId: String,
        recipientUserId: String,
        messageId: String,
        conversationId: String,
        sentAtMillis: Long,
        text: String,
        recipientDevices: List<PublicDeviceKeyBundle>,
        senderDevices: List<PublicDeviceKeyBundle>,
        pendingDirectMessageToConsume: EncryptedDirectPendingMessageEntity? = null,
    ): Int {
        require(recipientUserId != senderUserId) {
            "A direct message recipient must be another account"
        }
        require(
            conversationId == OlmAuthenticatedMessagePayloadCodec.directConversationId(
                senderUserId,
                recipientUserId,
            )
        ) {
            "Conversation ID does not match the direct-message participants"
        }
        require(recipientDevices.isNotEmpty()) {
            "The recipient needs to open InChat once to finish secure setup"
        }
        require(senderDevices.any { it.deviceId == senderDeviceId }) {
            "InChat couldn't finish setting up secure messaging on this phone"
        }

        val targets = OlmFanOutPlanner.plan(
            senderUserId = senderUserId,
            senderDeviceId = senderDeviceId,
            recipientDevicesByUser = mapOf(recipientUserId to recipientDevices),
            senderDevices = senderDevices,
        )
        require(targets.any { it.userId == recipientUserId }) {
            "This person's device isn't ready to receive encrypted messages yet"
        }
        // Each target is checked against this installation's encrypted identity pins.
        // First-use pins are automatic; only a changed key requires a new SAS check.
        targets.forEach { target ->
            check(
                trustVerifier.isTrustedForMessaging(
                    peerUserId = target.userId,
                    peerDeviceId = target.device.deviceId,
                    peerEd25519IdentityKey = target.device.ed25519IdentityKey,
                )
            ) {
                "This person's device identity changed. Compare safety numbers before sending"
            }
        }

        // Validate every per-device payload before the first one-time prekey
        // is claimed. A malformed later target must not consume earlier keys.
        val targetPayloads = targets.map { target ->
            target to OlmAuthenticatedMessagePayload(
                messageId = messageId,
                conversationId = conversationId,
                conversationPeerUserId = recipientUserId,
                senderUserId = senderUserId,
                senderDeviceId = senderDeviceId,
                recipientUserId = target.userId,
                recipientDeviceId = target.device.deviceId,
                sentAtMillis = sentAtMillis,
                text = text,
            ).also { OlmAuthenticatedMessagePayloadCodec.encode(it) }
        }
        val payloads = targetPayloads.map { it.second }

        val directCommit = DirectOutgoingMessageCommit(
            ownerUserId = senderUserId,
            conversationId = conversationId,
            conversationPeerUserId = recipientUserId,
            messageId = messageId,
            senderDeviceId = senderDeviceId,
            sentAtMillis = sentAtMillis,
            recipientDeviceCount = payloads.size,
        )
        // The local timeline copy is encrypted with the same Keystore-backed
        // AES-GCM vault as inbound records. Its recipient-device binding is
        // deterministic so retries cannot change immutable local metadata.
        val senderLocalMessage = senderMessageRepository?.let {
            DecryptedOlmMessage(
                ownerUserId = senderUserId,
                conversationId = conversationId,
                messageId = messageId,
                conversationPeerUserId = recipientUserId,
                senderUserId = senderUserId,
                senderDeviceId = senderDeviceId,
                recipientUserId = recipientUserId,
                recipientDeviceId = recipientDevices.minBy { device -> device.deviceId }.deviceId,
                sentAtMillis = sentAtMillis,
                text = text,
            )
        }
        require(pendingDirectMessageToConsume == null || senderLocalMessage != null) {
            "Pending recovery requires an encrypted sender-local message repository"
        }
        // Check the permanent commit ledger before claiming any one-time prekeys.
        // A committed replay only repairs the WorkManager scheduling window.
        if (queue.hasDirectMessageCommit(directCommit)) {
            senderLocalMessage?.let { senderMessageRepository?.verifyOutgoingMessage(it) }
            pendingDirectMessageToConsume?.let {
                check(queue.completePendingDirectMessageIfCommitted(directCommit, it)) {
                    "Committed direct-message recovery lost its durable commit marker"
                }
            }
            scheduleDelivery(senderUserId, senderDeviceId)
            return 0
        }

        // Prepare the encrypted timeline row before the transaction, but do not
        // persist it independently. The Room store commits it with the complete
        // ciphertext fan-out and permanent message marker in one transaction.
        val encryptedSenderLocalCopy = senderLocalMessage?.let {
            senderMessageRepository?.prepareOutgoingMessage(it)
        }

        // These targets have independent remote prekey claims. Overlap their
        // Firebase waits, but cap concurrency so a large multi-device account
        // cannot create an unbounded burst. Native Olm transitions remain
        // serialized by OlmSessionRepository's exclusive device-state lock.
        // awaitAll fails the whole preparation scope before the atomic queue commit.
        val preparationStartedAtNanos = System.nanoTime()
        val preparationLimit = Semaphore(MAX_CONCURRENT_OLM_DEVICE_PREPARATIONS)
        val prepared = coroutineScope {
            targetPayloads.map { (target, payload) ->
                async {
                    preparationLimit.withPermit {
                        preparer.prepareFirstMessage(payload, target.device).also { delivery ->
                            require(
                                delivery.recipientUserId == payload.recipientUserId &&
                                    delivery.recipientDeviceId == payload.recipientDeviceId
                            ) {
                                "Prepared encrypted delivery does not match its authenticated target"
                            }
                        }
                    }
                }
            }.awaitAll()
        }
        val preparationDurationMs =
            ((System.nanoTime() - preparationStartedAtNanos) / 1_000_000L).coerceAtLeast(0L)
        runCatching {
            Log.i(
                "OlmOutboundDelivery",
                "[Timing] prepareFanOut messageId=$messageId, targets=${prepared.size}, " +
                    "durationMs=$preparationDurationMs",
            )
        }

        val inserted = queue.enqueue(
            ownerUserId = senderUserId,
            senderDeviceId = senderDeviceId,
            messageId = messageId,
            prepared = prepared,
            conversationId = conversationId,
            conversationPeerUserId = recipientUserId,
            directMessageCommit = directCommit,
            directMessageLocalCopy = encryptedSenderLocalCopy,
            pendingDirectMessageToConsume = pendingDirectMessageToConsume,
        )
        senderLocalMessage?.let { senderMessageRepository?.verifyOutgoingMessage(it) }

        // A concurrent producer may have committed this message after the
        // preflight check but before the Room transaction. That replay path
        // deliberately leaves the pending row in place. Consume it only after
        // verifying the existing encrypted local copy against this exact text.
        if (inserted == 0 && pendingDirectMessageToConsume != null) {
            check(queue.completePendingDirectMessageIfCommitted(directCommit, pendingDirectMessageToConsume)) {
                "Committed direct-message recovery lost its durable commit marker"
            }
        }

        // WorkManager uses unique account/device work names, so replaying this
        // request is safe and can restore a missed immediate delivery trigger.
        scheduleDelivery(senderUserId, senderDeviceId)
        return inserted
    }
}

internal const val MAX_CONCURRENT_OLM_DEVICE_PREPARATIONS = 3
