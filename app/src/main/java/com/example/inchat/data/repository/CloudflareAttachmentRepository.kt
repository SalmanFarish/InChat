package com.example.inchat.data.repository

import com.example.inchat.data.model.AttachmentType
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

data class UploadedEncryptedMedia(
    val mediaId: String,
    val sizeBytes: Long,
    val sha256: String,
    val expiresAt: Long,
)

class CloudflareAttachmentRepository {

    companion object {
        private const val BASE_URL =
            CloudflareWorkerConfig.API_BASE_URL + "/attachments"
        private const val MEDIA_BASE_URL =
            CloudflareWorkerConfig.API_BASE_URL + "/media"

        private const val CONNECT_TIMEOUT = 15_000
        private const val READ_TIMEOUT = 120_000
        private const val STREAM_BUFFER_BYTES = 64 * 1024
        private const val MAX_MEDIA_BYTES = 24 * 1024 * 1024
        private val MEDIA_ID_PATTERN = Regex("^[A-Za-z0-9_-]{16,128}$")
        private val RETRY_DELAYS_MS = longArrayOf(0L, 1_000L, 2_500L)

        private fun isRetryableStatus(code: Int): Boolean =
            code == 408 || code == 429 || code in 500..599
    }

    private val auth = FirebaseAuth.getInstance()

    /**
     * Uploads opaque AEAD-encrypted media bytes to the Worker's /v1/media
     * SQLite Durable Object store. Never pass unencrypted media bytes here.
     */
    suspend fun uploadEncryptedMedia(
        encryptedBytes: ByteArray,
        chatId: String? = null,
    ): Result<UploadedEncryptedMedia> = withContext(Dispatchers.IO) {
        try {
            if (encryptedBytes.size < 16 || encryptedBytes.size > MAX_MEDIA_BYTES) {
                return@withContext Result.failure(
                    IllegalArgumentException("Encrypted media size is out of bounds.")
                )
            }
            val user = auth.currentUser
                ?: return@withContext Result.failure(
                    IllegalStateException("You must be signed in.")
                )
            val token = user.getIdToken(false).await().token
                ?: return@withContext Result.failure(
                    IllegalStateException("Could not obtain Firebase ID token.")
                )

            var lastFailure: Throwable? = null
            for (waitMs in RETRY_DELAYS_MS) {
                if (waitMs > 0L) delay(waitMs)
                val connection = (URL(MEDIA_BASE_URL).openConnection() as HttpURLConnection)
                try {
                    connection.requestMethod = "PUT"
                    connection.connectTimeout = CONNECT_TIMEOUT
                    connection.readTimeout = READ_TIMEOUT
                    connection.doOutput = true
                    connection.setFixedLengthStreamingMode(encryptedBytes.size)
                    connection.setRequestProperty("Authorization", "Bearer $token")
                    connection.setRequestProperty("Content-Type", "application/octet-stream")
                    val cleanChatId = chatId?.trim().orEmpty()
                    if (cleanChatId.matches(Regex("^[A-Za-z0-9_-]{3,257}$"))) {
                        connection.setRequestProperty("X-InChat-Chat-Id", cleanChatId)
                    }

                    connection.outputStream.buffered(STREAM_BUFFER_BYTES).use { output ->
                        var offset = 0
                        while (offset < encryptedBytes.size) {
                            val len = minOf(STREAM_BUFFER_BYTES, encryptedBytes.size - offset)
                            output.write(encryptedBytes, offset, len)
                            offset += len
                        }
                        output.flush()
                    }

                    val responseCode = connection.responseCode
                    val bodyText = (if (responseCode in 200..299) {
                        connection.inputStream
                    } else {
                        connection.errorStream
                    })?.bufferedReader()?.use { it.readText() }.orEmpty()

                    if (responseCode == 429) {
                        lastFailure = IllegalStateException("Too many media uploads. Please wait a moment and try again.")
                        continue
                    }

                    if (responseCode !in 200..299) {
                        val err = IllegalStateException("Encrypted media upload failed ($responseCode): $bodyText")
                        if (isRetryableStatus(responseCode)) {
                            lastFailure = err
                            continue
                        }
                        return@withContext Result.failure(err)
                    }

                    val json = JSONObject(bodyText)
                    val mediaId = json.getString("mediaId")
                    if (!MEDIA_ID_PATTERN.matches(mediaId)) {
                        return@withContext Result.failure(
                            IllegalStateException("Server returned an invalid mediaId.")
                        )
                    }
                    return@withContext Result.success(
                        UploadedEncryptedMedia(
                            mediaId = mediaId,
                            sizeBytes = json.getLong("sizeBytes"),
                            sha256 = json.getString("sha256"),
                            expiresAt = json.getLong("expiresAt"),
                        )
                    )
                } catch (io: IOException) {
                    lastFailure = io
                } finally {
                    connection.disconnect()
                }
            }
            Result.failure(lastFailure ?: IllegalStateException("Encrypted media upload failed."))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Downloads opaque AEAD-encrypted media bytes from /v1/media/:mediaId.
     * Callers must verify SHA-256 and decrypt via MediaEnvelopeCrypto before use.
     * When [partialFile] is supplied, chunks are streamed directly to disk so
     * interrupted video downloads retain their downloaded prefix.
     */
    suspend fun downloadEncryptedMedia(
        mediaId: String,
        partialFile: File? = null,
        onProgress: (bytesRead: Long, totalBytes: Long) -> Unit = { _, _ -> },
    ): Result<ByteArray> = withContext(Dispatchers.IO) {
        try {
            if (!MEDIA_ID_PATTERN.matches(mediaId)) {
                return@withContext Result.failure(
                    IllegalArgumentException("Invalid mediaId.")
                )
            }
            val user = auth.currentUser
                ?: return@withContext Result.failure(
                    IllegalStateException("You must be signed in.")
                )
            val token = user.getIdToken(false).await().token
                ?: return@withContext Result.failure(
                    IllegalStateException("Could not obtain Firebase ID token.")
                )

            val url = URL("$MEDIA_BASE_URL/${URLEncoder.encode(mediaId, Charsets.UTF_8.name())}")
            var lastFailure: Throwable? = null
            for (waitMs in RETRY_DELAYS_MS) {
                if (waitMs > 0L) delay(waitMs)
                val existingBytes = if (
                    partialFile != null &&
                    partialFile.exists() &&
                    partialFile.length() in 1L until MAX_MEDIA_BYTES.toLong()
                ) {
                    partialFile.length()
                } else {
                    0L
                }
                val connection = (url.openConnection() as HttpURLConnection)
                try {
                    connection.requestMethod = "GET"
                    connection.connectTimeout = CONNECT_TIMEOUT
                    connection.readTimeout = READ_TIMEOUT
                    connection.setRequestProperty("Authorization", "Bearer $token")
                    if (existingBytes > 0L) {
                        connection.setRequestProperty("Range", "bytes=$existingBytes-")
                    }

                    val responseCode = connection.responseCode
                    if (responseCode == 416 && partialFile != null) {
                        partialFile.delete()
                        lastFailure = IllegalStateException("Restarting media download from byte 0.")
                        continue
                    }
                    if (responseCode !in 200..299) {
                        val err = IllegalStateException("Encrypted media download failed ($responseCode).")
                        if (isRetryableStatus(responseCode)) {
                            lastFailure = err
                            continue
                        }
                        return@withContext Result.failure(err)
                    }

                    val isPartialResume = responseCode == 206 && existingBytes > 0L
                    val contentLength = connection.contentLengthLong
                    val totalExpected = when {
                        isPartialResume && contentLength > 0L -> existingBytes + contentLength
                        else -> contentLength
                    }
                    if (partialFile != null) {
                        partialFile.parentFile?.mkdirs()
                        FileOutputStream(partialFile, isPartialResume).use { fileOut ->
                            connection.inputStream.use { input ->
                                val chunk = ByteArray(STREAM_BUFFER_BYTES)
                                var total = if (isPartialResume) existingBytes else 0L
                                if (isPartialResume) {
                                    onProgress(total, totalExpected)
                                }
                                while (true) {
                                    val read = input.read(chunk)
                                    if (read < 0) break
                                    total += read
                                    if (total > MAX_MEDIA_BYTES) {
                                        return@withContext Result.failure(
                                            IllegalStateException("Downloaded media exceeds maximum size.")
                                        )
                                    }
                                    fileOut.write(chunk, 0, read)
                                    onProgress(total, totalExpected)
                                }
                                fileOut.flush()
                            }
                        }
                        return@withContext Result.success(partialFile.readBytes())
                    } else {
                        val buffer = ByteArrayOutputStream()
                        connection.inputStream.use { input ->
                            val chunk = ByteArray(STREAM_BUFFER_BYTES)
                            var total = 0L
                            while (true) {
                                val read = input.read(chunk)
                                if (read < 0) break
                                total += read
                                if (total > MAX_MEDIA_BYTES) {
                                    return@withContext Result.failure(
                                        IllegalStateException("Downloaded media exceeds maximum size.")
                                    )
                                }
                                buffer.write(chunk, 0, read)
                                onProgress(total, totalExpected)
                            }
                        }
                        return@withContext Result.success(buffer.toByteArray())
                    }
                } catch (io: IOException) {
                    lastFailure = io
                } finally {
                    connection.disconnect()
                }
            }
            Result.failure(lastFailure ?: IllegalStateException("Encrypted media download failed."))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun deleteEncryptedMedia(
        mediaId: String,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            if (!MEDIA_ID_PATTERN.matches(mediaId)) {
                return@withContext Result.failure(
                    IllegalArgumentException("Invalid mediaId.")
                )
            }
            val user = auth.currentUser
                ?: return@withContext Result.failure(
                    IllegalStateException("You must be signed in.")
                )
            val token = user.getIdToken(false).await().token
                ?: return@withContext Result.failure(
                    IllegalStateException("Could not obtain Firebase ID token.")
                )

            val url = URL("$MEDIA_BASE_URL/${URLEncoder.encode(mediaId, Charsets.UTF_8.name())}")
            val connection = (url.openConnection() as HttpURLConnection)
            try {
                connection.requestMethod = "DELETE"
                connection.connectTimeout = CONNECT_TIMEOUT
                connection.readTimeout = READ_TIMEOUT
                connection.setRequestProperty("Authorization", "Bearer $token")

                val responseCode = connection.responseCode
                if (responseCode !in 200..299) {
                    return@withContext Result.failure(
                        IllegalStateException("Encrypted media deletion failed ($responseCode).")
                    )
                }
                Result.success(Unit)
            } finally {
                connection.disconnect()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Raw attachment uploads are intentionally disabled. Use [uploadEncryptedMedia]
     * with [com.example.inchat.crypto.MediaEnvelopeCrypto] instead.
     */
    suspend fun upload(
        chatId: String,
        messageId: String,
        sourceFile: File,
        mimeType: String,
        attachmentType: AttachmentType,
        fileName: String
    ): Result<String> = Result.failure(
        UnsupportedOperationException(
            "Raw attachment uploads are disabled; use uploadEncryptedMedia instead."
        )
    )

    suspend fun download(
        chatId: String,
        messageId: String,
        destinationFile: File
    ): Result<File> = withContext(Dispatchers.IO) {
        try {
            val user = auth.currentUser
                ?: return@withContext Result.failure(
                    IllegalStateException("You must be signed in.")
                )

            val token =
                user.getIdToken(false).await().token
                    ?: throw IllegalStateException(
                        "Could not obtain Firebase ID token."
                    )

            val url = URL(
                "$BASE_URL/${
                    URLEncoder.encode(chatId, Charsets.UTF_8.name())
                }/${
                    URLEncoder.encode(messageId, Charsets.UTF_8.name())
                }"
            )

            val connection = url.openConnection() as HttpURLConnection
            try {
                connection.requestMethod = "GET"
                connection.connectTimeout = CONNECT_TIMEOUT
                connection.readTimeout = READ_TIMEOUT
                connection.setRequestProperty("Authorization", "Bearer $token")

                val responseCode = connection.responseCode
                if (responseCode !in 200..299) {
                    return@withContext Result.failure(
                        IllegalStateException(
                            "Attachment download failed ($responseCode)."
                        )
                    )
                }

                destinationFile.parentFile?.mkdirs()
                connection.inputStream.use { input ->
                    destinationFile.outputStream().use { output ->
                        input.copyTo(output)
                    }
                }

                Result.success(destinationFile)
            } finally {
                connection.disconnect()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun delete(
        chatId: String,
        messageId: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val user = auth.currentUser
                ?: return@withContext Result.failure(
                    IllegalStateException("You must be signed in.")
                )

            val token =
                user.getIdToken(false).await().token
                    ?: throw IllegalStateException(
                        "Could not obtain Firebase ID token."
                    )

            val url = URL(
                "$BASE_URL/${
                    URLEncoder.encode(chatId, Charsets.UTF_8.name())
                }/${
                    URLEncoder.encode(messageId, Charsets.UTF_8.name())
                }"
            )

            val connection = url.openConnection() as HttpURLConnection
            try {
                connection.requestMethod = "DELETE"
                connection.connectTimeout = CONNECT_TIMEOUT
                connection.readTimeout = READ_TIMEOUT
                connection.setRequestProperty("Authorization", "Bearer $token")

                val responseCode = connection.responseCode
                if (responseCode !in 200..299) {
                    return@withContext Result.failure(
                        IllegalStateException(
                            "Attachment deletion failed ($responseCode)."
                        )
                    )
                }

                Result.success(Unit)
            } finally {
                connection.disconnect()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
