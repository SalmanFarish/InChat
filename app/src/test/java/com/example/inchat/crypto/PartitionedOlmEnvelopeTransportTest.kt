package com.example.inchat.crypto

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class PartitionedOlmEnvelopeTransportTest {
    @Test
    fun directUploadsUseCloudflareWhileGroupUploadsRemainOnFirebase() = runBlocking {
        val firebase = RecordingRelay()
        val cloudflare = RecordingRelay()
        val transport = PartitionedOlmEnvelopeTransport(firebase, cloudflare, cloudflareDirectEnabled = true)

        transport.upload(directDelivery(), "sender-device")
        transport.upload(groupDelivery(), "sender-device")

        assertEquals(listOf("group-message"), firebase.uploads.map { it.messageId })
        assertEquals(listOf("direct-message"), cloudflare.uploads.map { it.messageId })
    }

    @Test
    fun groupUploadsUseCloudflareOnlyWhenTheGroupRouteIsEnabled() = runBlocking {
        val firebase = RecordingRelay()
        val cloudflare = RecordingRelay()
        val transport = PartitionedOlmEnvelopeTransport(
            firebase = firebase,
            cloudflare = cloudflare,
            cloudflareDirectEnabled = false,
            cloudflareGroupEnabled = true,
        )

        transport.upload(directDelivery(), "sender-device")
        transport.upload(groupDelivery(), "sender-device")

        assertEquals(listOf("direct-message"), firebase.uploads.map { it.messageId })
        assertEquals(listOf("group-message"), cloudflare.uploads.map { it.messageId })
    }

    @Test
    fun groupInboxUsesCloudflareAndKeepsLegacyFirebaseItemsOnTheirOriginalRelay() = runBlocking {
        val firebase = RecordingRelay(inbox = listOf(groupInbox("legacy-group"), directInbox("legacy-direct")))
        val cloudflare = RecordingRelay(
            inbox = listOf(groupInbox("migrated-group")),
            acks = listOf(deliveryAck("group-ack")),
        )
        val transport = PartitionedOlmEnvelopeTransport(
            firebase = firebase,
            cloudflare = cloudflare,
            cloudflareDirectEnabled = false,
            cloudflareGroupEnabled = true,
        )

        val items = transport.readMyDeviceInbox("recipient-device")
        assertEquals(
            listOf("migrated-group", "legacy-group", "legacy-direct"),
            items.map { it.deliveryId },
        )
        val migrated = items.single { it.deliveryId == "migrated-group" }
        assertEquals(OlmRelayOrigin.CLOUDFLARE, migrated.relayOrigin)
        transport.acknowledgeStoredDelivery("recipient-device", migrated)
        transport.removeFromMyDeviceInbox("recipient-device", migrated)

        val acks = transport.readMyDeliveryAcknowledgements("sender-device")
        assertEquals(OlmRelayOrigin.CLOUDFLARE, acks.single().relayOrigin)
        transport.removeMyDeliveryAcknowledgement("sender-device", acks.single())

        assertEquals(listOf("migrated-group"), cloudflare.acknowledgementsCreated)
        assertEquals(listOf("migrated-group"), cloudflare.inboxDeletes)
        assertEquals(listOf("group-ack"), cloudflare.ackDeletes)
        assertTrue(firebase.acknowledgementsCreated.isEmpty())
        assertTrue(firebase.inboxDeletes.isEmpty())
    }

    @Test
    fun inboxMergeSortsOneSenderRatchetAcrossBothRelaysBySequence() = runBlocking {
        val firebase = RecordingRelay(
            inbox = listOf(
                directInbox("f".repeat(64)).copy(senderSequence = 2L),
                directInbox("1".repeat(64)).copy(senderSequence = 4L),
            ),
        )
        val cloudflare = RecordingRelay(
            inbox = listOf(
                directInbox("e".repeat(64)).copy(senderSequence = 1L),
                directInbox("0".repeat(64)).copy(senderSequence = 3L),
            ),
        )
        val transport = PartitionedOlmEnvelopeTransport(
            firebase = firebase,
            cloudflare = cloudflare,
            cloudflareDirectEnabled = true,
        )

        val items = transport.readMyDeviceInbox("recipient-device")

        assertEquals(
            listOf("e".repeat(64), "f".repeat(64), "0".repeat(64), "1".repeat(64)),
            items.map { it.deliveryId },
        )
        assertEquals(
            listOf(
                OlmRelayOrigin.CLOUDFLARE,
                OlmRelayOrigin.FIREBASE,
                OlmRelayOrigin.CLOUDFLARE,
                OlmRelayOrigin.FIREBASE,
            ),
            items.map { it.relayOrigin },
        )
    }

    @Test
    fun legacyMailboxRowsDrainBeforeSequencedRowsDuringRelayMigration() = runBlocking {
        val firebase = RecordingRelay(
            inbox = listOf(
                directInbox("new-3").copy(senderSequence = 3L),
                directInbox("legacy").copy(senderSequence = 0L),
            ),
        )
        val cloudflare = RecordingRelay(
            inbox = listOf(
                directInbox("new-1").copy(senderSequence = 1L),
                directInbox("new-2").copy(senderSequence = 2L),
            ),
        )
        val transport = PartitionedOlmEnvelopeTransport(firebase, cloudflare, cloudflareDirectEnabled = true)

        val items = transport.readMyDeviceInbox("recipient-device")

        assertEquals(
            listOf("legacy", "new-1", "new-2", "new-3"),
            items.map { it.deliveryId },
        )
    }

    @Test
    fun inboxStillProcessesCloudflareItemsWhenFirebaseReadFails() = runBlocking {
        val transport = PartitionedOlmEnvelopeTransport(
            firebase = RecordingRelay(inboxFailure = IllegalStateException("Firebase unavailable")),
            cloudflare = RecordingRelay(inbox = listOf(directInbox("cloudflare-online"))),
            cloudflareDirectEnabled = true,
        )

        val items = transport.readMyDeviceInbox("recipient-device")

        assertEquals(listOf("cloudflare-online"), items.map { it.deliveryId })
        assertEquals(OlmRelayOrigin.CLOUDFLARE, items.single().relayOrigin)
    }

    @Test
    fun acknowledgementsStillProcessCloudflareItemsWhenFirebaseReadFails() = runBlocking {
        val transport = PartitionedOlmEnvelopeTransport(
            firebase = RecordingRelay(ackFailure = IllegalStateException("Firebase unavailable")),
            cloudflare = RecordingRelay(acks = listOf(deliveryAck("cloudflare-ack"))),
            cloudflareDirectEnabled = true,
        )

        val acknowledgements = transport.readMyDeliveryAcknowledgements("sender-device")

        assertEquals(listOf("cloudflare-ack"), acknowledgements.map { it.deliveryId })
        assertEquals(OlmRelayOrigin.CLOUDFLARE, acknowledgements.single().relayOrigin)
    }

    @Test
    fun cloudflareGroupMailboxRejectsUnexpectedDirectDelivery() = runBlocking {
        val transport = PartitionedOlmEnvelopeTransport(
            firebase = RecordingRelay(),
            cloudflare = RecordingRelay(inbox = listOf(directInbox("unexpected-direct"))),
            cloudflareDirectEnabled = false,
            cloudflareGroupEnabled = true,
        )

        val failure = runCatching { transport.readMyDeviceInbox("recipient-device") }.exceptionOrNull()
        assertTrue(failure is IllegalArgumentException)
    }

    @Test
    fun disabledDirectRouteKeepsEveryDeliveryOnFirebase() = runBlocking {
        val firebase = RecordingRelay()
        val cloudflare = RecordingRelay()
        val transport = PartitionedOlmEnvelopeTransport(firebase, cloudflare, cloudflareDirectEnabled = false)

        transport.upload(directDelivery(), "sender-device")
        transport.upload(groupDelivery(), "sender-device")

        assertEquals(listOf("direct-message", "group-message"), firebase.uploads.map { it.messageId })
        assertTrue(cloudflare.uploads.isEmpty())
        assertEquals(0, cloudflare.inboxReads)
        assertEquals(0, cloudflare.ackReads)
    }

    @Test
    fun inboxPollMergesLegacyFirebaseAndCloudflareDirectItemsWithCorrectRelayOrigins() = runBlocking {
        val firebase = RecordingRelay(
            inbox = listOf(directInbox("legacy-direct"), groupInbox("legacy-group")),
        )
        val cloudflare = RecordingRelay(inbox = listOf(directInbox("new-direct")))
        val transport = PartitionedOlmEnvelopeTransport(firebase, cloudflare, cloudflareDirectEnabled = true)

        val items = transport.readMyDeviceInbox("recipient-device")

        assertEquals(listOf("new-direct", "legacy-direct", "legacy-group"), items.map { it.deliveryId })
        assertEquals(
            listOf(OlmRelayOrigin.CLOUDFLARE, OlmRelayOrigin.FIREBASE, OlmRelayOrigin.FIREBASE),
            items.map { it.relayOrigin },
        )

        val legacy = items.first { it.deliveryId == "legacy-direct" }
        val group = items.first { it.deliveryId == "legacy-group" }
        val migrated = items.first { it.deliveryId == "new-direct" }
        transport.acknowledgeStoredDelivery("recipient-device", legacy)
        transport.removeFromMyDeviceInbox("recipient-device", legacy)
        transport.acknowledgeStoredDelivery("recipient-device", group)
        transport.removeFromMyDeviceInbox("recipient-device", group)
        transport.acknowledgeStoredDelivery("recipient-device", migrated)
        transport.removeFromMyDeviceInbox("recipient-device", migrated)

        assertEquals(listOf("legacy-direct", "legacy-group"), firebase.acknowledgementsCreated)
        assertEquals(listOf("legacy-direct", "legacy-group"), firebase.inboxDeletes)
        assertEquals(listOf("new-direct"), cloudflare.acknowledgementsCreated)
        assertEquals(listOf("new-direct"), cloudflare.inboxDeletes)
    }

    @Test
    fun exactDuplicateAcrossRelaysIsAcknowledgedAndRemovedFromBoth() = runBlocking {
        val duplicate = directInbox("same-delivery")
        val firebase = RecordingRelay(inbox = listOf(duplicate))
        val cloudflare = RecordingRelay(inbox = listOf(duplicate))
        val transport = PartitionedOlmEnvelopeTransport(firebase, cloudflare, cloudflareDirectEnabled = true)

        val item = transport.readMyDeviceInbox("recipient-device").single()
        assertEquals(OlmRelayOrigin.BOTH, item.relayOrigin)

        transport.acknowledgeStoredDelivery("recipient-device", item)
        transport.removeFromMyDeviceInbox("recipient-device", item)

        assertEquals(listOf("same-delivery"), firebase.acknowledgementsCreated)
        assertEquals(listOf("same-delivery"), cloudflare.acknowledgementsCreated)
        assertEquals(listOf("same-delivery"), firebase.inboxDeletes)
        assertEquals(listOf("same-delivery"), cloudflare.inboxDeletes)
    }

    @Test
    fun sameDeliveryIdWithDifferentCiphertextIsKeptAsAConflict() = runBlocking {
        val firebaseItem = directInbox("same-delivery")
        val cloudflareItem = firebaseItem.copy(envelope = "different-ciphertext")
        val transport = PartitionedOlmEnvelopeTransport(
            firebase = RecordingRelay(inbox = listOf(firebaseItem)),
            cloudflare = RecordingRelay(inbox = listOf(cloudflareItem)),
            cloudflareDirectEnabled = true,
        )

        val items = transport.readMyDeviceInbox("recipient-device")

        assertEquals(2, items.size)
        assertTrue(items.any { it.relayOrigin == OlmRelayOrigin.FIREBASE && it.envelope == firebaseItem.envelope })
        assertTrue(items.any { it.relayOrigin == OlmRelayOrigin.CLOUDFLARE && it.envelope == cloudflareItem.envelope })
    }

    @Test
    fun duplicateAcknowledgementsAreRemovedFromBothRelays() = runBlocking {
        val acknowledgement = deliveryAck("same-ack")
        val firebase = RecordingRelay(acks = listOf(acknowledgement))
        val cloudflare = RecordingRelay(acks = listOf(acknowledgement))
        val transport = PartitionedOlmEnvelopeTransport(firebase, cloudflare, cloudflareDirectEnabled = true)

        val result = transport.readMyDeliveryAcknowledgements("sender-device")
        assertEquals(1, result.size)
        assertEquals(OlmRelayOrigin.BOTH, result.single().relayOrigin)

        transport.removeMyDeliveryAcknowledgement("sender-device", result.single())

        assertEquals(listOf("same-ack"), firebase.ackDeletes)
        assertEquals(listOf("same-ack"), cloudflare.ackDeletes)
    }

    @Test
    fun cloudflareDirectMailboxRejectsUnexpectedGroupDelivery() = runBlocking {
        val transport = PartitionedOlmEnvelopeTransport(
            firebase = RecordingRelay(),
            cloudflare = RecordingRelay(inbox = listOf(groupInbox("unexpected-group"))),
            cloudflareDirectEnabled = true,
        )

        val failure = runCatching { transport.readMyDeviceInbox("recipient-device") }.exceptionOrNull()
        assertTrue(failure is IllegalArgumentException)
    }

    @Test
    fun enabledRelaysReadInboxAndAcknowledgementsConcurrently() = runBlocking {
        // Each pair must share one gate: it releases only after both relay calls start.
        val inboxReadGate = concurrentReadGate()
        val ackReadGate = concurrentReadGate()
        val firebase = RecordingRelay(
            inbox = listOf(directInbox("firebase-inbox")),
            acks = listOf(deliveryAck("firebase-ack")),
            beforeInboxRead = inboxReadGate,
            beforeAckRead = ackReadGate,
        )
        val cloudflare = RecordingRelay(
            inbox = listOf(directInbox("cloudflare-inbox")),
            acks = listOf(deliveryAck("cloudflare-ack")),
            beforeInboxRead = inboxReadGate,
            beforeAckRead = ackReadGate,
        )
        val transport = PartitionedOlmEnvelopeTransport(
            firebase = firebase,
            cloudflare = cloudflare,
            cloudflareDirectEnabled = true,
        )

        val inbox = withTimeout(2_000L) {
            transport.readMyDeviceInbox("recipient-device")
        }
        val acknowledgements = withTimeout(2_000L) {
            transport.readMyDeliveryAcknowledgements("sender-device")
        }

        assertEquals(listOf("cloudflare-inbox", "firebase-inbox"), inbox.map { it.deliveryId })
        assertEquals(listOf("cloudflare-ack", "firebase-ack"), acknowledgements.map { it.deliveryId })
        assertEquals(1, firebase.inboxReads)
        assertEquals(1, cloudflare.inboxReads)
        assertEquals(1, firebase.ackReads)
        assertEquals(1, cloudflare.ackReads)
    }

    private fun concurrentReadGate(): suspend () -> Unit {
        val bothReadersStarted = CompletableDeferred<Unit>()
        val startedCount = AtomicInteger()
        return {
            if (startedCount.incrementAndGet() == 2) {
                bothReadersStarted.complete(Unit)
            }
            withTimeout(1_000L) {
                bothReadersStarted.await()
            }
        }
    }

    private fun directDelivery() = QueuedOlmDeviceDelivery(
        messageId = "direct-message",
        deliveryId = "a".repeat(64),
        recipientUserId = "bob",
        recipientDeviceId = "recipient-device",
        ownerUserId = "alice",
        senderDeviceId = "sender-device",
        conversationId = "alice_bob",
        conversationPeerUserId = "bob",
        envelope = "ciphertext",
        status = OlmDeliveryStatus.IN_FLIGHT,
        attemptCount = 1,
        leaseUntilMillis = 10_000L,
    )

    private fun groupDelivery() = directDelivery().copy(
        messageId = "group-message",
        deliveryId = "b".repeat(64),
        groupId = "group-1",
        membershipEpoch = 3L,
        conversationId = "group-1",
        conversationPeerUserId = null,
    )

    private fun directInbox(id: String) = FirebaseOlmInboxItem(
        deliveryId = id,
        senderUid = "alice",
        senderDeviceId = "sender-device",
        messageId = "message-" + id,
        envelope = "ciphertext",
        conversationId = "alice_bob",
        conversationType = "direct",
        conversationPeerUserId = "bob",
    )

    private fun groupInbox(id: String) = FirebaseOlmInboxItem(
        deliveryId = id,
        senderUid = "alice",
        senderDeviceId = "sender-device",
        messageId = "message-" + id,
        envelope = "ciphertext",
        groupId = "group-1",
        membershipEpoch = 3L,
        conversationId = "group-1",
        conversationType = "group",
    )

    private fun deliveryAck(id: String) = OlmDeliveryAcknowledgement(
        deliveryId = id,
        recipientUserId = "bob",
        recipientDeviceId = "recipient-device",
        messageId = "message-" + id,
        senderUserId = "alice",
        senderDeviceId = "sender-device",
    )

    private class RecordingRelay(
        var inbox: List<FirebaseOlmInboxItem> = emptyList(),
        var acks: List<OlmDeliveryAcknowledgement> = emptyList(),
        private val beforeInboxRead: suspend () -> Unit = {},
        private val beforeAckRead: suspend () -> Unit = {},
        private val inboxFailure: Exception? = null,
        private val ackFailure: Exception? = null,
    ) : OlmEnvelopeRelayTransport {
        val uploads = mutableListOf<QueuedOlmDeviceDelivery>()
        val acknowledgementsCreated = mutableListOf<String>()
        val inboxDeletes = mutableListOf<String>()
        val ackDeletes = mutableListOf<String>()
        var inboxReads = 0
        var ackReads = 0

        override suspend fun upload(
            delivery: QueuedOlmDeviceDelivery,
            senderDeviceId: String,
        ): FirebaseOlmUploadResult {
            uploads += delivery
            return FirebaseOlmUploadResult.STORED
        }

        override suspend fun readMyDeviceInbox(deviceId: String): List<FirebaseOlmInboxItem> {
            inboxReads++
            beforeInboxRead()
            inboxFailure?.let { throw it }
            return inbox
        }

        override suspend fun acknowledgeStoredDelivery(deviceId: String, item: FirebaseOlmInboxItem) {
            acknowledgementsCreated += item.deliveryId
        }

        override suspend fun removeFromMyDeviceInbox(deviceId: String, deliveryId: String) {
            inboxDeletes += deliveryId
        }

        override suspend fun readMyDeliveryAcknowledgements(
            senderDeviceId: String,
        ): List<OlmDeliveryAcknowledgement> {
            ackReads++
            beforeAckRead()
            ackFailure?.let { throw it }
            return acks
        }

        override suspend fun removeMyDeliveryAcknowledgement(senderDeviceId: String, deliveryId: String) {
            ackDeletes += deliveryId
        }
    }
}
