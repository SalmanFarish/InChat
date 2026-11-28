package com.example.inchat.data.worker

import android.content.Context
import android.util.Log
import androidx.work.BackoffPolicy
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import kotlinx.coroutines.CancellationException
import java.util.concurrent.TimeUnit

/**
 * Timer-only recovery for encrypted FCM wake resolution.
 *
 * It never reads the inbox or acknowledges a delivery. It only re-enqueues the
 * existing resolver, allowing fresh FCM wakes to run while this timer waits.
 */
internal class EncryptedOlmFcmWakeRetryWorker(
    appContext: Context,
    workerParams: WorkerParameters,
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val ownerUserId = inputData.getString(KEY_OWNER_USER_ID)
        val resolveOwnerFromAuth = inputData.getBoolean(KEY_RESOLVE_OWNER_FROM_AUTH, false)
        val wakeKind = EncryptedOlmFcmWakeKind.from(inputData.getString(KEY_WAKE_KIND).orEmpty())
        val expectedSenderDeviceId = inputData.getString(KEY_EXPECTED_DEVICE_ID)
        val wakeReceivedAtMillis = inputData.getLong(KEY_WAKE_RECEIVED_AT, 0L)
        val retryAttempt = inputData.getInt(KEY_RETRY_ATTEMPT, 1).coerceAtLeast(1)

        if ((!resolveOwnerFromAuth && ownerUserId?.matches(USER_ID_PATTERN) != true) ||
            (resolveOwnerFromAuth && !ownerUserId.isNullOrBlank()) ||
            wakeKind == null ||
            (wakeKind == EncryptedOlmFcmWakeKind.INBOX && expectedSenderDeviceId != null) ||
            (wakeKind == EncryptedOlmFcmWakeKind.ACKNOWLEDGEMENT &&
                expectedSenderDeviceId?.matches(DEVICE_ID_PATTERN) != true)
        ) {
            Log.e(TAG, "Deferred encrypted FCM wake has invalid scope metadata.")
            return Result.failure()
        }

        return try {
            when (wakeKind) {
                EncryptedOlmFcmWakeKind.INBOX -> {
                    if (resolveOwnerFromAuth) {
                        EncryptedOlmFcmWakeResolverWorker.scheduleInboxAfterAuth(
                            context = applicationContext,
                            wakeReceivedAtMillis = wakeReceivedAtMillis.takeIf { it > 0L },
                            retryAttempt = retryAttempt,
                        )
                    } else {
                        EncryptedOlmFcmWakeResolverWorker.scheduleInbox(
                            context = applicationContext,
                            ownerUserId = requireNotNull(ownerUserId),
                            wakeReceivedAtMillis = wakeReceivedAtMillis.takeIf { it > 0L },
                            retryAttempt = retryAttempt,
                        )
                    }
                }
                EncryptedOlmFcmWakeKind.ACKNOWLEDGEMENT -> {
                    if (resolveOwnerFromAuth) {
                        EncryptedOlmFcmWakeResolverWorker.scheduleAcknowledgementAfterAuth(
                            context = applicationContext,
                            expectedSenderDeviceId = requireNotNull(expectedSenderDeviceId),
                            wakeReceivedAtMillis = wakeReceivedAtMillis.takeIf { it > 0L },
                            retryAttempt = retryAttempt,
                        )
                    } else {
                        EncryptedOlmFcmWakeResolverWorker.scheduleAcknowledgement(
                            context = applicationContext,
                            ownerUserId = requireNotNull(ownerUserId),
                            expectedSenderDeviceId = requireNotNull(expectedSenderDeviceId),
                            wakeReceivedAtMillis = wakeReceivedAtMillis.takeIf { it > 0L },
                            retryAttempt = retryAttempt,
                        )
                    }
                }
            }
            Result.success()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Log.w(TAG, "Could not enqueue the deferred encrypted FCM resolver wake.", error)
            Result.retry()
        }
    }

    companion object {
        private const val TAG = "EncryptedOlmFcmRetry"
        private const val KEY_OWNER_USER_ID = "owner_user_id"
        private const val KEY_WAKE_KIND = "wake_kind"
        private const val KEY_EXPECTED_DEVICE_ID = "expected_sender_device_id"
        private const val KEY_RESOLVE_OWNER_FROM_AUTH = "resolve_owner_from_auth"
        private const val KEY_WAKE_RECEIVED_AT = "wake_received_at_millis"
        private const val KEY_RETRY_ATTEMPT = "retry_attempt"
        private const val WORK_TAG = "encrypted_olm_fcm_wake_retry"
        private val USER_ID_PATTERN = Regex("[A-Za-z0-9_-]{1,128}")
        private val DEVICE_ID_PATTERN = Regex("[A-Za-z0-9_-]{1,64}")

        fun schedule(
            context: Context,
            ownerUserId: String?,
            resolveOwnerFromAuth: Boolean,
            wakeKind: EncryptedOlmFcmWakeKind,
            expectedSenderDeviceId: String?,
            wakeReceivedAtMillis: Long,
            retryAttempt: Int,
        ) {
            require(retryAttempt > 0)
            require(
                if (resolveOwnerFromAuth) ownerUserId.isNullOrBlank()
                else ownerUserId?.matches(USER_ID_PATTERN) == true
            )
            require(
                if (wakeKind == EncryptedOlmFcmWakeKind.INBOX) expectedSenderDeviceId == null
                else expectedSenderDeviceId?.matches(DEVICE_ID_PATTERN) == true
            )

            val request = OneTimeWorkRequestBuilder<EncryptedOlmFcmWakeRetryWorker>()
                .setInitialDelay(encryptedOlmFcmWakeRetryDelayMillis(retryAttempt), TimeUnit.MILLISECONDS)
                .setInputData(
                    workDataOf(
                        KEY_OWNER_USER_ID to ownerUserId,
                        KEY_WAKE_KIND to wakeKind.value,
                        KEY_EXPECTED_DEVICE_ID to expectedSenderDeviceId,
                        KEY_RESOLVE_OWNER_FROM_AUTH to resolveOwnerFromAuth,
                        KEY_WAKE_RECEIVED_AT to wakeReceivedAtMillis,
                        KEY_RETRY_ATTEMPT to retryAttempt,
                    ),
                )
                .addTag(WORK_TAG)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 10L, TimeUnit.SECONDS)
                .build()

            WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
                workName(ownerUserId, resolveOwnerFromAuth, wakeKind, expectedSenderDeviceId),
                ExistingWorkPolicy.REPLACE,
                request,
            )
        }

        fun cancel(
            context: Context,
            ownerUserId: String?,
            resolveOwnerFromAuth: Boolean,
            wakeKind: EncryptedOlmFcmWakeKind,
            expectedSenderDeviceId: String?,
        ) {
            WorkManager.getInstance(context.applicationContext)
                .cancelUniqueWork(workName(ownerUserId, resolveOwnerFromAuth, wakeKind, expectedSenderDeviceId))
        }

        private fun workName(
            ownerUserId: String?,
            resolveOwnerFromAuth: Boolean,
            wakeKind: EncryptedOlmFcmWakeKind,
            expectedSenderDeviceId: String?,
        ): String {
            val scope = if (resolveOwnerFromAuth) "auth" else requireNotNull(ownerUserId)
            return "encrypted-olm-fcm-wake-retry-$scope-${wakeKind.value}-${expectedSenderDeviceId ?: "inbox"}"
        }
    }
}

/** Bounded exponential delay; a new FCM wake can still run immediately. */
internal fun encryptedOlmFcmWakeRetryDelayMillis(attempt: Int): Long {
    val exponent = (attempt.coerceAtLeast(1) - 1).coerceAtMost(5)
    return (10_000L * (1L shl exponent)).coerceAtMost(MAX_ENCRYPTED_OLM_FCM_WAKE_RETRY_DELAY_MILLIS)
}

internal const val MAX_ENCRYPTED_OLM_FCM_WAKE_RETRY_DELAY_MILLIS = 300_000L
