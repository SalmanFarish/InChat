package com.example.inchat.ui.chat

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.location.Geocoder
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.os.Looper
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.MyLocation
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.inchat.ui.theme.GoogleSansFlex
import com.example.inchat.ui.theme.InChatMotion
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.math.abs

private const val SHARED_LOCATION_PREFIX = "[[inchat_location:"
private const val SHARED_LOCATION_SUFFIX = "]]"

data class SharedLocationPayload(
    val latitude: Double,
    val longitude: Double,
    val label: String,
    val accuracyMeters: Int = 0,
    val address: String = "",
)

fun encodeSharedLocationMessage(
    latitude: Double,
    longitude: Double,
    label: String,
    accuracyMeters: Int = 0,
    address: String = "",
): String {
    val cleanLabel = label.trim().ifBlank { "Shared location" }
    val cleanAddress = address.trim()
    return buildString {
        append(SHARED_LOCATION_PREFIX)
        append("lat=").append(String.format(Locale.US, "%.6f", latitude))
        append("&lng=").append(String.format(Locale.US, "%.6f", longitude))
        append("&label=").append(Uri.encode(cleanLabel))
        if (cleanAddress.isNotBlank()) {
            append("&addr=").append(Uri.encode(cleanAddress))
        }
        if (accuracyMeters > 0) {
            append("&acc=").append(accuracyMeters)
        }
        append(SHARED_LOCATION_SUFFIX)
    }
}

fun parseSharedLocationMessage(text: String): SharedLocationPayload? {
    val trimmed = text.trim()
    if (!trimmed.startsWith(SHARED_LOCATION_PREFIX) || !trimmed.endsWith(SHARED_LOCATION_SUFFIX)) {
        return null
    }
    val body = trimmed
        .removePrefix(SHARED_LOCATION_PREFIX)
        .removeSuffix(SHARED_LOCATION_SUFFIX)
        .trim()
    if (body.isBlank()) return null

    var lat: Double? = null
    var lng: Double? = null
    var label = ""
    var address = ""
    var acc = 0
    body.split("&").forEach { pair ->
        val idx = pair.indexOf('=')
        if (idx <= 0) return@forEach
        val key = pair.substring(0, idx)
        val value = Uri.decode(pair.substring(idx + 1))
        when (key) {
            "lat" -> lat = value.toDoubleOrNull()
            "lng" -> lng = value.toDoubleOrNull()
            "label" -> label = value.trim()
            "addr" -> address = value.trim()
            "acc" -> acc = value.toIntOrNull()?.coerceAtLeast(0) ?: 0
        }
    }
    val validLat = lat?.takeIf { it in -90.0..90.0 } ?: return null
    val validLng = lng?.takeIf { it in -180.0..180.0 } ?: return null
    return SharedLocationPayload(
        latitude = validLat,
        longitude = validLng,
        label = label.ifBlank { "Shared location" },
        accuracyMeters = acc,
        address = address,
    )
}

fun formatSharedLocationPreview(text: String): String {
    parseSharedLocationMessage(text) ?: return text
    return "Shared a location"
}

private fun formatCoordinates(lat: Double, lng: Double): String {
    val latDir = if (lat >= 0.0) "N" else "S"
    val lngDir = if (lng >= 0.0) "E" else "W"
    return String.format(Locale.US, "%.5f° %s, %.5f° %s", abs(lat), latDir, abs(lng), lngDir)
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SharedLocationMessageCard(
    payload: SharedLocationPayload,
    isMe: Boolean,
    textColor: Color,
    chatTheme: ChatTheme,
    enabled: Boolean = true,
    shape: Shape = RoundedCornerShape(16.dp),
    containerColor: Color = textColor.copy(alpha = 0.07f),
    onLongClick: (() -> Unit)? = null,
    onSelectionTap: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val accentColor = if (isMe) textColor else chatTheme.statusAccentColor
    val coordsText = remember(payload.latitude, payload.longitude) {
        formatCoordinates(payload.latitude, payload.longitude)
    }
    val rawCoordsText = remember(payload.latitude, payload.longitude) {
        String.format(Locale.US, "%.6f, %.6f", payload.latitude, payload.longitude)
    }
    var copied by remember { mutableStateOf(false) }

    LaunchedEffect(copied) {
        if (copied) {
            delay(1_800L)
            copied = false
        }
    }

    Surface(
        modifier = Modifier
            .widthIn(min = 190.dp, max = 236.dp)
            .clip(shape)
            .combinedClickable(
                enabled = enabled,
                onClick = {
                    if (onSelectionTap != null) {
                        onSelectionTap()
                    } else {
                        openLocationInMaps(context, payload)
                    }
                },
                onLongClick = onLongClick,
            ),
        shape = shape,
        color = containerColor,
        tonalElevation = 0.dp,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Compact on-device map-pin preview header
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp)
                    .background(accentColor.copy(alpha = 0.12f)),
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val gridColor = textColor.copy(alpha = 0.10f)
                    val roadColor = textColor.copy(alpha = 0.16f)
                    val stepX = size.width / 5f
                    val stepY = size.height / 3f
                    for (i in 1..4) {
                        drawLine(
                            color = gridColor,
                            start = Offset(stepX * i, 0f),
                            end = Offset(stepX * i, size.height),
                            strokeWidth = 1f,
                        )
                    }
                    for (j in 1..2) {
                        drawLine(
                            color = gridColor,
                            start = Offset(0f, stepY * j),
                            end = Offset(size.width, stepY * j),
                            strokeWidth = 1f,
                        )
                    }
                    // Subtle diagonal street lines
                    drawLine(
                        color = roadColor,
                        start = Offset(0f, size.height * 0.72f),
                        end = Offset(size.width, size.height * 0.24f),
                        strokeWidth = 3f,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 8f)),
                    )
                    drawLine(
                        color = roadColor,
                        start = Offset(size.width * 0.22f, 0f),
                        end = Offset(size.width * 0.78f, size.height),
                        strokeWidth = 2.5f,
                    )
                    val center = Offset(size.width / 2f, size.height / 2f)
                    drawCircle(
                        color = accentColor.copy(alpha = 0.14f),
                        radius = 22.dp.toPx(),
                        center = center,
                    )
                    drawCircle(
                        color = accentColor.copy(alpha = 0.24f),
                        radius = 13.dp.toPx(),
                        center = center,
                    )
                }

                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(accentColor),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.LocationOn,
                        contentDescription = "Shared location pin",
                        tint = if (isMe) chatTheme.outgoingBubbleColor else Color.White,
                        modifier = Modifier.size(16.dp),
                    )
                }

                if (payload.accuracyMeters > 0) {
                    Surface(
                        shape = CircleShape,
                        color = Color.Black.copy(alpha = 0.45f),
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(6.dp),
                    ) {
                        Text(
                            text = "±${payload.accuracyMeters} m",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = GoogleSansFlex,
                                fontSize = 9.5.sp,
                                fontWeight = FontWeight.Medium,
                            ),
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.5.dp),
                        )
                    }
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Text(
                    text = payload.label,
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontFamily = GoogleSansFlex,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    color = textColor,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )

                if (payload.address.isNotBlank() &&
                    !payload.address.equals(payload.label, ignoreCase = true)
                ) {
                    Text(
                        text = payload.address,
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontFamily = GoogleSansFlex,
                            fontSize = 11.5.sp,
                            lineHeight = 15.sp,
                        ),
                        color = textColor.copy(alpha = 0.80f),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Text(
                    text = coordsText,
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.5.sp,
                    ),
                    color = textColor.copy(alpha = 0.65f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )

                HorizontalDivider(
                    modifier = Modifier.padding(top = 4.dp, bottom = 2.dp),
                    color = textColor.copy(alpha = 0.12f),
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .combinedClickable(
                                enabled = enabled,
                                onClick = {
                                    if (onSelectionTap != null) {
                                        onSelectionTap()
                                    } else {
                                        clipboard.setText(AnnotatedString(rawCoordsText))
                                        copied = true
                                    }
                                },
                                onLongClick = onLongClick,
                            )
                            .padding(horizontal = 4.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.ContentCopy,
                            contentDescription = "Copy coordinates",
                            tint = textColor.copy(alpha = 0.72f),
                            modifier = Modifier.size(13.dp),
                        )
                        Text(
                            text = if (copied) "Copied" else "Copy",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = GoogleSansFlex,
                                fontSize = 11.5.sp,
                            ),
                            color = textColor.copy(alpha = 0.78f),
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = "Open in Maps",
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontFamily = GoogleSansFlex,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                            ),
                            color = accentColor,
                        )
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                            contentDescription = null,
                            tint = accentColor,
                            modifier = Modifier.size(14.dp),
                        )
                    }
                }
            }
        }
    }
}

private fun openLocationInMaps(context: Context, payload: SharedLocationPayload) {
    val labelEncoded = Uri.encode(payload.label)
    val geoUri = Uri.parse(
        "geo:${payload.latitude},${payload.longitude}?q=${payload.latitude},${payload.longitude}($labelEncoded)"
    )
    val geoIntent = Intent(Intent.ACTION_VIEW, geoUri).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    val opened = runCatching {
        context.startActivity(geoIntent)
        true
    }.getOrDefault(false)

    if (!opened) {
        val osmUri = Uri.parse(
            "https://www.openstreetmap.org/?mlat=${payload.latitude}&mlon=${payload.longitude}#map=16/${payload.latitude}/${payload.longitude}"
        )
        runCatching {
            context.startActivity(
                Intent(Intent.ACTION_VIEW, osmUri).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LocationShareSheet(
    onDismiss: () -> Unit,
    onSendLocation: (SharedLocationPayload) -> Unit,
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var retryToken by remember { mutableIntStateOf(0) }
    var isLoading by remember { mutableStateOf(true) }
    var resolvedLocation by remember { mutableStateOf<SharedLocationPayload?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(retryToken) {
        isLoading = true
        errorMessage = null
        val result = fetchCurrentLocationPayload(context)
        if (result != null) {
            resolvedLocation = result
        } else {
            errorMessage = "Could not get your current location. Make sure Location/GPS is turned on."
        }
        isLoading = false
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        dragHandle = { BottomSheetDefaults.DragHandle() },
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurface,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.MyLocation,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    Column {
                        Text(
                            text = "Share location",
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontFamily = GoogleSansFlex,
                                fontWeight = FontWeight.SemiBold,
                            ),
                        )
                        Text(
                            text = "Encrypted end-to-end · On-device GPS",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (!isLoading) {
                    IconButton(onClick = { retryToken += 1 }) {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = "Refresh location",
                        )
                    }
                }
            }

            val locationSheetState = when {
                isLoading -> 0
                resolvedLocation != null -> 1
                else -> 2
            }

            AnimatedContent(
                targetState = locationSheetState,
                modifier = Modifier.animateContentSize(animationSpec = InChatMotion.sheetContentSpring()),
                transitionSpec = {
                    (fadeIn(animationSpec = InChatMotion.effects(160)) +
                        scaleIn(initialScale = 0.96f, animationSpec = InChatMotion.sheetContentSpring()))
                        .togetherWith(
                            fadeOut(animationSpec = InChatMotion.effects(120)) +
                                scaleOut(targetScale = 0.96f, animationSpec = InChatMotion.effects(120))
                        )
                },
                label = "locationShareSheetContent",
            ) { state ->
                when (state) {
                    0 -> {
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 18.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(22.dp),
                                    strokeWidth = 2.4.dp,
                                )
                                Text(
                                    text = "Finding your current location…",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }

                    1 -> {
                        val loc = resolvedLocation!!
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                Text(
                                    text = loc.label,
                                    style = MaterialTheme.typography.titleSmall.copy(
                                        fontFamily = GoogleSansFlex,
                                        fontWeight = FontWeight.SemiBold,
                                    ),
                                )
                                if (loc.address.isNotBlank() &&
                                    !loc.address.equals(loc.label, ignoreCase = true)
                                ) {
                                    Text(
                                        text = loc.address,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Text(
                                    text = formatCoordinates(loc.latitude, loc.longitude),
                                    style = MaterialTheme.typography.bodySmall.copy(
                                        fontFamily = FontFamily.Monospace,
                                    ),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                if (loc.accuracyMeters > 0) {
                                    Text(
                                        text = "Accuracy ±${loc.accuracyMeters} m",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                        fontWeight = FontWeight.Medium,
                                    )
                                }
                            }
                        }
                    }

                    else -> {
                        Text(
                            text = errorMessage ?: "Location unavailable.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedButton(
                    onClick = onDismiss,
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier.weight(1f),
                ) {
                    Text("Cancel")
                }
                if (resolvedLocation != null && !isLoading) {
                    Button(
                        onClick = { onSendLocation(resolvedLocation!!) },
                        shapes = ButtonDefaults.shapes(),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("Send location")
                    }
                } else if (!isLoading) {
                    Button(
                        onClick = { retryToken += 1 },
                        shapes = ButtonDefaults.shapes(),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("Retry")
                    }
                }
            }
        }
    }
}

@SuppressLint("MissingPermission")
private suspend fun fetchCurrentLocationPayload(context: Context): SharedLocationPayload? {
    val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return null
    val providers = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
        .filter { runCatching { lm.isProviderEnabled(it) }.getOrDefault(false) }

    var bestLocation: Location? = null
    for (provider in listOf(
        LocationManager.GPS_PROVIDER,
        LocationManager.NETWORK_PROVIDER,
        LocationManager.PASSIVE_PROVIDER,
    )) {
        val last = runCatching { lm.getLastKnownLocation(provider) }.getOrNull() ?: continue
        if (bestLocation == null || last.time > bestLocation.time) {
            bestLocation = last
        }
    }

    val twoMinutesAgo = System.currentTimeMillis() - 120_000L
    val freshLocation = if (bestLocation != null && bestLocation.time >= twoMinutesAgo) {
        bestLocation
    } else {
        val activeProvider = providers.firstOrNull()
        if (activeProvider != null) {
            withTimeoutOrNull(7_000L) {
                requestSingleLocation(context, lm, activeProvider)
            } ?: bestLocation
        } else {
            bestLocation
        }
    } ?: return null

    val (label, address) = withContext(Dispatchers.IO) {
        reverseGeocodeLocation(context, freshLocation.latitude, freshLocation.longitude)
    }
    return SharedLocationPayload(
        latitude = freshLocation.latitude,
        longitude = freshLocation.longitude,
        label = label,
        accuracyMeters = freshLocation.accuracy.toInt().coerceAtLeast(0),
        address = address,
    )
}

@SuppressLint("MissingPermission")
private suspend fun requestSingleLocation(
    context: Context,
    lm: LocationManager,
    provider: String,
): Location? = suspendCancellableCoroutine { cont ->
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        val signal = CancellationSignal()
        cont.invokeOnCancellation { signal.cancel() }
        runCatching {
            lm.getCurrentLocation(
                provider,
                signal,
                context.mainExecutor,
            ) { loc ->
                if (cont.isActive) cont.resume(loc)
            }
        }.onFailure {
            if (cont.isActive) cont.resume(null)
        }
    } else {
        val listener = object : LocationListener {
            override fun onLocationChanged(location: Location) {
                runCatching { lm.removeUpdates(this) }
                if (cont.isActive) cont.resume(location)
            }
            @Deprecated("Deprecated in Java")
            override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
        }
        cont.invokeOnCancellation { runCatching { lm.removeUpdates(listener) } }
        runCatching {
            @Suppress("DEPRECATION")
            lm.requestSingleUpdate(provider, listener, Looper.getMainLooper())
        }.onFailure {
            if (cont.isActive) cont.resume(null)
        }
    }
}

private fun reverseGeocodeLocation(context: Context, lat: Double, lng: Double): Pair<String, String> {
    if (!Geocoder.isPresent()) return "Current location" to ""
    return runCatching {
        @Suppress("DEPRECATION")
        val addresses = Geocoder(context, Locale.getDefault()).getFromLocation(lat, lng, 1)
        val addr = addresses?.firstOrNull() ?: return@runCatching "Current location" to ""
        val street = listOfNotNull(
            addr.subThoroughfare?.takeIf { it.isNotBlank() },
            addr.thoroughfare?.takeIf { it.isNotBlank() },
        ).joinToString(" ").trim()
        val feature = addr.featureName?.takeIf {
            it.isNotBlank() && it != addr.countryName && !it.all { ch -> ch.isDigit() }
        }
        val titleParts = listOfNotNull(
            feature ?: street.takeIf { it.isNotBlank() },
            addr.subLocality?.takeIf { it.isNotBlank() },
            addr.locality?.takeIf { it.isNotBlank() },
        ).distinct()
        val title = titleParts.take(2).joinToString(", ")
            .ifBlank { addr.adminArea ?: addr.countryName ?: "Current location" }

        val fullParts = listOfNotNull(
            street.takeIf { it.isNotBlank() },
            addr.subLocality?.takeIf { it.isNotBlank() },
            addr.locality?.takeIf { it.isNotBlank() },
            addr.adminArea?.takeIf { it.isNotBlank() },
            addr.postalCode?.takeIf { it.isNotBlank() },
            addr.countryName?.takeIf { it.isNotBlank() },
        ).distinct()
        val fullAddress = fullParts.joinToString(", ")
        title to fullAddress
    }.getOrDefault("Current location" to "")
}
