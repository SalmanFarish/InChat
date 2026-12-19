package com.example.inchat.shortcuts

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import android.util.Base64
import androidx.core.app.Person
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import com.example.inchat.MainActivity
import com.example.inchat.data.model.Conversation
import com.example.inchat.data.repository.UserRepository
import com.example.inchat.ui.chat.ChatLockStore
import com.example.inchat.ui.profile.ProfilePhotoCache
import java.net.HttpURLConnection
import java.net.URL

object LauncherShortcutsManager {

    private const val MAX_PERSON_SHORTCUTS = 2

    suspend fun updateDynamicShortcuts(
        context: Context,
        uid: String,
        conversations: List<Conversation>,
    ) {
        val appContext = context.applicationContext
        if (uid.isBlank()) {
            clearDynamicShortcuts(appContext)
            return
        }

        val userRepository = UserRepository()
        val lockedChatIds = ChatLockStore.loadForUser(appContext, uid)

        val topDirectChats = conversations
            .asSequence()
            .filter { conv ->
                conv.chatType != "group" &&
                    !conv.isHidden &&
                    conv.chatId !in lockedChatIds &&
                    conv.otherUserId.isNotBlank() &&
                    conv.otherUserId != uid
            }
            .sortedWith(
                compareByDescending<Conversation> { it.isFavorite }
                    .thenByDescending { it.isPinned }
                    .thenByDescending { it.lastTimestamp }
            )
            .take(MAX_PERSON_SHORTCUTS)
            .toList()

        val shortcuts = topDirectChats.mapIndexed { index, conv ->
            val cachedUser = userRepository.getCachedUser(conv.otherUserId)
            val displayName = cachedUser?.displayName?.trim()?.takeIf(String::isNotBlank)
                ?: conv.otherUsername.trim().removePrefix("@").ifBlank { "InChat user" }

            val photoSource = userRepository.getCachedPhotoForUser(conv.otherUserId)
                .ifBlank { ProfilePhotoCache.getCachedPhotoStringAsync(conv.otherUserId).orEmpty() }
                .ifBlank { cachedUser?.profilePhotoData.orEmpty() }
                .ifBlank { cachedUser?.profilePhotoUrl.orEmpty() }

            val avatarBitmap = decodeCircularAvatar(photoSource)
                ?: createFallbackAvatarBitmap(displayName)
            val icon = IconCompat.createWithBitmap(avatarBitmap)

            val shortcutUri = Uri.Builder()
                .scheme("inchat")
                .authority("shortcut")
                .appendPath("chat")
                .appendQueryParameter("uid", uid)
                .appendQueryParameter("otherUserId", conv.otherUserId)
                .appendQueryParameter("nickname", displayName)
                .build()

            val intent = Intent(appContext, MainActivity::class.java).apply {
                action = Intent.ACTION_VIEW
                data = shortcutUri
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            }

            val person = Person.Builder()
                .setName(displayName)
                .setKey(conv.otherUserId)
                .setIcon(icon)
                .build()

            ShortcutInfoCompat.Builder(appContext, "person_${conv.otherUserId}")
                .setShortLabel(displayName)
                .setLongLabel("Message $displayName")
                .setIcon(icon)
                .setPerson(person)
                .setLongLived(true)
                .setRank(index)
                .setIntent(intent)
                .build()
        }

        runCatching {
            ShortcutManagerCompat.setDynamicShortcuts(appContext, shortcuts)
        }
    }

    fun clearDynamicShortcuts(context: Context) {
        runCatching {
            ShortcutManagerCompat.removeAllDynamicShortcuts(context.applicationContext)
        }
    }

    private fun decodeCircularAvatar(photoData: String): Bitmap? {
        if (photoData.isBlank()) return null
        val decoded = if (photoData.startsWith("http://", ignoreCase = true) ||
            photoData.startsWith("https://", ignoreCase = true)
        ) {
            runCatching {
                val conn = (URL(photoData).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 3_000
                    readTimeout = 3_000
                    instanceFollowRedirects = true
                }
                try {
                    conn.inputStream.use { BitmapFactory.decodeStream(it) }
                } finally {
                    conn.disconnect()
                }
            }.getOrNull()
        } else {
            val base64 = photoData.substringAfter("base64,", "").ifBlank { photoData }
            val bytes = runCatching { Base64.decode(base64, Base64.DEFAULT) }.getOrNull() ?: return null
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        } ?: return null

        val size = minOf(decoded.width, decoded.height).coerceAtLeast(1)
        val targetSize = minOf(size, 192)
        val output = Bitmap.createBitmap(targetSize, targetSize, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val rect = Rect(0, 0, targetSize, targetSize)
        val radius = targetSize / 2f
        canvas.drawCircle(radius, radius, radius, paint)
        paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
        val srcLeft = (decoded.width - size) / 2
        val srcTop = (decoded.height - size) / 2
        val srcRect = Rect(srcLeft, srcTop, srcLeft + size, srcTop + size)
        canvas.drawBitmap(decoded, srcRect, rect, paint)
        if (decoded !== output) decoded.recycle()
        return output
    }

    private fun createFallbackAvatarBitmap(displayName: String): Bitmap {
        val size = 192
        val output = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val radius = size / 2f

        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFE6E6EC.toInt()
        }
        canvas.drawCircle(radius, radius, radius, bgPaint)

        val initial = displayName.trim().firstOrNull { it.isLetterOrDigit() }?.uppercaseChar()
        if (initial != null) {
            val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0xFF1D1B20.toInt()
                textSize = size * 0.44f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                textAlign = Paint.Align.CENTER
            }
            val textY = radius - (textPaint.descent() + textPaint.ascent()) / 2f
            canvas.drawText(initial.toString(), radius, textY, textPaint)
        } else {
            val fgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0xFF1D1B20.toInt()
            }
            canvas.drawCircle(radius, size * 0.36f, size * 0.16f, fgPaint)
            val shoulders = RectF(size * 0.22f, size * 0.56f, size * 0.78f, size * 0.94f)
            canvas.drawArc(shoulders, 180f, 180f, true, fgPaint)
        }
        return output
    }
}
