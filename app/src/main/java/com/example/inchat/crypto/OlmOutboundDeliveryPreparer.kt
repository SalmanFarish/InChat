package com.example.inchat.crypto

import android.util.Log

/** A first encrypted message plus the Olm session that was created for its target device. */
internal data class PreparedOlmDelivery(
    val recipientUserId: String,
    val recipientDeviceId: String,
    val sessionId: String,
    val envelope: String,
)

/**
 * Coordinates the first outbound Olm message to one device.
 *
 * It uses a small, deterministic sample of the signed public directory, atomically
 * claims an available OTK, and uses the signed reusable fallback key when the
 * bounded sample is unavailable. No plaintext or private key is written to Firebase.
 *
 * This prepares one authenticated per-device ciphertext envelope. The live
 * direct-message coordinator commits the complete prepared fan-out to the
 * durable Room outbox; this class itself never transmits application messages.
 */
/**
 * Keep secure first-message setup bounded. Each claim is a server round trip;
 * after one deterministic claim attempt, use the signed reusable fallback key
 * when that one-time key has already been consumed. This avoids multiplying
 * serial Firebase claim latency across every device in the fan-out.
 */
internal const val MAX_ONE_TIME_PREKEY_CLAIM_ATTEMPTS = 1

internal fun selectOneTimePrekeyClaimCandidates(
    oneTimeKeys: List<SignedOlmPreKey>,
    senderUserId: String,
    messageId: String,
    recipientDeviceId: String,
): List<SignedOlmPreKey> {
    if (oneTimeKeys.isEmpty()) return emptyList()
    val seed = "$senderUserId|$messageId|$recipientDeviceId".hashCode()
    val startIndex = (seed and Int.MAX_VALUE) % oneTimeKeys.size
    val count = minOf(MAX_ONE_TIME_PREKEY_CLAIM_ATTEMPTS, oneTimeKeys.size)
    return List(count) { offset ->
        oneTimeKeys[(startIndex + offset) % oneTimeKeys.size]
    }
}

internal fun interface OlmFirstMessagePreparer {
    suspend fun prepareFirstMessage(
        payload: OlmAuthenticatedMessagePayload,
        remoteDevice: PublicDeviceKeyBundle,
    ): PreparedOlmDelivery
}

/**
 * Server-authorized context for consuming a public one-time prekey. The claim
 * remains globally unique per device/key, while Firebase rules ensure the
 * claimant and key owner currently share this direct chat or group.
 */
internal data class OlmPreKeyClaimScope(
    val conversationType: String,
    val conversationId: String,
    val conversationPeerUserId: String? = null,
    val membershipEpoch: Long? = null,
) {
    fun toClaimRecord(claimantUid: String): Map<String, Any> {
        require(USER_ID_PATTERN.matches(claimantUid)) {
            "Prekey claim account has an invalid user ID"
        }
        return when (conversationType) {
            "direct" -> {
                val peerUid = requireNotNull(conversationPeerUserId) {
                    "Direct prekey claim is missing its conversation peer"
                }
                require(USER_ID_PATTERN.matches(peerUid) && peerUid != claimantUid) {
                    "Direct prekey claim peer is invalid"
                }
                require(
                    conversationId == OlmAuthenticatedMessagePayloadCodec.directConversationId(
                        claimantUid,
                        peerUid,
                    ) && membershipEpoch == null
                ) {
                    "Direct prekey claim scope does not match its participants"
                }
                mapOf(
                    "claimantUid" to claimantUid,
                    "claimed" to true,
                    "conversationType" to conversationType,
                    "conversationId" to conversationId,
                    "conversationPeerUserId" to peerUid,
                )
            }
            "group" -> {
                require(
                    GROUP_ID_PATTERN.matches(conversationId) &&
                        conversationPeerUserId == null &&
                        membershipEpoch != null &&
                        membershipEpoch > 0L
                ) {
                    "Group prekey claim scope is invalid"
                }
                mapOf(
                    "claimantUid" to claimantUid,
                    "claimed" to true,
                    "conversationType" to conversationType,
                    "conversationId" to conversationId,
                    "membershipEpoch" to requireNotNull(membershipEpoch),
                )
            }
            else -> error("Unsupported prekey claim conversation type")
        }
    }

    companion object {
        fun direct(conversationId: String, peerUserId: String) = OlmPreKeyClaimScope(
            conversationType = "direct",
            conversationId = conversationId,
            conversationPeerUserId = peerUserId,
        )

        fun group(groupId: String, membershipEpoch: Long) = OlmPreKeyClaimScope(
            conversationType = "group",
            conversationId = groupId,
            membershipEpoch = membershipEpoch,
        )

        private val USER_ID_PATTERN = Regex("[A-Za-z0-9_-]{1,128}")
        private val GROUP_ID_PATTERN = Regex("[A-Za-z0-9_-]{1,128}")
    }
}

/** Narrow key-directory contract needed to prepare a first Olm message. */
internal interface OlmOutboundKeyDirectory {
    val authenticatedUserId: String
    suspend fun getUserDevices(uid: String): List<PublicDeviceKeyBundle>
    suspend fun claimOneTimePreKey(
        targetUid: String,
        deviceId: String,
        keyId: String,
        publishedOneTimeKeys: List<SignedOlmPreKey>,
        scope: OlmPreKeyClaimScope,
    ): Boolean
}

/** Native session operations required by the first-message preparer. */
internal interface OlmOutboundSessionRepository {
    val localDeviceId: String

    /** Legacy/group lookup; direct messaging uses the relay-confirmed lookup below. */
    fun findEstablishedOutboundSession(remoteDevice: PublicDeviceKeyBundle): String? = null

    /** Must match both the verified peer identity and the active mailbox FIFO. */
    fun findRelayConfirmedOutboundSession(
        remoteDevice: PublicDeviceKeyBundle,
        relayOrigin: OlmRelayOrigin,
    ): String? = findEstablishedOutboundSession(remoteDevice)

    fun createOutboundSession(remoteDevice: PublicDeviceKeyBundle, remotePreKey: SignedOlmPreKey): String
    fun encryptAuthenticatedEnvelope(sessionId: String, payload: OlmAuthenticatedMessagePayload): String
}

internal class OlmOutboundDeliveryPreparer(
    private val directory: OlmOutboundKeyDirectory,
    private val sessions: OlmOutboundSessionRepository,
    private val trustVerifier: OlmDeviceTrustVerifier,
    private val expectedRelayOrigin: OlmRelayOrigin = OlmRelayOrigin.FIREBASE,
) : OlmFirstMessagePreparer {
    /** Prepare an initial prekey envelope for exactly one target device. */
    override suspend fun prepareFirstMessage(
        payload: OlmAuthenticatedMessagePayload,
        remoteDevice: PublicDeviceKeyBundle,
    ): PreparedOlmDelivery {
        require(USER_ID_PATTERN.matches(payload.recipientUserId)) { "Recipient user ID has an invalid format" }
        require(DEVICE_ID_PATTERN.matches(payload.recipientDeviceId)) { "Recipient device ID has an invalid format" }
        require(payload.senderDeviceId == sessions.localDeviceId) {
            "Authenticated payload sender device does not match this installation"
        }
        require(payload.senderUserId == directory.authenticatedUserId) {
            "Authenticated payload sender account does not match the signed-in account"
        }
        // Validate the complete versioned payload before claiming a one-time key.
        OlmAuthenticatedMessagePayloadCodec.encode(payload)

        val recipientUserId = payload.recipientUserId
        val recipientDeviceId = payload.recipientDeviceId
        require(remoteDevice.deviceId == recipientDeviceId) {
            "Supplied recipient device does not match the authenticated target"
        }
        // Re-check the exact bundle just fetched from Firebase. The coordinator's
        // earlier trust check is not sufficient by itself because the directory
        // could change between planning and prekey preparation.
        check(
            trustVerifier.isTrustedForMessaging(
                peerUserId = recipientUserId,
                peerDeviceId = recipientDeviceId,
                peerEd25519IdentityKey = remoteDevice.ed25519IdentityKey,
            )
        ) {
            "Recipient device identity changed. Encrypted delivery is blocked to protect this conversation"
        }

        // A direct session is reusable only after the recipient's durable
        // ciphertext-receipt ACK has been reconciled and the session is bound to
        // the same relay FIFO. Unmarked legacy sessions take one fresh handshake;
        // they are never silently moved between independently ordered mailboxes.
        val prepareStartedAtNanos = System.nanoTime()
        val establishedSessionId = sessions.findRelayConfirmedOutboundSession(
            remoteDevice = remoteDevice,
            relayOrigin = expectedRelayOrigin,
        )
        var claimAttempts = 0
        var usedFallback = false
        val sessionId = establishedSessionId ?: run {
            val claimScope = OlmPreKeyClaimScope.direct(
                conversationId = payload.conversationId,
                peerUserId = payload.conversationPeerUserId,
            )
            val candidates = selectOneTimePrekeyClaimCandidates(
                oneTimeKeys = remoteDevice.oneTimeKeys,
                senderUserId = payload.senderUserId,
                messageId = payload.messageId,
                recipientDeviceId = recipientDeviceId,
            )
            var claimedPreKey: SignedOlmPreKey? = null
            for (candidate in candidates) {
                claimAttempts++
                if (directory.claimOneTimePreKey(
                        targetUid = recipientUserId,
                        deviceId = recipientDeviceId,
                        keyId = candidate.keyId,
                        // Reuse the already signature-verified directory snapshot.
                        // The old implementation fetched this same key list again
                        // for every candidate claim.
                        publishedOneTimeKeys = remoteDevice.oneTimeKeys,
                        scope = claimScope,
                    )) {
                    claimedPreKey = candidate
                    break
                }
            }

            // Do not scan all 20 OTKs over the network. If this message's small,
            // deterministic sample is already claimed, the signed fallback is the
            // intended reusable prekey path and avoids serial claim latency.
            usedFallback = claimedPreKey == null
            val selectedPreKey = claimedPreKey ?: requireNotNull(remoteDevice.fallbackKey) {
                "Recipient device has no signed fallback prekey"
            }
            sessions.createOutboundSession(remoteDevice, selectedPreKey)
        }
        require(payload.recipientDeviceId == remoteDevice.deviceId) {
            "Authenticated payload recipient device does not match the selected device"
        }
        val envelope = sessions.encryptAuthenticatedEnvelope(
            sessionId = sessionId,
            payload = payload,
        )
        val prepareDurationMs =
            ((System.nanoTime() - prepareStartedAtNanos) / 1_000_000L).coerceAtLeast(0L)
        runCatching {
            Log.i(
                "OlmOutboundDelivery",
                "[Timing] prepareTarget device=$recipientDeviceId, " +
                    "reusedRelayConfirmedSession=${establishedSessionId != null}, " +
                    "claimAttempts=$claimAttempts, usedFallback=$usedFallback, " +
                    "durationMs=$prepareDurationMs",
            )
        }
        return PreparedOlmDelivery(
            recipientUserId = recipientUserId,
            recipientDeviceId = remoteDevice.deviceId,
            sessionId = sessionId,
            envelope = envelope,
        )
    }

    private companion object {
        val USER_ID_PATTERN = Regex("[A-Za-z0-9_-]{1,128}")
        val DEVICE_ID_PATTERN = Regex("[A-Za-z0-9_-]{1,64}")
    }
}
