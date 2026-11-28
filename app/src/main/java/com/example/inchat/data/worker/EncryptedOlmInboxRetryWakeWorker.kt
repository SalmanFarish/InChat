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
 * Schedules a future inbox wake without keeping a failed immediate inbox request
 * at the head of the APPEND_OR_REPLACE work chain.
 *
 * This worker only enqueues the normal durable inbox worker; it never reads,
 * acknowledges, removes, or decrypts relay data itself.
 */
internal class EncryptedOlmInboxRetryWakeWorker(
    appContext: Context,
    workerParams: WorkerParameters,
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val ownerUserId = inputData.getString(KEY_OWNER_USER_ID).orEmpty()
        val recipientDeviceId = inputData.getString(KEY_RECIPIENT_DEVICE_ID).orEmpty()
        val retryAttempt = inputData.getInt(KEY_RETRY_ATTEMPT, 1).coerceAtLeast(1)
        val wakeReceivedAtMillis = inputData.getLong(KEY_WAKE_RECEIVED_AT, 0L)

        if (!ownerUserId.matches(USER_ID_PATTERN) ||
            !recipientDeviceId.matches(DEVICE_ID_PATTERN)
        ) {
            Log.e(TAG, "Deferred encrypted inbox wake has invalid account/device identifiers.")
            return Result.failure()
        }

        return try {
            EncryptedOlmInboxWorker.wake(
                context = applicationContext,
                ownerUserId = ownerUserId,
                recipientDeviceId = recipientDeviceId,
                wakeReceivedAtMillis = wakeReceivedAtMillis.takeIf { it > 0L },
                retryAttempt = retryAttempt,
            )
            Result.success()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Log.w(TAG, "Could not enqueue the deferred encrypted inbox wake.", error)
            Result.retry()
        }
    }

    companion object {
        private const val TAG = "EncryptedOlmInboxRetry"
        private const val KEY_OWNER_USER_ID = "owner_user_id"
        private const val KEY_RECIPIENT_DEVICE_ID = "recipient_device_id"
        private const val KEY_RETRY_ATTEMPT = "retry_attempt"
        private const val KEY_WAKE_RECEIVED_AT = "wake_received_at_millis"
        internal const val WORK_TAG = "encrypted_olm_inbox_retry_wake"
        private val USER_ID_PATTERN = Regex("[A-Za-z0-9_-]{1,128}")
        private val DEVICE_ID_PATTERN = Regex("[A-Za-z0-9_-]{1,64}")

        fun schedule(
            context: Context,
            ownerUserId: String,
            recipientDeviceId: String,
            retryAttempt: Int,
            wakeReceivedAtMillis: Long,
        ) {
            require(ownerUserId.matches(USER_ID_PATTERN))
            require(recipientDeviceId.matches(DEVICE_ID_PATTERN))
            require(retryAttempt > 0)

            val request = OneTimeWorkRequestBuilder<EncryptedOlmInboxRetryWakeWorker>()
                .setInitialDelay(
                    encryptedOlmInboxRetryDelayMillis(retryAttempt),
                    TimeUnit.MILLISECONDS,
                )
                .setInputData(
                    workDataOf(
                        KEY_OWNER_USER_ID to ownerUserId,
                        KEY_RECIPIENT_DEVICE_ID to recipientDeviceId,
                        KEY_RETRY_ATTEMPT to retryAttempt,
                        KEY_WAKE_RECEIVED_AT to wakeReceivedAtMillis,
                    ),
                )
                .addTag(WORK_TAG)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 10L, TimeUnit.SECONDS)
                .build()

            WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
                workName(ownerUserId, recipientDeviceId),
                // A newer failure updates the pending delay/attempt. This queue is
                // separate from immediate inbox work and cannot block a fresh wake.
                ExistingWorkPolicy.REPLACE,
                request,
            )
        }

        fun cancel(context: Context, ownerUserId: String, recipientDeviceId: String) {
            WorkManager.getInstance(context.applicationContext)
                .cancelUniqueWork(workName(ownerUserId, recipientDeviceId))
        }

        private fun workName(ownerUserId: String, recipientDeviceId: String) =
            "encrypted-olm-inbox-retry-$ownerUserId-$recipientDeviceId"
    }
}

/** Capped exponential recovery delay for remote inbox and durable receipt failures. */
internal fun encryptedOlmInboxRetryDelayMillis(attempt: Int): Long {
    val exponent = (attempt.coerceAtLeast(1) - 1).coerceAtMost(5)
    return (10_000L * (1L shl exponent)).coerceAtMost(MAX_INBOX_RETRY_DELAY_MILLIS)
}

internal const val MAX_INBOX_RETRY_DELAY_MILLIS = 300_000L
