package com.example.inchat.crypto

import androidx.room.Entity

/** Monotonic Olm ciphertext order for one sender-device/recipient-device pair. */
@Entity(
    tableName = "olm_delivery_sequences",
    primaryKeys = ["ownerUserId", "senderDeviceId", "recipientUserId", "recipientDeviceId"],
)
data class OlmDeliverySequenceEntity(
    val ownerUserId: String,
    val senderDeviceId: String,
    val recipientUserId: String,
    val recipientDeviceId: String,
    /** Next sequence is retained even when its outbox row is acknowledged and deleted. */
    val nextSequence: Long,
)
