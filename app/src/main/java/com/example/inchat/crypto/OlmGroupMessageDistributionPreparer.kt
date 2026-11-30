package com.example.inchat.crypto

import com.example.inchat.data.model.GroupCryptoMembershipSnapshot
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.withPermit

/** Olm operation required to wrap a Megolm ciphertext for one pinned device identity. */
internal interface OlmGroupMessageOutboundSessionRepository : OlmOutboundSessionRepository {
    fun encryptGroupMessageEnvelope(
        sessionId: String,
        payload: OlmGroupMessagePayload,
    ): String
}

internal data class PreparedOlmGroupMessageDelivery(
    val recipientUserId: String,
    val recipientDeviceId: String,
    val sessionId: String,
    /** Authenticated Olm envelope; the Megolm ciphertext remains opaque to the relay. */
    val envelope: String,
)

internal data class PreparedOlmGroupMessageDistribution(
    val messageId: String,
    val groupId: String,
    val membershipEpoch: Long,
    val megolmSessionId: String,
    val deliveries: List<PreparedOlmGroupMessageDelivery>,
    val skippedUntrustedDeviceCount: Int,
)

/**
 * Produces a per-device Olm fan-out for one already-encrypted Megolm message.
 *
 * This is preparation only: a durable outbox must persist every delivery before
 * network submission, and the caller must re-check membership epoch before
 * treating the group send as complete.
 */
internal fun interface OlmGroupMessageDistributionPreparing {
    suspend fun prepare(
        membership: GroupCryptoMembershipSnapshot,
        messageId: String,
        encryptedMessage: EncryptedMegolmMessage,
        sentAtMillis: Long,
        expectedTargetDevices: Set<Pair<String, String>>?,
    ): PreparedOlmGroupMessageDistribution
}

/**
 * Convenience overload for non-roster-pinned preparation call sites. Send
 * coordinators that have a durable key-readiness token must use the explicit
 * expected-target overload instead.
 */
internal suspend fun OlmGroupMessageDistributionPreparing.prepare(
    membership: GroupCryptoMembershipSnapshot,
    messageId: String,
    encryptedMessage: EncryptedMegolmMessage,
    sentAtMillis: Long,
): PreparedOlmGroupMessageDistribution =
    prepare(membership, messageId, encryptedMessage, sentAtMillis, null)

internal class OlmGroupMessageDistributionPreparer(
    private val directory: OlmOutboundKeyDirectory,
    private val sessions: OlmGroupMessageOutboundSessionRepository,
    private val trustVerifier: OlmDeviceTrustVerifier,
) : OlmGroupMessageDistributionPreparing {

    private data class ResolvedPlan(
        val senderUserId: String,
        val senderDeviceId: String,
        val plan: OlmGroupKeyDeliveryPlan,
    )

    /**
     * Read-only preview of the exact device set that would receive a group
     * message. It does not claim prekeys or create Olm sessions.
     */
    suspend fun currentTrustedTargetDevices(
        membership: GroupCryptoMembershipSnapshot,
    ): Set<Pair<String, String>> = resolvePlan(membership).plan.targets
        .mapTo(linkedSetOf()) { target -> target.userId to target.device.deviceId }

    override suspend fun prepare(
        membership: GroupCryptoMembershipSnapshot,
        messageId: String,
        encryptedMessage: EncryptedMegolmMessage,
        sentAtMillis: Long,
        expectedTargetDevices: Set<Pair<String, String>>?,
    ): PreparedOlmGroupMessageDistribution {
        require(membership.isValid()) { "Authoritative group membership snapshot is invalid" }
        require(messageId.matches(MESSAGE_ID)) { "Group message ID is invalid" }
        require(sentAtMillis >= 0L) { "Group message timestamp is invalid" }
        val resolved = resolvePlan(membership)
        val plannedTargets = resolved.plan.targets.mapTo(linkedSetOf()) {
            it.userId to it.device.deviceId
        }
        if (expectedTargetDevices != null) {
            require(expectedTargetDevices.isNotEmpty() && plannedTargets == expectedTargetDevices) {
                "Trusted group devices changed before encrypted envelope preparation"
            }
        }
        // Prepare independent device fan-out concurrently with a small bound.
        // OlmSessionRepository still serializes native ratchet state transitions;
        // only the per-device network/prekey waits overlap.
        val preparationPermits = kotlinx.coroutines.sync.Semaphore(MAX_CONCURRENT_DEVICE_PREPARATIONS)
        val deliveries = coroutineScope {
            resolved.plan.targets.map { target ->
                async {
                    preparationPermits.withPermit {
            check(
                trustVerifier.isTrustedForMessaging(
                    peerUserId = target.userId,
                    peerDeviceId = target.device.deviceId,
                    peerEd25519IdentityKey = target.device.ed25519IdentityKey,
                )
            ) { "Recipient device identity changed before group-message preparation" }
            require(target.device.oneTimeKeys.size <= MAX_ONE_TIME_KEYS) {
                "Recipient device publishes too many one-time prekeys"
            }

            // Reuse only a session confirmed by a message from this exact pinned
            // device identity. Otherwise atomically claim a fresh prekey per device.
            val establishedSessionId = sessions.findEstablishedOutboundSession(target.device)
            val sessionId = establishedSessionId ?: run {
                var claimedPreKey: SignedOlmPreKey? = null
                for (candidate in target.device.oneTimeKeys) {
                    if (
                        directory.claimOneTimePreKey(
                            targetUid = target.userId,
                            deviceId = target.device.deviceId,
                            keyId = candidate.keyId,
                            publishedOneTimeKeys = target.device.oneTimeKeys,
                            scope = OlmPreKeyClaimScope.group(
                                groupId = membership.groupId,
                                membershipEpoch = membership.epoch,
                            ),
                        )
                    ) {
                        claimedPreKey = candidate
                        break
                    }
                }
                val selectedPreKey = claimedPreKey ?: requireNotNull(target.device.fallbackKey) {
                    "Recipient device has no signed fallback prekey"
                }
                sessions.createOutboundSession(
                    remoteDevice = target.device,
                    remotePreKey = selectedPreKey,
                )
            }
            val payload = OlmGroupMessagePayload(
                messageId = messageId,
                groupId = membership.groupId,
                membershipEpoch = membership.epoch,
                senderUserId = resolved.senderUserId,
                senderDeviceId = resolved.senderDeviceId,
                recipientUserId = target.userId,
                recipientDeviceId = target.device.deviceId,
                megolmSessionId = encryptedMessage.sessionId,
                messageIndex = encryptedMessage.messageIndex,
                ciphertext = java.util.Base64.getUrlEncoder().withoutPadding()
                    .encodeToString(encryptedMessage.ciphertext),
                sentAtMillis = sentAtMillis,
            )
            OlmGroupMessagePayloadCodec.requireCurrentMembers(payload, membership.memberUserIds)
            val envelope = sessions.encryptGroupMessageEnvelope(sessionId, payload)
            PreparedOlmGroupMessageDelivery(
                recipientUserId = target.userId,
                recipientDeviceId = target.device.deviceId,
                sessionId = sessionId,
                envelope = envelope,
            )
                    }
                }
            }.awaitAll()
        }

        return PreparedOlmGroupMessageDistribution(
            messageId = messageId,
            groupId = membership.groupId,
            membershipEpoch = membership.epoch,
            megolmSessionId = encryptedMessage.sessionId,
            deliveries = deliveries,
            skippedUntrustedDeviceCount = resolved.plan.skippedUntrustedDeviceCount,
        )
    }

    private suspend fun resolvePlan(
        membership: GroupCryptoMembershipSnapshot,
    ): ResolvedPlan {
        require(membership.isValid()) { "Authoritative group membership snapshot is invalid" }
        val senderUserId = directory.authenticatedUserId
        val senderDeviceId = sessions.localDeviceId
        require(senderUserId in membership.memberUserIds) {
            "Authenticated sender is not a current group member"
        }

        val otherMembers = membership.memberUserIds - senderUserId
        // Fetch local companion-device bundles at the same time as member bundles
        // instead of paying a second sequential Firebase directory request.
        val directoryUsers = (otherMembers + senderUserId).sorted()
        val devicesByUser = coroutineScope {
            directoryUsers.map { uid ->
                async { uid to directory.getUserDevices(uid) }
            }.awaitAll().toMap()
        }
        val recipientDevices = devicesByUser.filterKeys { it != senderUserId }
        val senderDevices = requireNotNull(devicesByUser[senderUserId])
        val plan = OlmGroupSessionKeyDistributionPlanner.plan(
            senderUserId = senderUserId,
            senderDeviceId = senderDeviceId,
            currentMemberUserIds = membership.memberUserIds,
            recipientDevicesByUser = recipientDevices,
            senderDevices = senderDevices,
            trustVerifier = trustVerifier,
        )
        return ResolvedPlan(senderUserId, senderDeviceId, plan)
    }

    private companion object {
        const val MAX_ONE_TIME_KEYS = 20
        const val MAX_CONCURRENT_DEVICE_PREPARATIONS = 8
        val MESSAGE_ID = Regex("[A-Za-z0-9_-]{1,128}")
    }
}
