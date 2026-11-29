package com.example.inchat.data.worker

import android.content.Context
import android.util.Log
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.ChildEventListener
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.DatabaseReference
import com.google.firebase.database.FirebaseDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Owns the foreground encrypted-inbox listener for the authenticated account/device.
 * A companion monitor watches the sender's device-scoped durable ACK path. RTDB
 * callbacks and foreground encrypted FCM wake-ups execute the shared inbox pipeline
 * directly; WorkManager remains the durable background/process-death recovery path.
 *
 * A cancelled RTDB listener is removed by Firebase. Keeping its old reference
 * would make attachIfReady believe a live listener still exists forever, silently
 * degrading foreground delivery to the much slower background recovery poll.
 */
internal object EncryptedOlmForegroundInboxMonitor {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var appContext: Context? = null
    private var ownerUserId: String? = null
    private var deviceId: String? = null
    private var foreground = false
    private var reference: DatabaseReference? = null
    private var listener: ChildEventListener? = null
    private var wakeJob: Job? = null
    private var wakeAgain = false
    private var reconnectJob: Job? = null
    private var reconnectFailureCount = 0

    fun setForeground(context: Context, isForeground: Boolean) {
        scope.launch {
            appContext = context.applicationContext
            foreground = isForeground
            EncryptedOlmForegroundAcknowledgementMonitor.setForeground(
                context.applicationContext,
                isForeground,
            )
            if (foreground) attachIfReady() else detach()
        }
    }

    fun setAccount(context: Context, accountUserId: String?) {
        scope.launch {
            appContext = context.applicationContext
            EncryptedOlmForegroundAcknowledgementMonitor.setAccount(
                context.applicationContext,
                accountUserId,
            )
            if (ownerUserId != accountUserId) {
                ownerUserId = accountUserId
                deviceId = null
                detach()
            }
        }
    }

    /** Called whenever startup or first-use provisioning makes a device usable. */
    fun setDeviceScope(context: Context, accountUserId: String, localDeviceId: String) {
        scope.launch {
            appContext = context.applicationContext
            EncryptedOlmForegroundAcknowledgementMonitor.setDeviceScope(
                context.applicationContext,
                accountUserId,
                localDeviceId,
            )
            if (ownerUserId != accountUserId) {
                ownerUserId = accountUserId
                deviceId = null
                detach()
            }
            deviceId = localDeviceId
            attachIfReady()
        }
    }

    /**
     * Routes a metadata-only FCM wake directly to the active foreground device.
     * Background or not-yet-provisioned devices retain the auth/device resolver
     * and WorkManager recovery path.
     */
    fun wakeFromPush(
        context: Context,
        expectedOwnerUserId: String,
        wakeReceivedAtMillis: Long,
    ) {
        // Persist a WorkManager recovery wake synchronously before the FCM
        // service returns. If Android kills the process during foreground
        // decryption, the durable mailbox is still picked up on restart.
        runCatching {
            EncryptedOlmFcmWakeResolverWorker.scheduleInbox(
                context = context.applicationContext,
                ownerUserId = expectedOwnerUserId,
                wakeReceivedAtMillis = wakeReceivedAtMillis,
            )
        }.onFailure { error ->
            Log.w("InChatInboxMonitor", "Could not persist FCM inbox recovery work.", error)
        }

        // In parallel, bypass WorkManager scheduling when this exact account and
        // device are active in foreground. The pipeline mutex serializes this pass
        // against the durable fallback if WorkManager starts first.
        scope.launch {
            val activeDeviceId = deviceId
            if (activeDeviceId != null && isForegroundInboxWakeInScope(
                    isForeground = foreground,
                    activeOwnerUserId = ownerUserId,
                    expectedOwnerUserId = expectedOwnerUserId,
                    activeDeviceId = activeDeviceId,
                    expectedDeviceId = activeDeviceId,
                    authenticatedUserId = FirebaseAuth.getInstance().currentUser?.uid,
                )
            ) {
                requestForegroundInboxPass(
                    context = context.applicationContext,
                    expectedOwnerUserId = expectedOwnerUserId,
                    recipientDeviceId = activeDeviceId,
                    wakeReceivedAtMillis = wakeReceivedAtMillis,
                )
            }
        }
    }

    /** One coalesced direct inbox pass; callbacks during execution request one more pass. */
    private fun requestForegroundInboxPass(
        context: Context,
        expectedOwnerUserId: String,
        recipientDeviceId: String,
        wakeReceivedAtMillis: Long = 0L,
    ) {
        if (wakeJob?.isActive == true) {
            wakeAgain = true
            return
        }
        wakeAgain = false
        wakeJob = scope.launch {
            do {
                wakeAgain = false
                delay(100L)
                if (!isForegroundInboxWakeInScope(
                        isForeground = foreground,
                        activeOwnerUserId = ownerUserId,
                        expectedOwnerUserId = expectedOwnerUserId,
                        activeDeviceId = deviceId,
                        expectedDeviceId = recipientDeviceId,
                        authenticatedUserId = FirebaseAuth.getInstance().currentUser?.uid,
                    )
                ) {
                    return@launch
                }

                // Run the exact same durable receive/decrypt/Room-commit pipeline
                // as WorkManager, directly in this foreground process. The shared
                // process mutex serializes the listener and recovery-worker paths.
                val result = withContext(Dispatchers.IO) {
                    EncryptedOlmInboxPipeline.run(
                        context = context,
                        ownerUserId = expectedOwnerUserId,
                        recipientDeviceId = recipientDeviceId,
                        wakeReceivedAtMillis = wakeReceivedAtMillis,
                    )
                }
                if (result != EncryptedOlmInboxExecutionResult.SUCCESS) {
                    Log.w(
                        "InChatInboxMonitor",
                        "Foreground encrypted inbox pass did not complete cleanly; handing recovery to WorkManager.",
                    )
                    EncryptedOlmInboxWorker.wake(context, expectedOwnerUserId, recipientDeviceId)
                    return@launch
                }
            } while (wakeAgain && isForegroundInboxWakeInScope(
                    isForeground = foreground,
                    activeOwnerUserId = ownerUserId,
                    expectedOwnerUserId = expectedOwnerUserId,
                    activeDeviceId = deviceId,
                    expectedDeviceId = recipientDeviceId,
                    authenticatedUserId = FirebaseAuth.getInstance().currentUser?.uid,
                ))
        }
    }

    private fun attachIfReady() {
        if (!foreground || reference != null || reconnectJob?.isActive == true) return
        val context = appContext ?: return
        val uid = ownerUserId ?: return
        val localDeviceId = deviceId ?: return
        if (FirebaseAuth.getInstance().currentUser?.uid != uid) return

        val inboxReference = FirebaseDatabase.getInstance().reference
            .child("olmInbox")
            .child(uid)
            .child(localDeviceId)
        lateinit var inboxListener: ChildEventListener
        inboxListener = object : ChildEventListener {
            private fun wakeInbox() {
                if (!isForegroundInboxWakeInScope(
                        isForeground = foreground,
                        activeOwnerUserId = ownerUserId,
                        expectedOwnerUserId = uid,
                        activeDeviceId = deviceId,
                        expectedDeviceId = localDeviceId,
                        authenticatedUserId = FirebaseAuth.getInstance().currentUser?.uid,
                    )
                ) return

                // A live callback proves the listener is healthy; start future
                // cancellation recovery from its shortest delay.
                reconnectFailureCount = 0
                requestForegroundInboxPass(
                    context = context,
                    expectedOwnerUserId = uid,
                    recipientDeviceId = localDeviceId,
                )
            }
            override fun onChildAdded(snapshot: DataSnapshot, previousChildName: String?) = wakeInbox()
            override fun onChildChanged(snapshot: DataSnapshot, previousChildName: String?) = wakeInbox()
            override fun onChildRemoved(snapshot: DataSnapshot) = Unit
            override fun onChildMoved(snapshot: DataSnapshot, previousChildName: String?) = Unit

            override fun onCancelled(error: DatabaseError) {
                Log.w("InChatInboxMonitor", "Foreground encrypted inbox listener was cancelled: ${error.code}")
                scope.launch {
                    // Ignore late callbacks from listeners already replaced or
                    // deliberately detached during an account/lifecycle change.
                    if (reference !== inboxReference || listener !== inboxListener) return@launch

                    inboxReference.removeEventListener(inboxListener)
                    reference = null
                    listener = null
                    wakeJob?.cancel()
                    wakeJob = null

                    val attempt = ++reconnectFailureCount
                    val delayMillis = foregroundInboxReconnectDelayMillis(attempt)
                    Log.i(
                        "InChatInboxMonitor",
                        "Reconnecting foreground encrypted inbox listener in ${delayMillis}ms (attempt ${attempt}).",
                    )
                    reconnectJob?.cancel()
                    reconnectJob = scope.launch {
                        delay(delayMillis)
                        reconnectJob = null
                        if (foreground &&
                            ownerUserId == uid &&
                            deviceId == localDeviceId &&
                            FirebaseAuth.getInstance().currentUser?.uid == uid
                        ) {
                            attachIfReady()
                        }
                    }
                }
            }
        }

        reference = inboxReference
        listener = inboxListener
        inboxReference.addChildEventListener(inboxListener)
    }

    private fun detach() {
        reconnectJob?.cancel()
        reconnectJob = null
        reconnectFailureCount = 0
        wakeJob?.cancel()
        wakeJob = null
        wakeAgain = false
        val activeReference = reference
        val activeListener = listener
        if (activeReference != null && activeListener != null) {
            activeReference.removeEventListener(activeListener)
        }
        reference = null
        listener = null
    }
}

/** Exponential listener-reconnect delay, capped to keep foreground recovery responsive. */
internal fun foregroundInboxReconnectDelayMillis(failureCount: Int): Long {
    val exponent = (failureCount.coerceAtLeast(1) - 1).coerceAtMost(5)
    return (1_000L shl exponent).coerceAtMost(30_000L)
}


/** A foreground inbox callback may execute only for the exact active auth/device scope. */
internal fun isForegroundInboxWakeInScope(
    isForeground: Boolean,
    activeOwnerUserId: String?,
    expectedOwnerUserId: String,
    activeDeviceId: String?,
    expectedDeviceId: String,
    authenticatedUserId: String?,
): Boolean =
    isForeground &&
        activeOwnerUserId == expectedOwnerUserId &&
        activeDeviceId == expectedDeviceId &&
        authenticatedUserId == expectedOwnerUserId
