package com.example.inchat.crypto

import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

/**
 * Phased encrypted relay migration: direct messages may use Cloudflare while
 * group deliveries can be migrated independently. Both inboxes are polled during
 * the transition so old Firebase deliveries are drained from their original relay.
 */
internal class PartitionedOlmEnvelopeTransport(
    private val firebase: OlmEnvelopeRelayTransport,
    private val cloudflare: OlmEnvelopeRelayTransport,
    private val cloudflareDirectEnabled: Boolean,
    private val cloudflareGroupEnabled: Boolean = false,
) : OlmEnvelopeRelayTransport {

    override suspend fun upload(
        delivery: QueuedOlmDeviceDelivery,
        senderDeviceId: String,
    ): FirebaseOlmUploadResult {
        val isDirect = delivery.groupId == null &&
            delivery.membershipEpoch == null &&
            delivery.conversationPeerUserId != null &&
            delivery.conversationId != null
        val isGroup = delivery.groupId != null &&
            delivery.membershipEpoch != null &&
            delivery.conversationId == delivery.groupId &&
            delivery.conversationPeerUserId == null
        val useCloudflare = (cloudflareDirectEnabled && isDirect) ||
            (cloudflareGroupEnabled && isGroup)
        return if (useCloudflare) {
            cloudflare.upload(delivery, senderDeviceId)
        } else {
            firebase.upload(delivery, senderDeviceId)
        }
    }

    override suspend fun readMyDeviceInbox(deviceId: String): List<FirebaseOlmInboxItem> =
        coroutineScope {
            // The legacy and migrated mailboxes are independent network reads.
            // Start both before awaiting either so latency is bounded by the
            // slower relay rather than the sum of their round trips.
            val firebaseRead = async {
                captureRelayRead {
                    firebase.readMyDeviceInbox(deviceId)
                        .map { it.copy(relayOrigin = OlmRelayOrigin.FIREBASE) }
                }
            }
            if (!cloudflareDirectEnabled && !cloudflareGroupEnabled) {
                return@coroutineScope firebaseRead.await().getOrThrow()
            }

            val cloudflareRead = async {
                captureRelayRead {
                    cloudflare.readMyDeviceInbox(deviceId)
                }
            }
            val cloudflareResult = cloudflareRead.await().fold(
                onSuccess = { items ->
                    // Scope validation stays outside transport failure capture.
                    Result.success(items.map { item ->
                        val isDirect = item.conversationType == "direct" &&
                            item.groupId == null && item.membershipEpoch == null &&
                            item.conversationPeerUserId != null
                        val isGroup = item.conversationType == "group" &&
                            item.groupId != null && item.membershipEpoch != null &&
                            item.conversationId == item.groupId && item.conversationPeerUserId == null
                        require((cloudflareDirectEnabled && isDirect) || (cloudflareGroupEnabled && isGroup)) {
                            "Cloudflare mailbox returned a delivery outside its enabled conversation scope."
                        }
                        item.copy(relayOrigin = OlmRelayOrigin.CLOUDFLARE)
                    })
                },
                onFailure = { Result.failure(it) },
            )
            mergeSuccessfulRelayReads(
                firebaseResult = firebaseRead.await(),
                cloudflareResult = cloudflareResult,
                readName = "inbox",
                emptyValue = emptyList(),
                merge = ::mergeInboxItems,
            )
        }

    override suspend fun acknowledgeStoredDelivery(deviceId: String, item: FirebaseOlmInboxItem) {
        when (item.relayOrigin) {
            OlmRelayOrigin.FIREBASE -> firebase.acknowledgeStoredDelivery(deviceId, item)
            OlmRelayOrigin.CLOUDFLARE -> cloudflare.acknowledgeStoredDelivery(deviceId, item)
            OlmRelayOrigin.BOTH -> {
                firebase.acknowledgeStoredDelivery(deviceId, item)
                cloudflare.acknowledgeStoredDelivery(deviceId, item)
            }
        }
    }

    override suspend fun removeFromMyDeviceInbox(deviceId: String, deliveryId: String) {
        firebase.removeFromMyDeviceInbox(deviceId, deliveryId)
        if (cloudflareDirectEnabled || cloudflareGroupEnabled) cloudflare.removeFromMyDeviceInbox(deviceId, deliveryId)
    }

    override suspend fun removeFromMyDeviceInbox(deviceId: String, item: FirebaseOlmInboxItem) {
        when (item.relayOrigin) {
            OlmRelayOrigin.FIREBASE -> firebase.removeFromMyDeviceInbox(deviceId, item)
            OlmRelayOrigin.CLOUDFLARE -> cloudflare.removeFromMyDeviceInbox(deviceId, item)
            OlmRelayOrigin.BOTH -> {
                firebase.removeFromMyDeviceInbox(deviceId, item)
                cloudflare.removeFromMyDeviceInbox(deviceId, item)
            }
        }
    }

    override suspend fun readMyDeliveryAcknowledgements(
        senderDeviceId: String,
    ): List<OlmDeliveryAcknowledgement> = coroutineScope {
        // ACK polling has the same dual-relay shape as inbox polling. Do not let
        // one relay's HTTP/Firebase latency postpone discovery of ACKs on the other.
        val firebaseRead = async {
            captureRelayRead {
                firebase.readMyDeliveryAcknowledgements(senderDeviceId)
                    .map { it.copy(relayOrigin = OlmRelayOrigin.FIREBASE) }
            }
        }
        if (!cloudflareDirectEnabled && !cloudflareGroupEnabled) {
            return@coroutineScope firebaseRead.await().getOrThrow()
        }
        val cloudflareRead = async {
            captureRelayRead {
                cloudflare.readMyDeliveryAcknowledgements(senderDeviceId)
                    .map { it.copy(relayOrigin = OlmRelayOrigin.CLOUDFLARE) }
            }
        }
        mergeSuccessfulRelayReads(
            firebaseResult = firebaseRead.await(),
            cloudflareResult = cloudflareRead.await(),
            readName = "acknowledgement",
            emptyValue = emptyList(),
            merge = ::mergeAcknowledgements,
        )
    }

    override suspend fun removeMyDeliveryAcknowledgement(senderDeviceId: String, deliveryId: String) {
        firebase.removeMyDeliveryAcknowledgement(senderDeviceId, deliveryId)
        if (cloudflareDirectEnabled || cloudflareGroupEnabled) {
            cloudflare.removeMyDeliveryAcknowledgement(senderDeviceId, deliveryId)
        }
    }

    override suspend fun removeMyDeliveryAcknowledgement(
        senderDeviceId: String,
        acknowledgement: OlmDeliveryAcknowledgement,
    ) {
        when (acknowledgement.relayOrigin) {
            OlmRelayOrigin.FIREBASE ->
                firebase.removeMyDeliveryAcknowledgement(senderDeviceId, acknowledgement.deliveryId)
            OlmRelayOrigin.CLOUDFLARE ->
                cloudflare.removeMyDeliveryAcknowledgement(senderDeviceId, acknowledgement.deliveryId)
            OlmRelayOrigin.BOTH -> {
                firebase.removeMyDeliveryAcknowledgement(senderDeviceId, acknowledgement.deliveryId)
                cloudflare.removeMyDeliveryAcknowledgement(senderDeviceId, acknowledgement.deliveryId)
            }
        }
    }

    /**
     * During migration, a failure in one relay must not block messages already
     * available on the other. The sender's durable outbox and next recovery
     * pass handle the failed side.
     */
    private suspend fun <T> captureRelayRead(read: suspend () -> T): Result<T> = try {
        Result.success(read())
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (failure: Exception) {
        Result.failure(failure)
    }

    private fun <T, R> mergeSuccessfulRelayReads(
        firebaseResult: Result<T>,
        cloudflareResult: Result<T>,
        readName: String,
        emptyValue: T,
        merge: (T, T) -> R,
    ): R {
        val firebaseValue = firebaseResult.getOrNull()
        val cloudflareValue = cloudflareResult.getOrNull()
        if (firebaseValue != null && cloudflareValue != null) {
            return merge(firebaseValue, cloudflareValue)
        }
        if (firebaseValue == null && cloudflareValue == null) {
            val failure = requireNotNull(firebaseResult.exceptionOrNull())
            cloudflareResult.exceptionOrNull()?.takeIf { it !== failure }?.let(failure::addSuppressed)
            throw failure
        }
        if (firebaseValue == null) {
            logPartialReadFailure("Firebase", readName, firebaseResult.exceptionOrNull())
            return merge(emptyValue, requireNotNull(cloudflareValue))
        }
        logPartialReadFailure("Cloudflare", readName, cloudflareResult.exceptionOrNull())
        return merge(firebaseValue, emptyValue)
    }

    private fun logPartialReadFailure(relay: String, readName: String, failure: Throwable?) {
        runCatching {
            Log.w(
                "PartitionedOlmTransport",
                "Encrypted " + readName + " read failed on " + relay +
                    "; using the available relay for this pass. The next recovery pass retries it. " +
                    (failure?.javaClass?.simpleName ?: "unknown"),
            )
        }
    }

    private fun mergeInboxItems(
        firebaseItems: List<FirebaseOlmInboxItem>,
        cloudflareItems: List<FirebaseOlmInboxItem>,
    ): List<FirebaseOlmInboxItem> {
        val firebaseById = firebaseItems.associateBy(FirebaseOlmInboxItem::deliveryId)
        val cloudflareById = cloudflareItems.associateBy(FirebaseOlmInboxItem::deliveryId)
        val cloudflareIds = cloudflareById.keys
        val conflictingIds = cloudflareIds.filterTo(mutableSetOf()) { id ->
            val firebaseItem = firebaseById[id] ?: return@filterTo false
            val cloudflareItem = cloudflareById.getValue(id)
            firebaseItem.copy(relayOrigin = OlmRelayOrigin.FIREBASE) !=
                cloudflareItem.copy(relayOrigin = OlmRelayOrigin.FIREBASE)
        }

        val merged = buildList {
            // Collapse exact duplicates, but keep conflicting same-ID ciphertexts
            // visible so the inbound receipt ledger can reject the collision.
            cloudflareItems.forEach { cloudflareItem ->
                val firebaseItem = firebaseById[cloudflareItem.deliveryId]
                if (firebaseItem != null && cloudflareItem.deliveryId !in conflictingIds) {
                    add(cloudflareItem.copy(relayOrigin = OlmRelayOrigin.BOTH))
                } else {
                    add(cloudflareItem)
                }
            }
            firebaseItems.forEach { firebaseItem ->
                if (firebaseItem.deliveryId !in cloudflareIds || firebaseItem.deliveryId in conflictingIds) {
                    add(firebaseItem)
                }
            }
        }

        // A sender-device ratchet can have deliveries on both relays during
        // migration. Sort across the combined set, not just within each relay.
        // Legacy rows predate the monotonic sequence and must drain first.
        return merged.groupBy { it.senderUid to it.senderDeviceId }.values.flatMap { stream ->
            stream.filter { it.senderSequence <= 0L } +
                stream.filter { it.senderSequence > 0L }.sortedBy { it.senderSequence }
        }
    }

    private fun mergeAcknowledgements(
        firebaseAcks: List<OlmDeliveryAcknowledgement>,
        cloudflareAcks: List<OlmDeliveryAcknowledgement>,
    ): List<OlmDeliveryAcknowledgement> {
        val firebaseById = firebaseAcks.associateBy(OlmDeliveryAcknowledgement::deliveryId)
        val cloudflareById = cloudflareAcks.associateBy(OlmDeliveryAcknowledgement::deliveryId)
        return buildList {
            (firebaseById.keys + cloudflareById.keys).sorted().forEach { id ->
                val firebaseAck = firebaseById[id]
                val cloudflareAck = cloudflareById[id]
                when {
                    firebaseAck == null -> add(requireNotNull(cloudflareAck))
                    cloudflareAck == null -> add(firebaseAck)
                    firebaseAck.copy(relayOrigin = OlmRelayOrigin.FIREBASE) ==
                        cloudflareAck.copy(relayOrigin = OlmRelayOrigin.FIREBASE) ->
                        add(firebaseAck.copy(relayOrigin = OlmRelayOrigin.BOTH))
                    else -> {
                        add(firebaseAck)
                        add(cloudflareAck)
                    }
                }
            }
        }
    }
}
