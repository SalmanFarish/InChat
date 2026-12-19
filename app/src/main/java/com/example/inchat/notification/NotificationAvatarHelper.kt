package com.example.inchat.notification

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.util.Base64
import com.example.inchat.ui.profile.ProfilePhotoCache
import com.google.firebase.database.FirebaseDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.net.HttpURLConnection
import java.net.URL

/**
 * Loads, caches, and circular-crops user profile photos for Android system
 * notifications (MessagingStyle, CallStyle, missed calls, and active call bar).
 */
object NotificationAvatarHelper {

    private const val TARGET_SIZE_PX = 192

    suspend fun loadCircularAvatar(
        uid: String,
        photoUrlHint: String = "",
        allowNetworkFetch: Boolean = true,
    ): Bitmap? = withContext(Dispatchers.IO) {
        var resolved = photoUrlHint.trim()
        if (resolved.isBlank() && uid.isNotBlank()) {
            resolved = ProfilePhotoCache.getCachedPhotoStringAsync(uid).orEmpty().trim()
        }
        if (resolved.isBlank() && allowNetworkFetch && uid.isNotBlank()) {
            resolved = fetchPhotoUrlFromRtdb(uid).orEmpty().trim()
            if (resolved.isNotBlank()) {
                ProfilePhotoCache.savePhotoForUser(uid, resolved)
            }
        }
        if (resolved.isBlank()) return@withContext null

        val rawBitmap = decodePhotoBitmap(resolved) ?: return@withContext null
        createCircularBitmap(rawBitmap, TARGET_SIZE_PX)
    }

    fun tryDecodeCachedCircularAvatar(
        uid: String,
        photoUrlHint: String = "",
    ): Bitmap? {
        val resolved = photoUrlHint.trim().ifBlank {
            if (uid.isNotBlank()) ProfilePhotoCache.getCachedPhotoString(uid).orEmpty().trim() else ""
        }
        if (resolved.isBlank() || !resolved.startsWith("data:image/", ignoreCase = true)) {
            return null
        }
        val rawBitmap = decodeBase64Bitmap(resolved) ?: return null
        return createCircularBitmap(rawBitmap, TARGET_SIZE_PX)
    }

    private suspend fun fetchPhotoUrlFromRtdb(uid: String): String? {
        return withTimeoutOrNull(1_500L) {
            runCatching {
                val root = FirebaseDatabase.getInstance().reference
                val photoNode = root.child("userPhotos").child(uid).get().await()
                    .getValue(String::class.java)
                    ?.trim()
                if (!photoNode.isNullOrBlank()) return@runCatching photoNode

                val legacyData = root.child("users").child(uid).child("profilePhotoData").get().await()
                    .getValue(String::class.java)
                    ?.trim()
                if (!legacyData.isNullOrBlank()) return@runCatching legacyData

                root.child("users").child(uid).child("profilePhotoUrl").get().await()
                    .getValue(String::class.java)
                    ?.trim()
            }.getOrNull()
        }
    }

    private fun decodePhotoBitmap(photoValue: String): Bitmap? {
        if (photoValue.startsWith("data:image/", ignoreCase = true)) {
            return decodeBase64Bitmap(photoValue)
        }
        if (photoValue.startsWith("http://", ignoreCase = true) ||
            photoValue.startsWith("https://", ignoreCase = true)
        ) {
            return runCatching {
                val conn = (URL(photoValue).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 2_000
                    readTimeout = 2_000
                    instanceFollowRedirects = true
                }
                try {
                    conn.inputStream.use { stream ->
                        val bytes = stream.readBytes()
                        decodeSampledBytes(bytes, TARGET_SIZE_PX)
                    }
                } finally {
                    conn.disconnect()
                }
            }.getOrNull()
        }
        return null
    }

    private fun decodeBase64Bitmap(value: String): Bitmap? {
        val separatorIndex = value.indexOf(',')
        if (separatorIndex < 0) return null
        val base64Data = value.substring(separatorIndex + 1).trim()
        if (base64Data.isBlank()) return null
        return runCatching {
            val imageBytes = Base64.decode(base64Data, Base64.DEFAULT)
            decodeSampledBytes(imageBytes, TARGET_SIZE_PX)
        }.getOrNull()
    }

    private fun decodeSampledBytes(bytes: ByteArray, reqSize: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var inSampleSize = 1
        val minDim = minOf(bounds.outWidth, bounds.outHeight)
        if (minDim > reqSize * 2) {
            while (minDim / (inSampleSize * 2) >= reqSize) {
                inSampleSize *= 2
            }
        }
        val opts = BitmapFactory.Options().apply { this.inSampleSize = inSampleSize }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
    }

    private fun createCircularBitmap(source: Bitmap, targetSize: Int): Bitmap {
        val minSide = minOf(source.width, source.height).coerceAtLeast(1)
        val xOffset = (source.width - minSide) / 2
        val yOffset = (source.height - minSide) / 2
        val square = if (xOffset == 0 && yOffset == 0 && source.width == source.height) {
            source
        } else {
            Bitmap.createBitmap(source, xOffset, yOffset, minSide, minSide)
        }
        val scaled = if (square.width == targetSize && square.height == targetSize) {
            square
        } else {
            Bitmap.createScaledBitmap(square, targetSize, targetSize, true)
        }

        val output = Bitmap.createBitmap(targetSize, targetSize, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = BitmapShader(scaled, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        }
        val rect = RectF(0f, 0f, targetSize.toFloat(), targetSize.toFloat())
        canvas.drawOval(rect, paint)

        if (scaled !== square && scaled !== source) scaled.recycle()
        if (square !== source) square.recycle()
        return output
    }
}
