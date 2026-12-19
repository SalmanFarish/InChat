package com.example.inchat.data.media

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.example.inchat.data.model.Attachment
import com.example.inchat.data.model.Message
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.File

internal const val UPLOADING_STORAGE_KEY_PREFIX = "uploading_"

/**
 * Holds in-flight outgoing media messages so they appear immediately in the
 * chat timeline with a local preview while preprocessing and encrypted upload
 * finish in the background.
 */
internal object OptimisticMediaOutbox {
    private val _entries = MutableStateFlow<Map<String, List<Message>>>(emptyMap())
    val entries: StateFlow<Map<String, List<Message>>> = _entries.asStateFlow()

    fun add(chatId: String, message: Message) {
        if (chatId.isBlank() || message.id.isBlank()) return
        _entries.update { current ->
            val list = current[chatId].orEmpty().filterNot { it.id == message.id } + message
            current + (chatId to list)
        }
    }

    fun remove(chatId: String, messageId: String) {
        if (chatId.isBlank() || messageId.isBlank()) return
        _entries.update { current ->
            val existing = current[chatId] ?: return@update current
            val next = existing.filterNot { it.id == messageId }
            if (next.isEmpty()) current - chatId else current + (chatId to next)
        }
    }

    fun mergeWith(chatId: String?, timeline: List<Message>): List<Message> {
        if (chatId.isNullOrBlank()) return timeline
        val pending = _entries.value[chatId].orEmpty()
        if (pending.isEmpty()) return timeline
        val existingIds = timeline.mapTo(HashSet(timeline.size)) { it.id }
        val remaining = pending.filterNot { it.id in existingIds }
        if (remaining.isEmpty()) return timeline
        return (timeline + remaining).sortedWith(compareBy<Message> { it.timestamp }.thenBy { it.id })
    }

    fun buildOptimisticAttachment(
        context: Context,
        uri: Uri,
        messageId: String,
        viewOnce: Boolean = false,
    ): Attachment {
        val mime = context.contentResolver.getType(uri)?.lowercase()?.trim()
            ?: inferMimeFromPath(uri.path.orEmpty())
        val kind = when {
            mime in PHOTO_MIMES -> "photo"
            mime in VIDEO_MIMES -> "video"
            mime in AUDIO_MIMES -> "audio"
            else -> "file"
        }
        val (displayName, sizeBytes) = if (kind == "file") {
            queryFileMeta(context, uri)
        } else {
            uri.toString() to 0L
        }
        return Attachment(
            type = kind,
            storageKey = "$UPLOADING_STORAGE_KEY_PREFIX$messageId",
            fileName = displayName,
            mimeType = mime,
            sizeBytes = sizeBytes,
            viewOnce = viewOnce && (kind == "photo" || kind == "video"),
        )
    }

    fun buildOptimisticAudioAttachment(audioFile: File, messageId: String): Attachment =
        Attachment(
            type = "audio",
            storageKey = "$UPLOADING_STORAGE_KEY_PREFIX$messageId",
            fileName = audioFile.absolutePath,
            mimeType = "audio/mp4",
            sizeBytes = audioFile.length().coerceAtLeast(0L),
        )

    private val PHOTO_MIMES = setOf("image/jpeg", "image/png", "image/webp", "image/gif")
    private val VIDEO_MIMES = setOf("video/mp4")
    private val AUDIO_MIMES = setOf("audio/mp4", "audio/aac", "audio/ogg")

    private fun queryFileMeta(context: Context, uri: Uri): Pair<String, Long> {
        var name: String? = null
        var size = 0L
        runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                null,
                null,
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (nameIdx >= 0) {
                        name = cursor.getString(nameIdx)?.trim()?.takeIf { it.isNotBlank() }
                    }
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                        size = cursor.getLong(sizeIdx).coerceAtLeast(0L)
                    }
                }
            }
        }
        val resolvedName = name ?: uri.lastPathSegment?.substringAfterLast('/')?.ifBlank { null } ?: "Document"
        return resolvedName to size
    }

    private fun inferMimeFromPath(path: String): String {
        val lower = path.lowercase()
        return when {
            lower.endsWith(".mp4") -> "video/mp4"
            lower.endsWith(".m4a") -> "audio/mp4"
            lower.endsWith(".aac") -> "audio/aac"
            lower.endsWith(".ogg") -> "audio/ogg"
            lower.endsWith(".gif") -> "image/gif"
            lower.endsWith(".webp") -> "image/webp"
            lower.endsWith(".png") -> "image/png"
            lower.endsWith(".jpg") || lower.endsWith(".jpeg") -> "image/jpeg"
            lower.endsWith(".pdf") -> "application/pdf"
            else -> "application/octet-stream"
        }
    }
}
