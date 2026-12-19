package com.example.inchat.data.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.media.ExifInterface
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import com.example.inchat.crypto.MediaEnvelopeCrypto
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.max
import kotlin.math.roundToInt

internal data class PreparedMedia(
    val kind: String,
    val mimeType: String,
    val bytes: ByteArray,
    val durationMs: Long = 0L,
    val width: Int = 0,
    val height: Int = 0,
    val thumbBase64: String = "",
    val fileName: String = "",
)

/**
 * Validates, compresses, and strips metadata from photos, audio, short video clips,
 * and documents/files before local AEAD encryption.
 */
internal object MediaPreprocessor {
    private const val MAX_PHOTO_DIMENSION_PX = 2048
    private const val TARGET_PHOTO_MAX_BYTES = 1_500 * 1024
    private const val MAX_GIF_BYTES = 8 * 1024 * 1024
    private const val MAX_AUDIO_BYTES = 2 * 1024 * 1024
    private const val MAX_VIDEO_BYTES = MediaEnvelopeCrypto.MAX_PLAINTEXT_BYTES
    private const val MAX_FILE_BYTES = MediaEnvelopeCrypto.MAX_PLAINTEXT_BYTES

    private val PHOTO_MIMES = setOf("image/jpeg", "image/png", "image/webp")
    private val GIF_MIME = "image/gif"
    private val AUDIO_MIMES = setOf("audio/mp4", "audio/aac", "audio/ogg")
    private val VIDEO_MIMES = setOf("video/mp4")

    fun prepareFromUri(context: Context, uri: Uri): Result<PreparedMedia> = runCatching {
        val resolver = context.contentResolver
        val rawMime = resolver.getType(uri)?.lowercase()?.trim()
            ?: inferMimeFromFileUri(uri)
        when {
            rawMime == GIF_MIME -> prepareGif(context, uri)
            rawMime in PHOTO_MIMES -> preparePhoto(context, uri)
            rawMime in VIDEO_MIMES -> prepareVideo(context, uri)
            rawMime in AUDIO_MIMES -> prepareAudioFromUri(context, uri, rawMime)
            else -> prepareDocument(context, uri, rawMime)
        }
    }

    private fun prepareDocument(context: Context, uri: Uri, resolvedMime: String): PreparedMedia {
        val displayName = queryDisplayName(context, uri)
            ?.trim()
            ?.take(200)
            ?.ifBlank { null }
            ?: "Document"
        val mime = resolvedMime
            .substringBefore(';')
            .trim()
            .lowercase()
            .takeIf { it.contains('/') }
            ?: inferDocumentMime(displayName)
        val bytes = readLimitedUriBytes(
            context = context,
            uri = uri,
            maxBytes = MAX_FILE_BYTES,
            tooLargeMessage = "File exceeds the 24 MiB limit.",
        )
        return PreparedMedia(
            kind = "file",
            mimeType = mime,
            bytes = bytes,
            fileName = displayName,
        )
    }

    private fun queryDisplayName(context: Context, uri: Uri): String? {
        runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) {
                        val name = cursor.getString(idx)
                        if (!name.isNullOrBlank()) return name
                    }
                }
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/')
    }

    private fun inferDocumentMime(name: String): String {
        val lower = name.lowercase()
        return when {
            lower.endsWith(".pdf") -> "application/pdf"
            lower.endsWith(".txt") || lower.endsWith(".log") || lower.endsWith(".md") -> "text/plain"
            lower.endsWith(".csv") -> "text/csv"
            lower.endsWith(".json") -> "application/json"
            lower.endsWith(".zip") -> "application/zip"
            lower.endsWith(".doc") -> "application/msword"
            lower.endsWith(".docx") -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
            lower.endsWith(".xls") -> "application/vnd.ms-excel"
            lower.endsWith(".xlsx") -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
            lower.endsWith(".ppt") -> "application/vnd.ms-powerpoint"
            lower.endsWith(".pptx") -> "application/vnd.openxmlformats-officedocument.presentationml.presentation"
            else -> "application/octet-stream"
        }
    }

    private fun prepareGif(context: Context, uri: Uri): PreparedMedia {
        val bytes = readLimitedUriBytes(
            context = context,
            uri = uri,
            maxBytes = MAX_GIF_BYTES,
            tooLargeMessage = "GIF exceeds the 8 MiB limit.",
        )
        val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        val width = decoded?.width ?: 0
        val height = decoded?.height ?: 0
        val thumbBase64 = if (decoded != null) {
            try {
                encodeTinyThumbnailBase64(decoded)
            } finally {
                decoded.recycle()
            }
        } else {
            ""
        }
        return PreparedMedia(
            kind = "photo",
            mimeType = GIF_MIME,
            bytes = bytes,
            width = width,
            height = height,
            thumbBase64 = thumbBase64,
        )
    }

    fun preparePhoto(context: Context, uri: Uri): PreparedMedia {
        val bitmap = decodeScaledBitmap(context, uri, MAX_PHOTO_DIMENSION_PX)
        try {
            val format = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                Bitmap.CompressFormat.WEBP_LOSSY
            } else {
                @Suppress("DEPRECATION")
                Bitmap.CompressFormat.WEBP
            }

            var quality = 90
            var compressed: ByteArray
            do {
                val out = ByteArrayOutputStream()
                bitmap.compress(format, quality, out)
                compressed = out.toByteArray()
                quality -= 5
            } while (compressed.size > TARGET_PHOTO_MAX_BYTES && quality >= 75)

            require(compressed.isNotEmpty() && compressed.size <= MediaEnvelopeCrypto.MAX_PLAINTEXT_BYTES) {
                "Photo is too large after compression."
            }
            val thumbBase64 = encodeTinyThumbnailBase64(bitmap)
            return PreparedMedia(
                kind = "photo",
                mimeType = "image/webp",
                bytes = compressed,
                width = bitmap.width,
                height = bitmap.height,
                thumbBase64 = thumbBase64,
            )
        } finally {
            bitmap.recycle()
        }
    }

    fun prepareAudioFile(file: File, mimeType: String = "audio/mp4"): PreparedMedia {
        val cleanMime = mimeType.lowercase().trim()
        require(cleanMime in AUDIO_MIMES) { "Unsupported audio format: $cleanMime" }
        require(file.exists() && file.length() in 1L..MAX_AUDIO_BYTES.toLong()) {
            "Audio clip exceeds the 2 MiB limit."
        }
        val durationMs = readDurationMs(file.absolutePath)
        return PreparedMedia(
            kind = "audio",
            mimeType = cleanMime,
            bytes = file.readBytes(),
            durationMs = durationMs,
        )
    }

    private fun prepareAudioFromUri(context: Context, uri: Uri, mimeType: String): PreparedMedia {
        val bytes = readLimitedUriBytes(context, uri, MAX_AUDIO_BYTES, "Audio clip exceeds the 2 MiB limit.")
        val retriever = MediaMetadataRetriever()
        val durationMs = try {
            retriever.setDataSource(context, uri)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        } catch (_: Exception) {
            0L
        } finally {
            runCatching { retriever.release() }
        }
        return PreparedMedia(
            kind = "audio",
            mimeType = mimeType,
            bytes = bytes,
            durationMs = durationMs.coerceAtLeast(0L),
        )
    }

    private fun prepareVideo(context: Context, uri: Uri): PreparedMedia {
        val bytes = readLimitedUriBytes(
            context,
            uri,
            MAX_VIDEO_BYTES,
            "Video clip exceeds the 24 MiB limit. Trim or send a shorter clip.",
        )
        val retriever = MediaMetadataRetriever()
        var durationMs = 0L
        var width = 0
        var height = 0
        var thumbBase64 = ""
        try {
            retriever.setDataSource(context, uri)
            durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull()?.coerceAtLeast(0L) ?: 0L
            val rawW = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                ?.toIntOrNull()?.coerceAtLeast(0) ?: 0
            val rawH = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                ?.toIntOrNull()?.coerceAtLeast(0) ?: 0
            val rotation = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)
                ?.toIntOrNull() ?: 0
            if (rotation == 90 || rotation == 270) {
                width = rawH
                height = rawW
            } else {
                width = rawW
                height = rawH
            }
            val frame = retriever.getFrameAtTime(0)
            if (frame != null) {
                try {
                    thumbBase64 = encodeTinyThumbnailBase64(frame)
                } finally {
                    frame.recycle()
                }
            }
        } catch (_: Exception) {
            // Best-effort metadata; encrypted bytes are still valid MP4.
        } finally {
            runCatching { retriever.release() }
        }
        return PreparedMedia(
            kind = "video",
            mimeType = "video/mp4",
            bytes = bytes,
            durationMs = durationMs,
            width = width,
            height = height,
            thumbBase64 = thumbBase64,
        )
    }

    private fun encodeTinyThumbnailBase64(source: Bitmap): String {
        val maxDim = max(source.width, source.height).coerceAtLeast(1)
        val targetMax = 32
        val scale = targetMax.toFloat() / maxDim.toFloat()
        val w = (source.width * scale).roundToInt().coerceIn(1, targetMax)
        val h = (source.height * scale).roundToInt().coerceIn(1, targetMax)
        val tiny = if (source.width <= targetMax && source.height <= targetMax) {
            source
        } else {
            Bitmap.createScaledBitmap(source, w, h, true)
        }
        return try {
            val out = ByteArrayOutputStream()
            tiny.compress(Bitmap.CompressFormat.JPEG, 45, out)
            android.util.Base64.encodeToString(out.toByteArray(), android.util.Base64.NO_WRAP)
        } finally {
            if (tiny !== source) {
                tiny.recycle()
            }
        }
    }

    private fun readDurationMs(path: String): Long {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(path)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull()?.coerceAtLeast(0L) ?: 0L
        } catch (_: Exception) {
            0L
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun readLimitedUriBytes(
        context: Context,
        uri: Uri,
        maxBytes: Int,
        tooLargeMessage: String,
    ): ByteArray {
        val out = ByteArrayOutputStream()
        context.contentResolver.openInputStream(uri)?.use { input ->
            val buf = ByteArray(16 * 1024)
            var total = 0
            while (true) {
                val read = input.read(buf)
                if (read < 0) break
                total += read
                require(total <= maxBytes) { tooLargeMessage }
                out.write(buf, 0, read)
            }
        } ?: throw IllegalStateException("Could not open selected media.")
        val bytes = out.toByteArray()
        require(bytes.isNotEmpty()) { "Selected media is empty." }
        return bytes
    }

    private fun inferMimeFromFileUri(uri: Uri): String {
        val path = uri.path?.lowercase().orEmpty()
        return when {
            path.endsWith(".jpg") || path.endsWith(".jpeg") -> "image/jpeg"
            path.endsWith(".webp") -> "image/webp"
            path.endsWith(".png") -> "image/png"
            path.endsWith(".mp4") -> "video/mp4"
            path.endsWith(".m4a") -> "audio/mp4"
            path.endsWith(".aac") -> "audio/aac"
            path.endsWith(".ogg") -> "audio/ogg"
            else -> ""
        }
    }

    private fun decodeScaledBitmap(context: Context, uri: Uri, maxEdge: Int): Bitmap {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val source = ImageDecoder.createSource(context.contentResolver, uri)
            return ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val w = info.size.width
                val h = info.size.height
                val largest = max(w, h)
                if (largest > maxEdge && largest > 0) {
                    val scale = maxEdge.toFloat() / largest.toFloat()
                    decoder.setTargetSize(
                        (w * scale).roundToInt().coerceAtLeast(1),
                        (h * scale).roundToInt().coerceAtLeast(1),
                    )
                }
            }
        }

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, bounds)
        }
        var sampleSize = 1
        val largest = max(bounds.outWidth, bounds.outHeight)
        while (largest / sampleSize > maxEdge * 2) {
            sampleSize *= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        val decoded = context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, opts)
        } ?: throw IllegalStateException("Could not decode image.")
        val oriented = applyExifOrientationIfNeeded(context, uri, decoded)
        val decodedMax = max(oriented.width, oriented.height)
        if (decodedMax <= maxEdge) return oriented
        val scale = maxEdge.toFloat() / decodedMax.toFloat()
        val scaled = Bitmap.createScaledBitmap(
            oriented,
            (oriented.width * scale).roundToInt().coerceAtLeast(1),
            (oriented.height * scale).roundToInt().coerceAtLeast(1),
            true,
        )
        if (scaled !== oriented) oriented.recycle()
        return scaled
    }

    private fun applyExifOrientationIfNeeded(
        context: Context,
        uri: Uri,
        bitmap: Bitmap,
    ): Bitmap {
        val orientation = runCatching {
            context.contentResolver.openInputStream(uri)?.use { input ->
                ExifInterface(input).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL,
                )
            }
        }.getOrNull() ?: ExifInterface.ORIENTATION_NORMAL

        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.preScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.preScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.postRotate(90f)
                matrix.preScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.postRotate(270f)
                matrix.preScale(-1f, 1f)
            }
            else -> return bitmap
        }

        val rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        if (rotated !== bitmap) bitmap.recycle()
        return rotated
    }
}
