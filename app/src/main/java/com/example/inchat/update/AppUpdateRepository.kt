package com.example.inchat.update

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.net.Uri
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.security.MessageDigest

internal data class AppVersion(private val parts: List<Long>) : Comparable<AppVersion> {
    override fun compareTo(other: AppVersion): Int {
        for (index in 0 until maxOf(parts.size, other.parts.size)) {
            val left = parts.getOrElse(index) { 0L }
            val right = other.parts.getOrElse(index) { 0L }
            if (left != right) return left.compareTo(right)
        }
        return 0
    }

    override fun toString(): String = parts.joinToString(".")

    companion object {
        private val pattern = Regex("^v?([0-9]+(?:\\.[0-9]+){1,3})$")

        fun parse(value: String?): AppVersion? {
            val match = pattern.matchEntire(value?.trim().orEmpty()) ?: return null
            val parts = match.groupValues[1].split(".").map { it.toLongOrNull() ?: return null }
            return AppVersion(parts)
        }
    }
}

internal data class AvailableAppUpdate(
    val versionName: String,
    val releaseNotes: String,
    val releasePageUrl: String,
    internal val downloadUrl: String,
    internal val sha256: String,
    internal val sizeBytes: Long,
    internal val version: AppVersion
)

internal sealed interface AppUpdateCheckResult {
    data object NoPublicRelease : AppUpdateCheckResult
    data class UpToDate(val currentVersionName: String) : AppUpdateCheckResult
    data class Available(val update: AvailableAppUpdate) : AppUpdateCheckResult
}

internal object AppUpdateRepository {
    private const val RELEASE_API_URL =
        "https://api.github.com/repos/SalmanFarish/InChat/releases/latest"
    private const val APK_ASSET_NAME = "InChat.apk"
    private const val MAX_APK_SIZE_BYTES = 180L * 1024L * 1024L

    suspend fun checkForUpdate(context: Context): AppUpdateCheckResult =
        withContext(Dispatchers.IO) {
            val installedVersionName = installedPackageInfo(context).versionName
                ?: throw IllegalStateException("Could not read the installed InChat version.")

            val connection = (URL(RELEASE_API_URL).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 15_000
                readTimeout = 20_000
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "InChat-Android-Updater")
                setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
                instanceFollowRedirects = true
            }

            try {
                val responseCode = connection.responseCode
                if (responseCode == HttpURLConnection.HTTP_NOT_FOUND) {
                    return@withContext AppUpdateCheckResult.NoPublicRelease
                }
                if (responseCode != HttpURLConnection.HTTP_OK) {
                    throw IllegalStateException("GitHub could not be reached (HTTP $responseCode).")
                }
                require(connection.url.protocol == "https" && connection.url.host == "api.github.com") {
                    "GitHub returned an unexpected update-check destination."
                }

                val release = connection.inputStream.bufferedReader(Charsets.UTF_8).use {
                    JSONObject(it.readText())
                }
                if (release.optBoolean("draft") || release.optBoolean("prerelease")) {
                    return@withContext AppUpdateCheckResult.NoPublicRelease
                }

                val tagName = release.optString("tag_name")
                val releaseVersion = AppVersion.parse(tagName)
                    ?: throw IllegalStateException(
                        "The latest release tag must use a stable version such as v1.2.3."
                    )
                val currentVersion = AppVersion.parse(installedVersionName)
                    ?: throw IllegalStateException(
                        "The installed version name cannot be compared with GitHub releases."
                    )

                if (releaseVersion <= currentVersion) {
                    return@withContext AppUpdateCheckResult.UpToDate(installedVersionName)
                }

                val assets = release.optJSONArray("assets")
                    ?: throw IllegalStateException("The latest release has no APK asset.")
                val asset = (0 until assets.length())
                    .map { assets.getJSONObject(it) }
                    .firstOrNull { it.optString("name") == APK_ASSET_NAME }
                    ?: throw IllegalStateException(
                        "The latest release does not contain the required $APK_ASSET_NAME file."
                    )

                val downloadUrl = asset.optString("browser_download_url")
                val downloadUri = runCatching { URI(downloadUrl) }.getOrNull()
                require(
                    downloadUri != null &&
                        downloadUri.scheme == "https" &&
                        downloadUri.host == "github.com" &&
                        downloadUri.path.startsWith(
                            "/SalmanFarish/InChat/releases/download/"
                        )
                ) {
                    "The release APK link is not a trusted InChat GitHub release URL."
                }

                val digest = asset.optString("digest")
                require(Regex("^sha256:[a-fA-F0-9]{64}$").matches(digest)) {
                    "GitHub did not provide a valid SHA-256 checksum for the release APK."
                }

                val size = asset.optLong("size", -1L)
                require(size in 1L..MAX_APK_SIZE_BYTES) {
                    "The release APK has an invalid or unsupported file size."
                }

                val releasePageUrl = release.optString("html_url")
                val releasePageUri = runCatching { URI(releasePageUrl) }.getOrNull()
                require(
                    releasePageUri != null &&
                        releasePageUri.scheme == "https" &&
                        releasePageUri.host == "github.com"
                ) {
                    "GitHub returned an invalid release page link."
                }

                AppUpdateCheckResult.Available(
                    AvailableAppUpdate(
                        versionName = releaseVersion.toString(),
                        releaseNotes = release.optString("body").trim(),
                        releasePageUrl = releasePageUrl,
                        downloadUrl = downloadUrl,
                        sha256 = digest.removePrefix("sha256:").lowercase(),
                        sizeBytes = size,
                        version = releaseVersion
                    )
                )
            } finally {
                connection.disconnect()
            }
        }

    suspend fun downloadAndVerify(
        context: Context,
        update: AvailableAppUpdate,
        onProgress: suspend (Int) -> Unit
    ): File = withContext(Dispatchers.IO) {
        val updatesDirectory = File(context.filesDir, "updates")
        check(updatesDirectory.exists() || updatesDirectory.mkdirs()) {
            "Could not prepare secure update storage."
        }

        val safeVersion = update.versionName.replace('.', '_')
        val temporaryFile = File(updatesDirectory, "inchat-$safeVersion.apk.part")
        val finalFile = File(updatesDirectory, "inchat-$safeVersion.apk")
        temporaryFile.delete()
        finalFile.delete()

        val connection = (URL(update.downloadUrl).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 20_000
            readTimeout = 45_000
            setRequestProperty("User-Agent", "InChat-Android-Updater")
            setRequestProperty("Accept", "application/octet-stream")
            instanceFollowRedirects = true
        }

        try {
            val responseCode = connection.responseCode
            if (responseCode != HttpURLConnection.HTTP_OK) {
                throw IllegalStateException("The APK download failed (HTTP $responseCode).")
            }

            val finalUri = connection.url.toURI()
            val finalHost = finalUri.host.orEmpty()
            require(
                finalUri.scheme == "https" &&
                    (finalHost == "github.com" || finalHost.endsWith(".githubusercontent.com"))
            ) {
                "The APK download was redirected to an untrusted destination."
            }

            val contentLength = connection.contentLengthLong
            if (contentLength > 0L && contentLength != update.sizeBytes) {
                throw IllegalStateException("The downloaded APK size does not match GitHub's release metadata.")
            }

            val digest = MessageDigest.getInstance("SHA-256")
            var downloadedBytes = 0L
            onProgress(0)

            connection.inputStream.buffered().use { input ->
                temporaryFile.outputStream().buffered().use { output ->
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        downloadedBytes += count
                        require(downloadedBytes <= update.sizeBytes && downloadedBytes <= MAX_APK_SIZE_BYTES) {
                            "The APK download exceeded its declared size."
                        }
                        digest.update(buffer, 0, count)
                        output.write(buffer, 0, count)
                        val percent = ((downloadedBytes * 100L) / update.sizeBytes).toInt()
                        onProgress(percent.coerceIn(0, 100))
                    }
                }
            }

            require(downloadedBytes == update.sizeBytes) {
                "The APK download is incomplete."
            }
            val actualDigest = digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
            require(actualDigest == update.sha256) {
                "The APK checksum does not match GitHub. The file was discarded."
            }

            verifyApkMatchesInstalledApp(context, temporaryFile, update)

            check(temporaryFile.renameTo(finalFile)) {
                "The verified APK could not be saved."
            }
            onProgress(100)
            finalFile
        } catch (failure: Exception) {
            temporaryFile.delete()
            finalFile.delete()
            throw failure
        } finally {
            connection.disconnect()
        }
    }

    @Suppress("DEPRECATION")
    private fun installedPackageInfo(context: Context): PackageInfo {
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            PackageManager.GET_SIGNATURES
        }
        return context.packageManager.getPackageInfo(context.packageName, flags)
    }

    @Suppress("DEPRECATION")
    private fun verifyApkMatchesInstalledApp(
        context: Context,
        apkFile: File,
        update: AvailableAppUpdate
    ) {
        val packageManager = context.packageManager
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            PackageManager.GET_SIGNATURES
        }

        val installed = packageManager.getPackageInfo(context.packageName, flags)
        val candidate = packageManager.getPackageArchiveInfo(apkFile.absolutePath, flags)
            ?: throw IllegalStateException("Android could not read the downloaded APK.")

        require(candidate.packageName == context.packageName) {
            "This release APK is not the InChat app."
        }

        val candidateVersion = AppVersion.parse(candidate.versionName)
        require(candidateVersion != null && candidateVersion.compareTo(update.version) == 0) {
            "The APK version does not match the GitHub release tag."
        }

        val installedCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            installed.longVersionCode
        } else {
            installed.versionCode.toLong()
        }
        val candidateCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            candidate.longVersionCode
        } else {
            candidate.versionCode.toLong()
        }
        require(candidateCode > installedCode) {
            "The release APK is not newer than the installed InChat version."
        }

        fun signerDigests(info: PackageInfo): Set<String> {
            val signatures: Array<Signature>? =
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    info.signingInfo?.apkContentsSigners
                } else {
                    info.signatures
                }
            return signatures.orEmpty().map { signature ->
                MessageDigest.getInstance("SHA-256")
                    .digest(signature.toByteArray())
                    .joinToString("") { "%02x".format(it.toInt() and 0xff) }
            }.toSet()
        }

        val installedSigners = signerDigests(installed)
        val candidateSigners = signerDigests(candidate)
        require(installedSigners.isNotEmpty() && installedSigners == candidateSigners) {
            "This APK is not signed with the same certificate as your installed InChat app."
        }
    }
}
