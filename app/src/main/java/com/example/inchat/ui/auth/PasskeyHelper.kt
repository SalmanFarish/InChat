package com.example.inchat.ui.auth

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import androidx.credentials.CreatePublicKeyCredentialRequest
import androidx.credentials.CreatePublicKeyCredentialResponse
import androidx.credentials.CredentialManager
import androidx.credentials.GetCredentialRequest
import androidx.credentials.GetPublicKeyCredentialOption
import androidx.credentials.PublicKeyCredential
import androidx.credentials.exceptions.CreateCredentialCancellationException
import androidx.credentials.exceptions.CreateCredentialException
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.example.inchat.data.repository.CloudflareWorkerConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class PasskeySummary(
    val id: String,
    val label: String,
    val createdAt: Long,
    val lastUsedAt: Long,
)

object PasskeyHelper {

    suspend fun createPasskey(
        context: Context,
        idToken: String,
        label: String = defaultDeviceLabel(),
    ): PasskeySummary {
        val optionsJson = postJson(
            urlString = "${CloudflareWorkerConfig.API_BASE_URL}/auth/passkey/register/options",
            body = JSONObject(),
            bearerToken = idToken,
        )
        val challengeToken = optionsJson.getString("challengeToken")
        val publicKeyJson = optionsJson.getJSONObject("publicKey").toString()

        val hostContext = context.findActivity() ?: context
        val createRequest = CreatePublicKeyCredentialRequest(requestJson = publicKeyJson)
        val createResponse = try {
            CredentialManager.create(hostContext).createCredential(
                context = hostContext,
                request = createRequest,
            )
        } catch (_: CreateCredentialCancellationException) {
            throw IllegalStateException("Passkey setup was cancelled.")
        } catch (e: CreateCredentialException) {
            throw IllegalStateException(
                e.errorMessage?.toString()?.ifBlank { null }
                    ?: "Could not create passkey. Make sure a screen lock (PIN, pattern, or fingerprint) is enabled."
            )
        }

        val registrationResponseJson = (createResponse as? CreatePublicKeyCredentialResponse)
            ?.registrationResponseJson
            ?: throw IllegalStateException("Device did not return passkey registration data.")

        val verifyPayload = JSONObject()
            .put("challengeToken", challengeToken)
            .put("label", label.ifBlank { defaultDeviceLabel() })
            .put("credential", JSONObject(registrationResponseJson))

        val verified = postJson(
            urlString = "${CloudflareWorkerConfig.API_BASE_URL}/auth/passkey/register/verify",
            body = verifyPayload,
            bearerToken = idToken,
        )
        val passkeyObj = verified.getJSONObject("passkey")
        return PasskeySummary(
            id = passkeyObj.getString("id"),
            label = passkeyObj.optString("label", label),
            createdAt = passkeyObj.optLong("createdAt", System.currentTimeMillis()),
            lastUsedAt = passkeyObj.optLong("lastUsedAt", System.currentTimeMillis()),
        )
    }

    suspend fun signInWithPasskey(context: Context): String {
        val optionsJson = postJson(
            urlString = "${CloudflareWorkerConfig.API_BASE_URL}/auth/passkey/login/options",
            body = JSONObject(),
            bearerToken = null,
        )
        val challengeToken = optionsJson.getString("challengeToken")
        val publicKeyJson = optionsJson.getJSONObject("publicKey").toString()

        val hostContext = context.findActivity() ?: context
        val getRequest = GetCredentialRequest.Builder()
            .addCredentialOption(GetPublicKeyCredentialOption(requestJson = publicKeyJson))
            .build()

        val credentialResponse = try {
            CredentialManager.create(hostContext).getCredential(
                context = hostContext,
                request = getRequest,
            )
        } catch (_: GetCredentialCancellationException) {
            throw IllegalStateException("Passkey sign-in was cancelled.")
        } catch (_: NoCredentialException) {
            throw IllegalStateException("No InChat passkey found on this device.")
        } catch (e: GetCredentialException) {
            throw IllegalStateException(e.errorMessage?.toString()?.ifBlank { null } ?: "Passkey sign-in failed.")
        }

        val publicKeyCredential = credentialResponse.credential as? PublicKeyCredential
            ?: throw IllegalStateException("Invalid passkey credential returned.")

        val verifyPayload = JSONObject()
            .put("challengeToken", challengeToken)
            .put("credential", JSONObject(publicKeyCredential.authenticationResponseJson))

        val verified = postJson(
            urlString = "${CloudflareWorkerConfig.API_BASE_URL}/auth/passkey/login/verify",
            body = verifyPayload,
            bearerToken = null,
        )
        val customToken = verified.optString("customToken").trim()
        if (customToken.isBlank()) {
            throw IllegalStateException("Passkey sign-in did not return an auth token.")
        }
        return customToken
    }

    suspend fun listPasskeys(idToken: String): List<PasskeySummary> = withContext(Dispatchers.IO) {
        val url = URL("${CloudflareWorkerConfig.API_BASE_URL}/auth/passkeys")
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 10_000
            readTimeout = 15_000
            setRequestProperty("Authorization", "Bearer $idToken")
        }
        try {
            val status = conn.responseCode
            val stream = if (status in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            val json = runCatching { JSONObject(text) }.getOrNull()
            if (status !in 200..299) {
                throw IllegalStateException(json?.optString("error")?.ifBlank { null } ?: "Could not load passkeys.")
            }
            val array = json?.optJSONArray("passkeys") ?: return@withContext emptyList()
            buildList {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    add(
                        PasskeySummary(
                            id = obj.optString("id"),
                            label = obj.optString("label", "Passkey"),
                            createdAt = obj.optLong("createdAt", 0L),
                            lastUsedAt = obj.optLong("lastUsedAt", 0L),
                        )
                    )
                }
            }
        } finally {
            conn.disconnect()
        }
    }

    suspend fun deletePasskey(idToken: String, credId: String): Unit = withContext(Dispatchers.IO) {
        val encodedCredId = android.net.Uri.encode(credId)
        val url = URL("${CloudflareWorkerConfig.API_BASE_URL}/auth/passkeys/$encodedCredId")
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "DELETE"
            connectTimeout = 10_000
            readTimeout = 15_000
            setRequestProperty("Authorization", "Bearer $idToken")
        }
        try {
            val status = conn.responseCode
            if (status !in 200..299) {
                val errText = conn.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
                val errJson = runCatching { JSONObject(errText) }.getOrNull()
                throw IllegalStateException(errJson?.optString("error")?.ifBlank { null } ?: "Could not remove passkey.")
            }
        } finally {
            conn.disconnect()
        }
    }

    fun defaultDeviceLabel(): String {
        val model = Build.MODEL.orEmpty().trim()
        return if (model.isNotBlank()) model.take(40) else "Android device"
    }

    private tailrec fun Context.findActivity(): Activity? = when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.findActivity()
        else -> null
    }

    private suspend fun postJson(
        urlString: String,
        body: JSONObject,
        bearerToken: String?,
    ): JSONObject = withContext(Dispatchers.IO) {
        val url = URL(urlString)
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 10_000
            readTimeout = 15_000
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            if (!bearerToken.isNullOrBlank()) {
                setRequestProperty("Authorization", "Bearer $bearerToken")
            }
        }
        try {
            conn.outputStream.use { out ->
                out.write(body.toString().toByteArray(Charsets.UTF_8))
            }
            val status = conn.responseCode
            val stream = if (status in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            val json = runCatching { JSONObject(text) }.getOrNull()
            if (status !in 200..299) {
                val msg = json?.optString("error")?.ifBlank { null } ?: "Request failed ($status)."
                throw IllegalStateException(msg)
            }
            json ?: throw IllegalStateException("Invalid server response.")
        } finally {
            conn.disconnect()
        }
    }
}
