package com.example.inchat.data.worker

import android.content.Context
import android.util.Log
import com.example.inchat.crypto.CloudflareOlmEnvelopeTransport
import com.example.inchat.crypto.DeviceKeyDirectoryRepository
import com.example.inchat.crypto.DeviceIdentityRepository
import com.example.inchat.crypto.EncryptedOlmEnvelopeCodec
import com.example.inchat.crypto.FirebaseOlmEnvelopeTransport
import com.example.inchat.crypto.OlmDeliveryAckProcessor
import com.example.inchat.crypto.OlmDeliveryQueue
import com.example.inchat.crypto.OlmRelayOrigin
import com.example.inchat.crypto.OlmSessionRepository
import com.example.inchat.crypto.PartitionedOlmEnvelopeTransport
import com.example.inchat.crypto.PublicDeviceKeyBundle
import com.example.inchat.crypto.RoomOlmDeliveryAcknowledgementRecorder
import com.example.inchat.crypto.RoomOlmDeliveryQueueStore
import com.example.inchat.crypto.TrustedDeviceRepository
import com.example.inchat.data.local.LocalChatDatabase
import com.example.inchat.data.repository.CloudflareWorkerConfig
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap

/**
 * Processes the exact same authenticated relay ACK records as the sender worker,
 * but directly in the foreground process after an RTDB or FCM wake-up.
 *
 * OlmDeliveryAckProcessor remains the authority for matching immutable queue rows,
 * deleting the remote ACK, persisting its Room receipt, confirming eligible first-use
 * Olm sessions, and finally deleting only the matching outbox row.
 */
internal object EncryptedOlmForegroundAcknowledgementProcessor {
    private val executionMutex = Mutex()

    suspend fun process(
        context: Context,
        ownerUserId: String,
        senderDeviceId: String,
    ) = executionMutex.withLock {
        val appContext = context.applicationContext
        require(FirebaseAuth.getInstance().currentUser?.uid == ownerUserId) {
            "Authenticated account does not match foreground ACK owner"
        }
        val identity = DeviceIdentityRepository(appContext)
        require(identity.existingDeviceIdForDelivery() == senderDeviceId) {
            "Active sender device does not match foreground ACK scope"
        }

        val database = LocalChatDatabase.getInstance(appContext)
        val dao = database.olmDeliveryQueueDao()
        val queue = OlmDeliveryQueue(
            RoomOlmDeliveryQueueStore(
                database = database,
                dao = dao,
                encryptedMessageDao = database.encryptedOlmMessageDao(),
            ),
        )
        val trustRepository = TrustedDeviceRepository(appContext)
        val firebaseTransport = FirebaseOlmEnvelopeTransport(
            trustVerifier = trustRepository,
            expectedAuthenticatedUserId = ownerUserId,
        )
        val cloudflareTransport = CloudflareOlmEnvelopeTransport(
            trustVerifier = trustRepository,
            expectedAuthenticatedUserId = ownerUserId,
        )
        val transport = PartitionedOlmEnvelopeTransport(
            firebase = firebaseTransport,
            cloudflare = cloudflareTransport,
            cloudflareDirectEnabled = CloudflareWorkerConfig.isDirectOlmMailboxEnabled,
            cloudflareGroupEnabled = CloudflareWorkerConfig.isGroupOlmMailboxEnabled,
        )
        val followUp = EncryptedOlmAcknowledgementFollowUp {
            // A direct ACK pass must not skip pending outbox uploads or group-key
            // recovery. Persist one sender follow-up after the first durable ACK.
            EncryptedOlmDeliveryWorker.scheduleImmediate(
                context = appContext,
                ownerUserId = ownerUserId,
                senderDeviceId = senderDeviceId,
            )
        }

        val passDirectory = DeviceKeyDirectoryRepository()
        val passDeviceCache = ConcurrentHashMap<String, List<PublicDeviceKeyBundle>>()
        val passDeviceLocks = ConcurrentHashMap<String, Mutex>()
        suspend fun getPassDevices(uid: String): List<PublicDeviceKeyBundle> {
            passDeviceCache[uid]?.let { return it }
            return passDeviceLocks.getOrPut(uid) { Mutex() }.withLock {
                passDeviceCache[uid] ?: passDirectory.getUserDevices(uid).also {
                    passDeviceCache[uid] = it
                }
            }
        }
        val result = OlmDeliveryAckProcessor(
            queue = queue,
            transport = transport,
            senderUserId = ownerUserId,
            senderDeviceId = senderDeviceId,
            recordAcknowledgement = { acknowledgement, acknowledgedAtMillis ->
                RoomOlmDeliveryAcknowledgementRecorder(
                    database = database,
                    dao = database.olmDeliveryReceiptDao(),
                ).record(acknowledgement, acknowledgedAtMillis)
                followUp.scheduleOnce()
            },
            onDeliveryAcknowledged = { delivery, relayOrigin ->
                confirmAcknowledgedInitialDirectSession(
                    context = appContext,
                    ownerUserId = ownerUserId,
                    senderDeviceId = senderDeviceId,
                    trustRepository = trustRepository,
                    delivery = delivery,
                    relayOrigin = relayOrigin,
                    readPublishedDevices = ::getPassDevices,
                )
            },
        ).processPending()

        require(FirebaseAuth.getInstance().currentUser?.uid == ownerUserId) {
            "Authenticated account changed during foreground ACK processing"
        }
        require(identity.existingDeviceIdForDelivery() == senderDeviceId) {
            "Active sender device changed during foreground ACK processing"
        }
        Log.i(
            TAG,
            "Foreground encrypted ACK pass completed: acknowledged=${result.removed}, unmatched=${result.unmatched}.",
        )
        result
    }

    internal suspend fun confirmAcknowledgedInitialDirectSession(
        context: Context,
        ownerUserId: String,
        senderDeviceId: String,
        trustRepository: TrustedDeviceRepository,
        delivery: com.example.inchat.crypto.QueuedOlmDeviceDelivery,
        relayOrigin: OlmRelayOrigin,
        readPublishedDevices: (suspend (String) -> List<PublicDeviceKeyBundle>)? = null,
    ) {
        // Only a first-use direct prekey receipt can unlock session reuse.
        // Group rows and cross-relay duplicates cannot establish one FIFO.
        if (
            delivery.groupId != null ||
            delivery.membershipEpoch != null ||
            delivery.recipientUserId == ownerUserId ||
            relayOrigin == OlmRelayOrigin.BOTH
        ) return

        try {
            check(FirebaseAuth.getInstance().currentUser?.uid == ownerUserId) {
                "Authenticated account changed before direct-session confirmation"
            }
            val envelope = EncryptedOlmEnvelopeCodec.decode(delivery.envelope)
            val isInitialPreKey = envelope.ciphertext.firstOrNull()
                ?.toInt()?.and(0xff) == 0
            if (
                isInitialPreKey &&
                envelope.senderDeviceId == senderDeviceId &&
                envelope.recipientDeviceId == delivery.recipientDeviceId
            ) {
                val publishedDevices = readPublishedDevices?.invoke(delivery.recipientUserId)
                    ?: DeviceKeyDirectoryRepository().getUserDevices(delivery.recipientUserId)
                val remoteDevice = publishedDevices
                    .firstOrNull { it.deviceId == delivery.recipientDeviceId }
                check(FirebaseAuth.getInstance().currentUser?.uid == ownerUserId) {
                    "Authenticated account changed while confirming a direct session"
                }
                if (
                    remoteDevice != null &&
                    trustRepository.isTrustedForMessaging(
                        peerUserId = delivery.recipientUserId,
                        peerDeviceId = remoteDevice.deviceId,
                        peerEd25519IdentityKey = remoteDevice.ed25519IdentityKey,
                    )
                ) {
                    OlmSessionRepository(context).confirmOutboundSessionRelay(
                        remoteDevice = remoteDevice,
                        sessionId = envelope.sessionId,
                        relayOrigin = relayOrigin,
                    )
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            // Confirmation optimizes future messages. Failure preserves the safe
            // fresh-prekey handshake and must not undo the durable ACK.
            Log.w(
                TAG,
                "Direct Olm session remains unconfirmed after foreground ACK.",
                error,
            )
        }
    }

    private const val TAG = "InChatForegroundAck"
}
