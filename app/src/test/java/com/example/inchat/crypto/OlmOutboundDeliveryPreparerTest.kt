package com.example.inchat.crypto

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class OlmOutboundDeliveryPreparerTest {
    @Test
    fun establishedSessionIsReusedWithoutClaimingAnotherOneTimePrekey() = runBlocking {
        val recipient = bundle("bob-phone")
        val directory = FakeDirectory()
        val sessions = FakeSessions("alice-phone", "confirmed-olm-session")
        val preparer = OlmOutboundDeliveryPreparer(
            directory = directory,
            sessions = sessions,
            trustVerifier = OlmDeviceTrustVerifier { _, _, _ -> true },
        )

        val prepared = preparer.prepareFirstMessage(payload(recipient.deviceId), recipient)

        assertEquals("confirmed-olm-session", prepared.sessionId)
        assertEquals(0, directory.claims)
        assertEquals(0, sessions.createdSessions)
        assertEquals(1, sessions.encryptedMessages)
    }

    @Test
    fun legacyEstablishedSessionIsNotReusedWithoutRelayConfirmation() = runBlocking {
        val recipient = bundle("bob-phone")
        val directory = FakeDirectory()
        val sessions = FakeSessions(
            localDeviceId = "alice-phone",
            establishedSessionId = "legacy-unconfirmed-session",
            relayConfirmedSessionId = null,
        )
        val preparer = OlmOutboundDeliveryPreparer(
            directory = directory,
            sessions = sessions,
            trustVerifier = OlmDeviceTrustVerifier { _, _, _ -> true },
        )

        val prepared = preparer.prepareFirstMessage(payload(recipient.deviceId), recipient)

        assertEquals("new-olm-session", prepared.sessionId)
        assertEquals(1, directory.claims)
        assertEquals(1, sessions.createdSessions)
        assertEquals(1, sessions.encryptedMessages)
    }

    @Test
    fun unestablishedSessionCreatesFreshPrekeyHandshakeForEachMessage() = runBlocking {
        val recipient = bundle("bob-phone")
        val directory = FakeDirectory()
        val sessions = FakeSessions("alice-phone", null)
        val preparer = OlmOutboundDeliveryPreparer(
            directory = directory,
            sessions = sessions,
            trustVerifier = OlmDeviceTrustVerifier { _, _, _ -> true },
        )

        val prepared = preparer.prepareFirstMessage(payload(recipient.deviceId), recipient)

        assertEquals("new-olm-session", prepared.sessionId)
        assertEquals(1, directory.claims)
        assertEquals(1, sessions.createdSessions)
        assertEquals(1, sessions.encryptedMessages)
    }

    @Test
    fun oneTimePrekeyCandidateSelectionIsDeterministicAndBounded() {
        val recipient = bundle("bob-phone", oneTimeKeyCount = 20)
        val first = selectOneTimePrekeyClaimCandidates(
            oneTimeKeys = recipient.oneTimeKeys,
            senderUserId = "alice",
            messageId = "message-1",
            recipientDeviceId = recipient.deviceId,
        )
        val repeated = selectOneTimePrekeyClaimCandidates(
            oneTimeKeys = recipient.oneTimeKeys,
            senderUserId = "alice",
            messageId = "message-1",
            recipientDeviceId = recipient.deviceId,
        )

        assertEquals(MAX_ONE_TIME_PREKEY_CLAIM_ATTEMPTS, first.size)
        assertEquals(first, repeated)
        assertEquals(first.size, first.map { it.keyId }.distinct().size)
    }

    @Test
    fun fallsBackAfterOnlyTheBoundedNumberOfClaimAttempts() = runBlocking {
        val recipient = bundle("bob-phone", oneTimeKeyCount = 20)
        val directory = FakeDirectory(claimResults = List(20) { false })
        val sessions = FakeSessions("alice-phone", null, expectedPreKeyKind = "fallback")
        val preparer = OlmOutboundDeliveryPreparer(
            directory = directory,
            sessions = sessions,
            trustVerifier = OlmDeviceTrustVerifier { _, _, _ -> true },
        )

        val prepared = preparer.prepareFirstMessage(
            payload(recipient.deviceId).copy(messageId = "message-with-claimed-keys"),
            recipient,
        )

        assertEquals("new-olm-session", prepared.sessionId)
        assertEquals(MAX_ONE_TIME_PREKEY_CLAIM_ATTEMPTS, directory.claims)
        assertEquals("fallback", sessions.lastUsedPreKeyKind)
    }

    private class FakeDirectory(
        private val claimResults: List<Boolean> = listOf(true),
    ) : OlmOutboundKeyDirectory {
        override val authenticatedUserId: String = "alice"
        var claims = 0
        val claimedKeyIds = mutableListOf<String>()

        override suspend fun getUserDevices(uid: String): List<PublicDeviceKeyBundle> = emptyList()

        override suspend fun claimOneTimePreKey(
            targetUid: String,
            deviceId: String,
            keyId: String,
            publishedOneTimeKeys: List<SignedOlmPreKey>,
            scope: OlmPreKeyClaimScope,
        ): Boolean {
            claims++
            claimedKeyIds += keyId
            assertEquals("bob", targetUid)
            assertEquals("bob-phone", deviceId)
            assertEquals(true, publishedOneTimeKeys.any { it.keyId == keyId })
            // The preparer supplies the direct-message scope to the durable claim.
            @Suppress("UNUSED_VARIABLE")
            val claimScope = scope
            return claimResults.getOrNull(claims - 1) ?: false
        }
    }

    private class FakeSessions(
        override val localDeviceId: String,
        private val establishedSessionId: String?,
        private val relayConfirmedSessionId: String? = establishedSessionId,
        private val expectedPreKeyKind: String = "one_time",
    ) : OlmOutboundSessionRepository {
        var createdSessions = 0
        var encryptedMessages = 0
        var lastUsedPreKeyKind: String? = null

        override fun findEstablishedOutboundSession(remoteDevice: PublicDeviceKeyBundle): String? =
            establishedSessionId

        override fun findRelayConfirmedOutboundSession(
            remoteDevice: PublicDeviceKeyBundle,
            relayOrigin: OlmRelayOrigin,
        ): String? = relayConfirmedSessionId

        override fun createOutboundSession(
            remoteDevice: PublicDeviceKeyBundle,
            remotePreKey: SignedOlmPreKey,
        ): String {
            createdSessions++
            lastUsedPreKeyKind = remotePreKey.keyKind
            assertEquals(expectedPreKeyKind, remotePreKey.keyKind)
            return "new-olm-session"
        }

        override fun encryptAuthenticatedEnvelope(
            sessionId: String,
            payload: OlmAuthenticatedMessagePayload,
        ): String {
            encryptedMessages++
            return "opaque-ciphertext:" + sessionId + ":" + payload.messageId
        }
    }

    private fun payload(recipientDeviceId: String) = OlmAuthenticatedMessagePayload(
        messageId = "message-1",
        conversationId = "alice_bob",
        conversationPeerUserId = "bob",
        senderUserId = "alice",
        senderDeviceId = "alice-phone",
        recipientUserId = "bob",
        recipientDeviceId = recipientDeviceId,
        sentAtMillis = 1_000L,
        text = "hello",
    )

    private fun bundle(deviceId: String, oneTimeKeyCount: Int = 1) = PublicDeviceKeyBundle(
        deviceId = deviceId,
        ed25519IdentityKey = "ed25519-$deviceId",
        curve25519IdentityKey = "curve25519-$deviceId",
        curve25519IdentityKeySignature = "identity-signature-$deviceId",
        fallbackKey = SignedOlmPreKey(
            keyKind = "fallback",
            keyId = "fallback-$deviceId",
            publicKey = "fallback-public-$deviceId",
            signature = "fallback-signature-$deviceId",
        ),
        oneTimeKeys = List(oneTimeKeyCount) { index ->
            SignedOlmPreKey(
                keyKind = "one_time",
                keyId = "one-time-$deviceId-$index",
                publicKey = "one-time-public-$deviceId-$index",
                signature = "one-time-signature-$deviceId-$index",
            )
        },
    )
}
