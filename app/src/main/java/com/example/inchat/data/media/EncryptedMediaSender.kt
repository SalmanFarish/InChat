package com.example.inchat.data.media

import android.content.Context
import android.net.Uri
import com.example.inchat.crypto.EncryptedMediaEnvelope
import com.example.inchat.crypto.MediaEnvelopeCrypto
import com.example.inchat.data.repository.CloudflareAttachmentRepository
import java.io.File

internal object EncryptedMediaSender {
    private val attachmentRepository by lazy { CloudflareAttachmentRepository() }

    suspend fun prepareEncryptAndUploadFromUri(
        context: Context,
        uri: Uri,
        viewOnce: Boolean = false,
        chatId: String? = null,
    ): Result<EncryptedMediaEnvelope> = runCatching {
        try {
            val prepared = MediaPreprocessor.prepareFromUri(context, uri).getOrThrow()
            val effectiveViewOnce = viewOnce && (prepared.kind == "photo" || prepared.kind == "video")
            encryptAndUpload(context, prepared, viewOnce = effectiveViewOnce, chatId = chatId)
        } finally {
            if (uri.scheme == "file") {
                val file = uri.path?.let(::File)
                if (file != null && file.parentFile?.name == "camera_snaps") {
                    file.delete()
                }
            }
        }
    }

    suspend fun prepareEncryptAndUploadAudio(
        context: Context,
        audioFile: File,
        mimeType: String = "audio/mp4",
        chatId: String? = null,
    ): Result<EncryptedMediaEnvelope> = runCatching {
        val prepared = MediaPreprocessor.prepareAudioFile(audioFile, mimeType)
        encryptAndUpload(context, prepared, chatId = chatId)
    }

    private suspend fun encryptAndUpload(
        context: Context,
        prepared: PreparedMedia,
        viewOnce: Boolean = false,
        chatId: String? = null,
    ): EncryptedMediaEnvelope {
        val encrypted = MediaEnvelopeCrypto.encrypt(prepared.bytes)
        val uploaded = attachmentRepository.uploadEncryptedMedia(encrypted.ciphertext, chatId = chatId).getOrThrow()
        check(uploaded.sha256.equals(encrypted.ciphertextSha256Hex, ignoreCase = true)) {
            "Server SHA-256 mismatch after encrypted media upload."
        }
        if (!viewOnce) {
            EncryptedMediaCache.saveDecryptedCopy(
                context = context,
                mediaId = uploaded.mediaId,
                mimeType = prepared.mimeType,
                plaintextBytes = prepared.bytes,
            )
        }
        return EncryptedMediaEnvelope(
            kind = prepared.kind,
            mediaId = uploaded.mediaId,
            mediaKey = encrypted.mediaKeyBase64,
            nonce = encrypted.nonceBase64,
            ciphertextHash = encrypted.ciphertextSha256Hex,
            mimeType = prepared.mimeType,
            sizeBytes = uploaded.sizeBytes,
            durationMs = prepared.durationMs,
            width = prepared.width,
            height = prepared.height,
            fileName = prepared.fileName,
            thumbBase64 = if (viewOnce) "" else prepared.thumbBase64,
            viewOnce = viewOnce,
        )
    }
}
