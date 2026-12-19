package com.example.inchat.ui.chat

import android.app.Activity
import android.content.ClipData
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.example.inchat.data.media.EncryptedMediaCache
import com.example.inchat.data.media.toMediaEnvelope
import com.example.inchat.data.model.Message
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal suspend fun shareMessageExternally(
    context: Context,
    message: Message,
): Result<Unit> {
    val attachment = message.attachment
    if (attachment?.viewOnce == true) {
        return Result.failure(IllegalStateException("View-once media cannot be shared."))
    }

    val cleanText = formatSharedLocationPreview(formatSharedProfilePreview(message.text.trim()))

    val sendIntent = if (attachment != null) {
        val env = attachment.toMediaEnvelope()
        val cached = env?.let {
            withContext(Dispatchers.IO) {
                EncryptedMediaCache.getCachedIfPresent(context.applicationContext, it)
            }
        }
        if (env == null || cached == null) {
            return Result.failure(IllegalStateException("Download this media first before sharing."))
        }
        val authority = "${context.packageName}.updates"
        val uri = FileProvider.getUriForFile(context, authority, cached)
        Intent(Intent.ACTION_SEND).apply {
            type = env.mimeType.ifBlank { "*/*" }
            putExtra(Intent.EXTRA_STREAM, uri)
            if (cleanText.isNotBlank()) {
                putExtra(Intent.EXTRA_TEXT, cleanText)
            }
            clipData = ClipData.newUri(context.contentResolver, "Shared media", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    } else {
        if (cleanText.isBlank()) {
            return Result.failure(IllegalStateException("This message has no content to share."))
        }
        Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, cleanText)
        }
    }

    return runCatching {
        val chooser = Intent.createChooser(sendIntent, "Share via").apply {
            if (context !is Activity) {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (attachment != null) {
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }
        context.startActivity(chooser)
    }
}
