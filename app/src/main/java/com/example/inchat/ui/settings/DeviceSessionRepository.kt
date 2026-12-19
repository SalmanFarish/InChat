package com.example.inchat.ui.settings

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Address
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ServerValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import kotlin.coroutines.resume

internal data class DeviceSessionMetadata(
    val deviceId: String,
    val deviceName: String = "",
    val location: String = "",
    val updatedAtMillis: Long? = null,
)

internal object DeviceSessionRepository {
    private const val PRIVATE_USERS_NODE = "privateUsers"
    private const val DEVICE_SESSIONS_NODE = "deviceSessions"
    private const val PREFS_NAME = "inchat_device_session_prefs"
    private const val KEY_CACHED_LOCATION = "cached_location"
    private const val KEY_CACHED_LOCATION_AT = "cached_location_at"
    private const val LOCATION_CACHE_TTL_MS = 10 * 60 * 1000L

    fun getCachedLocation(context: Context): String? {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getString(KEY_CACHED_LOCATION, null)?.takeIf { it.isNotBlank() }
    }

    suspend fun resolveCurrentDeviceLocation(
        context: Context,
        forceRefresh: Boolean = false,
    ): String? = withContext(Dispatchers.IO) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val cached = prefs.getString(KEY_CACHED_LOCATION, null)?.takeIf { it.isNotBlank() }
        val cachedAt = prefs.getLong(KEY_CACHED_LOCATION_AT, 0L)
        if (!forceRefresh && cached != null && System.currentTimeMillis() - cachedAt < LOCATION_CACHE_TTL_MS) {
            return@withContext cached
        }

        val resolved = resolveFromAndroidLocation(context)
            ?: resolveFromIpLookup()
            ?: cached

        if (!resolved.isNullOrBlank()) {
            prefs.edit()
                .putString(KEY_CACHED_LOCATION, resolved)
                .putLong(KEY_CACHED_LOCATION_AT, System.currentTimeMillis())
                .apply()
        }
        resolved
    }

    @SuppressLint("MissingPermission")
    private suspend fun resolveFromAndroidLocation(context: Context): String? {
        val hasCoarse = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION,
        ) == PackageManager.PERMISSION_GRANTED
        val hasFine = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION,
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasCoarse && !hasFine) return null

        val locationManager = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
            ?: return null
        val providers = listOfNotNull(
            LocationManager.NETWORK_PROVIDER,
            LocationManager.GPS_PROVIDER.takeIf { hasFine },
            LocationManager.PASSIVE_PROVIDER,
        )
        var bestLocation: Location? = null
        for (provider in providers) {
            val loc = runCatching { locationManager.getLastKnownLocation(provider) }.getOrNull()
            if (loc != null && (bestLocation == null || loc.time > bestLocation.time)) {
                bestLocation = loc
            }
        }
        val location = bestLocation ?: return null
        if (!Geocoder.isPresent()) return null

        val address = geocodeLocation(context, location.latitude, location.longitude) ?: return null
        return formatPlaceName(
            city = address.locality ?: address.subAdminArea,
            region = address.adminArea,
            country = address.countryName,
        )
    }

    private suspend fun geocodeLocation(
        context: Context,
        latitude: Double,
        longitude: Double,
    ): Address? {
        val geocoder = Geocoder(context, Locale.getDefault())
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            withTimeoutOrNull(3_000L) {
                suspendCancellableCoroutine { cont ->
                    geocoder.getFromLocation(latitude, longitude, 1) { addresses ->
                        if (cont.isActive) {
                            cont.resume(addresses.firstOrNull())
                        }
                    }
                }
            }
        } else {
            @Suppress("DEPRECATION")
            runCatching { geocoder.getFromLocation(latitude, longitude, 1)?.firstOrNull() }.getOrNull()
        }
    }

    private fun resolveFromIpLookup(): String? {
        var connection: HttpURLConnection? = null
        return try {
            val url = URL("https://ipwho.is/")
            connection = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 4_000
                readTimeout = 4_000
                setRequestProperty("Accept", "application/json")
            }
            if (connection.responseCode !in 200..299) return null
            val body = connection.inputStream.bufferedReader().use { it.readText() }
            val json = JSONObject(body)
            if (!json.optBoolean("success", true)) return null
            formatPlaceName(
                city = json.optString("city"),
                region = json.optString("region"),
                country = json.optString("country"),
            )
        } catch (_: Exception) {
            null
        } finally {
            connection?.disconnect()
        }
    }

    private fun formatPlaceName(
        city: String?,
        region: String?,
        country: String?,
    ): String? {
        val parts = listOf(city, region, country)
            .mapNotNull { it?.trim()?.takeIf(String::isNotBlank) }
            .distinct()
        return if (parts.isEmpty()) null else parts.joinToString(", ").take(120)
    }

    suspend fun syncCurrentDeviceSession(
        uid: String,
        deviceId: String,
        deviceName: String,
        location: String?,
    ) {
        if (uid.isBlank() || deviceId.isBlank()) return
        val payload = buildMap<String, Any> {
            put("deviceName", deviceName.trim().take(80))
            if (!location.isNullOrBlank()) {
                put("location", location.trim().take(120))
            }
            put("updatedAt", ServerValue.TIMESTAMP)
        }
        runCatching {
            FirebaseDatabase.getInstance().reference
                .child(PRIVATE_USERS_NODE)
                .child(uid)
                .child(DEVICE_SESSIONS_NODE)
                .child(deviceId)
                .updateChildren(payload)
                .await()
        }
    }

    suspend fun fetchDeviceSessions(uid: String): Map<String, DeviceSessionMetadata> {
        if (uid.isBlank()) return emptyMap()
        return runCatching {
            val snapshot = FirebaseDatabase.getInstance().reference
                .child(PRIVATE_USERS_NODE)
                .child(uid)
                .child(DEVICE_SESSIONS_NODE)
                .get()
                .await()
            buildMap {
                snapshot.children.forEach { child ->
                    val id = child.key.orEmpty()
                    if (id.isNotBlank()) {
                        put(
                            id,
                            DeviceSessionMetadata(
                                deviceId = id,
                                deviceName = child.child("deviceName").getValue(String::class.java).orEmpty(),
                                location = child.child("location").getValue(String::class.java).orEmpty(),
                                updatedAtMillis = child.child("updatedAt").getValue(Long::class.javaObjectType),
                            ),
                        )
                    }
                }
            }
        }.getOrDefault(emptyMap())
    }

    suspend fun removeDeviceSession(uid: String, deviceId: String) {
        if (uid.isBlank() || deviceId.isBlank()) return
        runCatching {
            FirebaseDatabase.getInstance().reference
                .child(PRIVATE_USERS_NODE)
                .child(uid)
                .child(DEVICE_SESSIONS_NODE)
                .child(deviceId)
                .removeValue()
                .await()
        }
    }
}
