package com.example.inchat.ui.profile

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.example.inchat.InChatApplication
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Telegram-style two-level profile photo cache:
 * - L1: In-memory LruCache<String, ImageBitmap> for 0 ms UI rendering without
 *       re-decoding Base64/JPEG on every scroll or screen transition.
 * - L2: Persistent disk cache in `cacheDir/pf_cache/{uid}.dat` so avatars render
 *       immediately on cold app launch before Firebase RTDB responds.
 */
object ProfilePhotoCache {

    private const val CACHE_DIR_NAME = "pf_cache"
    private const val MAX_MEMORY_CACHE_BYTES = 24 * 1024 * 1024
    private const val MAX_DISK_CACHE_BYTES = 64L * 1024L * 1024L
    private val diskTrimLock = Any()

    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val memoryCache: LruCache<String, ImageBitmap> =
        object : LruCache<String, ImageBitmap>(
            minOf(
                MAX_MEMORY_CACHE_BYTES,
                (Runtime.getRuntime().maxMemory() / 8L).toInt().coerceAtLeast(4 * 1024 * 1024),
            ),
        ) {
            override fun sizeOf(key: String, value: ImageBitmap): Int {
                return (value.width * value.height * 4).coerceAtLeast(1)
            }
        }

    private val userPhotoStringCache = ConcurrentHashMap<String, String>()

    private fun cacheDir(): File {
        val dir = File(InChatApplication.instance.cacheDir, CACHE_DIR_NAME)
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    private fun safeFileName(uid: String): String =
        uid.replace(Regex("[^A-Za-z0-9_-]"), "_") + ".dat"

    private fun cacheKey(photoValue: String): String =
        "${photoValue.length}:${photoValue.hashCode()}:${photoValue.takeLast(16)}"

    fun getFromMemory(photoValue: String): ImageBitmap? {
        if (photoValue.isBlank()) return null
        return memoryCache.get(cacheKey(photoValue))
    }

    suspend fun getOrDecode(photoValue: String): ImageBitmap? {
        if (photoValue.isBlank()) return null
        getFromMemory(photoValue)?.let { return it }
        return withContext(Dispatchers.IO) {
            getFromMemory(photoValue)?.let { return@withContext it }
            val bitmap = decodeBase64Bitmap(photoValue) ?: return@withContext null
            val imageBitmap = bitmap.asImageBitmap()
            memoryCache.put(cacheKey(photoValue), imageBitmap)
            imageBitmap
        }
    }

    fun getCachedPhotoString(uid: String): String? {
        if (uid.isBlank()) return null
        userPhotoStringCache[uid]?.let { return it }
        // Never block the main thread on disk I/O; warm asynchronously for next read.
        ioScope.launch {
            loadFromDisk(uid)
        }
        return null
    }

    suspend fun getCachedPhotoStringAsync(uid: String): String? {
        if (uid.isBlank()) return null
        userPhotoStringCache[uid]?.let { return it }
        return withContext(Dispatchers.IO) {
            userPhotoStringCache[uid] ?: loadFromDisk(uid)
        }
    }

    /**
     * Preloads disk-cached photo strings and decodes their ImageBitmaps into L1
     * memoryCache in parallel on Dispatchers.IO so the initial chat list renders
     * avatars synchronously on its first frame without placeholder pop-in.
     */
    suspend fun prewarmCacheForIds(ids: Collection<String>) {
        val uniqueIds = ids.asSequence()
            .filter { it.isNotBlank() }
            .distinct()
            .toList()
        if (uniqueIds.isEmpty()) return

        withContext(Dispatchers.IO) {
            coroutineScope {
                uniqueIds.map { id ->
                    async {
                        val cached = userPhotoStringCache[id]
                        if (cached != null) {
                            if (cached.startsWith("data:image/", ignoreCase = true) && getFromMemory(cached) == null) {
                                decodeBase64Bitmap(cached)?.let { bmp ->
                                    memoryCache.put(cacheKey(cached), bmp.asImageBitmap())
                                }
                            }
                        } else {
                            loadFromDisk(id)
                        }
                    }
                }.awaitAll()
            }
        }
    }

    private fun loadFromDisk(uid: String): String? {
        return runCatching {
            val file = File(cacheDir(), safeFileName(uid))
            if (!file.exists()) return@runCatching null
            val loaded = file.readText(Charsets.UTF_8)
            if (loaded.isBlank()) return@runCatching null
            userPhotoStringCache[uid] = loaded
            if (loaded.startsWith("data:image/", ignoreCase = true) && getFromMemory(loaded) == null) {
                decodeBase64Bitmap(loaded)?.let { bmp ->
                    memoryCache.put(cacheKey(loaded), bmp.asImageBitmap())
                }
            }
            loaded
        }.getOrNull()
    }

    fun savePhotoForUser(uid: String, photoValue: String) {
        if (uid.isBlank()) return
        val trimmed = photoValue.trim()
        if (trimmed.isBlank()) {
            userPhotoStringCache.remove(uid)
            ioScope.launch {
                runCatching { File(cacheDir(), safeFileName(uid)).delete() }
            }
            return
        }

        val previous = userPhotoStringCache[uid]
        if (previous == trimmed) return
        userPhotoStringCache[uid] = trimmed

        ioScope.launch {
            runCatching {
                val file = File(cacheDir(), safeFileName(uid))
                file.writeText(trimmed, Charsets.UTF_8)
                trimDiskCacheIfNeeded(excludeFile = file)
                if (trimmed.startsWith("data:image/", ignoreCase = true) && getFromMemory(trimmed) == null) {
                    decodeBase64Bitmap(trimmed)?.let { bmp ->
                        memoryCache.put(cacheKey(trimmed), bmp.asImageBitmap())
                    }
                }
            }
        }
    }

    private fun trimDiskCacheIfNeeded(excludeFile: File? = null) {
        synchronized(diskTrimLock) {
            val dir = cacheDir()
            val files = dir.listFiles()?.filter { it.isFile } ?: return
            var totalBytes = files.sumOf { it.length().coerceAtLeast(0L) }
            if (totalBytes <= MAX_DISK_CACHE_BYTES) return
            val candidates = files
                .filter { excludeFile == null || it.absolutePath != excludeFile.absolutePath }
                .sortedBy { it.lastModified() }
            for (file in candidates) {
                if (totalBytes <= MAX_DISK_CACHE_BYTES) break
                val len = file.length().coerceAtLeast(0L)
                if (file.delete()) {
                    totalBytes -= len
                }
            }
        }
    }

    private fun decodeBase64Bitmap(value: String): Bitmap? {
        if (!value.startsWith("data:image/", ignoreCase = true)) return null
        val separatorIndex = value.indexOf(',')
        if (separatorIndex < 0) return null
        val base64Data = value.substring(separatorIndex + 1).trim()
        if (base64Data.isBlank()) return null
        return try {
            val imageBytes = Base64.decode(base64Data, Base64.DEFAULT)
            BitmapFactory.decodeByteArray(imageBytes, 0, imageBytes.size)
        } catch (_: Exception) {
            null
        }
    }
}
