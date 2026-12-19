package com.example.inchat.notification

import com.example.inchat.crypto.DecodedEncryptedMessageContent
import com.example.inchat.crypto.EncryptedMediaEnvelope
import com.example.inchat.crypto.EncryptedMessageContentCodec
import com.example.inchat.ui.chat.formatSharedLocationPreview
import com.example.inchat.ui.chat.formatSharedProfilePreview

internal object NotificationPreviewFormatter {
    private const val MAX_PREVIEW_CHARS = 180

    fun formatRaw(rawText: String): String {
        if (rawText.isBlank()) return ""
        val decoded = EncryptedMessageContentCodec.decode(rawText)
        return formatDecoded(decoded)
    }

    fun formatDecoded(decoded: DecodedEncryptedMessageContent?): String {
        if (decoded == null) return ""
        val formattedText = formatPlainText(decoded.text)
        val media = decoded.media ?: return formattedText
        val mediaLabel = formatMediaLabel(media)
        return if (formattedText.isNotBlank()) {
            "$mediaLabel: $formattedText".take(MAX_PREVIEW_CHARS)
        } else {
            mediaLabel
        }
    }

    fun formatPlainText(text: String): String {
        if (text.isBlank()) return ""
        return formatSharedLocationPreview(formatSharedProfilePreview(text))
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(MAX_PREVIEW_CHARS)
    }

    fun formatMediaLabel(media: EncryptedMediaEnvelope): String =
        when (media.kind.lowercase()) {
            "audio" -> "Audio note"
            "photo" -> when {
                media.viewOnce -> "View-once photo"
                media.mimeType.equals("image/gif", ignoreCase = true) -> "GIF"
                else -> "Photo"
            }
            "video" -> if (media.viewOnce) "View-once video" else "Video"
            "file" -> {
                val cleanName = media.fileName.trim()
                if (cleanName.isNotBlank()) "File: $cleanName" else "File"
            }
            else -> "Attachment"
        }
}
