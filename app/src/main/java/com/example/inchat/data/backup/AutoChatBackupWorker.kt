package com.example.inchat.data.backup

import android.content.Context
import android.util.Log
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.google.firebase.auth.FirebaseAuth
import java.util.concurrent.TimeUnit

class AutoChatBackupWorker(
    appContext: Context,
    workerParams: WorkerParameters,
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return Result.success()
        val status = BackupPreferences.load(applicationContext, uid)
        if (status.schedule == BackupSchedule.OFF) return Result.success()

        return when (val auth = GoogleDriveAuthHelper.authorize(applicationContext)) {
            is DriveAuthOutcome.Authorized -> {
                runCatching {
                    ChatBackupManager.createAndUploadBackup(
                        context = applicationContext,
                        uid = uid,
                        accessToken = auth.accessToken,
                    )
                }.fold(
                    onSuccess = { Result.success() },
                    onFailure = { err ->
                        Log.w("AutoChatBackupWorker", "Scheduled backup failed", err)
                        if (err is DriveAuthExpiredException) {
                            BackupPreferences.setLastBackupError(
                                applicationContext,
                                uid,
                                "Google Drive permission expired. Open Chat backup to reconnect.",
                            )
                            Result.success()
                        } else {
                            BackupPreferences.setLastBackupError(
                                applicationContext,
                                uid,
                                err.message ?: "Automatic backup failed. Will retry later.",
                            )
                            Result.retry()
                        }
                    },
                )
            }
            is DriveAuthOutcome.NeedsResolution -> {
                BackupPreferences.setLastBackupError(
                    applicationContext,
                    uid,
                    "Google Drive permission expired. Open Chat backup to reconnect.",
                )
                Result.success()
            }
            is DriveAuthOutcome.Failed -> {
                BackupPreferences.setLastBackupError(applicationContext, uid, auth.message)
                Result.retry()
            }
        }
    }

    companion object {
        private fun workName(uid: String) = "inchat_auto_backup_$uid"

        fun syncSchedule(context: Context, uid: String, schedule: BackupSchedule) {
            val wm = WorkManager.getInstance(context.applicationContext)
            val intervalDays = schedule.intervalDays
            if (intervalDays == null) {
                wm.cancelUniqueWork(workName(uid))
                return
            }

            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.UNMETERED)
                .setRequiresBatteryNotLow(true)
                .build()

            val request = PeriodicWorkRequestBuilder<AutoChatBackupWorker>(
                intervalDays,
                TimeUnit.DAYS,
            )
                .setConstraints(constraints)
                .build()

            wm.enqueueUniquePeriodicWork(
                workName(uid),
                ExistingPeriodicWorkPolicy.UPDATE,
                request,
            )
        }
    }
}
