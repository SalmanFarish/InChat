package com.example.inchat.data.backup

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.time.Instant
import java.util.UUID

data class DriveBackupFile(
    val id: String,
    val name: String,
    val modifiedTimeMillis: Long,
    val sizeBytes: Long,
)

class DriveAuthExpiredException(
    message: String = "Google Drive authorization expired. Please reconnect your Google account.",
) : Exception(message)

internal object GoogleDriveBackupClient {

    private const val DRIVE_FILES_URL = "https://www.googleapis.com/drive/v3/files"
    private const val DRIVE_UPLOAD_URL = "https://www.googleapis.com/upload/drive/v3/files"
    private const val CONNECT_TIMEOUT_MS = 15_000
    private const val READ_TIMEOUT_MS = 45_000

    fun backupFileName(uid: String): String = "inchat_backup_v1_${uid.trim()}.enc"

    suspend fun findBackup(accessToken: String, uid: String): DriveBackupFile? =
        withContext(Dispatchers.IO) {
            val fileName = backupFileName(uid)
            val query = URLEncoder.encode("name = '$fileName' and trashed = false", "UTF-8")
            val endpoint = "$DRIVE_FILES_URL?spaces=appDataFolder&q=$query" +
                "&fields=files(id,name,modifiedTime,size)&orderBy=modifiedTime%20desc&pageSize=1"

            val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                setRequestProperty("Authorization", "Bearer $accessToken")
                setRequestProperty("Accept", "application/json")
            }

            try {
                val code = conn.responseCode
                if (code == 401) throw DriveAuthExpiredException()
                val body = readStream(if (code in 200..299) conn.inputStream else conn.errorStream)
                if (code !in 200..299) {
                    throw IllegalStateException("Google Drive lookup failed ($code): ${extractError(body)}")
                }
                val files = JSONObject(body).optJSONArray("files") ?: return@withContext null
                if (files.length() == 0) return@withContext null
                parseDriveFile(files.getJSONObject(0))
            } finally {
                conn.disconnect()
            }
        }

    suspend fun uploadBackup(
        accessToken: String,
        uid: String,
        encryptedBytes: ByteArray,
    ): DriveBackupFile = withContext(Dispatchers.IO) {
        val existing = findBackup(accessToken, uid)
        val fileName = backupFileName(uid)
        val metadata = JSONObject().apply {
            put("name", fileName)
            if (existing == null) {
                put("parents", org.json.JSONArray().put("appDataFolder"))
            }
        }.toString()

        val boundary = "inchat_boundary_${UUID.randomUUID().toString().replace("-", "")}"
        val bodyBytes = buildMultipartBody(boundary, metadata, encryptedBytes)

        val endpoint = if (existing == null) {
            "$DRIVE_UPLOAD_URL?uploadType=multipart&fields=id,name,modifiedTime,size"
        } else {
            "$DRIVE_UPLOAD_URL/${existing.id}?uploadType=multipart&fields=id,name,modifiedTime,size"
        }

        val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = if (existing == null) "POST" else "PATCH"
            doOutput = true
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            setRequestProperty("Authorization", "Bearer $accessToken")
            setRequestProperty("Content-Type", "multipart/related; boundary=$boundary")
            setFixedLengthStreamingMode(bodyBytes.size)
        }

        try {
            conn.outputStream.use { it.write(bodyBytes) }
            val code = conn.responseCode
            if (code == 401) throw DriveAuthExpiredException()
            val body = readStream(if (code in 200..299) conn.inputStream else conn.errorStream)
            if (code !in 200..299) {
                throw IllegalStateException("Google Drive upload failed ($code): ${extractError(body)}")
            }
            parseDriveFile(JSONObject(body))
        } finally {
            conn.disconnect()
        }
    }

    suspend fun downloadBackup(accessToken: String, fileId: String): ByteArray =
        withContext(Dispatchers.IO) {
            val endpoint = "$DRIVE_FILES_URL/$fileId?alt=media"
            val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                setRequestProperty("Authorization", "Bearer $accessToken")
            }

            try {
                val code = conn.responseCode
                if (code == 401) throw DriveAuthExpiredException()
                if (code !in 200..299) {
                    val err = readStream(conn.errorStream)
                    throw IllegalStateException("Google Drive download failed ($code): ${extractError(err)}")
                }
                conn.inputStream.use { it.readBytes() }
            } finally {
                conn.disconnect()
            }
        }

    suspend fun deleteBackup(accessToken: String, fileId: String) {
        withContext(Dispatchers.IO) {
            val endpoint = "$DRIVE_FILES_URL/$fileId"
            val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "DELETE"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                setRequestProperty("Authorization", "Bearer $accessToken")
            }

            try {
                val code = conn.responseCode
                if (code == 401) throw DriveAuthExpiredException()
                if (code !in 200..299 && code != 404) {
                    val err = readStream(conn.errorStream)
                    throw IllegalStateException("Could not delete backup ($code): ${extractError(err)}")
                }
            } finally {
                conn.disconnect()
            }
        }
    }

    private fun buildMultipartBody(
        boundary: String,
        metadataJson: String,
        payload: ByteArray,
    ): ByteArray {
        val out = ByteArrayOutputStream()
        val header1 = "--$boundary\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n"
        val header2 = "\r\n--$boundary\r\nContent-Type: application/octet-stream\r\n\r\n"
        val footer = "\r\n--$boundary--\r\n"
        out.write(header1.toByteArray(StandardCharsets.UTF_8))
        out.write(metadataJson.toByteArray(StandardCharsets.UTF_8))
        out.write(header2.toByteArray(StandardCharsets.UTF_8))
        out.write(payload)
        out.write(footer.toByteArray(StandardCharsets.UTF_8))
        return out.toByteArray()
    }

    private fun parseDriveFile(obj: JSONObject): DriveBackupFile {
        val modifiedIso = obj.optString("modifiedTime")
        val modifiedMillis = runCatching {
            if (modifiedIso.isNotBlank()) Instant.parse(modifiedIso).toEpochMilli() else 0L
        }.getOrDefault(0L)
        return DriveBackupFile(
            id = obj.optString("id"),
            name = obj.optString("name"),
            modifiedTimeMillis = modifiedMillis,
            sizeBytes = obj.optString("size").toLongOrNull() ?: obj.optLong("size", 0L),
        )
    }

    private fun readStream(stream: java.io.InputStream?): String {
        if (stream == null) return ""
        return stream.bufferedReader(StandardCharsets.UTF_8).use { it.readText() }
    }

    private fun extractError(raw: String): String {
        return runCatching {
            JSONObject(raw).optJSONObject("error")?.optString("message").orEmpty()
        }.getOrDefault("").ifBlank { raw.take(160) }
    }
}
