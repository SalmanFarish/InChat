package com.example.inchat.crypto

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.inchat.data.local.LocalChatDatabase
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.Assert.assertNull
import kotlinx.coroutines.runBlocking

class RoomOlmDirectMessageCommitAtomicityTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val database = Room.inMemoryDatabaseBuilder(context, LocalChatDatabase::class.java).allowMainThreadQueries().build()
    private val dao = database.olmDeliveryQueueDao()
    private val encryptedMessageDao = database.encryptedOlmMessageDao()
    private val pendingMessageDao = database.encryptedDirectPendingMessageDao()
    private val queue = OlmDeliveryQueue(
        RoomOlmDeliveryQueueStore(
            database = database,
            dao = dao,
            encryptedMessageDao = encryptedMessageDao,
            pendingDirectMessageDao = pendingMessageDao,
        ),
    )
    @After fun closeDatabase() = database.close()

    @Test fun replayAfterAllAcknowledgementsDoesNotRecreateFanout() {
        val commit = DirectOutgoingMessageCommit("alice", "alice_bob", "bob", "direct-commit", "alice-phone", 100L, 2)
        val rows = listOf(prepared("bob", "bob-phone"), prepared("alice", "alice-tablet"))
        assertEquals(2, enqueue(commit, rows))
        val marker = dao.getOutgoingDirectCommit("alice", "alice_bob", "direct-commit")
        assertEquals(commit.toEntity(), marker)
        rows.forEach { item ->
            val row = dao.getByDeliveryId(deliveryId(commit, item))!!
            assertEquals(1, dao.removeAcknowledgedDelivery(row.deliveryId, row.messageId, row.recipientUserId, row.recipientDeviceId, "alice", "alice-phone"))
        }
        assertEquals(0, enqueue(commit, rows))
        assertEquals(marker, dao.getOutgoingDirectCommit("alice", "alice_bob", "direct-commit"))
        assertTrue(dao.getTargetStatesForDistribution("alice", "alice-phone", "direct-commit").isEmpty())
    }

    @Test fun conflictingCommitMetadataIsRejectedWithoutChangingOriginal() {
        val original = DirectOutgoingMessageCommit("alice", "alice_bob", "bob", "direct-conflict", "alice-phone", 100L, 2)
        val rows = listOf(prepared("bob", "bob-phone"), prepared("alice", "alice-tablet"))
        assertEquals(2, enqueue(original, rows))
        var rejected = false
        try { enqueue(original.copy(sentAtMillis = 101L), rows) } catch (_: IllegalArgumentException) { rejected = true }
        assertTrue(rejected)
        assertEquals(original.toEntity(), dao.getOutgoingDirectCommit("alice", "alice_bob", "direct-conflict"))
        assertEquals(2, dao.getTargetStatesForDistribution("alice", "alice-phone", "direct-conflict").size)
    }

    @Test fun replayAfterRecipientDeviceCountChangesKeepsOriginalFanout() {
        val original = DirectOutgoingMessageCommit("alice", "alice_bob", "bob", "direct-device-change", "alice-phone", 100L, 2)
        val originalRows = listOf(prepared("bob", "bob-phone"), prepared("alice", "alice-tablet"))
        assertEquals(2, enqueue(original, originalRows))

        // A newly published recipient device must not make a replay look like
        // a different message or trigger fresh Olm session/prekey preparation.
        val expandedRows = originalRows + prepared("bob", "bob-laptop")
        assertEquals(0, enqueue(original.copy(recipientDeviceCount = 3), expandedRows))
        assertEquals(original.toEntity(), dao.getOutgoingDirectCommit("alice", "alice_bob", "direct-device-change"))
        assertEquals(2, dao.getTargetStatesForDistribution("alice", "alice-phone", "direct-device-change").size)
    }

    @Test fun directCommitAndEncryptedSenderCopyAreAtomicAndReplayIsImmutable() {
        val commit = DirectOutgoingMessageCommit(
            "alice", "alice_bob", "bob", "direct-local-copy", "alice-phone", 200L, 2,
        )
        val rows = listOf(prepared("bob", "bob-phone"), prepared("alice", "alice-tablet"))
        val localCopy = localCopy(commit, "bob-phone")

        assertEquals(
            2,
            queue.enqueue(
                ownerUserId = commit.ownerUserId,
                senderDeviceId = commit.senderDeviceId,
                messageId = commit.messageId,
                prepared = rows,
                conversationId = commit.conversationId,
                conversationPeerUserId = commit.conversationPeerUserId,
                directMessageCommit = commit,
                directMessageLocalCopy = localCopy,
            ),
        )
        assertEquals(
            localCopy,
            encryptedMessageDao.getMessageInTransaction(
                commit.ownerUserId,
                commit.conversationId,
                commit.messageId,
            ),
        )

        // Simulate replay after the recipient device list changes and the
        // original per-device deliveries have already been acknowledged.
        rows.forEach { item ->
            val row = dao.getByDeliveryId(deliveryId(commit, item))!!
            assertEquals(
                1,
                dao.removeAcknowledgedDelivery(
                    row.deliveryId,
                    row.messageId,
                    row.recipientUserId,
                    row.recipientDeviceId,
                    commit.ownerUserId,
                    commit.senderDeviceId,
                ),
            )
        }
        val expandedRows = rows + prepared("bob", "bob-laptop")
        val changedCiphertext = localCopy.copy(
            textNonceBase64 = "bmV3LW5vbmNl",
            textCiphertextBase64 = "bmV3LWNpcGhlcnRleHQ=",
        )
        assertEquals(
            0,
            queue.enqueue(
                ownerUserId = commit.ownerUserId,
                senderDeviceId = commit.senderDeviceId,
                messageId = commit.messageId,
                prepared = expandedRows,
                conversationId = commit.conversationId,
                conversationPeerUserId = commit.conversationPeerUserId,
                directMessageCommit = commit.copy(recipientDeviceCount = expandedRows.size),
                directMessageLocalCopy = changedCiphertext,
            ),
        )
        assertEquals(
            "A replay must not replace the committed encrypted sender copy",
            localCopy,
            encryptedMessageDao.getMessageInTransaction(
                commit.ownerUserId,
                commit.conversationId,
                commit.messageId,
            ),
        )
        assertTrue(
            dao.getTargetStatesForDistribution(
                commit.ownerUserId,
                commit.senderDeviceId,
                commit.messageId,
            ).isEmpty(),
        )
    }

    @Test
    fun pendingIntentIsDeletedInTheSameTransactionAsItsCompleteOutboxCommit() = runBlocking {
        val commit = DirectOutgoingMessageCommit(
            "alice", "alice_bob", "bob", "pending-atomic-commit", "alice-phone", 450L, 1,
        )
        val row = prepared("bob", "bob-phone")
        val pending = pendingRecord(commit)
        assertTrue(pendingMessageDao.insertPendingMessage(pending) != -1L)

        assertEquals(
            1,
            queue.enqueue(
                ownerUserId = commit.ownerUserId,
                senderDeviceId = commit.senderDeviceId,
                messageId = commit.messageId,
                prepared = listOf(row),
                conversationId = commit.conversationId,
                conversationPeerUserId = commit.conversationPeerUserId,
                directMessageCommit = commit,
                directMessageLocalCopy = localCopy(commit, "bob-phone"),
                pendingDirectMessageToConsume = pending,
            ),
        )

        assertNull(pendingMessageDao.getPendingMessage(
            commit.ownerUserId, commit.conversationId, commit.messageId,
        ))
        assertEquals(commit.toEntity(), dao.getOutgoingDirectCommit(
            commit.ownerUserId, commit.conversationId, commit.messageId,
        ))
        assertEquals(1, dao.getTargetStatesForDistribution(
            commit.ownerUserId, commit.senderDeviceId, commit.messageId,
        ).size)
        assertTrue(encryptedMessageDao.getMessageInTransaction(
            commit.ownerUserId, commit.conversationId, commit.messageId,
        ) != null)
    }

    @Test
    fun missingOrChangedPendingIntentPreventsAnyOutboxCommit() = runBlocking {
        val commit = DirectOutgoingMessageCommit(
            "alice", "alice_bob", "bob", "pending-atomic-cancel", "alice-phone", 460L, 1,
        )
        val row = prepared("bob", "bob-phone")
        val expected = pendingRecord(commit)

        var missingRejected = false
        try {
            queue.enqueue(
                ownerUserId = commit.ownerUserId,
                senderDeviceId = commit.senderDeviceId,
                messageId = commit.messageId,
                prepared = listOf(row),
                conversationId = commit.conversationId,
                conversationPeerUserId = commit.conversationPeerUserId,
                directMessageCommit = commit,
                directMessageLocalCopy = localCopy(commit, "bob-phone"),
                pendingDirectMessageToConsume = expected,
            )
        } catch (_: IllegalArgumentException) {
            missingRejected = true
        }
        assertTrue(missingRejected)
        assertNull(dao.getOutgoingDirectCommit(
            commit.ownerUserId, commit.conversationId, commit.messageId,
        ))
        assertTrue(dao.getTargetStatesForDistribution(
            commit.ownerUserId, commit.senderDeviceId, commit.messageId,
        ).isEmpty())
        assertNull(encryptedMessageDao.getMessageInTransaction(
            commit.ownerUserId, commit.conversationId, commit.messageId,
        ))

        val actual = expected.copy(textCiphertextBase64 = "different-ciphertext")
        assertTrue(pendingMessageDao.insertPendingMessage(actual) != -1L)
        var changedRejected = false
        try {
            queue.enqueue(
                ownerUserId = commit.ownerUserId,
                senderDeviceId = commit.senderDeviceId,
                messageId = commit.messageId,
                prepared = listOf(row),
                conversationId = commit.conversationId,
                conversationPeerUserId = commit.conversationPeerUserId,
                directMessageCommit = commit,
                directMessageLocalCopy = localCopy(commit, "bob-phone"),
                pendingDirectMessageToConsume = expected,
            )
        } catch (_: IllegalArgumentException) {
            changedRejected = true
        }
        assertTrue(changedRejected)
        assertEquals(actual, pendingMessageDao.getPendingMessage(
            commit.ownerUserId, commit.conversationId, commit.messageId,
        ))
        assertNull(dao.getOutgoingDirectCommit(
            commit.ownerUserId, commit.conversationId, commit.messageId,
        ))
        assertTrue(dao.getTargetStatesForDistribution(
            commit.ownerUserId, commit.senderDeviceId, commit.messageId,
        ).isEmpty())
    }

    @Test
    fun concurrentCommitReplayLeavesPendingIntentUntilContentIsVerified() = runBlocking {
        val commit = DirectOutgoingMessageCommit(
            "alice", "alice_bob", "bob", "pending-concurrent-replay", "alice-phone", 465L, 1,
        )
        val row = prepared("bob", "bob-phone")
        val originalCopy = localCopy(commit, "bob-phone")
        assertEquals(
            1,
            queue.enqueue(
                ownerUserId = commit.ownerUserId,
                senderDeviceId = commit.senderDeviceId,
                messageId = commit.messageId,
                prepared = listOf(row),
                conversationId = commit.conversationId,
                conversationPeerUserId = commit.conversationPeerUserId,
                directMessageCommit = commit,
                directMessageLocalCopy = originalCopy,
            ),
        )
        val pending = pendingRecord(commit)
        assertTrue(pendingMessageDao.insertPendingMessage(pending) != -1L)

        // This models a competing producer that committed after the initial
        // hasDirectMessageCommit() check. Immutable metadata matches, but the
        // candidate encrypted body is different. The caller still has to verify
        // that body before it may consume the pending intent.
        val conflictingEncryptedBody = originalCopy.copy(
            textCiphertextBase64 = "ZGlmZmVyZW50LWJvZHk=",
        )
        assertEquals(
            0,
            queue.enqueue(
                ownerUserId = commit.ownerUserId,
                senderDeviceId = commit.senderDeviceId,
                messageId = commit.messageId,
                prepared = listOf(row),
                conversationId = commit.conversationId,
                conversationPeerUserId = commit.conversationPeerUserId,
                directMessageCommit = commit,
                directMessageLocalCopy = conflictingEncryptedBody,
                pendingDirectMessageToConsume = pending,
            ),
        )

        // The Room replay path must not delete it. The coordinator performs
        // the decrypt-and-compare verification before calling the completion API.
        assertEquals(
            pending,
            pendingMessageDao.getPendingMessage(
                commit.ownerUserId,
                commit.conversationId,
                commit.messageId,
            ),
        )
        assertEquals(
            1,
            dao.getTargetStatesForDistribution(
                commit.ownerUserId,
                commit.senderDeviceId,
                commit.messageId,
            ).size,
        )
    }

    @Test
    fun replayCompletesAnExistingCommitAndConsumesItsExactPendingIntent() = runBlocking {
        val commit = DirectOutgoingMessageCommit(
            "alice", "alice_bob", "bob", "pending-replay-completion", "alice-phone", 470L, 1,
        )
        val row = prepared("bob", "bob-phone")
        val pending = pendingRecord(commit)
        assertEquals(
            1,
            queue.enqueue(
                ownerUserId = commit.ownerUserId,
                senderDeviceId = commit.senderDeviceId,
                messageId = commit.messageId,
                prepared = listOf(row),
                conversationId = commit.conversationId,
                conversationPeerUserId = commit.conversationPeerUserId,
                directMessageCommit = commit,
                directMessageLocalCopy = localCopy(commit, "bob-phone"),
            ),
        )
        assertTrue(pendingMessageDao.insertPendingMessage(pending) != -1L)

        assertTrue(queue.completePendingDirectMessageIfCommitted(commit, pending))
        assertNull(pendingMessageDao.getPendingMessage(
            commit.ownerUserId, commit.conversationId, commit.messageId,
        ))
        assertEquals(1, dao.getTargetStatesForDistribution(
            commit.ownerUserId, commit.senderDeviceId, commit.messageId,
        ).size)
        assertTrue(queue.completePendingDirectMessageIfCommitted(commit, pending))
    }

    @Test fun orphanEncryptedSenderCopyPreventsPartialDirectCommit() {
        val commit = DirectOutgoingMessageCommit(
            "alice", "alice_bob", "bob", "direct-orphan-copy", "alice-phone", 300L, 1,
        )
        val row = prepared("bob", "bob-phone")
        val orphan = localCopy(commit, "bob-phone")
        assertTrue(encryptedMessageDao.insertMessageIfAbsentInTransaction(orphan) != -1L)

        val rejected = runCatching {
            queue.enqueue(
                ownerUserId = commit.ownerUserId,
                senderDeviceId = commit.senderDeviceId,
                messageId = commit.messageId,
                prepared = listOf(row),
                conversationId = commit.conversationId,
                conversationPeerUserId = commit.conversationPeerUserId,
                directMessageCommit = commit,
                directMessageLocalCopy = orphan,
            )
        }.isFailure

        assertTrue("An orphan local row must reject the entire direct commit", rejected)
        assertEquals(
            null,
            dao.getOutgoingDirectCommit(commit.ownerUserId, commit.conversationId, commit.messageId),
        )
        assertTrue(
            dao.getTargetStatesForDistribution(
                commit.ownerUserId,
                commit.senderDeviceId,
                commit.messageId,
            ).isEmpty(),
        )
        assertEquals(
            orphan,
            encryptedMessageDao.getMessageInTransaction(
                commit.ownerUserId,
                commit.conversationId,
                commit.messageId,
            ),
        )
    }

    private fun pendingRecord(
        commit: DirectOutgoingMessageCommit,
    ) = EncryptedDirectPendingMessageEntity(
        ownerUserId = commit.ownerUserId,
        conversationId = commit.conversationId,
        conversationPeerUserId = commit.conversationPeerUserId,
        messageId = commit.messageId,
        sentAtMillis = commit.sentAtMillis,
        contentEncryptionVersion = EncryptedDirectPendingMessageVault.VERSION,
        textNonceBase64 = "bm9uY2U=",
        textCiphertextBase64 = "Y2lwaGVydGV4dA==",
    )

    private fun localCopy(
        commit: DirectOutgoingMessageCommit,
        recipientDeviceId: String,
    ) = EncryptedOlmMessageEntity(
        ownerUserId = commit.ownerUserId,
        conversationId = commit.conversationId,
        messageId = commit.messageId,
        conversationPeerUserId = commit.conversationPeerUserId,
        senderUserId = commit.ownerUserId,
        senderDeviceId = commit.senderDeviceId,
        recipientUserId = commit.conversationPeerUserId,
        recipientDeviceId = recipientDeviceId,
        sentAtMillis = commit.sentAtMillis,
        contentEncryptionVersion = EncryptedOlmMessageVault.CONTENT_ENCRYPTION_VERSION,
        textNonceBase64 = "bm9uY2U=",
        textCiphertextBase64 = "Y2lwaGVydGV4dA==",
    )

    private fun enqueue(c: DirectOutgoingMessageCommit, rows: List<PreparedOlmDelivery>) = queue.enqueue(c.ownerUserId, c.senderDeviceId, c.messageId, rows, conversationId = c.conversationId, conversationPeerUserId = c.conversationPeerUserId, directMessageCommit = c)
    private fun deliveryId(c: DirectOutgoingMessageCommit, item: PreparedOlmDelivery): String {
        val raw = "${c.ownerUserId}\u0000${c.senderDeviceId}\u0000${c.messageId}\u0000${item.recipientUserId}\u0000${item.recipientDeviceId}".toByteArray(Charsets.UTF_8)
        return java.security.MessageDigest.getInstance("SHA-256").digest(raw).joinToString("") { "%02x".format(it) }
    }
    private fun prepared(user: String, device: String): PreparedOlmDelivery {
        val session = "session-$device"
        val envelope = EncryptedOlmEnvelopeCodec.encode(EncryptedOlmEnvelope("alice-phone", device, session, byteArrayOf(1, 2, 3)))
        return PreparedOlmDelivery(user, device, session, envelope)
    }
}
