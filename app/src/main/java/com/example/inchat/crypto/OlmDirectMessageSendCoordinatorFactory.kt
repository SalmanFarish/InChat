package com.example.inchat.crypto

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import com.example.inchat.data.local.LocalChatDatabase
import com.example.inchat.data.repository.CloudflareWorkerConfig
import com.example.inchat.data.worker.EncryptedOlmDeliveryWorker
import com.example.inchat.data.worker.EncryptedOlmInboxWorker
import com.example.inchat.data.worker.FcmTokenRegistrationWorker
import com.google.firebase.auth.FirebaseAuth

/**
 * Builds the production direct-text sender using automatic device provisioning,
 * first-use identity pins, Olm sessions, the Room outbox, and the local message vault.
 *
 * SAS comparison remains optional; ordinary messaging never marks a device
 * SAS-verified without the users explicitly comparing and confirming the code.
 */
internal class OlmDirectMessageSendCoordinatorFactory(
    context: Context,
    private val database: LocalChatDatabase,
    private val auth: FirebaseAuth = FirebaseAuth.getInstance(),
) {
    private val appContext = context.applicationContext

    fun create(scheduleCommittedDelivery: Boolean = true): OlmDirectMessageSendCoordinator {
        val identity = DeviceIdentityRepository(appContext)
        val directory = DeviceKeyDirectoryRepository(auth = auth)
        val trust = TrustedDeviceRepository(appContext)
        val olmSessions = OlmSessionRepository(appContext, identity)
        val sessionAdapter = object : OlmOutboundSessionRepository {
            override val localDeviceId: String
                get() = olmSessions.localDeviceId

            override fun findEstablishedOutboundSession(remoteDevice: PublicDeviceKeyBundle): String? =
                olmSessions.findEstablishedOutboundSession(remoteDevice)

            override fun findRelayConfirmedOutboundSession(
                remoteDevice: PublicDeviceKeyBundle,
                relayOrigin: OlmRelayOrigin,
            ): String? = olmSessions.findRelayConfirmedOutboundSession(remoteDevice, relayOrigin)

            override fun createOutboundSession(
                remoteDevice: PublicDeviceKeyBundle,
                remotePreKey: SignedOlmPreKey,
            ): String = olmSessions.createOutboundSession(remoteDevice, remotePreKey)

            override fun encryptAuthenticatedEnvelope(
                sessionId: String,
                payload: OlmAuthenticatedMessagePayload,
            ): String = olmSessions.encryptAuthenticatedEnvelope(sessionId, payload)
        }
        val queue = OlmDeliveryQueue(
            RoomOlmDeliveryQueueStore(
                database = database,
                dao = database.olmDeliveryQueueDao(),
                encryptedMessageDao = database.encryptedOlmMessageDao(),
                pendingDirectMessageDao = database.encryptedDirectPendingMessageDao(),
            ),
        )
        val localMessages = EncryptedOlmMessageRepository(
            dao = database.encryptedOlmMessageDao(),
            authenticatedUserId = { auth.currentUser?.uid },
        )
        val scheduleDelivery: (String, String) -> Unit = if (scheduleCommittedDelivery) {
            { ownerUserId, senderDeviceId ->
                // The durable transaction has already committed when this is called.
                // A WorkManager scheduling failure must not tell the composer that
                // its message was not queued; periodic/startup recovery can retry it.
                runCatching {
                    EncryptedOlmDeliveryWorker.schedule(appContext, ownerUserId, senderDeviceId)
                }.onFailure { error ->
                    Log.e(TAG, "Encrypted direct-message delivery was committed but scheduling failed.", error)
                }
            }
        } else {
            // The foreground dispatcher or the current recovery worker already owns
            // the next delivery pass. Appending one job per pending message would
            // build a long chain of redundant WorkManager runs.
            { _, _ -> }
        }
        val outbound = OlmOutboundDeliveryCoordinator(
            preparer = OlmOutboundDeliveryPreparer(
                directory = directory,
                sessions = sessionAdapter,
                trustVerifier = trust,
                expectedRelayOrigin = if (CloudflareWorkerConfig.isDirectOlmMailboxEnabled) {
                    OlmRelayOrigin.CLOUDFLARE
                } else {
                    OlmRelayOrigin.FIREBASE
                },
            ),
            queue = queue,
            trustVerifier = trust,
            scheduleDelivery = scheduleDelivery,
            senderMessageRepository = localMessages,
        )
        return OlmDirectMessageSendCoordinator(
            identity = identity,
            directory = directory,
            outbound = outbound,
            auth = auth,
            onDeviceReady = { ownerUserId, deviceId ->
                runCatching {
                    EncryptedOlmInboxWorker.schedule(
                        context = appContext,
                        ownerUserId = ownerUserId,
                        recipientDeviceId = deviceId,
                    )
                    FcmTokenRegistrationWorker.enqueue(appContext, ownerUserId)
                }.onFailure { error ->
                    Log.w(TAG, "Encrypted inbox and push registration could not be scheduled yet.", error)
                }
            },
        )
    }

    private companion object {
        const val TAG = "OlmDirectMessageSender"
    }
}

/** Resolves current signed device bundles immediately before each direct send. */
internal class OlmDirectMessageSendCoordinator(
    private val identity: DeviceIdentityRepository,
    private val directory: DeviceKeyDirectoryRepository,
    private val outbound: OlmOutboundDeliveryCoordinator,
    private val auth: FirebaseAuth,
    private val onDeviceReady: (String, String) -> Unit = { _, _ -> },
) {
    suspend fun sendTextMessage(
        senderUserId: String,
        recipientUserId: String,
        conversationId: String,
        messageId: String,
        sentAtMillis: Long,
        text: String,
        pendingDirectMessageToConsume: EncryptedDirectPendingMessageEntity? = null,
        recoverySenderDeviceId: String? = null,
    ): Int {
        require(senderUserId.isNotBlank() && recipientUserId.isNotBlank()) {
            "Direct message participants are missing"
        }
        require(senderUserId != recipientUserId) {
            "A direct message must target another account"
        }
        require(auth.currentUser?.uid == senderUserId) {
            "Authenticated account changed before encrypted direct-message send"
        }
        require((pendingDirectMessageToConsume == null) == (recoverySenderDeviceId == null)) {
            "Pending recovery requires both its encrypted record and scheduled sender device"
        }
        pendingDirectMessageToConsume?.let { pending ->
            require(
                pending.ownerUserId == senderUserId &&
                    pending.conversationId == conversationId &&
                    pending.conversationPeerUserId == recipientUserId &&
                    pending.messageId == messageId &&
                    pending.sentAtMillis == sentAtMillis
            ) { "Pending direct-message record does not match its recovery request" }
            require(auth.currentUser?.uid == senderUserId) {
                "Authenticated account changed before pending direct-message recovery"
            }
            if (outbound.completeCommittedPendingDirectMessage(
                    senderUserId = senderUserId,
                    senderDeviceId = requireNotNull(recoverySenderDeviceId),
                    recipientUserId = recipientUserId,
                    messageId = messageId,
                    conversationId = conversationId,
                    sentAtMillis = sentAtMillis,
                    text = text,
                    pendingIntent = pending,
                )
            ) {
                return 0
            }
        }
        require(
            conversationId == OlmAuthenticatedMessagePayloadCodec.directConversationId(
                senderUserId,
                recipientUserId,
            )
        ) {
            "Direct conversation does not match its authenticated participants"
        }

        // First-use setup is automatic. This is also a race-safe fallback when
        // the user sends before the application startup provisioning finishes.
        val (senderDirectory, recipientDevices) = try {
            coroutineScope {
                val senderDirectory = async {
                    directory.ensureMyDevicePublishedWithDirectory(
                        identityRepository = identity,
                        refreshActivity = false,
                    )
                }
                val recipientDevices = async { directory.getUserDevices(recipientUserId) }
                senderDirectory.await() to recipientDevices.await()
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (setupError: Exception) {
            Log.w("OlmDirectMessageSender", "Automatic secure-device setup failed before direct send.", setupError)
            throw IllegalStateException(
                "Secure messaging is still being set up. Check your connection and try again.",
                setupError,
            )
        }
        val senderBundle = senderDirectory.currentDevice
        val senderDevices = senderDirectory.userDevices
        val senderDeviceId = senderBundle.deviceId
        require(auth.currentUser?.uid == senderUserId) {
            "Authenticated account changed while preparing secure messaging"
        }
        // A newly provisioned device needs both its outbound queue and inbox
        // poller. Keep this best-effort: the message queue owns send success.
        onDeviceReady(senderUserId, senderDeviceId)
        // Sender and recipient directories were resolved in parallel above.
        // Reuse the exact sender snapshot used to validate this published device;
        // do not fetch the same account directory a second time for one send.
        require(auth.currentUser?.uid == senderUserId) {
            "Authenticated account changed while resolving encrypted recipient devices"
        }
        require(senderDevices.any { it.deviceId == senderDeviceId }) {
            "InChat couldn't finish setting up secure messaging on this phone. Please try again."
        }
        require(recipientDevices.isNotEmpty()) {
            "This person needs to open InChat once before encrypted messages can be delivered."
        }

        return outbound.enqueueDirectTextMessage(
            senderUserId = senderUserId,
            senderDeviceId = senderDeviceId,
            recipientUserId = recipientUserId,
            messageId = messageId,
            conversationId = conversationId,
            sentAtMillis = sentAtMillis,
            text = text,
            recipientDevices = recipientDevices,
            senderDevices = senderDevices,
            pendingDirectMessageToConsume = pendingDirectMessageToConsume,
        )
    }
}
