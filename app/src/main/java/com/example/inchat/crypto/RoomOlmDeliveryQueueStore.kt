package com.example.inchat.crypto

import androidx.room.RoomDatabase
import java.util.concurrent.Callable

/**
 * Durable Room implementation. All claim and transition read/modify/write
 * sequences execute inside SQLite transactions, so competing workers cannot
 * lease the same row concurrently.
 *
 * Invoke from a background dispatcher: this synchronous adapter intentionally
 * keeps the queue contract small and must never run on the Android main thread.
 */
private fun EncryptedDirectOutgoingCommitEntity.matchesImmutableIdentity(
    candidate: DirectOutgoingMessageCommit,
): Boolean =
    ownerUserId == candidate.ownerUserId &&
        conversationId == candidate.conversationId &&
        conversationPeerUserId == candidate.conversationPeerUserId &&
        messageId == candidate.messageId &&
        senderDeviceId == candidate.senderDeviceId &&
        sentAtMillis == candidate.sentAtMillis

internal class RoomOlmDeliveryQueueStore(
    private val database: RoomDatabase,
    private val dao: OlmDeliveryQueueDao,
    private val encryptedMessageDao: EncryptedOlmMessageDao? = null,
    private val pendingDirectMessageDao: EncryptedDirectPendingMessageDao? = null,
) : OlmDeliveryQueueStore {
    override fun insertIfAbsent(deliveries: List<QueuedOlmDeviceDelivery>): Int {
        if (deliveries.isEmpty()) return 0
        return database.runInTransaction(Callable {
            insertSequenced(deliveries)
        })
    }

    override fun insertGroupMessageIfAbsent(
        deliveries: List<QueuedOlmDeviceDelivery>,
        commit: GroupOutgoingMessageCommit,
    ): Int {
        require(deliveries.isNotEmpty()) { "A committed group message requires device deliveries" }
        return database.runInTransaction(Callable {
            val existing = dao.getOutgoingGroupCommit(
                commit.ownerUserId,
                commit.groupId,
                commit.messageId,
            )
            if (existing != null) {
                require(existing == commit.toEntity()) {
                    "Outgoing group message ID is already committed with different metadata"
                }
                // The original transaction committed the complete fan-out. Some
                // rows may since have been acknowledged and deleted; never recreate
                // them by replaying the producer after a crash.
                return@Callable 0
            }

            check(dao.insertOutgoingGroupCommitIfAbsent(commit.toEntity()) != -1L) {
                "Outgoing group commit marker could not be inserted"
            }
            val inserted = insertSequenced(deliveries)
            check(inserted == deliveries.size) {
                "Outgoing group fan-out conflicts with pre-existing delivery rows"
            }
            inserted
        })
    }

    override fun hasDirectMessageCommit(commit: DirectOutgoingMessageCommit): Boolean {
        val existing = dao.getOutgoingDirectCommit(commit.ownerUserId, commit.conversationId, commit.messageId) ?: return false
        require(existing.matchesImmutableIdentity(commit)) {
            "Outgoing direct message ID is already committed with different metadata"
        }
        return true
    }

    override fun insertDirectMessageIfAbsent(deliveries: List<QueuedOlmDeviceDelivery>, commit: DirectOutgoingMessageCommit): Int {
        require(deliveries.isNotEmpty()) { "A committed direct message requires device deliveries" }
        return database.runInTransaction(Callable {
            val existing = dao.getOutgoingDirectCommit(commit.ownerUserId, commit.conversationId, commit.messageId)
            if (existing != null) {
                require(existing.matchesImmutableIdentity(commit)) {
                    "Outgoing direct message ID is already committed with different metadata"
                }
                return@Callable 0
            }
            check(dao.insertOutgoingDirectCommitIfAbsent(commit.toEntity()) != -1L) { "Outgoing direct message commit marker could not be inserted" }
            val inserted = insertSequenced(deliveries)
            check(inserted == deliveries.size) { "Outgoing direct fan-out conflicts with pre-existing delivery rows" }
            inserted
        })
    }

    override fun insertDirectMessageWithLocalCopyIfAbsent(
        deliveries: List<QueuedOlmDeviceDelivery>,
        commit: DirectOutgoingMessageCommit,
        localCopy: EncryptedOlmMessageEntity,
    ): Int = insertDirectMessageWithLocalCopyInternal(
        deliveries = deliveries,
        commit = commit,
        localCopy = localCopy,
        pendingIntent = null,
    )

    override fun insertDirectMessageWithLocalCopyAndConsumePendingIfAbsent(
        deliveries: List<QueuedOlmDeviceDelivery>,
        commit: DirectOutgoingMessageCommit,
        localCopy: EncryptedOlmMessageEntity,
        pendingIntent: EncryptedDirectPendingMessageEntity,
    ): Int = insertDirectMessageWithLocalCopyInternal(
        deliveries = deliveries,
        commit = commit,
        localCopy = localCopy,
        pendingIntent = pendingIntent,
    )

    private fun insertDirectMessageWithLocalCopyInternal(
        deliveries: List<QueuedOlmDeviceDelivery>,
        commit: DirectOutgoingMessageCommit,
        localCopy: EncryptedOlmMessageEntity,
        pendingIntent: EncryptedDirectPendingMessageEntity?,
    ): Int {
        require(deliveries.isNotEmpty()) { "A committed direct message requires device deliveries" }
        val messageDao = requireNotNull(encryptedMessageDao) {
            "Encrypted message DAO is required for atomic sender-local-copy commits"
        }
        val pendingDao = if (pendingIntent != null) {
            requirePendingIntentMatchesCommit(pendingIntent, commit)
            requireNotNull(pendingDirectMessageDao) {
                "Pending direct-message DAO is required for atomic pending-intent consumption"
            }
        } else {
            pendingDirectMessageDao
        }
        require(
            localCopy.ownerUserId == commit.ownerUserId &&
                localCopy.conversationId == commit.conversationId &&
                localCopy.conversationPeerUserId == commit.conversationPeerUserId &&
                localCopy.messageId == commit.messageId &&
                localCopy.senderUserId == commit.ownerUserId &&
                localCopy.senderDeviceId == commit.senderDeviceId &&
                localCopy.recipientUserId == commit.conversationPeerUserId &&
                localCopy.sentAtMillis == commit.sentAtMillis &&
                localCopy.recipientDeviceId.isNotBlank() &&
                localCopy.textNonceBase64.isNotBlank() &&
                localCopy.textCiphertextBase64.isNotBlank()
        ) {
            "Encrypted sender-local copy metadata does not match its direct-message commit"
        }

        return database.runInTransaction(Callable {
            val existingCommit = dao.getOutgoingDirectCommit(
                commit.ownerUserId,
                commit.conversationId,
                commit.messageId,
            )
            val existingLocalCopy = messageDao.getMessageInTransaction(
                commit.ownerUserId,
                commit.conversationId,
                commit.messageId,
            )
            if (existingCommit != null) {
                require(existingCommit.matchesImmutableIdentity(commit)) {
                    "Outgoing direct message ID is already committed with different metadata"
                }
                require(existingLocalCopy != null) {
                    "Committed direct message is missing its encrypted sender-local copy"
                }
                require(existingLocalCopy.matchesDirectLocalCopyIdentity(localCopy)) {
                    "Committed direct message has a conflicting encrypted sender-local copy"
                }
                // The caller must compare the committed encrypted body with the
                // pending plaintext before it is allowed to consume this row.
                // This is the concurrent-winner path: leave the pending record
                // intact until the coordinator completes that verification.
                return@Callable 0
            }

            pendingIntent?.let {
                val current = requireNotNull(pendingDao).getPendingMessageInTransaction(
                    it.ownerUserId,
                    it.conversationId,
                    it.messageId,
                )
                require(current == it) {
                    "Pending direct-message intent was removed or changed before its outbox commit"
                }
            }

            check(existingLocalCopy == null) {
                "Encrypted sender-local copy exists without its direct outbox commit"
            }
            check(
                dao.insertOutgoingDirectCommitIfAbsent(commit.toEntity()) != -1L,
            ) {
                "Outgoing direct message commit marker could not be inserted"
            }
            val inserted = insertSequenced(deliveries)
            check(inserted == deliveries.size) {
                "Outgoing direct fan-out conflicts with pre-existing delivery rows"
            }
            check(messageDao.insertMessageIfAbsentInTransaction(localCopy) != -1L) {
                "Encrypted sender-local copy could not be committed with its outbox"
            }
            pendingIntent?.let {
                check(consumePendingIntentInTransaction(requireNotNull(pendingDao), it, requirePresent = true)) {
                    "Pending direct-message intent could not be consumed with its outbox commit"
                }
            }
            inserted
        })
    }

    override fun completePendingDirectMessageIfCommitted(
        commit: DirectOutgoingMessageCommit,
        pendingIntent: EncryptedDirectPendingMessageEntity,
    ): Boolean {
        requirePendingIntentMatchesCommit(pendingIntent, commit)
        val pendingDao = requireNotNull(pendingDirectMessageDao) {
            "Pending direct-message DAO is required for atomic pending-intent completion"
        }
        val messageDao = requireNotNull(encryptedMessageDao) {
            "Encrypted message DAO is required for pending-intent completion"
        }
        return database.runInTransaction(Callable {
            val existingCommit = dao.getOutgoingDirectCommit(
                commit.ownerUserId,
                commit.conversationId,
                commit.messageId,
            ) ?: return@Callable false
            require(existingCommit.matchesImmutableIdentity(commit)) {
                "Outgoing direct message ID is already committed with different metadata"
            }
            check(
                messageDao.getMessageInTransaction(
                    commit.ownerUserId,
                    commit.conversationId,
                    commit.messageId,
                ) != null
            ) { "Committed direct message is missing its encrypted sender-local copy" }
            consumePendingIntentInTransaction(pendingDao, pendingIntent, requirePresent = false)
            true
        })
    }

    private fun requirePendingIntentMatchesCommit(
        pendingIntent: EncryptedDirectPendingMessageEntity,
        commit: DirectOutgoingMessageCommit,
    ) {
        require(
            pendingIntent.ownerUserId == commit.ownerUserId &&
                pendingIntent.conversationId == commit.conversationId &&
                pendingIntent.conversationPeerUserId == commit.conversationPeerUserId &&
                pendingIntent.messageId == commit.messageId &&
                pendingIntent.sentAtMillis == commit.sentAtMillis
        ) { "Pending direct-message identity does not match its outbox commit" }
    }

    private fun consumePendingIntentInTransaction(
        pendingDao: EncryptedDirectPendingMessageDao,
        expected: EncryptedDirectPendingMessageEntity,
        requirePresent: Boolean,
    ): Boolean {
        val current = pendingDao.getPendingMessageInTransaction(
            expected.ownerUserId,
            expected.conversationId,
            expected.messageId,
        )
        if (current == null) {
            check(!requirePresent) { "Pending direct-message intent disappeared before commit" }
            return false
        }
        require(current == expected) {
            "Pending direct-message intent changed before its atomic completion"
        }
        check(
            pendingDao.deletePendingMessageInTransaction(
                expected.ownerUserId,
                expected.conversationId,
                expected.messageId,
            ) == 1
        ) { "Pending direct-message intent could not be deleted in its outbox transaction" }
        return true
    }

    /** Runs only inside the caller's SQLite transaction. */
    private fun insertSequenced(deliveries: List<QueuedOlmDeviceDelivery>): Int {
        val newCount = deliveries.count { dao.getByDeliveryId(it.deliveryId) == null }
        val nextByScope = linkedMapOf<SenderSequenceScope, Long>()
        val sequenced = deliveries.map { delivery ->
            val existing = dao.getByDeliveryId(delivery.deliveryId)
            if (existing != null) {
                require(
                    existing.messageId == delivery.messageId &&
                        existing.ownerUserId == delivery.ownerUserId &&
                        existing.senderDeviceId == delivery.senderDeviceId &&
                        existing.recipientUserId == delivery.recipientUserId &&
                        existing.recipientDeviceId == delivery.recipientDeviceId &&
                        existing.groupId == delivery.groupId &&
                        existing.membershipEpoch == delivery.membershipEpoch &&
                        existing.conversationId == delivery.conversationId &&
                        existing.conversationPeerUserId == delivery.conversationPeerUserId
                ) { "A delivery ID cannot be reused for different immutable ciphertext or routing metadata" }
                require(existing.senderSequence > 0L) {
                    "An existing outbox delivery has no durable sender sequence"
                }
                delivery.copy(senderSequence = existing.senderSequence)
            } else {
                val scope = SenderSequenceScope(
                    ownerUserId = requireNotNull(delivery.ownerUserId),
                    senderDeviceId = requireNotNull(delivery.senderDeviceId),
                    recipientUserId = delivery.recipientUserId,
                    recipientDeviceId = delivery.recipientDeviceId,
                )
                val sequence = nextByScope.getOrPut(scope) {
                    dao.getDeliverySequence(
                        scope.ownerUserId,
                        scope.senderDeviceId,
                        scope.recipientUserId,
                        scope.recipientDeviceId,
                    )?.nextSequence ?: 1L
                }
                require(sequence in 1L..9_007_199_254_740_991L) {
                    "Sender delivery sequence is exhausted"
                }
                nextByScope[scope] = Math.addExact(sequence, 1L)
                delivery.copy(senderSequence = sequence)
            }
        }

        nextByScope.forEach { (scope, nextSequence) ->
            val updated = dao.updateDeliverySequence(
                scope.ownerUserId,
                scope.senderDeviceId,
                scope.recipientUserId,
                scope.recipientDeviceId,
                nextSequence,
            )
            if (updated == 0) {
                check(
                    dao.insertDeliverySequenceIfAbsent(
                        OlmDeliverySequenceEntity(
                            ownerUserId = scope.ownerUserId,
                            senderDeviceId = scope.senderDeviceId,
                            recipientUserId = scope.recipientUserId,
                            recipientDeviceId = scope.recipientDeviceId,
                            nextSequence = nextSequence,
                        ),
                    ) != -1L
                ) { "Sender delivery sequence could not be persisted" }
            }
        }

        val inserted = dao.insertIfAbsent(sequenced.map { it.toEntity() }).count { it != -1L }
        check(inserted == newCount) {
            "Outbox insertion did not match the number of newly sequenced delivery rows"
        }
        return inserted
    }

    private data class SenderSequenceScope(
        val ownerUserId: String,
        val senderDeviceId: String,
        val recipientUserId: String,
        val recipientDeviceId: String,
    )

    private fun EncryptedOlmMessageEntity.matchesDirectLocalCopyIdentity(
        candidate: EncryptedOlmMessageEntity,
    ): Boolean =
        ownerUserId == candidate.ownerUserId &&
            conversationId == candidate.conversationId &&
            messageId == candidate.messageId &&
            conversationPeerUserId == candidate.conversationPeerUserId &&
            senderUserId == candidate.senderUserId &&
            senderDeviceId == candidate.senderDeviceId &&
            recipientUserId == candidate.recipientUserId &&
            // The locally retained copy is independent of later recipient-device
            // additions/removals; preserve the original target binding on replay.
            sentAtMillis == candidate.sentAtMillis &&
            contentEncryptionVersion == candidate.contentEncryptionVersion

    override fun hasMatchingDelivery(acknowledgement: OlmDeliveryAcknowledgement): Boolean =
        dao.hasMatchingDelivery(
            deliveryId = acknowledgement.deliveryId,
            messageId = acknowledgement.messageId,
            recipientUserId = acknowledgement.recipientUserId,
            recipientDeviceId = acknowledgement.recipientDeviceId,
            ownerUserId = acknowledgement.senderUserId,
            senderDeviceId = acknowledgement.senderDeviceId,
        )

    override fun findMatchingDelivery(
        acknowledgement: OlmDeliveryAcknowledgement,
    ): QueuedOlmDeviceDelivery? {
        val row = dao.getByDeliveryId(acknowledgement.deliveryId) ?: return null
        if (
            row.messageId != acknowledgement.messageId ||
            row.recipientUserId != acknowledgement.recipientUserId ||
            row.recipientDeviceId != acknowledgement.recipientDeviceId ||
            row.ownerUserId != acknowledgement.senderUserId ||
            row.senderDeviceId != acknowledgement.senderDeviceId
        ) return null
        return row.toDelivery()
    }

    override fun removeAcknowledgedDelivery(acknowledgement: OlmDeliveryAcknowledgement): Boolean =
        database.runInTransaction(Callable {
            dao.removeAcknowledgedDelivery(
                deliveryId = acknowledgement.deliveryId,
                messageId = acknowledgement.messageId,
                recipientUserId = acknowledgement.recipientUserId,
                recipientDeviceId = acknowledgement.recipientDeviceId,
                ownerUserId = acknowledgement.senderUserId,
                senderDeviceId = acknowledgement.senderDeviceId,
            ) == 1
        })

    override fun nextScheduledRetryAtMillis(
        ownerUserId: String,
        senderDeviceId: String,
        nowMillis: Long,
    ): Long? = dao.findNextScheduledRetryAtMillis(ownerUserId, senderDeviceId, nowMillis)

    override fun claimNextDue(
        ownerUserId: String,
        senderDeviceId: String,
        nowMillis: Long,
        leaseDurationMillis: Long,
        maxAttempts: Int,
    ): QueuedOlmDeviceDelivery? = database.runInTransaction(Callable {
        dao.failExhaustedDue(ownerUserId, senderDeviceId, nowMillis, maxAttempts)
        val candidate = dao.findNextDue(ownerUserId, senderDeviceId, nowMillis) ?: return@Callable null
        val leaseUntil = safeAdd(nowMillis, leaseDurationMillis)
        if (dao.leaseIfDue(candidate.deliveryId, ownerUserId, senderDeviceId, nowMillis, leaseUntil, maxAttempts) != 1) {
            return@Callable null
        }
        dao.getByDeliveryId(candidate.deliveryId)?.toDelivery()
    })

    override fun claimNextDueForMessage(
        ownerUserId: String,
        senderDeviceId: String,
        messageId: String,
        nowMillis: Long,
        leaseDurationMillis: Long,
        maxAttempts: Int,
    ): QueuedOlmDeviceDelivery? = database.runInTransaction(Callable {
        dao.failExhaustedDueForMessage(ownerUserId, senderDeviceId, messageId, nowMillis, maxAttempts)
        val candidate = dao.findNextDueForMessage(ownerUserId, senderDeviceId, messageId, nowMillis)
            ?: return@Callable null
        val leaseUntil = safeAdd(nowMillis, leaseDurationMillis)
        if (dao.leaseIfDue(candidate.deliveryId, ownerUserId, senderDeviceId, nowMillis, leaseUntil, maxAttempts) != 1) {
            return@Callable null
        }
        dao.getByDeliveryId(candidate.deliveryId)?.toDelivery()
    })

    override fun retryFailed(
        deliveryId: String,
        messageId: String,
        ownerUserId: String,
        senderDeviceId: String,
        nowMillis: Long,
    ): Boolean = database.runInTransaction(Callable {
        dao.retryFailed(
            deliveryId = deliveryId,
            messageId = messageId,
            ownerUserId = ownerUserId,
            senderDeviceId = senderDeviceId,
            nowMillis = nowMillis,
        ) == 1
    })

    override fun updateInFlight(
        deliveryId: String,
        messageId: String,
        ownerUserId: String,
        senderDeviceId: String,
        expectedAttemptCount: Int,
        expectedLeaseUntilMillis: Long,
        nowMillis: Long,
        update: (QueuedOlmDeviceDelivery) -> QueuedOlmDeviceDelivery,
    ): Boolean = database.runInTransaction(Callable {
        val current = dao.getByDeliveryId(deliveryId) ?: return@Callable false
        if (current.messageId != messageId ||
            current.ownerUserId != ownerUserId ||
            current.senderDeviceId != senderDeviceId ||
            current.status != OlmDeliveryStatus.IN_FLIGHT.name ||
            current.attemptCount != expectedAttemptCount ||
            current.leaseUntilMillis != expectedLeaseUntilMillis ||
            current.leaseUntilMillis <= nowMillis
        ) {
            return@Callable false
        }
        val changed = update(current.toDelivery())
        require(changed.deliveryId == deliveryId && changed.messageId == messageId) {
            "Queue transition cannot change delivery identity"
        }
        dao.updateInFlight(
            deliveryId = deliveryId,
            messageId = messageId,
            ownerUserId = ownerUserId,
            senderDeviceId = senderDeviceId,
            expectedAttemptCount = expectedAttemptCount,
            expectedLeaseUntilMillis = expectedLeaseUntilMillis,
            nowMillis = nowMillis,
            status = changed.status.name,
            nextAttemptAtMillis = changed.nextAttemptAtMillis,
            leaseUntilMillis = changed.leaseUntilMillis,
            lastError = changed.lastError,
        ) == 1
    })

    private fun safeAdd(left: Long, right: Long): Long =
        if (Long.MAX_VALUE - left < right) Long.MAX_VALUE else left + right
}
