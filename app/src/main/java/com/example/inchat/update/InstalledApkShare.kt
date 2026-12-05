package com.example.inchat.update

import android.content.ClipData
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Prepares the currently installed, single-file InChat APK for Android's system sharesheet.
 * It never installs or executes the APK.
 */
object InstalledApkShare {
    private const val APK_MIME_TYPE = "application/vnd.android.package-archive"

    suspend fun createShareIntent(context: Context): Intent = withContext(Dispatchers.IO) {
        val appInfo = context.packageManager.getApplicationInfo(context.packageName, 0)
        require(appInfo.splitSourceDirs.isNullOrEmpty()) {
            "This installation uses split APKs. A single APK cannot be shared safely. Share a universal APK build instead."
        }

        val sourceApk = File(appInfo.sourceDir)
        require(sourceApk.isFile && sourceApk.length() > 0L) {
            "The installed InChat APK could not be found."
        }

        val shareDirectory = File(context.cacheDir, "shared_apk")
        check(shareDirectory.exists() || shareDirectory.mkdirs()) {
            "Could not prepare the APK for sharing."
        }

        val temporaryApk = File(shareDirectory, "inchat.apk.tmp")
        val shareableApk = File(shareDirectory, "inchat.apk")
        try {
            sourceApk.inputStream().buffered().use { input ->
                temporaryApk.outputStream().buffered().use { output ->
                    input.copyTo(output)
                }
            }
            check(temporaryApk.length() == sourceApk.length()) {
                "The APK copy was incomplete. Please try again."
            }
            if (shareableApk.exists()) {
                check(shareableApk.delete()) { "Could not replace the previous shared APK." }
            }
            check(temporaryApk.renameTo(shareableApk)) {
                "Could not finish preparing the APK for sharing."
            }
        } catch (failure: Exception) {
            temporaryApk.delete()
            throw failure
        }

        val apkUri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.updates",
            shareableApk
        )
        Intent(Intent.ACTION_SEND).apply {
            type = APK_MIME_TYPE
            putExtra(Intent.EXTRA_STREAM, apkUri)
            clipData = ClipData.newUri(context.contentResolver, "InChat APK", apkUri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }
}
