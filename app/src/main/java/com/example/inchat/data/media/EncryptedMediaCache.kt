package com.example.inchat.data.media

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.example.inchat.crypto.EncryptedMediaEnvelope
import com.example.inchat.crypto.MediaEnvelopeCrypto
import com.example.inchat.data.model.Attachment
import com.example.inchat.data.model.Message
import com.example.inchat.data.repository.CloudflareAttachmentRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap

internal fun EncryptedMediaEnvelope.toAttachment(): Attachment {
    val serialized = JSONObject()
        .put("kind", kind)
        .put("mediaId", mediaId)
        .put("mediaKey", mediaKey)
        .put("nonce", nonce)
        .put("ciphertextHash", ciphertextHash)
        .put("mimeType", mimeType)
        .put("sizeBytes", sizeBytes)
        .put("durationMs", durationMs)
        .put("width", width)
        .put("height", height)
        .apply {
            if (fileName.isNotBlank()) {
                put("fileName", fileName)
            }
            if (thumbBase64.isNotBlank() && !viewOnce) {
                put("thumbBase64", thumbBase64)
            }
            if (viewOnce) {
                put("viewOnce", true)
            }
        }
        .toString()
    return Attachment(
        type = kind,
        storageKey = mediaId,
        fileName = serialized,
        mimeType = mimeType,
        sizeBytes = sizeBytes,
        viewOnce = viewOnce,
    )
}

internal fun Attachment.toMediaEnvelope(): EncryptedMediaEnvelope? {
    if (type !in setOf("photo", "audio", "video", "file") || fileName.isBlank()) return null
    return runCatching {
        val json = JSONObject(fileName)
        val isViewOnce = json.optBoolean("viewOnce", false)
        EncryptedMediaEnvelope(
            kind = json.getString("kind"),
            mediaId = json.getString("mediaId"),
            mediaKey = json.getString("mediaKey"),
            nonce = json.getString("nonce"),
            ciphertextHash = json.getString("ciphertextHash"),
            mimeType = json.getString("mimeType"),
            sizeBytes = json.getLong("sizeBytes"),
            durationMs = json.optLong("durationMs", 0L),
            width = json.optInt("width", 0),
            height = json.optInt("height", 0),
            fileName = json.optString("fileName", ""),
            thumbBase64 = if (isViewOnce) "" else json.optString("thumbBase64", ""),
            viewOnce = isViewOnce,
        ).also { EncryptedMediaEnvelope.validate(it) }
    }.getOrNull()
}

internal data class MediaDownloadState(
    val isDownloading: Boolean = false,
    val bytesRead: Long = 0L,
    val totalBytes: Long = 0L,
    val error: String? = null,
    val file: File? = null,
)

internal data class CachedMediaBreakdown(
    val photoBytes: Long = 0L,
    val photoCount: Int = 0,
    val audioBytes: Long = 0L,
    val audioCount: Int = 0,
    val videoBytes: Long = 0L,
    val videoCount: Int = 0,
) {
    val totalBytes: Long get() = photoBytes + audioBytes + videoBytes
    val totalCount: Int get() = photoCount + audioCount + videoCount
}

/**
 * Caches decrypted media files in app-private storage (`filesDir/inchat_media`)
 * after verifying SHA-256 and decrypting via [MediaEnvelopeCrypto].
 *
 * Downloads run in a long-lived [SupervisorJob] scope so scrolling in a
 * LazyColumn never aborts an active transfer.
 */
internal object EncryptedMediaCache {
    private const val DIR_NAME = "inchat_media"
    private const val PROGRESS_EMIT_STEP_BYTES = 64L * 1024L
    private const val MAX_DISK_CACHE_BYTES = 256L * 1024L * 1024L
    private val downloadLocks = ConcurrentHashMap<String, Mutex>()
    private val activeDownloadJobs = ConcurrentHashMap<String, Job>()
    private val repository by lazy { CloudflareAttachmentRepository() }
    private val downloadScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _downloadStates = MutableStateFlow<Map<String, MediaDownloadState>>(emptyMap())
    val downloadStates: StateFlow<Map<String, MediaDownloadState>> = _downloadStates.asStateFlow()

    private fun extensionForMime(mimeType: String): String = when (mimeType.lowercase()) {
        "image/gif" -> "gif"
        "image/webp" -> "webp"
        "image/jpeg" -> "jpg"
        "image/png" -> "png"
        "audio/mp4" -> "m4a"
        "audio/aac" -> "aac"
        "audio/ogg" -> "ogg"
        "video/mp4" -> "mp4"
        "application/pdf" -> "pdf"
        "text/plain" -> "txt"
        "text/csv" -> "csv"
        "application/json" -> "json"
        "application/zip" -> "zip"
        "application/msword" -> "doc"
        "application/vnd.openxmlformats-officedocument.wordprocessingml.document" -> "docx"
        "application/vnd.ms-excel" -> "xls"
        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet" -> "xlsx"
        "application/vnd.ms-powerpoint" -> "ppt"
        "application/vnd.openxmlformats-officedocument.presentationml.presentation" -> "pptx"
        else -> "bin"
    }

    fun cacheFileFor(context: Context, mediaId: String, mimeType: String): File {
        val dir = File(context.filesDir, DIR_NAME)
        if (!dir.exists()) dir.mkdirs()
        return File(dir, "$mediaId.${extensionForMime(mimeType)}")
    }

    private fun partialEncryptedFileFor(context: Context, mediaId: String): File {
        val dir = File(context.applicationContext.filesDir, DIR_NAME)
        if (!dir.exists()) dir.mkdirs()
        return File(dir, "$mediaId.enc.part")
    }

    private fun partialPlayableVideoFileFor(context: Context, mediaId: String): File {
        val dir = File(context.applicationContext.filesDir, DIR_NAME)
        if (!dir.exists()) dir.mkdirs()
        return File(dir, "$mediaId.partial.mp4")
    }

    fun getPartialVideoBytes(
        context: Context,
        envelope: EncryptedMediaEnvelope,
    ): Long {
        if (envelope.kind != "video" || envelope.viewOnce) return 0L
        val partFile = partialEncryptedFileFor(context, envelope.mediaId)
        return if (partFile.exists()) partFile.length().coerceAtLeast(0L) else 0L
    }

    suspend fun preparePartialPlayableVideo(
        context: Context,
        envelope: EncryptedMediaEnvelope,
    ): File? = withContext(Dispatchers.IO) {
        if (envelope.kind != "video" || envelope.viewOnce) return@withContext null
        val partFile = partialEncryptedFileFor(context, envelope.mediaId)
        if (!partFile.exists() || partFile.length() < 1024L) return@withContext null
        val partialBytes = runCatching { partFile.readBytes() }.getOrNull() ?: return@withContext null
        val decryptedPrefix = MediaEnvelopeCrypto.decryptPartialPrefix(
            partialCiphertext = partialBytes,
            mediaKeyBase64 = envelope.mediaKey,
            nonceBase64 = envelope.nonce,
        ) ?: return@withContext null
        val outFile = partialPlayableVideoFileFor(context, envelope.mediaId)
        val tmp = File(outFile.parentFile, "${outFile.name}.tmp")
        return@withContext runCatching {
            tmp.writeBytes(decryptedPrefix)
            if (!tmp.renameTo(outFile)) {
                tmp.copyTo(outFile, overwrite = true)
                tmp.delete()
            }
            outFile
        }.getOrNull()
    }

    fun saveDecryptedCopy(
        context: Context,
        mediaId: String,
        mimeType: String,
        plaintextBytes: ByteArray,
    ): File {
        val target = cacheFileFor(context, mediaId, mimeType)
        val tmp = File(target.parentFile, "${target.name}.tmp")
        tmp.writeBytes(plaintextBytes)
        if (!tmp.renameTo(target)) {
            tmp.copyTo(target, overwrite = true)
            tmp.delete()
        }
        partialEncryptedFileFor(context, mediaId).delete()
        partialPlayableVideoFileFor(context, mediaId).delete()
        trimDiskCacheIfNeeded(context, excludeFile = target)
        _downloadStates.update { current ->
            current + (mediaId to MediaDownloadState(isDownloading = false, file = target))
        }
        return target
    }

    private fun trimDiskCacheIfNeeded(context: Context, excludeFile: File? = null) {
        val dir = File(context.applicationContext.filesDir, DIR_NAME)
        if (!dir.exists()) return
        val files = dir.listFiles()
            ?.filter { it.isFile && !it.name.endsWith(".tmp") && !it.name.endsWith(".enc.part") }
            ?: return
        var totalBytes = files.sumOf { it.length().coerceAtLeast(0L) }
        if (totalBytes <= MAX_DISK_CACHE_BYTES) return
        val evictedIds = mutableSetOf<String>()
        val candidates = files
            .filter { excludeFile == null || it.absolutePath != excludeFile.absolutePath }
            .sortedBy { it.lastModified() }
        for (file in candidates) {
            if (totalBytes <= MAX_DISK_CACHE_BYTES) break
            val len = file.length().coerceAtLeast(0L)
            if (file.delete()) {
                totalBytes -= len
                evictedIds.add(file.nameWithoutExtension)
            }
        }
        if (evictedIds.isNotEmpty()) {
            _downloadStates.update { current -> current - evictedIds }
        }
    }

    fun getCachedIfPresent(
        context: Context,
        envelope: EncryptedMediaEnvelope,
    ): File? {
        val cached = cacheFileFor(context, envelope.mediaId, envelope.mimeType)
        return if (cached.exists() && cached.length() > 0L) cached else null
    }

    fun startDownload(
        context: Context,
        envelope: EncryptedMediaEnvelope,
    ) {
        val appContext = context.applicationContext
        val existing = getCachedIfPresent(appContext, envelope)
        if (existing != null) {
            _downloadStates.update { it + (envelope.mediaId to MediaDownloadState(file = existing)) }
            return
        }
        if (_downloadStates.value[envelope.mediaId]?.isDownloading == true) {
            return
        }

        _downloadStates.update {
            it + (
                envelope.mediaId to MediaDownloadState(
                    isDownloading = true,
                    bytesRead = 0L,
                    totalBytes = envelope.sizeBytes,
                )
            )
        }

        val job = downloadScope.launch {
            var lastEmittedBytes = 0L
            getOrDownloadDecrypted(
                context = appContext,
                envelope = envelope,
                onProgress = { read, total ->
                    if (!isActive || activeDownloadJobs[envelope.mediaId] == null) return@getOrDownloadDecrypted
                    val denom = if (total > 0L) total else envelope.sizeBytes
                    if (read - lastEmittedBytes >= PROGRESS_EMIT_STEP_BYTES || (denom > 0L && read >= denom)) {
                        lastEmittedBytes = read
                        _downloadStates.update { current ->
                            current + (
                                envelope.mediaId to MediaDownloadState(
                                    isDownloading = true,
                                    bytesRead = read,
                                    totalBytes = denom,
                                )
                            )
                        }
                    }
                },
            ).onSuccess { file ->
                _downloadStates.update { current ->
                    current + (envelope.mediaId to MediaDownloadState(isDownloading = false, file = file))
                }
            }.onFailure { err ->
                if (err is CancellationException) {
                    _downloadStates.update { it - envelope.mediaId }
                } else {
                    _downloadStates.update { current ->
                        current + (
                            envelope.mediaId to MediaDownloadState(
                                isDownloading = false,
                                error = err.localizedMessage ?: "Download failed",
                            )
                        )
                    }
                }
            }
        }
        activeDownloadJobs[envelope.mediaId] = job
        job.invokeOnCompletion {
            activeDownloadJobs.remove(envelope.mediaId, job)
        }
    }

    fun cancelDownload(mediaId: String) {
        if (mediaId.isBlank()) return
        activeDownloadJobs.remove(mediaId)?.cancel()
        _downloadStates.update { it - mediaId }
    }

    suspend fun getOrDownloadDecrypted(
        context: Context,
        envelope: EncryptedMediaEnvelope,
        onProgress: (bytesRead: Long, totalBytes: Long) -> Unit = { _, _ -> },
    ): Result<File> = withContext(Dispatchers.IO) {
        val cached = cacheFileFor(context, envelope.mediaId, envelope.mimeType)
        if (cached.exists() && cached.length() > 0L) {
            return@withContext Result.success(cached)
        }

        val lock = downloadLocks.getOrPut(envelope.mediaId) { Mutex() }
        lock.withLock {
            if (cached.exists() && cached.length() > 0L) {
                return@withLock Result.success(cached)
            }
            val partialFile = if (envelope.kind == "video" && !envelope.viewOnce) {
                partialEncryptedFileFor(context, envelope.mediaId)
            } else {
                null
            }
            val downloaded = repository.downloadEncryptedMedia(
                mediaId = envelope.mediaId,
                partialFile = partialFile,
                onProgress = onProgress,
            )
            val encryptedBytes = downloaded.getOrElse { return@withLock Result.failure(it) }
            val plaintext = runCatching {
                MediaEnvelopeCrypto.decrypt(
                    ciphertext = encryptedBytes,
                    mediaKeyBase64 = envelope.mediaKey,
                    nonceBase64 = envelope.nonce,
                    expectedSha256Hex = envelope.ciphertextHash,
                )
            }.getOrElse { return@withLock Result.failure(it) }

            val savedFile = saveDecryptedCopy(context, envelope.mediaId, envelope.mimeType, plaintext)
            if (!envelope.viewOnce &&
                (envelope.kind == "photo" || envelope.kind == "video") &&
                MediaPreferences.isAutoSaveToGalleryEnabled(context)
            ) {
                runCatching {
                    saveMediaToGallery(
                        context = context,
                        file = savedFile,
                        kind = envelope.kind,
                        mimeType = envelope.mimeType,
                    )
                }
            }
            Result.success(savedFile)
        }
    }

    fun deleteMedia(context: Context, mediaId: String, mimeType: String? = null) {
        if (mediaId.isBlank()) return
        val dir = File(context.applicationContext.filesDir, DIR_NAME)
        if (!dir.exists()) return
        if (!mimeType.isNullOrBlank()) {
            cacheFileFor(context.applicationContext, mediaId, mimeType).delete()
        } else {
            dir.listFiles { file -> file.name.startsWith("$mediaId.") }
                ?.forEach { it.delete() }
        }
        partialEncryptedFileFor(context.applicationContext, mediaId).delete()
        partialPlayableVideoFileFor(context.applicationContext, mediaId).delete()
        _downloadStates.update { it - mediaId }
    }

    fun deleteMediaForMessages(context: Context, messages: List<Message>) {
        if (messages.isEmpty()) return
        val appContext = context.applicationContext
        for (message in messages) {
            val envelope = message.attachment?.toMediaEnvelope() ?: continue
            deleteMedia(appContext, envelope.mediaId, envelope.mimeType)
        }
    }

    fun getStorageBreakdown(context: Context): CachedMediaBreakdown {
        val dir = File(context.applicationContext.filesDir, DIR_NAME)
        if (!dir.exists()) return CachedMediaBreakdown()
        var photoBytes = 0L
        var photoCount = 0
        var audioBytes = 0L
        var audioCount = 0
        var videoBytes = 0L
        var videoCount = 0

        dir.listFiles()?.forEach { file ->
            if (!file.isFile || file.name.endsWith(".tmp")) return@forEach
            val size = file.length().coerceAtLeast(0L)
            when (file.extension.lowercase()) {
                "webp", "jpg", "jpeg", "png" -> {
                    photoBytes += size
                    photoCount += 1
                }
                "m4a", "aac", "ogg" -> {
                    audioBytes += size
                    audioCount += 1
                }
                "mp4" -> {
                    videoBytes += size
                    videoCount += 1
                }
            }
        }
        return CachedMediaBreakdown(
            photoBytes = photoBytes,
            photoCount = photoCount,
            audioBytes = audioBytes,
            audioCount = audioCount,
            videoBytes = videoBytes,
            videoCount = videoCount,
        )
    }

    fun clearCachedMedia(
        context: Context,
        clearPhotos: Boolean,
        clearAudio: Boolean,
        clearVideos: Boolean,
    ): Long {
        val dir = File(context.applicationContext.filesDir, DIR_NAME)
        if (!dir.exists()) return 0L
        var freedBytes = 0L
        val removedIds = mutableSetOf<String>()

        dir.listFiles()?.forEach { file ->
            if (!file.isFile || file.name.endsWith(".tmp")) return@forEach
            val ext = file.extension.lowercase()
            val shouldDelete = when (ext) {
                "webp", "jpg", "jpeg", "png" -> clearPhotos
                "m4a", "aac", "ogg" -> clearAudio
                "mp4" -> clearVideos
                else -> false
            }
            if (shouldDelete) {
                val len = file.length().coerceAtLeast(0L)
                if (file.delete()) {
                    freedBytes += len
                    removedIds.add(file.nameWithoutExtension)
                }
            }
        }
        if (removedIds.isNotEmpty()) {
            _downloadStates.update { current -> current - removedIds }
        }
        return freedBytes
    }

    fun listCachedMedia(context: Context): List<CachedMediaItem> {
        val dir = File(context.applicationContext.filesDir, DIR_NAME)
        if (!dir.exists()) return emptyList()
        return dir.listFiles()
            ?.asSequence()
            ?.filter { it.isFile && !it.name.endsWith(".tmp") }
            ?.mapNotNull { file ->
                val type = when (file.extension.lowercase()) {
                    "webp", "jpg", "jpeg", "png" -> "photo"
                    "m4a", "aac", "ogg" -> "audio"
                    "mp4" -> "video"
                    else -> return@mapNotNull null
                }
                CachedMediaItem(
                    file = file,
                    mediaId = file.nameWithoutExtension,
                    type = type,
                    sizeBytes = file.length().coerceAtLeast(0L),
                    lastModifiedMs = file.lastModified(),
                )
            }
            ?.sortedByDescending { it.lastModifiedMs }
            ?.toList()
            .orEmpty()
    }

    fun deleteCachedFiles(context: Context, files: List<File>): Long {
        if (files.isEmpty()) return 0L
        var freedBytes = 0L
        val removedIds = mutableSetOf<String>()
        for (file in files) {
            if (!file.exists() || !file.isFile) continue
            val len = file.length().coerceAtLeast(0L)
            if (file.delete()) {
                freedBytes += len
                removedIds.add(file.nameWithoutExtension)
            }
        }
        if (removedIds.isNotEmpty()) {
            _downloadStates.update { current -> current - removedIds }
        }
        return freedBytes
    }
}

data class CachedMediaItem(
    val file: File,
    val mediaId: String,
    val type: String,
    val sizeBytes: Long,
    val lastModifiedMs: Long,
)

internal object ViewOnceMediaStore {
    private const val PREFS_NAME = "inchat_view_once_media"
    private const val KEY_OPENED_IDS = "opened_media_ids"
    private val _openedIds = MutableStateFlow<Set<String>>(emptySet())
    private var loaded = false

    fun observeOpenedIds(context: Context): StateFlow<Set<String>> {
        ensureLoaded(context.applicationContext)
        return _openedIds.asStateFlow()
    }

    fun isOpened(context: Context, mediaId: String): Boolean {
        if (mediaId.isBlank()) return false
        ensureLoaded(context.applicationContext)
        return mediaId in _openedIds.value
    }

    fun markOpened(context: Context, mediaId: String) {
        if (mediaId.isBlank()) return
        val appContext = context.applicationContext
        ensureLoaded(appContext)
        val updated = _openedIds.value + mediaId
        _openedIds.value = updated
        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putStringSet(KEY_OPENED_IDS, updated)
            .apply()
    }

    private fun ensureLoaded(appContext: Context) {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            val saved = appContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getStringSet(KEY_OPENED_IDS, emptySet())
                ?.toSet()
                .orEmpty()
            _openedIds.value = saved
            loaded = true
        }
    }
}

internal object MediaPreferences {
    private const val PREFS_NAME = "inchat_media_preferences"
    private const val KEY_AUTO_SAVE_TO_GALLERY = "auto_save_to_gallery"
    private val _autoSaveToGallery = MutableStateFlow(false)
    @Volatile
    private var loaded = false

    fun observeAutoSaveToGallery(context: Context): StateFlow<Boolean> {
        ensureLoaded(context.applicationContext)
        return _autoSaveToGallery.asStateFlow()
    }

    fun isAutoSaveToGalleryEnabled(context: Context): Boolean {
        ensureLoaded(context.applicationContext)
        return _autoSaveToGallery.value
    }

    fun setAutoSaveToGalleryEnabled(context: Context, enabled: Boolean) {
        val appContext = context.applicationContext
        ensureLoaded(appContext)
        _autoSaveToGallery.value = enabled
        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_AUTO_SAVE_TO_GALLERY, enabled)
            .apply()
    }

    private fun ensureLoaded(appContext: Context) {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            val enabled = appContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getBoolean(KEY_AUTO_SAVE_TO_GALLERY, false)
            _autoSaveToGallery.value = enabled
            loaded = true
        }
    }
}

internal suspend fun saveMediaToGallery(
    context: Context,
    file: File,
    kind: String,
    mimeType: String,
): Boolean = withContext(Dispatchers.IO) {
    if (!file.exists()) return@withContext false
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return@withContext false
    val isVideo = kind == "video"
    val resolvedMime = mimeType.ifBlank {
        if (isVideo) "video/mp4" else "image/webp"
    }
    val ext = when {
        resolvedMime.contains("mp4", ignoreCase = true) -> "mp4"
        resolvedMime.contains("webp", ignoreCase = true) -> "webp"
        resolvedMime.contains("png", ignoreCase = true) -> "png"
        resolvedMime.contains("jpeg", ignoreCase = true) || resolvedMime.contains("jpg", ignoreCase = true) -> "jpg"
        isVideo -> "mp4"
        else -> "jpg"
    }
    val fileName = "InChat_${System.currentTimeMillis()}.$ext"
    val collection = if (isVideo) {
        MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
    } else {
        MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
    }
    val values = ContentValues().apply {
        put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
        put(MediaStore.MediaColumns.MIME_TYPE, resolvedMime)
        put(
            MediaStore.MediaColumns.RELATIVE_PATH,
            if (isVideo) "${Environment.DIRECTORY_MOVIES}/InChat" else "${Environment.DIRECTORY_PICTURES}/InChat",
        )
        put(MediaStore.MediaColumns.IS_PENDING, 1)
    }
    val resolver = context.applicationContext.contentResolver
    val itemUri = resolver.insert(collection, values) ?: return@withContext false
    return@withContext runCatching {
        resolver.openOutputStream(itemUri)?.use { out ->
            file.inputStream().use { input ->
                input.copyTo(out, bufferSize = 64 * 1024)
            }
        } ?: error("Could not open gallery output stream")
        values.clear()
        values.put(MediaStore.MediaColumns.IS_PENDING, 0)
        resolver.update(itemUri, values, null, null)
        true
    }.getOrElse {
        runCatching { resolver.delete(itemUri, null, null) }
        false
    }
}
