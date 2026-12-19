package com.example.inchat

import android.app.Activity
import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import android.os.Bundle
import android.util.Log
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.decode.GifDecoder
import coil.decode.ImageDecoderDecoder
import com.example.inchat.data.local.LocalChatDatabase
import com.example.inchat.data.worker.PendingMessageDeliveryWorker
import com.example.inchat.data.worker.EncryptedOlmDeliveryWorker
import com.example.inchat.data.worker.EncryptedOlmInboxWorker
import com.example.inchat.data.worker.EncryptedOlmForegroundInboxMonitor
import com.example.inchat.data.worker.FcmTokenRegistrationWorker
import com.example.inchat.data.worker.isEncryptedOlmAuthResolutionCurrent
import com.example.inchat.crypto.DeviceIdentityRepository
import com.example.inchat.crypto.DeviceKeyDirectoryRepository
import com.example.inchat.crypto.SimpleE2eeKeyManager
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.FirebaseDatabase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class InChatApplication : Application(), Application.ActivityLifecycleCallbacks, ImageLoaderFactory {

    override fun newImageLoader(): ImageLoader =
        ImageLoader.Builder(this)
            .components {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    add(ImageDecoderDecoder.Factory())
                } else {
                    add(GifDecoder.Factory())
                }
            }
            .build()

    private var startedActivityCount = 0

    companion object {

        lateinit var instance: InChatApplication
            private set

        const val MESSAGE_CHANNEL_ID =
            "inchat_messages_v2"

        private const val LEGACY_MESSAGE_CHANNEL_ID =
            "inchat_messages"

        private const val MESSAGE_CHANNEL_NAME =
            "Messages"

        private const val MESSAGE_CHANNEL_DESCRIPTION =
            "Notifications for new InChat messages"

        private const val ENCRYPTED_DELIVERY_PREFS = "encrypted_olm_delivery_scope"
        private const val KEY_ENCRYPTED_DELIVERY_OWNER = "owner_user_id"
        private const val KEY_ENCRYPTED_DELIVERY_DEVICE = "sender_device_id"
    }

    private val backgroundScope =
        CoroutineScope(SupervisorJob() + Dispatchers.IO)

    // Auth callbacks and background identity checks must not resurrect stale
    // account/device work after a sign-out or account switch.
    private val encryptedDeliveryWorkLock = Any()
    private var encryptedDeliveryAuthGeneration = 0L

    private fun cancelRememberedEncryptedDeliveryWork() {
        val preferences = getSharedPreferences(ENCRYPTED_DELIVERY_PREFS, MODE_PRIVATE)
        val ownerUserId = preferences.getString(KEY_ENCRYPTED_DELIVERY_OWNER, null)
        val senderDeviceId = preferences.getString(KEY_ENCRYPTED_DELIVERY_DEVICE, null)
        if (!ownerUserId.isNullOrBlank() && !senderDeviceId.isNullOrBlank()) {
            EncryptedOlmDeliveryWorker.cancel(
                context = applicationContext,
                ownerUserId = ownerUserId,
                senderDeviceId = senderDeviceId,
            )
            EncryptedOlmInboxWorker.cancel(
                context = applicationContext,
                ownerUserId = ownerUserId,
                recipientDeviceId = senderDeviceId,
            )
        }
        preferences.edit().clear().apply()
    }

    override fun onCreate() {
        super.onCreate()
        instance = this
        registerActivityLifecycleCallbacks(this)

        /*
         * Enable Firebase Realtime Database disk persistence
         * before any FirebaseDatabase reference is created.
         *
         * This allows synchronized data and pending writes
         * to survive temporary offline periods and app restarts.
         */
        FirebaseDatabase
            .getInstance()
            .setPersistenceEnabled(true)

        // Start syncing Firebase server clock immediately so call invite expiry
        // checks work accurately even when woken in the background by FCM.
        com.example.inchat.data.repository.FirebaseServerClock.start()

        /*
         * WorkManager jobs survive process death, but a process can be
         * terminated after Room commits a message and before its job is
         * enqueued. Once Firebase restores the signed-in account, restore the
         * account/device-scoped encrypted sender and recipient recovery jobs.
         */
        FirebaseAuth.getInstance().addAuthStateListener { firebaseAuth ->
            val ownerUserId = firebaseAuth.currentUser?.uid
            EncryptedOlmForegroundInboxMonitor.setAccount(applicationContext, ownerUserId)
            if (ownerUserId.isNullOrBlank()) {
                com.example.inchat.calls.InChatCallCoordinator.stopListening()
            } else {
                com.example.inchat.calls.InChatCallCoordinator.startListening(applicationContext, ownerUserId)
            }
            val generation = synchronized(encryptedDeliveryWorkLock) {
                encryptedDeliveryAuthGeneration += 1
                if (ownerUserId == null) {
                    cancelRememberedEncryptedDeliveryWork()
                    EncryptedOlmDeliveryWorker.cancelAll(applicationContext)
                    EncryptedOlmInboxWorker.cancelAll(applicationContext)
                }
                encryptedDeliveryAuthGeneration
            }

            if (ownerUserId == null) {
                return@addAuthStateListener
            }

            backgroundScope.launch {
                restoreEncryptedMessagingScope(
                    ownerUserId = ownerUserId,
                    generation = generation,
                )
            }
        }

        /*
         * Create the notification channel when the application
         * starts.
         *
         * The Cloudflare Worker sends FCM notifications using
         * the channel ID "inchat_messages", so this channel must
         * exist on the receiver device.
         */
        createMessageNotificationChannel()
    }

    /**
     * Trigger device-key provisioning and encrypted worker scheduling after
     * auth state transitions that Firebase's AuthStateListener does not emit
     * (such as user.reload() completing email verification).
     */
    fun ensureEncryptedMessagingProvisioned(ownerUserId: String) {
        val currentUid = FirebaseAuth.getInstance().currentUser?.uid
        if (ownerUserId.isBlank() || currentUid != ownerUserId) {
            return
        }
        val generation = synchronized(encryptedDeliveryWorkLock) {
            encryptedDeliveryAuthGeneration += 1
            encryptedDeliveryAuthGeneration
        }
        backgroundScope.launch {
            restoreEncryptedMessagingScope(
                ownerUserId = ownerUserId,
                generation = generation,
            )
        }
    }

    private suspend fun restoreEncryptedMessagingScope(
        ownerUserId: String,
        generation: Long,
    ) {
        val firebaseAuth = FirebaseAuth.getInstance()
        try {
            // Provision encrypted messaging automatically after a verified
            // sign-in. This creates and publishes only public device material;
            // it never creates SAS trust or transfers private keys.
            if (firebaseAuth.currentUser?.isEmailVerified == true) {
                try {
                    DeviceKeyDirectoryRepository(auth = firebaseAuth)
                        .ensureMyDevicePublished(
                            DeviceIdentityRepository(applicationContext),
                        )
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (provisioningError: Exception) {
                    // A later send retries this operation. The user never
                    // needs to open Device Verification to recover setup.
                    Log.w(
                        "InChatApplication",
                        "Automatic secure-device setup did not finish; it will retry when needed.",
                        provisioningError,
                    )
                }
            }

            runCatching {
                SimpleE2eeKeyManager.ensureMyPublicKeyPublished(ownerUserId)
            }.onFailure { keySyncError ->
                if (keySyncError is CancellationException) throw keySyncError
                Log.w(
                    "InChatApplication",
                    "Could not sync E2EE key backup on startup; will retry later.",
                    keySyncError,
                )
            }

            // This lookup never creates a device ID or native identity.
            // A failed read keeps the current account's existing schedule;
            // an account change still retires the previous account's work.
            val identityLookup: Result<String?> = try {
                Result.success(DeviceIdentityRepository(applicationContext).existingDeviceIdForDelivery())
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Result.failure(error)
            }
            identityLookup.exceptionOrNull()?.let { error ->
                Log.w(
                    "InChatApplication",
                    "Could not inspect the existing encrypted device identity.",
                    error,
                )
            }

            synchronized(encryptedDeliveryWorkLock) {
                val authStillMatches = isEncryptedOlmAuthResolutionCurrent(
                    requestGeneration = generation,
                    currentGeneration = encryptedDeliveryAuthGeneration,
                    requestedOwnerUserId = ownerUserId,
                    authenticatedUserId = FirebaseAuth.getInstance().currentUser?.uid,
                )
                if (authStillMatches) {
                    // Firebase does not guarantee that onNewToken is replayed
                    // after a process restart. Reconcile the latest token whenever
                    // an existing authenticated session is restored as well.
                    runCatching {
                        FcmTokenRegistrationWorker.enqueue(
                            context = applicationContext,
                            uid = ownerUserId,
                        )
                    }.onFailure { error ->
                        Log.w(
                            "InChatApplication",
                            "Could not restore FCM token registration work.",
                            error,
                        )
                    }
                    if (identityLookup.isSuccess) {
                        // Cancel the previous account/device scope, then
                        // cancel any tagged jobs left by an interrupted
                        // preference update. Neither operation deletes Room rows.
                        cancelRememberedEncryptedDeliveryWork()
                        EncryptedOlmDeliveryWorker.cancelAll(applicationContext)
                        EncryptedOlmInboxWorker.cancelAll(applicationContext)

                        val senderDeviceId = identityLookup.getOrNull()
                        if (senderDeviceId != null) {
                            // Also retire legacy untagged work from an earlier
                            // app version before installing the current schedule.
                            EncryptedOlmDeliveryWorker.cancel(
                                context = applicationContext,
                                ownerUserId = ownerUserId,
                                senderDeviceId = senderDeviceId,
                            )
                            EncryptedOlmDeliveryWorker.schedule(
                                context = applicationContext,
                                ownerUserId = ownerUserId,
                                senderDeviceId = senderDeviceId,
                            )
                            EncryptedOlmInboxWorker.cancel(
                                context = applicationContext,
                                ownerUserId = ownerUserId,
                                recipientDeviceId = senderDeviceId,
                            )
                            EncryptedOlmInboxWorker.schedule(
                                context = applicationContext,
                                ownerUserId = ownerUserId,
                                recipientDeviceId = senderDeviceId,
                            )
                            val saved = getSharedPreferences(
                                ENCRYPTED_DELIVERY_PREFS,
                                MODE_PRIVATE,
                            ).edit()
                                .putString(KEY_ENCRYPTED_DELIVERY_OWNER, ownerUserId)
                                .putString(KEY_ENCRYPTED_DELIVERY_DEVICE, senderDeviceId)
                                .commit()
                            if (!saved) {
                                Log.w(
                                    "InChatApplication",
                                    "Could not persist the encrypted delivery work scope.",
                                )
                            }
                        }
                    } else {
                        val rememberedOwner = getSharedPreferences(
                            ENCRYPTED_DELIVERY_PREFS,
                            MODE_PRIVATE,
                        ).getString(KEY_ENCRYPTED_DELIVERY_OWNER, null)
                        if (rememberedOwner != null && rememberedOwner != ownerUserId) {
                            cancelRememberedEncryptedDeliveryWork()
                            EncryptedOlmDeliveryWorker.cancelAll(applicationContext)
                            EncryptedOlmInboxWorker.cancelAll(applicationContext)
                        }
                    }
                }
            }

            val pendingMessages = LocalChatDatabase
                .getInstance(applicationContext)
                .messageDao()
                .getAllPendingMessages(ownerUserId)

            pendingMessages.forEach { pending ->
                if (FirebaseAuth.getInstance().currentUser?.uid != ownerUserId) {
                    return@forEach
                }
                PendingMessageDeliveryWorker.enqueue(
                    context = applicationContext,
                    ownerUserId = ownerUserId,
                    chatId = pending.chatId,
                    messageId = pending.messageId
                )
            }
        } catch (error: Exception) {
            Log.e(
                "InChatApplication",
                "Could not restore pending message delivery jobs.",
                error
            )
        }
    }

    override fun onActivityStarted(activity: Activity) {
        startedActivityCount += 1
        if (startedActivityCount == 1) {
            EncryptedOlmForegroundInboxMonitor.setForeground(applicationContext, true)
        }
    }

    override fun onActivityStopped(activity: Activity) {
        startedActivityCount = (startedActivityCount - 1).coerceAtLeast(0)
        if (startedActivityCount == 0) {
            EncryptedOlmForegroundInboxMonitor.setForeground(applicationContext, false)
        }
    }

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
    override fun onActivityResumed(activity: Activity) = Unit
    override fun onActivityPaused(activity: Activity) = Unit
    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
    override fun onActivityDestroyed(activity: Activity) = Unit

    private fun createMessageNotificationChannel() {

        val channel =
            NotificationChannel(
                MESSAGE_CHANNEL_ID,
                MESSAGE_CHANNEL_NAME,
                NotificationManager.IMPORTANCE_HIGH
            ).apply {

                description =
                    MESSAGE_CHANNEL_DESCRIPTION
                enableVibration(true)
                vibrationPattern = longArrayOf(0L, 250L, 120L, 250L)
            }

        val notificationManager =
            getSystemService(
                NotificationManager::class.java
            )

        notificationManager.deleteNotificationChannel(LEGACY_MESSAGE_CHANNEL_ID)
        notificationManager.createNotificationChannel(
            channel
        )
    }
}
