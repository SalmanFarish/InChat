package com.example.inchat.crypto

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/** Ciphertext-only durable outbox row; no plaintext body or notification preview is stored. */
@Entity(
    tableName = "olm_device_deliveries",
    indices = [
        Index(value = ["status", "nextAttemptAtMillis", "leaseUntilMillis"]),
        Index(value = ["messageId"]),
        Index(value = ["ownerUserId", "senderDeviceId", "status", "nextAttemptAtMillis", "leaseUntilMillis"]),
        Index(value = ["ownerUserId", "senderDeviceId", "messageId", "recipientUserId", "recipientDeviceId"], unique = true),
        Index(value = ["ownerUserId", "senderDeviceId", "recipientUserId", "recipientDeviceId", "senderSequence", "status"]),
    ],
)
data class OlmDeviceDeliveryEntity(
    @PrimaryKey val deliveryId: String,
    val messageId: String,
    val recipientUserId: String,
    val recipientDeviceId: String,
    val ownerUserId: String?,
    val senderDeviceId: String?,
    val groupId: String?,
    val membershipEpoch: Long?,
    val conversationId: String?,
    val conversationPeerUserId: String?,
    val envelope: String,
    val status: String,
    val attemptCount: Int,
    val nextAttemptAtMillis: Long,
    val leaseUntilMillis: Long,
    val lastError: String?,
    @ColumnInfo(defaultValue = "0") val senderSequence: Long = 0L,
)

internal fun QueuedOlmDeviceDelivery.toEntity() = OlmDeviceDeliveryEntity(
    deliveryId = deliveryId,
    messageId = messageId,
    recipientUserId = recipientUserId,
    recipientDeviceId = recipientDeviceId,
    ownerUserId = ownerUserId,
    senderDeviceId = senderDeviceId,
    groupId = groupId,
    membershipEpoch = membershipEpoch,
    conversationId = conversationId,
    conversationPeerUserId = conversationPeerUserId,
    envelope = envelope,
    status = status.name,
    attemptCount = attemptCount,
    nextAttemptAtMillis = nextAttemptAtMillis,
    leaseUntilMillis = leaseUntilMillis,
    lastError = lastError,
    senderSequence = senderSequence,
)

internal fun OlmDeviceDeliveryEntity.toDelivery() = QueuedOlmDeviceDelivery(
    messageId = messageId,
    deliveryId = deliveryId,
    recipientUserId = recipientUserId,
    recipientDeviceId = recipientDeviceId,
    ownerUserId = ownerUserId,
    senderDeviceId = senderDeviceId,
    groupId = groupId,
    membershipEpoch = membershipEpoch,
    conversationId = conversationId,
    conversationPeerUserId = conversationPeerUserId,
    envelope = envelope,
    status = OlmDeliveryStatus.valueOf(status),
    attemptCount = attemptCount,
    nextAttemptAtMillis = nextAttemptAtMillis,
    leaseUntilMillis = leaseUntilMillis,
    lastError = lastError,
    senderSequence = senderSequence,
)
