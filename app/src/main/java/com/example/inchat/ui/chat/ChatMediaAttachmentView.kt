package com.example.inchat.ui.chat

import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.SurfaceTexture
import android.graphics.drawable.ColorDrawable
import android.media.AudioAttributes
import android.media.ExifInterface
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.util.Base64
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.view.WindowManager
import android.widget.Toast
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Info
import androidx.core.content.FileProvider
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil.compose.AsyncImage
import com.example.inchat.data.media.EncryptedMediaCache
import com.example.inchat.data.media.UPLOADING_STORAGE_KEY_PREFIX
import com.example.inchat.data.media.ViewOnceMediaStore
import com.example.inchat.data.media.saveMediaToGallery
import com.example.inchat.data.media.toMediaEnvelope
import com.example.inchat.data.model.Attachment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

private const val SERVER_MEDIA_RETENTION_MS = 7L * 24L * 60L * 60L * 1000L

internal data class FullscreenMediaPage(
    val file: File,
    val kind: String,
    val sizeBytes: Long = 0L,
    val mimeType: String = "",
    val senderName: String = "",
    val onReply: ((String, (Boolean, String?) -> Unit) -> Unit)? = null,
)

internal val LocalChatMediaGallery = compositionLocalOf<List<FullscreenMediaPage>> { emptyList() }
internal val LocalChatMediaBounds = compositionLocalOf<MutableMap<String, Rect>?> { null }

private fun lerpFloat(start: Float, stop: Float, fraction: Float): Float =
    start + (stop - start) * fraction

internal fun LayoutCoordinates.boundsOnScreen(hostView: View): Rect {
    val winLoc = IntArray(2)
    hostView.rootView.getLocationOnScreen(winLoc)
    return boundsInWindow().translate(winLoc[0].toFloat(), winLoc[1].toFloat())
}

private fun Rect.isVisibleOnScreen(hostView: View): Boolean {
    val dm = hostView.resources.displayMetrics
    return width > 1f && height > 1f &&
        right > 0f && left < dm.widthPixels.toFloat() &&
        bottom > 0f && top < dm.heightPixels.toFloat()
}

private fun buildMorphClipShape(
    baseW: Float,
    baseH: Float,
    targetW: Float,
    targetH: Float,
    targetCornerPx: Float,
    t: Float,
): Shape = object : Shape {
    override fun createOutline(
        size: Size,
        layoutDirection: LayoutDirection,
        density: Density,
    ): Outline {
        val clipW = lerpFloat(baseW, targetW, t).coerceAtLeast(1f)
        val clipH = lerpFloat(baseH, targetH, t).coerceAtLeast(1f)
        val corner = lerpFloat(0f, targetCornerPx, t).coerceAtLeast(0f)
        val left = (size.width - clipW) / 2f
        val top = (size.height - clipH) / 2f
        return Outline.Rounded(
            RoundRect(
                left = left,
                top = top,
                right = left + clipW,
                bottom = top + clipH,
                cornerRadius = CornerRadius(corner, corner),
            )
        )
    }
}

private object OptimisticMediaRatioCache {
    private val ratios = java.util.concurrent.ConcurrentHashMap<String, Float>()
    fun get(key: String): Float? = ratios[key]
    fun put(key: String, ratio: Float) {
        ratios[key] = ratio
    }
}

private object ThumbPreviewCache {
    private val lru = android.util.LruCache<String, ImageBitmap>(64)
    fun get(key: String): ImageBitmap? = lru.get(key)
    fun put(key: String, bitmap: ImageBitmap) {
        lru.put(key, bitmap)
    }
}

private object PlayedVoiceNoteStore {
    private const val PREFS_NAME = "inchat_played_voice_notes"
    private const val KEY_IDS = "played_media_ids"
    private val _playedIds = MutableStateFlow<Set<String>>(emptySet())
    private val ioScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.IO)
    @Volatile
    private var loadStarted = false

    fun observe(context: Context): StateFlow<Set<String>> {
        if (!loadStarted) {
            synchronized(this) {
                if (!loadStarted) {
                    loadStarted = true
                    val appContext = context.applicationContext
                    ioScope.launch {
                        val saved = appContext
                            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                            .getStringSet(KEY_IDS, emptySet())
                            .orEmpty()
                            .toSet()
                        if (saved.isNotEmpty()) {
                            _playedIds.value = _playedIds.value + saved
                        }
                    }
                }
            }
        }
        return _playedIds.asStateFlow()
    }

    fun markPlayed(context: Context, mediaId: String) {
        if (mediaId.isBlank()) return
        val current = observe(context).value
        if (mediaId in current) return
        val updated = current + mediaId
        _playedIds.value = updated
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putStringSet(KEY_IDS, updated)
            .apply()
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ChatMediaAttachmentView(
    attachment: Attachment,
    textColor: Color,
    modifier: Modifier = Modifier,
    mediaShape: Shape = RoundedCornerShape(16.dp),
    standaloneFileBubble: Boolean = false,
    isOwnMessage: Boolean = false,
    senderName: String = "",
    messageTimestampMs: Long = 0L,
    shouldAutoPlayAudio: Boolean = false,
    onAutoPlayAudioConsumed: () -> Unit = {},
    onAudioPlaybackCompleted: () -> Unit = {},
    onReply: ((String, (Boolean, String?) -> Unit) -> Unit)? = null,
    onBubbleTap: (() -> Unit)? = null,
    onLongClick: () -> Unit = {},
    onDoubleClick: () -> Unit = {},
) {
    if (attachment.storageKey.startsWith(UPLOADING_STORAGE_KEY_PREFIX)) {
        OptimisticUploadingMediaView(
            attachment = attachment,
            textColor = textColor,
            mediaShape = mediaShape,
            standaloneFileBubble = standaloneFileBubble,
            modifier = modifier,
        )
        return
    }
    val envelope = remember(attachment) { attachment.toMediaEnvelope() } ?: return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val downloadStates by EncryptedMediaCache.downloadStates.collectAsState()
    val activeState = downloadStates[envelope.mediaId]

    val cachedFile = remember(envelope.mediaId, activeState?.file) {
        activeState?.file ?: EncryptedMediaCache.getCachedIfPresent(context.applicationContext, envelope)
    }
    val isDownloading = activeState?.isDownloading == true
    val downloadedBytes = activeState?.bytesRead ?: 0L
    val denomBytes = (activeState?.totalBytes ?: envelope.sizeBytes).coerceAtLeast(1L)
    val progressFraction = if (isDownloading) {
        (downloadedBytes.toFloat() / denomBytes.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }
    val loadError = activeState?.error
    val partialVideoBytes = remember(envelope.mediaId, isDownloading, loadError, cachedFile) {
        if (cachedFile == null && envelope.kind == "video" && !envelope.viewOnce) {
            EncryptedMediaCache.getPartialVideoBytes(context.applicationContext, envelope)
        } else {
            0L
        }
    }
    var partialPreviewFile by remember(envelope.mediaId) { mutableStateOf<File?>(null) }
    var showFullScreen by remember(envelope.mediaId) { mutableStateOf(false) }
    val hostView = LocalView.current
    val mediaBoundsMap = LocalChatMediaBounds.current
    var mediaItemBounds by remember(envelope.mediaId) { mutableStateOf<Rect?>(null) }

    if (envelope.viewOnce && (envelope.kind == "photo" || envelope.kind == "video")) {
        val openedViewOnceIds by ViewOnceMediaStore.observeOpenedIds(context).collectAsState()
        val isOpened = envelope.mediaId in openedViewOnceIds
        var showViewOnceViewer by rememberSaveable(envelope.mediaId) { mutableStateOf(false) }
        var pendingOpenAfterDownload by remember(envelope.mediaId) { mutableStateOf(false) }

        LaunchedEffect(pendingOpenAfterDownload, cachedFile) {
            if (pendingOpenAfterDownload && cachedFile != null) {
                pendingOpenAfterDownload = false
                showViewOnceViewer = true
            }
        }

        val isExpiredByAge =
            messageTimestampMs > 0L &&
                (System.currentTimeMillis() - messageTimestampMs) >= SERVER_MEDIA_RETENTION_MS
        val isServerNotFound =
            loadError != null &&
                (loadError.contains("404", ignoreCase = true) ||
                    loadError.contains("not found", ignoreCase = true) ||
                    loadError.contains("expired", ignoreCase = true))
        val isUnavailable = isExpiredByAge || isServerNotFound
        val canOpen = !isOwnMessage && !isOpened && !isDownloading && !isUnavailable

        ViewOnceMediaBubbleRow(
            kind = envelope.kind,
            sizeBytes = envelope.sizeBytes,
            durationMs = envelope.durationMs,
            textColor = textColor,
            isOwnMessage = isOwnMessage,
            isOpened = isOpened,
            isDownloading = isDownloading,
            progressFraction = progressFraction,
            downloadedBytes = downloadedBytes,
            isUnavailable = isUnavailable,
            loadError = loadError,
            modifier = modifier.combinedClickable(
                enabled = true,
                onClick = {
                    if (isDownloading) {
                        pendingOpenAfterDownload = false
                        EncryptedMediaCache.cancelDownload(envelope.mediaId)
                        return@combinedClickable
                    }
                    if (!canOpen) return@combinedClickable
                    if (cachedFile != null) {
                        showViewOnceViewer = true
                    } else {
                        pendingOpenAfterDownload = true
                        EncryptedMediaCache.startDownload(context.applicationContext, envelope)
                    }
                },
                onLongClick = onLongClick,
                onDoubleClick = onDoubleClick,
            ),
        )

        val currentViewOnceFile = cachedFile
        if (showViewOnceViewer && currentViewOnceFile != null) {
            ViewOnceMediaViewerDialog(
                file = currentViewOnceFile,
                kind = envelope.kind,
                onOpened = {
                    ViewOnceMediaStore.markOpened(context.applicationContext, envelope.mediaId)
                },
                onCleanup = {
                    EncryptedMediaCache.deleteMedia(
                        context.applicationContext,
                        envelope.mediaId,
                        envelope.mimeType,
                    )
                },
                onClose = {
                    showViewOnceViewer = false
                },
            )
        }
        return
    }

    val visualAspectRatio = remember(envelope.width, envelope.height) {
        if (envelope.width > 0 && envelope.height > 0) {
            (envelope.width.toFloat() / envelope.height.toFloat()).coerceIn(0.68f, 1.75f)
        } else {
            0.72f
        }
    }
    val thumbPreviewBitmap = produceState<ImageBitmap?>(
        initialValue = if (envelope.thumbBase64.isNotBlank()) ThumbPreviewCache.get(envelope.mediaId) else null,
        envelope.mediaId,
        envelope.thumbBase64,
    ) {
        val encoded = envelope.thumbBase64
        if (encoded.isBlank()) {
            value = null
            return@produceState
        }
        val cached = ThumbPreviewCache.get(envelope.mediaId)
        if (cached != null) {
            value = cached
            return@produceState
        }
        val decoded = withContext(Dispatchers.Default) {
            decodeThumbPreview(encoded)
        }
        if (decoded != null) {
            ThumbPreviewCache.put(envelope.mediaId, decoded)
        }
        value = decoded
    }.value
    var hadCachedFile by remember(envelope.mediaId) { mutableStateOf(cachedFile != null) }
    if (cachedFile != null) {
        hadCachedFile = true
    }

    Box(modifier = modifier) {
        val file = cachedFile
        when {
            file == null && hadCachedFile -> {
                // File was just deleted (e.g. message deleted while fading out);
                // keep the bounds clean instead of flashing a blurred preview.
                if (envelope.kind == "photo" || envelope.kind == "video") {
                    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                        val targetHeight = (maxWidth / visualAspectRatio).coerceAtMost(260.dp)
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(targetHeight)
                                .clip(mediaShape)
                        )
                    }
                } else {
                    Spacer(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(34.dp)
                    )
                }
            }
            file == null -> {
                val label = when (envelope.kind) {
                    "photo" -> "Photo"
                    "audio" -> "Voice message"
                    "video" -> "Video"
                    "file" -> "Document"
                    else -> "Media"
                }
                val sizeLabel = formatBytes(envelope.sizeBytes)
                val durationSuffix = if (envelope.durationMs > 0L) {
                    " · ${formatDuration(envelope.durationMs)}"
                } else {
                    ""
                }

                val isExpiredByAge =
                    messageTimestampMs > 0L &&
                        (System.currentTimeMillis() - messageTimestampMs) >= SERVER_MEDIA_RETENTION_MS
                val isServerNotFound =
                    loadError != null &&
                        (loadError.contains("404", ignoreCase = true) ||
                            loadError.contains("not found", ignoreCase = true) ||
                            loadError.contains("expired", ignoreCase = true))
                val isUnavailable = isExpiredByAge || isServerNotFound

                if (envelope.kind == "photo" || envelope.kind == "video") {
                    val hasThumb = thumbPreviewBitmap != null
                    val hasPartialVideo = envelope.kind == "video" && partialVideoBytes >= 1024L && !isDownloading
                    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                        val targetHeight = (maxWidth / visualAspectRatio).coerceAtMost(260.dp)
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(targetHeight)
                                .clip(mediaShape)
                            .background(
                                if (hasThumb) {
                                    Color(0xFF14181D)
                                } else {
                                    MaterialTheme.colorScheme.surfaceVariant
                                }
                            )
                            .combinedClickable(
                                enabled = !isUnavailable,
                                onClick = {
                                    if (isDownloading) {
                                        EncryptedMediaCache.cancelDownload(envelope.mediaId)
                                    } else if (hasPartialVideo && loadError != null) {
                                        scope.launch {
                                            val partial = EncryptedMediaCache.preparePartialPlayableVideo(
                                                context.applicationContext,
                                                envelope,
                                            )
                                            if (partial != null) {
                                                partialPreviewFile = partial
                                            } else {
                                                EncryptedMediaCache.startDownload(context.applicationContext, envelope)
                                            }
                                        }
                                    } else {
                                        EncryptedMediaCache.startDownload(context.applicationContext, envelope)
                                    }
                                },
                                onLongClick = onLongClick,
                                onDoubleClick = onDoubleClick,
                            )
                    ) {
                        if (thumbPreviewBitmap != null) {
                            Image(
                                bitmap = thumbPreviewBitmap,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(Color.Black.copy(alpha = if (isUnavailable) 0.45f else 0.22f))
                            )
                        }

                        Column(
                            modifier = Modifier
                                .align(Alignment.Center)
                                .padding(horizontal = 12.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = if (hasThumb) {
                                    Color.Black.copy(alpha = 0.58f)
                                } else {
                                    MaterialTheme.colorScheme.surface.copy(alpha = if (isUnavailable) 0.65f else 0.9f)
                                },
                                modifier = Modifier.size(48.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    if (isDownloading) {
                                        CircularProgressIndicator(
                                            progress = { progressFraction },
                                            modifier = Modifier.size(38.dp),
                                            strokeWidth = 2.5.dp,
                                            color = if (hasThumb) Color.White else MaterialTheme.colorScheme.primary,
                                            trackColor = if (hasThumb) {
                                                Color.White.copy(alpha = 0.25f)
                                            } else {
                                                MaterialTheme.colorScheme.outlineVariant
                                            },
                                        )
                                        Icon(
                                            imageVector = Icons.Filled.Close,
                                            contentDescription = "Cancel download",
                                            tint = if (hasThumb) Color.White else MaterialTheme.colorScheme.onSurface,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    } else {
                                        Icon(
                                            imageVector = when {
                                                isUnavailable -> Icons.Outlined.Info
                                                hasPartialVideo && loadError != null -> Icons.Filled.PlayArrow
                                                else -> Icons.Filled.Download
                                            },
                                            contentDescription = if (isUnavailable) {
                                                "$label unavailable"
                                            } else if (hasPartialVideo && loadError != null) {
                                                "Play downloaded part"
                                            } else {
                                                "Download $label"
                                            },
                                            tint = if (hasThumb) {
                                                Color.White.copy(alpha = if (isUnavailable) 0.72f else 1f)
                                            } else {
                                                MaterialTheme.colorScheme.onSurface.copy(alpha = if (isUnavailable) 0.55f else 1f)
                                            },
                                            modifier = Modifier.size(22.dp)
                                        )
                                    }
                                }
                            }

                            Surface(
                                shape = RoundedCornerShape(50),
                                color = if (hasThumb) {
                                    Color.Black.copy(alpha = 0.58f)
                                } else {
                                    MaterialTheme.colorScheme.surface.copy(alpha = 0.85f)
                                }
                            ) {
                                Text(
                                    text = when {
                                        isDownloading -> {
                                            val pct = (progressFraction * 100).toInt()
                                            "${formatBytes(downloadedBytes)} / $sizeLabel ($pct%)"
                                        }
                                        isUnavailable -> "$sizeLabel$durationSuffix · Media unavailable"
                                        hasPartialVideo && loadError != null ->
                                            "${formatBytes(partialVideoBytes)} / $sizeLabel · Tap to play part"
                                        loadError != null -> "$loadError · Tap to retry"
                                        else -> "$label · $sizeLabel$durationSuffix"
                                    },
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                    color = if (hasThumb) {
                                        Color.White.copy(alpha = if (isUnavailable) 0.8f else 0.95f)
                                    } else {
                                        MaterialTheme.colorScheme.onSurface.copy(alpha = if (isUnavailable) 0.6f else 0.88f)
                                    },
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }

                        if (isDownloading) {
                            LinearProgressIndicator(
                                progress = { progressFraction },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .align(Alignment.BottomCenter)
                                    .height(3.dp),
                                color = if (hasThumb) Color.White else MaterialTheme.colorScheme.primary,
                                trackColor = if (hasThumb) {
                                    Color.White.copy(alpha = 0.24f)
                                } else {
                                    MaterialTheme.colorScheme.outlineVariant
                                },
                            )
                        }
                    }
                    }
                } else if (envelope.kind == "file") {
                    val displayName = envelope.fileName.ifBlank { "Document" }
                    val extLabel = displayName.substringAfterLast('.', "")
                        .uppercase(Locale.US)
                        .takeIf { it.isNotBlank() && it.length <= 6 }
                    val baseMeta = listOfNotNull(
                        sizeLabel,
                        extLabel,
                    ).joinToString(" · ")
                    val subtitle = when {
                        isDownloading -> {
                            val pct = (progressFraction * 100).toInt()
                            "${formatBytes(downloadedBytes)} / $sizeLabel ($pct%)"
                        }
                        isUnavailable -> "$baseMeta · Document unavailable"
                        loadError != null -> "$loadError · Tap to retry"
                        else -> "$baseMeta · Tap to download"
                    }
                    DocumentAttachmentRow(
                        displayName = displayName,
                        subtitle = subtitle,
                        textColor = textColor,
                        standaloneFileBubble = standaloneFileBubble,
                        isMuted = isUnavailable,
                        isUploadingOrDownloading = isDownloading,
                        progressFraction = progressFraction,
                        icon = if (isUnavailable) Icons.Outlined.Info else Icons.Filled.Download,
                        iconContentDescription = if (isUnavailable) "Document unavailable" else "Download document",
                        enabled = !isUnavailable,
                        onClick = {
                            if (isDownloading) {
                                EncryptedMediaCache.cancelDownload(envelope.mediaId)
                            } else {
                                EncryptedMediaCache.startDownload(context.applicationContext, envelope)
                            }
                        },
                        onLongClick = onLongClick,
                        onDoubleClick = onDoubleClick,
                    )
                } else {
                    val placeholderBars = remember(envelope.mediaId) {
                        generateSpeechWaveform(envelope.mediaId.hashCode(), count = 24)
                    }
                    val durationOnly = if (envelope.durationMs > 0L) {
                        formatDuration(envelope.durationMs)
                    } else {
                        ""
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .combinedClickable(
                                enabled = !isUnavailable,
                                onClick = {
                                    if (isDownloading) {
                                        EncryptedMediaCache.cancelDownload(envelope.mediaId)
                                    } else {
                                        EncryptedMediaCache.startDownload(context.applicationContext, envelope)
                                    }
                                },
                                onLongClick = onLongClick,
                                onDoubleClick = onDoubleClick,
                            ),
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = textColor.copy(alpha = if (isUnavailable) 0.09f else 0.16f),
                            modifier = Modifier.size(34.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                if (isDownloading) {
                                    CircularProgressIndicator(
                                        progress = { progressFraction },
                                        modifier = Modifier.size(26.dp),
                                        strokeWidth = 2.dp,
                                        color = textColor,
                                        trackColor = textColor.copy(alpha = 0.22f),
                                    )
                                    Icon(
                                        imageVector = Icons.Filled.Close,
                                        contentDescription = "Cancel download",
                                        tint = textColor,
                                        modifier = Modifier.size(13.dp),
                                    )
                                } else {
                                    Icon(
                                        imageVector = if (isUnavailable) {
                                            Icons.Outlined.Info
                                        } else {
                                            Icons.Filled.Download
                                        },
                                        contentDescription = if (isUnavailable) {
                                            "$label unavailable"
                                        } else {
                                            "Download $label"
                                        },
                                        tint = textColor.copy(alpha = if (isUnavailable) 0.52f else 1f),
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        }

                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(22.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                val progressBars = if (isDownloading) {
                                    (progressFraction * placeholderBars.size).toInt()
                                } else {
                                    0
                                }
                                placeholderBars.forEachIndexed { index, amplitude ->
                                    val barHeight = (4f + amplitude * 14f).dp
                                    val barColor = when {
                                        isUnavailable -> textColor.copy(alpha = 0.18f)
                                        isDownloading && index < progressBars -> textColor.copy(alpha = 0.85f)
                                        else -> textColor.copy(alpha = 0.28f)
                                    }
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(barHeight)
                                            .clip(CircleShape)
                                            .background(barColor),
                                    )
                                }
                            }

                            Text(
                                text = when {
                                    isDownloading -> {
                                        val pct = (progressFraction * 100).toInt()
                                        "${formatBytes(downloadedBytes)} / $sizeLabel ($pct%)"
                                    }
                                    isUnavailable -> listOfNotNull(
                                        durationOnly.takeIf { it.isNotEmpty() },
                                        "Media unavailable",
                                    ).joinToString(" · ")
                                    loadError != null -> "$loadError · Tap to retry"
                                    else -> listOfNotNull(
                                        durationOnly.takeIf { it.isNotEmpty() },
                                        sizeLabel,
                                    ).joinToString(" · ")
                                },
                                color = textColor.copy(alpha = if (isUnavailable) 0.58f else 0.78f),
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            envelope.kind == "photo" -> {
                DisposableEffect(file.absolutePath) {
                    onDispose {
                        mediaBoundsMap?.remove(file.absolutePath)
                    }
                }
                BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                    val targetHeight = (maxWidth / visualAspectRatio).coerceAtMost(260.dp)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(targetHeight)
                            .then(if (mediaShape != RectangleShape) Modifier.clip(mediaShape) else Modifier)
                            .onGloballyPositioned { coords ->
                                if (coords.isAttached) {
                                    val rect = coords.boundsOnScreen(hostView)
                                    mediaItemBounds = rect
                                    mediaBoundsMap?.set(file.absolutePath, rect)
                                }
                            }
                            .combinedClickable(
                                onClick = { showFullScreen = true },
                                onLongClick = onLongClick,
                                onDoubleClick = onDoubleClick,
                            ),
                    ) {
                        if (thumbPreviewBitmap != null) {
                            val blurMod = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                Modifier.blur(16.dp, edgeTreatment = BlurredEdgeTreatment.Unbounded)
                            } else {
                                Modifier
                            }
                            Image(
                                bitmap = thumbPreviewBitmap,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .then(blurMod),
                            )
                        }
                        AsyncImage(
                            model = file,
                            contentDescription = "Encrypted photo",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }

            envelope.kind == "audio" -> {
                VoiceNotePlayerRow(
                    mediaId = envelope.mediaId,
                    file = file,
                    durationMs = envelope.durationMs,
                    textColor = textColor,
                    isOwnMessage = isOwnMessage,
                    shouldAutoPlay = shouldAutoPlayAudio,
                    onAutoPlayConsumed = onAutoPlayAudioConsumed,
                    onPlaybackCompleted = onAudioPlaybackCompleted,
                    onBubbleTap = onBubbleTap,
                    onLongClick = onLongClick,
                    onDoubleClick = onDoubleClick,
                )
            }

            envelope.kind == "video" -> {
                DisposableEffect(file.absolutePath) {
                    onDispose {
                        mediaBoundsMap?.remove(file.absolutePath)
                    }
                }
                val videoFrame by produceState<ImageBitmap?>(initialValue = thumbPreviewBitmap, file.absolutePath) {
                    val decoded = withContext(Dispatchers.IO) {
                        extractVideoPreviewFrame(file)?.asImageBitmap()
                    }
                    if (decoded != null) value = decoded
                }
                BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                    val targetHeight = (maxWidth / visualAspectRatio).coerceAtMost(260.dp)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(targetHeight)
                            .then(if (mediaShape != RectangleShape) Modifier.clip(mediaShape) else Modifier)
                            .onGloballyPositioned { coords ->
                                if (coords.isAttached) {
                                    val rect = coords.boundsOnScreen(hostView)
                                    mediaItemBounds = rect
                                    mediaBoundsMap?.set(file.absolutePath, rect)
                                }
                            }
                            .combinedClickable(
                                onClick = { showFullScreen = true },
                                onLongClick = onLongClick,
                                onDoubleClick = onDoubleClick,
                            ),
                    ) {
                        if (videoFrame != null) {
                            Image(
                                bitmap = videoFrame!!,
                                contentDescription = "Encrypted video",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color.Black.copy(alpha = 0.22f))
                        )
                        Surface(
                            shape = CircleShape,
                            color = Color.Black.copy(alpha = 0.62f),
                            modifier = Modifier
                                .align(Alignment.Center)
                                .size(48.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Filled.PlayArrow,
                                    contentDescription = "Play encrypted video",
                                    tint = Color.White,
                                    modifier = Modifier.size(28.dp),
                                )
                            }
                        }
                        if (envelope.durationMs > 0L) {
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = Color.Black.copy(alpha = 0.62f),
                                modifier = Modifier
                                    .align(Alignment.BottomStart)
                                    .padding(start = 10.dp, bottom = 10.dp)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.5.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Videocam,
                                        contentDescription = null,
                                        tint = Color.White,
                                        modifier = Modifier.size(13.dp),
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Text(
                                        text = formatDuration(envelope.durationMs),
                                        color = Color.White,
                                        fontSize = 11.sp,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            envelope.kind == "file" -> {
                val displayName = envelope.fileName.ifBlank { file.name }
                val extLabel = displayName.substringAfterLast('.', "")
                    .uppercase(Locale.US)
                    .takeIf { it.isNotBlank() && it.length <= 6 }
                val subtitle = listOfNotNull(
                    formatBytes(envelope.sizeBytes),
                    extLabel,
                ).joinToString(" · ")

                DocumentAttachmentRow(
                    displayName = displayName,
                    subtitle = subtitle,
                    textColor = textColor,
                    standaloneFileBubble = standaloneFileBubble,
                    isMuted = false,
                    isUploadingOrDownloading = false,
                    progressFraction = 0f,
                    icon = Icons.Outlined.Description,
                    iconContentDescription = "Document",
                    enabled = true,
                    onClick = {
                        runCatching {
                            val uri = FileProvider.getUriForFile(
                                context,
                                "${context.packageName}.updates",
                                file,
                            )
                            val mime = envelope.mimeType.ifBlank { "*/*" }
                            val intent = Intent(Intent.ACTION_VIEW).apply {
                                setDataAndType(uri, mime)
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            context.startActivity(Intent.createChooser(intent, displayName))
                        }.onFailure {
                            Toast.makeText(
                                context,
                                "No app found to open $displayName",
                                Toast.LENGTH_SHORT,
                            ).show()
                        }
                    },
                    onLongClick = onLongClick,
                    onDoubleClick = onDoubleClick,
                )
            }
        }
    }

    val currentFile = cachedFile
    val galleryPages = LocalChatMediaGallery.current
    if (showFullScreen && currentFile != null) {
        val currentPage = FullscreenMediaPage(
            file = currentFile,
            kind = envelope.kind,
            sizeBytes = envelope.sizeBytes,
            mimeType = envelope.mimeType,
            senderName = senderName,
            onReply = onReply,
        )
        val pages = if (galleryPages.isNotEmpty()) {
            val idx = galleryPages.indexOfFirst { it.file.absolutePath == currentFile.absolutePath }
            if (idx >= 0) galleryPages else listOf(currentPage)
        } else {
            listOf(currentPage)
        }
        val initialIndex = pages.indexOfFirst { it.file.absolutePath == currentFile.absolutePath }
            .coerceAtLeast(0)
        InChatFullscreenMediaDialog(
            pages = pages,
            initialIndex = initialIndex,
            originBounds = mediaItemBounds,
            onDismiss = { showFullScreen = false },
        )
    }

    val activePartialFile = partialPreviewFile
    if (activePartialFile != null) {
        InChatFullscreenMediaDialog(
            file = activePartialFile,
            kind = "video",
            sizeBytes = partialVideoBytes,
            mimeType = envelope.mimeType,
            onDismiss = { partialPreviewFile = null },
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun VoiceNotePlayerRow(
    mediaId: String,
    file: File,
    durationMs: Long,
    textColor: Color,
    isOwnMessage: Boolean = false,
    shouldAutoPlay: Boolean = false,
    onAutoPlayConsumed: () -> Unit = {},
    onPlaybackCompleted: () -> Unit = {},
    onBubbleTap: (() -> Unit)? = null,
    onLongClick: () -> Unit = {},
    onDoubleClick: () -> Unit = {},
) {
    val context = LocalContext.current
    val playedIds by PlayedVoiceNoteStore.observe(context).collectAsState()
    val hasBeenListened = mediaId in playedIds

    var isPlaying by remember(file.absolutePath) { mutableStateOf(false) }
    var player by remember(file.absolutePath) { mutableStateOf<MediaPlayer?>(null) }
    var totalDurationMs by remember(file.absolutePath) { mutableLongStateOf(durationMs.coerceAtLeast(0L)) }
    var positionMs by remember(file.absolutePath) { mutableLongStateOf(0L) }
    var isSeeking by remember(file.absolutePath) { mutableStateOf(false) }
    var seekFraction by remember(file.absolutePath) { mutableFloatStateOf(0f) }
    var playbackSpeed by remember(file.absolutePath) { mutableFloatStateOf(1f) }

    var playbackError by remember(file.absolutePath) { mutableStateOf(false) }

    val stopPlaybackCallback = remember(file.absolutePath) {
        {
            runCatching { player?.pause() }
            isPlaying = false
        }
    }

    fun ensurePlayer(): MediaPlayer? {
        player?.let { return it }
        return runCatching {
            MediaPlayer().apply {
                setDataSource(file.absolutePath)
                prepare()
                if (duration > 0) {
                    totalDurationMs = duration.toLong()
                }
                setOnCompletionListener {
                    isPlaying = false
                    positionMs = 0L
                    seekFraction = 0f
                    ActiveVoicePlaybackController.release(stopPlaybackCallback)
                    onPlaybackCompleted()
                }
            }.also { player = it }
        }.onFailure {
            playbackError = true
            isPlaying = false
        }.getOrNull()
    }

    val globalAudioState by GlobalAudioPlaybackManager.state.collectAsState()
    val audioSource = LocalAudioPlaybackSource.current
    val isThisTrackActive = globalAudioState.filePath == file.absolutePath

    fun startOrResumePlayback() {
        playbackError = false
        GlobalAudioPlaybackManager.playOrResume(
            mediaId = mediaId,
            file = file,
            durationMs = totalDurationMs,
            title = audioSource?.title ?: "Voice message",
            chatRoute = audioSource?.chatRoute.orEmpty(),
            initialPositionMs = positionMs,
            speed = playbackSpeed,
            onError = { playbackError = true },
        )
        PlayedVoiceNoteStore.markPlayed(context, mediaId)
        return
        PlayedVoiceNoteStore.markPlayed(context, mediaId)
        ActiveVoicePlaybackController.claim(stopPlaybackCallback)
        val mp = ensurePlayer() ?: return
        runCatching {
            if (positionMs > 0L && positionMs < totalDurationMs) {
                mp.seekTo(positionMs.toInt())
            }
            runCatching {
                mp.playbackParams = mp.playbackParams.setSpeed(playbackSpeed)
            }
            mp.start()
            isPlaying = true
        }.onFailure {
            playbackError = true
            isPlaying = false
            ActiveVoicePlaybackController.release(stopPlaybackCallback)
        }
    }

    LaunchedEffect(shouldAutoPlay, file.absolutePath) {
        if (shouldAutoPlay) {
            onAutoPlayConsumed()
            if (!isPlaying) {
                startOrResumePlayback()
            }
        }
    }

    LaunchedEffect(
        isThisTrackActive,
        globalAudioState.isPlaying,
        globalAudioState.positionMs,
        globalAudioState.durationMs,
        globalAudioState.playbackSpeed,
    ) {
        if (isThisTrackActive) {
            isPlaying = globalAudioState.isPlaying
            playbackSpeed = globalAudioState.playbackSpeed
            if (globalAudioState.durationMs > 0L) {
                totalDurationMs = globalAudioState.durationMs.coerceAtLeast(totalDurationMs)
            }
            if (!isSeeking) {
                val dur = totalDurationMs.coerceAtLeast(1L)
                val pos = globalAudioState.positionMs.coerceIn(0L, dur)
                positionMs = pos
                seekFraction = (pos.toFloat() / dur.toFloat()).coerceIn(0f, 1f)
            }
        } else if (isPlaying) {
            isPlaying = false
        }
    }

    LaunchedEffect(mediaId) {
        GlobalAudioPlaybackManager.completedMediaEvents.collect { finishedId ->
            if (finishedId == mediaId) {
                isPlaying = false
                positionMs = 0L
                seekFraction = 0f
                onPlaybackCompleted()
            }
        }
    }

    val haptics = LocalHapticFeedback.current
    val waveformBars = remember(file.absolutePath) {
        generateSpeechWaveform(file.name.hashCode() xor file.length().toInt(), count = 24)
    }
    val playScale by animateFloatAsState(
        targetValue = if (isPlaying) 1.04f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium,
        ),
        label = "voicePlayScale",
    )
    val speedLabel = when (playbackSpeed) {
        1.5f -> "1.5x"
        2f -> "2x"
        else -> "1x"
    }

    val buttonContainerColor = when {
        !hasBeenListened && !isOwnMessage -> MaterialTheme.colorScheme.primary
        !hasBeenListened -> textColor.copy(alpha = 0.24f)
        else -> textColor.copy(alpha = 0.13f)
    }
    val buttonIconTint = when {
        !hasBeenListened && !isOwnMessage -> MaterialTheme.colorScheme.onPrimary
        !hasBeenListened -> textColor
        else -> textColor.copy(alpha = 0.78f)
    }
    val playedBarColor = when {
        !hasBeenListened && !isOwnMessage -> MaterialTheme.colorScheme.primary
        else -> textColor
    }
    val unplayedBarColor = when {
        !hasBeenListened && !isOwnMessage -> MaterialTheme.colorScheme.primary.copy(alpha = 0.50f)
        !hasBeenListened -> textColor.copy(alpha = 0.42f)
        else -> textColor.copy(alpha = 0.24f)
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(
                interactionSource = null,
                indication = null,
                onClick = { onBubbleTap?.invoke() },
                onLongClick = onLongClick,
                onDoubleClick = onDoubleClick,
            ),
    ) {
        Surface(
            shape = CircleShape,
            color = buttonContainerColor,
            modifier = Modifier
                .size(34.dp)
                .graphicsLayer {
                    scaleX = playScale
                    scaleY = playScale
                }
                .clip(CircleShape)
                .clickable {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    if (isPlaying) {
                        GlobalAudioPlaybackManager.pause()
                    } else {
                        startOrResumePlayback()
                    }
                },
        ) {
            Box(contentAlignment = Alignment.Center) {
                AnimatedContent(
                    targetState = isPlaying,
                    transitionSpec = {
                        (fadeIn() + scaleIn(initialScale = 0.75f)) togetherWith
                            (fadeOut() + scaleOut(targetScale = 0.75f))
                    },
                    label = "voicePlayIcon",
                ) { playing ->
                    Icon(
                        imageVector = if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        contentDescription = if (playing) "Pause voice note" else "Play voice note",
                        tint = buttonIconTint,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            val activeFraction = if (isSeeking) {
                seekFraction
            } else if (totalDurationMs > 0L) {
                (positionMs.toFloat() / totalDurationMs.toFloat()).coerceIn(0f, 1f)
            } else {
                0f
            }

            val latestTotalDurationMs by rememberUpdatedState(totalDurationMs)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(22.dp)
                    .pointerInput(file.absolutePath) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            val touchSlop = viewConfiguration.touchSlop
                            var dragged = false
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id } ?: event.changes.firstOrNull()
                                if (change == null || !change.pressed) {
                                    if (dragged) {
                                        val targetMs = (seekFraction * latestTotalDurationMs.coerceAtLeast(0L)).toLong()
                                        positionMs = targetMs
                                        if (isThisTrackActive) {
                                            GlobalAudioPlaybackManager.seekTo(file.absolutePath, targetMs)
                                        }
                                        isSeeking = false
                                    } else {
                                        val dur = latestTotalDurationMs
                                        val fraction = (down.position.x / size.width.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f)
                                        val targetMs = (fraction * dur.coerceAtLeast(0L)).toLong()
                                        positionMs = targetMs
                                        seekFraction = fraction
                                        if (isThisTrackActive) {
                                            GlobalAudioPlaybackManager.seekTo(file.absolutePath, targetMs)
                                        }
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    }
                                    break
                                }
                                val dx = change.position.x - down.position.x
                                if (!dragged && kotlin.math.abs(dx) > touchSlop) {
                                    dragged = true
                                    isSeeking = true
                                }
                                if (dragged) {
                                    change.consume()
                                    val dur = latestTotalDurationMs
                                    val fraction = (change.position.x / size.width.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f)
                                    seekFraction = fraction
                                    if (dur > 0L) {
                                        positionMs = (fraction * dur).toLong()
                                    }
                                }
                            }
                        }
                    },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                val activeIndex = (activeFraction * waveformBars.size).toInt()
                waveformBars.forEachIndexed { index, amplitude ->
                    val isPlayed = index < activeIndex || (activeFraction > 0f && index == activeIndex)
                    val barHeight = (4f + amplitude * 14f).dp
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(barHeight)
                            .clip(CircleShape)
                            .background(
                                if (isPlayed) playedBarColor else unplayedBarColor,
                            ),
                    )
                }
            }

            val displayMs = if (isPlaying || positionMs > 0L) positionMs else totalDurationMs
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                if (!hasBeenListened && !isOwnMessage) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary),
                    )
                }
                Text(
                    text = when {
                        playbackError -> "Could not play audio"
                        totalDurationMs > 0L && (isPlaying || positionMs > 0L) ->
                            "${formatDuration(displayMs)} / ${formatDuration(totalDurationMs)}"
                        totalDurationMs > 0L -> formatDuration(totalDurationMs)
                        else -> "Voice message"
                    },
                    color = if (hasBeenListened) textColor.copy(alpha = 0.68f) else textColor.copy(alpha = 0.85f),
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                )
            }
        }

        Surface(
            shape = RoundedCornerShape(50),
            color = textColor.copy(alpha = 0.14f),
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .clickable {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    playbackSpeed = when (playbackSpeed) {
                        1f -> 1.5f
                        1.5f -> 2f
                        else -> 1f
                    }
                    if (isThisTrackActive) {
                        GlobalAudioPlaybackManager.setSpeed(playbackSpeed)
                    }
                },
        ) {
            Text(
                text = speedLabel,
                color = textColor,
                fontSize = 10.5.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DocumentAttachmentRow(
    displayName: String,
    subtitle: String,
    textColor: Color,
    standaloneFileBubble: Boolean,
    isMuted: Boolean,
    isUploadingOrDownloading: Boolean,
    progressFraction: Float?,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    iconContentDescription: String,
    enabled: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onDoubleClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val containerModifier = if (standaloneFileBubble) {
        modifier
            .fillMaxWidth()
            .combinedClickable(
                enabled = enabled,
                interactionSource = null,
                indication = null,
                onClick = onClick,
                onLongClick = onLongClick,
                onDoubleClick = onDoubleClick,
            )
    } else {
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(textColor.copy(alpha = 0.07f))
            .combinedClickable(
                enabled = enabled,
                onClick = onClick,
                onLongClick = onLongClick,
                onDoubleClick = onDoubleClick,
            )
            .padding(horizontal = 8.dp, vertical = 6.dp)
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = containerModifier,
    ) {
        Surface(
            shape = CircleShape,
            color = textColor.copy(alpha = if (isMuted) 0.08f else 0.12f),
            modifier = Modifier.size(36.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                if (isUploadingOrDownloading) {
                    if (progressFraction != null) {
                        CircularProgressIndicator(
                            progress = { progressFraction },
                            modifier = Modifier.size(22.dp),
                            strokeWidth = 2.dp,
                            color = textColor,
                            trackColor = textColor.copy(alpha = 0.22f),
                        )
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = "Cancel download",
                            tint = textColor,
                            modifier = Modifier.size(12.dp),
                        )
                    } else {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = textColor,
                        )
                    }
                } else {
                    Icon(
                        imageVector = icon,
                        contentDescription = iconContentDescription,
                        tint = textColor.copy(alpha = if (isMuted) 0.52f else 0.92f),
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(1.dp),
        ) {
            Text(
                text = displayName,
                color = textColor.copy(alpha = if (isMuted) 0.6f else 0.96f),
                fontSize = 13.5.sp,
                lineHeight = 17.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                color = textColor.copy(alpha = if (isMuted) 0.55f else 0.72f),
                fontSize = 11.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun OptimisticUploadingMediaView(
    attachment: Attachment,
    textColor: Color,
    mediaShape: Shape = RoundedCornerShape(16.dp),
    standaloneFileBubble: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    if (attachment.type == "file") {
        val displayName = attachment.fileName.ifBlank { "Document" }
        val extLabel = displayName.substringAfterLast('.', "")
            .uppercase(Locale.US)
            .takeIf { it.isNotBlank() && it.length <= 6 }
        val subtitle = listOfNotNull(
            attachment.sizeBytes.takeIf { it > 0L }?.let(::formatBytes),
            extLabel,
            "Sending...",
        ).joinToString(" · ")
        DocumentAttachmentRow(
            displayName = displayName,
            subtitle = subtitle,
            textColor = textColor,
            standaloneFileBubble = standaloneFileBubble,
            isMuted = false,
            isUploadingOrDownloading = true,
            progressFraction = null,
            icon = Icons.Outlined.Description,
            iconContentDescription = "Sending document",
            enabled = false,
            onClick = {},
            onLongClick = {},
            onDoubleClick = {},
            modifier = modifier,
        )
        return
    }
    if (attachment.type == "audio" && !attachment.viewOnce) {
        val sendingBars = remember(attachment.fileName) {
            generateSpeechWaveform(attachment.fileName.hashCode(), count = 24)
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = modifier.fillMaxWidth(),
        ) {
            Surface(
                shape = CircleShape,
                color = textColor.copy(alpha = 0.16f),
                modifier = Modifier.size(34.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = textColor,
                    )
                }
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(22.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    sendingBars.forEach { amplitude ->
                        val barHeight = (4f + amplitude * 14f).dp
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(barHeight)
                                .clip(CircleShape)
                                .background(textColor.copy(alpha = 0.36f)),
                        )
                    }
                }
                Text(
                    text = "Sending...",
                    color = textColor.copy(alpha = 0.78f),
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                )
            }
        }
        return
    }

    if (attachment.viewOnce) {
        val label = if (attachment.type == "video") "Video" else "Photo"
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = modifier.widthIn(min = 104.dp),
        ) {
            Surface(
                shape = CircleShape,
                color = textColor.copy(alpha = 0.14f),
                border = BorderStroke(
                    width = 1.3.dp,
                    color = textColor.copy(alpha = 0.55f),
                ),
                modifier = Modifier.size(24.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(14.dp),
                        strokeWidth = 1.8.dp,
                        color = textColor,
                    )
                }
            }
            Text(
                text = label,
                color = textColor.copy(alpha = 0.85f),
                fontSize = 13.5.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
        return
    }

    val previewUri = remember(attachment.fileName) {
        runCatching { Uri.parse(attachment.fileName) }.getOrNull()
    }
    val videoThumb by produceState<ImageBitmap?>(initialValue = null, attachment.fileName) {
        if (attachment.type == "video" && previewUri != null) {
            value = withContext(Dispatchers.IO) {
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(context, previewUri)
                    retriever.getFrameAtTime(0)?.asImageBitmap()
                } catch (_: Exception) {
                    null
                } finally {
                    runCatching { retriever.release() }
                }
            }
        }
    }

    val initialCachedRatio = remember(attachment.fileName) {
        OptimisticMediaRatioCache.get(attachment.fileName) ?: 0.72f
    }
    val visualAspectRatio by produceState(initialValue = initialCachedRatio, attachment.fileName, attachment.type, videoThumb) {
        val ratio = if (attachment.type == "video") {
            videoThumb?.let { bmp ->
                if (bmp.height > 0) bmp.width.toFloat() / bmp.height.toFloat() else null
            }
        } else if (attachment.type == "photo" && previewUri != null) {
            withContext(Dispatchers.IO) {
                runCatching {
                    val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    context.contentResolver.openInputStream(previewUri)?.use {
                        BitmapFactory.decodeStream(it, null, opts)
                    }
                    var w = opts.outWidth
                    var h = opts.outHeight
                    if (w > 0 && h > 0) {
                        val orientation = context.contentResolver.openInputStream(previewUri)?.use { exifStream ->
                            ExifInterface(exifStream).getAttributeInt(
                                ExifInterface.TAG_ORIENTATION,
                                ExifInterface.ORIENTATION_NORMAL,
                            )
                        } ?: ExifInterface.ORIENTATION_NORMAL
                        val isRotated = orientation == ExifInterface.ORIENTATION_ROTATE_90 ||
                            orientation == ExifInterface.ORIENTATION_ROTATE_270 ||
                            orientation == ExifInterface.ORIENTATION_TRANSPOSE ||
                            orientation == ExifInterface.ORIENTATION_TRANSVERSE
                        if (isRotated) {
                            val tmp = w
                            w = h
                            h = tmp
                        }
                        w.toFloat() / h.toFloat()
                    } else {
                        null
                    }
                }.getOrNull()
            }
        } else {
            null
        }
        if (ratio != null) {
            val coerced = ratio.coerceIn(0.68f, 1.75f)
            OptimisticMediaRatioCache.put(attachment.fileName, coerced)
            value = coerced
        }
    }

    val hasPreviewVisual = (attachment.type == "photo" && previewUri != null) || videoThumb != null
    Box(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(max = 260.dp)
            .aspectRatio(visualAspectRatio)
            .then(if (mediaShape != RectangleShape) Modifier.clip(mediaShape) else Modifier)
            .then(if (hasPreviewVisual) Modifier else Modifier.background(Color(0xFF14181D)))
    ) {
        if (attachment.type == "photo" && previewUri != null) {
            AsyncImage(
                model = previewUri,
                contentDescription = "Sending photo",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else if (videoThumb != null) {
            Image(
                bitmap = videoThumb!!,
                contentDescription = "Sending video",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.35f))
        )

        Column(
            modifier = Modifier.align(Alignment.Center),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Surface(
                shape = CircleShape,
                color = Color.Black.copy(alpha = 0.58f),
                modifier = Modifier.size(48.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(24.dp),
                        strokeWidth = 2.4.dp,
                        color = Color.White,
                    )
                }
            }

            Surface(
                shape = RoundedCornerShape(50),
                color = Color.Black.copy(alpha = 0.58f),
            ) {
                Text(
                    text = "Sending...",
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    color = Color.White.copy(alpha = 0.95f),
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Medium,
                )
            }
        }
    }
}

private fun generateSpeechWaveform(seed: Int, count: Int): List<Float> {
    val rng = java.util.Random(seed.toLong())
    return List(count) { idx ->
        val envelope = kotlin.math.sin((idx + 0.5) / count * kotlin.math.PI).toFloat().coerceIn(0.25f, 1f)
        val jitter = 0.25f + rng.nextFloat() * 0.75f
        (envelope * jitter).coerceIn(0.18f, 1f)
    }
}

internal fun decodeThumbPreview(thumbBase64: String): ImageBitmap? {
    if (thumbBase64.isBlank()) return null
    return runCatching {
        val raw = Base64.decode(thumbBase64, Base64.DEFAULT)
        val decoded = BitmapFactory.decodeByteArray(raw, 0, raw.size) ?: return null
        softBlurTinyBitmap(decoded, radius = 2).asImageBitmap()
    }.getOrNull()
}

private fun softBlurTinyBitmap(src: android.graphics.Bitmap, radius: Int): android.graphics.Bitmap {
    val w = src.width
    val h = src.height
    if (w < 3 || h < 3) return src
    val pixels = IntArray(w * h)
    src.getPixels(pixels, 0, w, 0, 0, w, h)
    val temp = IntArray(w * h)
    repeat(2) {
        for (y in 0 until h) {
            for (x in 0 until w) {
                var r = 0
                var g = 0
                var b = 0
                var count = 0
                for (dx in -radius..radius) {
                    val nx = (x + dx).coerceIn(0, w - 1)
                    val c = pixels[y * w + nx]
                    r += (c shr 16) and 0xFF
                    g += (c shr 8) and 0xFF
                    b += c and 0xFF
                    count++
                }
                temp[y * w + x] = (0xFF shl 24) or ((r / count) shl 16) or ((g / count) shl 8) or (b / count)
            }
        }
        for (y in 0 until h) {
            for (x in 0 until w) {
                var r = 0
                var g = 0
                var b = 0
                var count = 0
                for (dy in -radius..radius) {
                    val ny = (y + dy).coerceIn(0, h - 1)
                    val c = temp[ny * w + x]
                    r += (c shr 16) and 0xFF
                    g += (c shr 8) and 0xFF
                    b += c and 0xFF
                    count++
                }
                pixels[y * w + x] = (0xFF shl 24) or ((r / count) shl 16) or ((g / count) shl 8) or (b / count)
            }
        }
    }
    return android.graphics.Bitmap.createBitmap(pixels, w, h, android.graphics.Bitmap.Config.ARGB_8888)
}

internal fun extractVideoPreviewFrame(file: File): android.graphics.Bitmap? {
    if (!file.exists()) return null
    val retriever = MediaMetadataRetriever()
    return try {
        retriever.setDataSource(file.absolutePath)
        retriever.getFrameAtTime(0)
    } catch (_: Exception) {
        null
    } finally {
        runCatching { retriever.release() }
    }
}

internal fun formatDuration(durationMs: Long): String {
    val totalSeconds = (durationMs / 1000L).coerceAtLeast(0L)
    val minutes = totalSeconds / 60L
    val seconds = totalSeconds % 60L
    return String.format(Locale.US, "%d:%02d", minutes, seconds)
}

private fun formatBytes(bytes: Long): String {
    if (bytes < 1024L) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format(Locale.US, "%.0f KB", kb)
    val mb = kb / 1024.0
    return String.format(Locale.US, "%.1f MB", mb)
}

@Composable
private fun ViewOnceMediaBubbleRow(
    kind: String,
    sizeBytes: Long,
    durationMs: Long,
    textColor: Color,
    isOwnMessage: Boolean,
    isOpened: Boolean,
    isDownloading: Boolean,
    progressFraction: Float,
    downloadedBytes: Long,
    isUnavailable: Boolean,
    loadError: String?,
    modifier: Modifier = Modifier,
) {
    val mediaLabel = if (kind == "video") "Video" else "Photo"
    val sizeLabel = formatBytes(sizeBytes)
    val durationSuffix = if (durationMs > 0L) " · ${formatDuration(durationMs)}" else ""
    val muted = isOpened || isUnavailable || isOwnMessage

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier
            .widthIn(min = 104.dp),
    ) {
        Surface(
            shape = CircleShape,
            color = if (muted) textColor.copy(alpha = 0.10f) else textColor.copy(alpha = 0.18f),
            border = BorderStroke(
                width = 1.3.dp,
                color = textColor.copy(alpha = if (muted) 0.35f else 0.85f),
            ),
            modifier = Modifier.size(24.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                if (isDownloading) {
                    CircularProgressIndicator(
                        progress = { progressFraction },
                        modifier = Modifier.size(14.dp),
                        strokeWidth = 1.8.dp,
                        color = textColor,
                        trackColor = textColor.copy(alpha = 0.22f),
                    )
                } else if (isUnavailable && !isOpened) {
                    Icon(
                        imageVector = Icons.Outlined.Info,
                        contentDescription = "Media unavailable",
                        tint = textColor.copy(alpha = 0.55f),
                        modifier = Modifier.size(13.dp),
                    )
                } else {
                    Text(
                        text = "1",
                        color = textColor.copy(alpha = if (muted) 0.55f else 1f),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }

        val statusSubtitle = when {
            isDownloading -> {
                val pct = (progressFraction * 100).toInt()
                "${formatBytes(downloadedBytes)} / $sizeLabel ($pct%)"
            }
            isUnavailable -> "Unavailable"
            loadError != null -> "Tap to retry"
            else -> null
        }

        Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(
                text = if (!isOwnMessage && isOpened) "Opened" else mediaLabel,
                color = textColor.copy(alpha = if (muted && !isOwnMessage) 0.65f else 1f),
                fontSize = 13.5.sp,
                fontWeight = FontWeight.SemiBold,
            )
            if (statusSubtitle != null) {
                Text(
                    text = statusSubtitle,
                    color = textColor.copy(alpha = if (muted) 0.60f else 0.78f),
                    fontSize = 10.5.sp,
                )
            }
        }
    }
}

@Composable
internal fun InChatFullscreenMediaDialog(
    file: File,
    kind: String,
    sizeBytes: Long = 0L,
    mimeType: String = "",
    onDismiss: () -> Unit,
) {
    InChatFullscreenMediaDialog(
        pages = listOf(
            FullscreenMediaPage(
                file = file,
                kind = kind,
                sizeBytes = sizeBytes,
                mimeType = mimeType,
            )
        ),
        initialIndex = 0,
        onDismiss = onDismiss,
    )
}

@Composable
internal fun InChatFullscreenMediaDialog(
    pages: List<FullscreenMediaPage>,
    initialIndex: Int = 0,
    originBounds: Rect? = null,
    onDismiss: () -> Unit,
) {
    if (pages.isEmpty()) return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val mediaBoundsMap = LocalChatMediaBounds.current
    val safeInitial = initialIndex.coerceIn(0, pages.lastIndex)
    val pagerState = rememberPagerState(
        initialPage = safeInitial,
        pageCount = { pages.size },
    )
    var isCurrentPageZoomed by remember { mutableStateOf(false) }
    var isCurrentPageDraggingDismiss by remember { mutableStateOf(false) }
    var hasPlayedOpenAnimation by remember { mutableStateOf(false) }
    var dialogBackdropAlpha by remember { mutableFloatStateOf(if (originBounds != null) 0f else 1f) }
    var dismissRequestToken by remember { mutableIntStateOf(0) }

    LaunchedEffect(pagerState.currentPage) {
        isCurrentPageZoomed = false
        isCurrentPageDraggingDismiss = false
        if (hasPlayedOpenAnimation) {
            dialogBackdropAlpha = 1f
        }
        focusManager.clearFocus()
        keyboardController?.hide()
    }

    Dialog(
        onDismissRequest = { dismissRequestToken += 1 },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        val dialogView = LocalView.current
        DisposableEffect(dialogView) {
            val window = (dialogView.parent as? DialogWindowProvider)?.window
            window?.setBackgroundDrawable(ColorDrawable(android.graphics.Color.TRANSPARENT))
            window?.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            window?.setDimAmount(0f)
            window?.setWindowAnimations(0)
            onDispose {}
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = dialogBackdropAlpha)),
        ) {
            HorizontalPager(
                state = pagerState,
                userScrollEnabled = !isCurrentPageZoomed && !isCurrentPageDraggingDismiss,
                beyondViewportPageCount = 1,
                pageSpacing = 14.dp,
                key = { index -> pages[index].file.absolutePath },
                modifier = Modifier.fillMaxSize(),
            ) { pageIndex ->
                val page = pages[pageIndex]
                val rawOriginBounds = mediaBoundsMap?.get(page.file.absolutePath)
                    ?: if (pageIndex == safeInitial) originBounds else null
                val pageOriginBounds = rawOriginBounds?.takeIf { it.isVisibleOnScreen(dialogView) }
                val shouldAnimateOpen = !hasPlayedOpenAnimation && pageIndex == safeInitial
                var isSaving by remember(page.file.absolutePath) { mutableStateOf(false) }
                var isSaved by remember(page.file.absolutePath) { mutableStateOf(false) }
                val pageCounterText = if (pages.size > 1) "${pageIndex + 1} of ${pages.size}" else null

                val handleSave: (() -> Unit)? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    {
                        if (!isSaving) {
                            isSaving = true
                            scope.launch {
                                val ok = saveMediaToGallery(
                                    context = context,
                                    file = page.file,
                                    kind = page.kind,
                                    mimeType = page.mimeType,
                                )
                                isSaving = false
                                if (ok) {
                                    isSaved = true
                                    Toast.makeText(context, "Saved to Gallery", Toast.LENGTH_SHORT).show()
                                } else {
                                    Toast.makeText(context, "Could not save to Gallery", Toast.LENGTH_SHORT).show()
                                }
                            }
                        }
                    }
                } else {
                    null
                }

                if (page.kind == "video") {
                    InChatFullscreenVideoPlayer(
                        file = page.file,
                        sizeBytes = page.sizeBytes,
                        senderName = page.senderName,
                        isActivePage = pagerState.currentPage == pageIndex,
                        pageCounterText = pageCounterText,
                        originBounds = pageOriginBounds,
                        animateOpen = shouldAnimateOpen,
                        onOpenAnimationFinished = { hasPlayedOpenAnimation = true },
                        dismissRequestToken = if (pagerState.currentPage == pageIndex) dismissRequestToken else 0,
                        onDraggingDismissChanged = { dragging ->
                            if (pagerState.currentPage == pageIndex) {
                                isCurrentPageDraggingDismiss = dragging
                            }
                        },
                        onBackdropAlphaChanged = { alpha ->
                            if (pagerState.currentPage == pageIndex) {
                                dialogBackdropAlpha = alpha
                            }
                        },
                        onDismiss = onDismiss,
                        onReply = page.onReply,
                        onSave = handleSave,
                        isSaving = isSaving,
                        isSaved = isSaved,
                        useOwnBackdrop = false,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    InChatFullscreenPhotoViewer(
                        file = page.file,
                        sizeBytes = page.sizeBytes,
                        senderName = page.senderName,
                        pageCounterText = pageCounterText,
                        originBounds = pageOriginBounds,
                        animateOpen = shouldAnimateOpen,
                        onOpenAnimationFinished = { hasPlayedOpenAnimation = true },
                        dismissRequestToken = if (pagerState.currentPage == pageIndex) dismissRequestToken else 0,
                        onZoomChanged = { zoomed ->
                            if (pagerState.currentPage == pageIndex) {
                                isCurrentPageZoomed = zoomed
                            }
                        },
                        onDraggingDismissChanged = { dragging ->
                            if (pagerState.currentPage == pageIndex) {
                                isCurrentPageDraggingDismiss = dragging
                            }
                        },
                        onBackdropAlphaChanged = { alpha ->
                            if (pagerState.currentPage == pageIndex) {
                                dialogBackdropAlpha = alpha
                            }
                        },
                        onDismiss = onDismiss,
                        onReply = page.onReply,
                        onSave = handleSave,
                        isSaving = isSaving,
                        isSaved = isSaved,
                        useOwnBackdrop = false,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }
    }
}

@Composable
private fun InChatFullscreenPhotoViewer(
    file: File,
    sizeBytes: Long,
    senderName: String = "",
    pageCounterText: String? = null,
    originBounds: Rect? = null,
    animateOpen: Boolean = false,
    onOpenAnimationFinished: () -> Unit = {},
    dismissRequestToken: Int = 0,
    onZoomChanged: (Boolean) -> Unit = {},
    onDraggingDismissChanged: (Boolean) -> Unit = {},
    onDismissProgress: (Float) -> Unit = {},
    onBackdropAlphaChanged: ((Float) -> Unit)? = null,
    onDismiss: () -> Unit,
    onReply: ((String, (Boolean, String?) -> Unit) -> Unit)? = null,
    onSave: (() -> Unit)?,
    isSaving: Boolean,
    isSaved: Boolean,
    useOwnBackdrop: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    var showChrome by remember(file.absolutePath) { mutableStateOf(true) }
    var backdropAlpha by remember(file.absolutePath) { mutableFloatStateOf(if (animateOpen) 0f else 1f) }
    var isDraggingDismiss by remember(file.absolutePath) { mutableStateOf(false) }
    var isDismissing by remember(file.absolutePath) { mutableStateOf(false) }
    var isOpening by remember(file.absolutePath) { mutableStateOf(animateOpen) }
    var localDismissToken by remember(file.absolutePath) { mutableIntStateOf(0) }
    var replyText by remember(file.absolutePath) { mutableStateOf("") }
    var isReplyFocused by remember(file.absolutePath) { mutableStateOf(false) }
    val displaySize = if (sizeBytes > 0L) sizeBytes else file.length()
    val trimmedSender = senderName.trim()
    val titleText = trimmedSender.ifBlank { "Photo" }
    val subtitleText = listOfNotNull(
        if (trimmedSender.isNotBlank()) "Photo" else null,
        pageCounterText,
        if (displaySize > 0L) formatBytes(displaySize) else null,
    ).joinToString(" · ")
    val chromeVisible = showChrome && !isOpening && !isDraggingDismiss && !isDismissing && backdropAlpha > 0.94f

    Box(
        modifier = modifier
            .fillMaxSize()
            .then(
                if (useOwnBackdrop) {
                    Modifier.background(Color.Black.copy(alpha = backdropAlpha))
                } else {
                    Modifier
                }
            ),
    ) {
        InChatZoomablePhoto(
            file = file,
            contentDescription = "Full screen encrypted photo",
            originBounds = originBounds,
            animateOpen = animateOpen,
            onOpenAnimationStateChanged = { opening ->
                isOpening = opening
                if (!opening) onOpenAnimationFinished()
            },
            dismissRequestToken = dismissRequestToken + localDismissToken,
            onTap = {
                if (isReplyFocused) {
                    focusManager.clearFocus()
                    keyboardController?.hide()
                } else {
                    showChrome = !showChrome
                }
            },
            onZoomChanged = onZoomChanged,
            onDraggingDismissChanged = { dragging ->
                isDraggingDismiss = dragging
                onDraggingDismissChanged(dragging)
            },
            onDismissStarted = { isDismissing = true },
            onDismissProgress = { progress ->
                backdropAlpha = (1f - progress * 0.72f).coerceIn(0f, 1f)
                onDismissProgress(progress)
            },
            onBackdropAlphaChanged = { alpha ->
                backdropAlpha = alpha
                onBackdropAlphaChanged?.invoke(alpha)
            },
            onDismiss = onDismiss,
            modifier = Modifier.fillMaxSize(),
        )

        AnimatedVisibility(
            visible = chromeVisible,
            enter = fadeIn(animationSpec = tween(140)) + slideInVertically { -it / 2 },
            exit = fadeOut(animationSpec = tween(75)),
            modifier = Modifier.align(Alignment.TopCenter),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color.Black.copy(alpha = 0.72f),
                                Color.Black.copy(alpha = 0.32f),
                                Color.Transparent,
                            )
                        )
                    )
                    .statusBarsPadding()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
            ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = Color.Black.copy(alpha = 0.48f),
                                border = BorderStroke(0.8.dp, Color.White.copy(alpha = 0.22f)),
                                modifier = Modifier
                                    .size(40.dp)
                                    .clickable(
                                        interactionSource = null,
                                        indication = null,
                                        onClick = { localDismissToken += 1 },
                                    ),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Filled.Close,
                                        contentDescription = "Close",
                                        tint = Color.White,
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                            }

                            Column(modifier = Modifier.weight(1f, fill = false)) {
                                Text(
                                    text = titleText,
                                    color = Color.White,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (subtitleText.isNotEmpty()) {
                                    Text(
                                        text = subtitleText,
                                        color = Color.White.copy(alpha = 0.74f),
                                        fontSize = 12.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }

                        if (onSave != null) {
                            Spacer(Modifier.width(8.dp))
                            Surface(
                            shape = CircleShape,
                            color = Color.Black.copy(alpha = 0.48f),
                            border = BorderStroke(0.8.dp, Color.White.copy(alpha = 0.22f)),
                            modifier = Modifier
                                .size(40.dp)
                                .clickable(
                                    interactionSource = null,
                                    indication = null,
                                    onClick = onSave,
                                ),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                if (isSaving) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        strokeWidth = 2.dp,
                                        color = Color.White,
                                    )
                                } else {
                                    Icon(
                                        imageVector = if (isSaved) Icons.Filled.Check else Icons.Filled.Download,
                                        contentDescription = if (isSaved) "Saved to Gallery" else "Save to Gallery",
                                        tint = Color.White,
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        if (onReply != null) {
            AnimatedVisibility(
                visible = (showChrome || isReplyFocused || replyText.isNotBlank()) &&
                    !isOpening && !isDraggingDismiss && !isDismissing && backdropAlpha > 0.94f,
                enter = fadeIn(animationSpec = tween(140)) + slideInVertically { it / 2 },
                exit = fadeOut(animationSpec = tween(75)),
                modifier = Modifier.align(Alignment.BottomCenter),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    Color.Transparent,
                                    Color.Black.copy(alpha = 0.34f),
                                    Color.Black.copy(alpha = 0.72f),
                                )
                            )
                        )
                        .navigationBarsPadding()
                        .imePadding()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    FullscreenMediaReplyBar(
                        replyText = replyText,
                        onReplyTextChange = { replyText = it },
                        placeholderText = if (trimmedSender.isNotBlank() && trimmedSender != "You") {
                            "Reply to $trimmedSender..."
                        } else {
                            "Reply..."
                        },
                        onFocusChanged = { isReplyFocused = it },
                        onSend = {
                            val trimmed = replyText.trim()
                            if (trimmed.isNotEmpty()) {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onReply(trimmed) { success, error ->
                                    if (success) {
                                        replyText = ""
                                        Toast.makeText(context, "Reply sent", Toast.LENGTH_SHORT).show()
                                    } else {
                                        Toast.makeText(
                                            context,
                                            error ?: "Could not send reply",
                                            Toast.LENGTH_SHORT,
                                        ).show()
                                    }
                                }
                            }
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun InChatZoomablePhoto(
    file: File,
    contentDescription: String,
    originBounds: Rect? = null,
    animateOpen: Boolean = false,
    onOpenAnimationStateChanged: (Boolean) -> Unit = {},
    dismissRequestToken: Int = 0,
    onTap: () -> Unit,
    onZoomChanged: (Boolean) -> Unit = {},
    onDraggingDismissChanged: (Boolean) -> Unit = {},
    onDismissStarted: () -> Unit = {},
    onDismissProgress: (Float) -> Unit,
    onBackdropAlphaChanged: ((Float) -> Unit)? = null,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val hostView = LocalView.current
    val dismissThresholdPx = with(density) { 130.dp.toPx() }
    val flickVelocityPx = with(density) { 800.dp.toPx() }
    val minFlickDistancePx = with(density) { 24.dp.toPx() }
    val targetCornerPx = with(density) { 16.dp.toPx() }
    val fallbackExitOffsetPx = with(density) { 180.dp.toPx() }

    var containerSize by remember { mutableStateOf(IntSize.Zero) }
    var dialogWindowOrigin by remember { mutableStateOf(Offset.Zero) }
    var photoAspectRatio by remember(file.absolutePath) { mutableFloatStateOf(0f) }
    val scaleAnim = remember(file.absolutePath) { Animatable(1f) }
    val offsetXAnim = remember(file.absolutePath) { Animatable(0f) }
    val offsetYAnim = remember(file.absolutePath) { Animatable(0f) }
    var isDraggingDismiss by remember(file.absolutePath) { mutableStateOf(false) }
    val dismissDragYAnim = remember(file.absolutePath) { Animatable(0f) }
    val effectiveDismissDragY = dismissDragYAnim.value

    val openAnimProgress = remember(file.absolutePath, animateOpen) {
        Animatable(if (animateOpen) 0f else 1f)
    }
    val isOpening = animateOpen && openAnimProgress.value < 1f

    LaunchedEffect(file.absolutePath, animateOpen, containerSize.width > 0) {
        if (animateOpen && containerSize.width > 0 && openAnimProgress.value < 1f) {
            onOpenAnimationStateChanged(true)
            openAnimProgress.animateTo(
                targetValue = 1f,
                animationSpec = spring(dampingRatio = 0.88f, stiffness = 440f),
            )
            onOpenAnimationStateChanged(false)
        } else if (!animateOpen) {
            onOpenAnimationStateChanged(false)
        }
    }

    var isDismissing by remember(file.absolutePath) { mutableStateOf(false) }
    val dismissAnimProgress = remember(file.absolutePath) { Animatable(0f) }
    var dismissStartTx by remember(file.absolutePath) { mutableFloatStateOf(0f) }
    var dismissStartTy by remember(file.absolutePath) { mutableFloatStateOf(0f) }
    var dismissStartScale by remember(file.absolutePath) { mutableFloatStateOf(1f) }
    var dismissStartBackdropAlpha by remember(file.absolutePath) { mutableFloatStateOf(1f) }
    var dismissTargetTx by remember(file.absolutePath) { mutableFloatStateOf(0f) }
    var dismissTargetTy by remember(file.absolutePath) { mutableFloatStateOf(0f) }
    var dismissTargetScale by remember(file.absolutePath) { mutableFloatStateOf(0.8f) }

    val dragProgress = (abs(effectiveDismissDragY) / dismissThresholdPx).coerceIn(0f, 1f)
    val dragDismissScale = 1f - (dragProgress * 0.14f)

    fun triggerAnimatedDismiss() {
        if (isDismissing) return
        isDismissing = true
        isDraggingDismiss = false
        onDraggingDismissChanged(false)
        onDismissStarted()

        dismissStartTx = offsetXAnim.value
        dismissStartTy = offsetYAnim.value + effectiveDismissDragY
        dismissStartScale = scaleAnim.value * dragDismissScale
        dismissStartBackdropAlpha = (1f - dragProgress * 0.72f).coerceIn(0.28f, 1f)

        val bounds = originBounds?.takeIf { it.isVisibleOnScreen(hostView) }
        if (bounds != null && containerSize.width > 0 && containerSize.height > 0) {
            val w = containerSize.width.toFloat()
            val h = containerSize.height.toFloat()
            val effectiveRatio = when {
                photoAspectRatio > 0f -> photoAspectRatio
                bounds.height > 0f -> bounds.width / bounds.height
                else -> 1f
            }
            val containerRatio = w / h.coerceAtLeast(1f)
            val fittedW = if (effectiveRatio > containerRatio) w else h * effectiveRatio
            val fittedH = if (effectiveRatio > containerRatio) w / effectiveRatio else h
            dismissTargetScale = maxOf(
                bounds.width / fittedW.coerceAtLeast(1f),
                bounds.height / fittedH.coerceAtLeast(1f),
            ).coerceIn(0.12f, 1.0f)
            dismissTargetTx = bounds.center.x - (dialogWindowOrigin.x + w / 2f)
            dismissTargetTy = bounds.center.y - (dialogWindowOrigin.y + h / 2f)
        } else {
            dismissTargetTx = dismissStartTx
            dismissTargetTy = dismissStartTy + if (dismissStartTy < 0f) -fallbackExitOffsetPx else fallbackExitOffsetPx
            dismissTargetScale = (dismissStartScale * 0.80f).coerceAtLeast(0.70f)
        }

        scope.launch {
            dismissAnimProgress.animateTo(
                targetValue = 1f,
                animationSpec = spring(dampingRatio = 0.88f, stiffness = 440f),
            )
            onDismiss()
        }
    }

    LaunchedEffect(dismissRequestToken) {
        if (dismissRequestToken > 0) {
            triggerAnimatedDismiss()
        }
    }

    LaunchedEffect(scaleAnim.value) {
        onZoomChanged(scaleAnim.value > 1.02f)
    }

    fun clampOffset(rawX: Float, rawY: Float, scale: Float): Offset {
        if (scale <= 1f || containerSize.width == 0 || containerSize.height == 0) {
            return Offset.Zero
        }
        val maxX = (containerSize.width * (scale - 1f)) / 2f
        val maxY = (containerSize.height * (scale - 1f)) / 2f
        return Offset(
            x = rawX.coerceIn(-maxX, maxX),
            y = rawY.coerceIn(-maxY, maxY),
        )
    }

    LaunchedEffect(dragProgress, isDismissing, dismissAnimProgress.value, isOpening, openAnimProgress.value) {
        when {
            isDismissing -> {
                val t = dismissAnimProgress.value
                val alpha = lerpFloat(dismissStartBackdropAlpha, 0f, (t * 1.25f).coerceIn(0f, 1f))
                onBackdropAlphaChanged?.invoke(alpha)
            }
            isOpening -> {
                onBackdropAlphaChanged?.invoke(openAnimProgress.value.coerceIn(0f, 1f))
            }
            else -> {
                onDismissProgress(dragProgress)
                onBackdropAlphaChanged?.invoke((1f - dragProgress * 0.72f).coerceIn(0.28f, 1f))
            }
        }
    }

    Box(
        modifier = modifier
            .onSizeChanged { containerSize = it }
            .onGloballyPositioned { coords ->
                if (coords.isAttached) {
                    dialogWindowOrigin = coords.boundsOnScreen(hostView).topLeft
                }
            }
            .pointerInput(file.absolutePath) {
                detectTapGestures(
                    onTap = { if (!isDismissing && !isOpening) onTap() },
                    onDoubleTap = { tapOffset ->
                        if (isDismissing || isOpening) return@detectTapGestures
                        scope.launch {
                            if (scaleAnim.value > 1.15f) {
                                launch {
                                    scaleAnim.animateTo(
                                        1f,
                                        spring(dampingRatio = 0.82f, stiffness = Spring.StiffnessMediumLow),
                                    )
                                }
                                launch {
                                    offsetXAnim.animateTo(
                                        0f,
                                        spring(dampingRatio = 0.82f, stiffness = Spring.StiffnessMediumLow),
                                    )
                                }
                                launch {
                                    offsetYAnim.animateTo(
                                        0f,
                                        spring(dampingRatio = 0.82f, stiffness = Spring.StiffnessMediumLow),
                                    )
                                }
                            } else {
                                val targetScale = 2.5f
                                val centerX = containerSize.width / 2f
                                val centerY = containerSize.height / 2f
                                val rawX = (centerX - tapOffset.x) * (targetScale - 1f)
                                val rawY = (centerY - tapOffset.y) * (targetScale - 1f)
                                val clamped = clampOffset(rawX, rawY, targetScale)
                                launch {
                                    scaleAnim.animateTo(
                                        targetScale,
                                        spring(dampingRatio = 0.82f, stiffness = Spring.StiffnessMediumLow),
                                    )
                                }
                                launch {
                                    offsetXAnim.animateTo(
                                        clamped.x,
                                        spring(dampingRatio = 0.82f, stiffness = Spring.StiffnessMediumLow),
                                    )
                                }
                                launch {
                                    offsetYAnim.animateTo(
                                        clamped.y,
                                        spring(dampingRatio = 0.82f, stiffness = Spring.StiffnessMediumLow),
                                    )
                                }
                            }
                        }
                    },
                )
            }
            .pointerInput(file.absolutePath) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    if (isDismissing || isOpening) return@awaitEachGesture
                    val touchSlop = viewConfiguration.touchSlop
                    val velocityTracker = VelocityTracker()
                    var draggingDismiss = false
                    var totalDx = 0f
                    var totalDy = 0f

                    while (true) {
                        val event = awaitPointerEvent()
                        val pressedCount = event.changes.count { it.pressed }
                        if (pressedCount == 0 || isDismissing) break

                        val zoom = event.calculateZoom()
                        val pan = event.calculatePan()

                        if (pressedCount >= 2 || scaleAnim.value > 1.01f) {
                            draggingDismiss = false
                            isDraggingDismiss = false
                            onDraggingDismissChanged(false)
                            if (dismissDragYAnim.value != 0f) {
                                scope.launch { dismissDragYAnim.snapTo(0f) }
                            }
                            val nextScale = (scaleAnim.value * zoom).coerceIn(1f, 4f)
                            val clamped = clampOffset(
                                offsetXAnim.value + pan.x,
                                offsetYAnim.value + pan.y,
                                nextScale,
                            )
                            scope.launch {
                                scaleAnim.snapTo(nextScale)
                                offsetXAnim.snapTo(clamped.x)
                                offsetYAnim.snapTo(clamped.y)
                            }
                            if (zoom != 1f || pan != Offset.Zero) {
                                event.changes.forEach { it.consume() }
                            }
                        } else {
                            totalDx += pan.x
                            totalDy += pan.y
                            if (!draggingDismiss) {
                                if (abs(totalDx) > touchSlop * 0.75f && abs(totalDx) > abs(totalDy) * 1.05f) {
                                    // Yield immediately to HorizontalPager for smooth left/right swiping
                                    break
                                }
                                if (abs(totalDy) > touchSlop && abs(totalDy) > abs(totalDx) * 1.15f) {
                                    draggingDismiss = true
                                    isDraggingDismiss = true
                                    onDraggingDismissChanged(true)
                                }
                            }
                            if (draggingDismiss) {
                                event.changes.firstOrNull()?.let { ch ->
                                    velocityTracker.addPosition(ch.uptimeMillis, ch.position)
                                }
                                scope.launch {
                                    dismissDragYAnim.snapTo(dismissDragYAnim.value + pan.y)
                                }
                                event.changes.forEach { it.consume() }
                            }
                        }
                    }

                    val vy = runCatching { velocityTracker.calculateVelocity().y }.getOrDefault(0f)
                    val currentDragY = dismissDragYAnim.value
                    val fastFlick = abs(vy) > flickVelocityPx && abs(currentDragY) > minFlickDistancePx
                    if (draggingDismiss && scaleAnim.value <= 1.02f && (abs(currentDragY) > dismissThresholdPx || fastFlick)) {
                        triggerAnimatedDismiss()
                    } else if (!isDismissing) {
                        isDraggingDismiss = false
                        onDraggingDismissChanged(false)
                        if (dismissDragYAnim.value != 0f) {
                            scope.launch {
                                dismissDragYAnim.animateTo(
                                    targetValue = 0f,
                                    animationSpec = spring(dampingRatio = 0.82f, stiffness = 420f),
                                )
                            }
                        }
                        if (scaleAnim.value <= 1.01f) {
                            scope.launch {
                                scaleAnim.snapTo(1f)
                                offsetXAnim.snapTo(0f)
                                offsetYAnim.snapTo(0f)
                            }
                        }
                    }
                    down.id
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        val visibleOriginBounds = originBounds?.takeIf { it.isVisibleOnScreen(hostView) }
        AsyncImage(
            model = file,
            contentDescription = contentDescription,
            contentScale = ContentScale.Fit,
            onSuccess = { state ->
                val s = state.painter.intrinsicSize
                if (s.width > 0f && s.height > 0f) {
                    photoAspectRatio = s.width / s.height
                }
            },
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val w = size.width
                    val h = size.height
                    val effectiveRatio = when {
                        photoAspectRatio > 0f -> photoAspectRatio
                        visibleOriginBounds != null && visibleOriginBounds.height > 0f ->
                            visibleOriginBounds.width / visibleOriginBounds.height
                        else -> 1f
                    }
                    val containerRatio = if (h > 0f) w / h else 1f
                    val fittedW = if (effectiveRatio > containerRatio) w else h * effectiveRatio
                    val fittedH = if (effectiveRatio > containerRatio) w / effectiveRatio else h

                    when {
                        isOpening -> {
                            val t = (1f - openAnimProgress.value).coerceIn(0f, 1f)
                            if (visibleOriginBounds != null && w > 0f && h > 0f) {
                                val targetScale = maxOf(
                                    visibleOriginBounds.width / fittedW.coerceAtLeast(1f),
                                    visibleOriginBounds.height / fittedH.coerceAtLeast(1f),
                                ).coerceIn(0.12f, 1.0f)
                                val targetTx = visibleOriginBounds.center.x - (dialogWindowOrigin.x + w / 2f)
                                val targetTy = visibleOriginBounds.center.y - (dialogWindowOrigin.y + h / 2f)
                                val s = lerpFloat(1f, targetScale, t)
                                scaleX = s
                                scaleY = s
                                translationX = lerpFloat(0f, targetTx, t)
                                translationY = lerpFloat(0f, targetTy, t)
                                shape = buildMorphClipShape(
                                    baseW = fittedW,
                                    baseH = fittedH,
                                    targetW = visibleOriginBounds.width / targetScale,
                                    targetH = visibleOriginBounds.height / targetScale,
                                    targetCornerPx = targetCornerPx / targetScale,
                                    t = t,
                                )
                                clip = true
                            } else {
                                val s = lerpFloat(0.92f, 1f, openAnimProgress.value)
                                scaleX = s
                                scaleY = s
                                alpha = openAnimProgress.value.coerceIn(0f, 1f)
                            }
                        }
                        isDismissing -> {
                            val t = dismissAnimProgress.value.coerceIn(0f, 1f)
                            val s = lerpFloat(dismissStartScale, dismissTargetScale, t)
                            scaleX = s
                            scaleY = s
                            translationX = lerpFloat(dismissStartTx, dismissTargetTx, t)
                            translationY = lerpFloat(dismissStartTy, dismissTargetTy, t)
                            alpha = if (t > 0.84f) lerpFloat(1f, 0f, (t - 0.84f) / 0.16f) else 1f
                            if (visibleOriginBounds != null && w > 0f && h > 0f) {
                                shape = buildMorphClipShape(
                                    baseW = fittedW,
                                    baseH = fittedH,
                                    targetW = visibleOriginBounds.width / dismissTargetScale.coerceAtLeast(0.12f),
                                    targetH = visibleOriginBounds.height / dismissTargetScale.coerceAtLeast(0.12f),
                                    targetCornerPx = targetCornerPx / dismissTargetScale.coerceAtLeast(0.12f),
                                    t = t,
                                )
                                clip = true
                            }
                        }
                        else -> {
                            val effectiveScale = scaleAnim.value * dragDismissScale
                            scaleX = effectiveScale
                            scaleY = effectiveScale
                            translationX = offsetXAnim.value
                            translationY = offsetYAnim.value + effectiveDismissDragY
                        }
                    }
                },
        )
    }
}

@Composable
private fun InChatFullscreenVideoPlayer(
    file: File,
    sizeBytes: Long = 0L,
    senderName: String = "",
    isActivePage: Boolean = true,
    pageCounterText: String? = null,
    originBounds: Rect? = null,
    animateOpen: Boolean = false,
    onOpenAnimationFinished: () -> Unit = {},
    dismissRequestToken: Int = 0,
    onDraggingDismissChanged: (Boolean) -> Unit = {},
    onDismissProgress: (Float) -> Unit = {},
    onBackdropAlphaChanged: ((Float) -> Unit)? = null,
    onDismiss: (() -> Unit)? = null,
    onReply: ((String, (Boolean, String?) -> Unit) -> Unit)? = null,
    onSave: (() -> Unit)? = null,
    isSaving: Boolean = false,
    isSaved: Boolean = false,
    showTopBar: Boolean = true,
    useOwnBackdrop: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val hostView = LocalView.current
    val haptics = LocalHapticFeedback.current
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val dismissThresholdPx = with(density) { 130.dp.toPx() }
    val flickVelocityPx = with(density) { 800.dp.toPx() }
    val minFlickDistancePx = with(density) { 24.dp.toPx() }
    val targetCornerPx = with(density) { 16.dp.toPx() }
    val fallbackExitOffsetPx = with(density) { 180.dp.toPx() }
    var replyText by remember(file.absolutePath) { mutableStateOf("") }
    var isReplyFocused by remember(file.absolutePath) { mutableStateOf(false) }

    var mediaPlayerRef by remember(file.absolutePath) { mutableStateOf<MediaPlayer?>(null) }
    var activeSurfaceRef by remember(file.absolutePath) { mutableStateOf<Surface?>(null) }
    var isPrepared by remember(file.absolutePath) { mutableStateOf(false) }
    var pendingSeekMs by remember(file.absolutePath) { mutableLongStateOf(-1L) }
    var isPlaying by remember(file.absolutePath) { mutableStateOf(isActivePage) }
    var isCompleted by remember(file.absolutePath) { mutableStateOf(false) }
    var playbackError by remember(file.absolutePath) { mutableStateOf<String?>(null) }
    var isMuted by remember(file.absolutePath) { mutableStateOf(false) }
    var playbackSpeed by remember(file.absolutePath) { mutableFloatStateOf(1f) }
    var showControls by remember(file.absolutePath) { mutableStateOf(true) }
    var durationMs by remember(file.absolutePath) { mutableLongStateOf(0L) }
    var positionMs by remember(file.absolutePath) { mutableLongStateOf(0L) }
    var isSeeking by remember(file.absolutePath) { mutableStateOf(false) }
    var seekFraction by remember(file.absolutePath) { mutableFloatStateOf(0f) }
    var videoAspectRatio by remember(file.absolutePath) { mutableFloatStateOf(16f / 9f) }
    var hasVideoDimensions by remember(file.absolutePath) { mutableStateOf(false) }
    var containerSize by remember { mutableStateOf(IntSize.Zero) }
    var dialogWindowOrigin by remember { mutableStateOf(Offset.Zero) }
    var skipFeedbackSide by remember(file.absolutePath) { mutableIntStateOf(0) } // -1 = -10s, +1 = +10s
    var skipFeedbackNonce by remember(file.absolutePath) { mutableIntStateOf(0) }

    var isDraggingDismiss by remember(file.absolutePath) { mutableStateOf(false) }
    val dismissDragYAnim = remember(file.absolutePath) { Animatable(0f) }
    val effectiveDismissDragY = dismissDragYAnim.value
    val dragProgress = (abs(effectiveDismissDragY) / dismissThresholdPx).coerceIn(0f, 1f)
    val dragDismissScale = 1f - (dragProgress * 0.12f)

    val openAnimProgress = remember(file.absolutePath, animateOpen) {
        Animatable(if (animateOpen) 0f else 1f)
    }
    val isOpening = animateOpen && openAnimProgress.value < 1f

    LaunchedEffect(file.absolutePath, animateOpen, containerSize.width > 0) {
        if (animateOpen && containerSize.width > 0 && openAnimProgress.value < 1f) {
            openAnimProgress.animateTo(
                targetValue = 1f,
                animationSpec = spring(dampingRatio = 0.88f, stiffness = 440f),
            )
            onOpenAnimationFinished()
        } else if (!animateOpen) {
            onOpenAnimationFinished()
        }
    }

    var isDismissing by remember(file.absolutePath) { mutableStateOf(false) }
    val dismissAnimProgress = remember(file.absolutePath) { Animatable(0f) }
    var dismissStartTx by remember(file.absolutePath) { mutableFloatStateOf(0f) }
    var dismissStartTy by remember(file.absolutePath) { mutableFloatStateOf(0f) }
    var dismissStartScale by remember(file.absolutePath) { mutableFloatStateOf(1f) }
    var dismissStartBackdropAlpha by remember(file.absolutePath) { mutableFloatStateOf(1f) }
    var dismissTargetTx by remember(file.absolutePath) { mutableFloatStateOf(0f) }
    var dismissTargetTy by remember(file.absolutePath) { mutableFloatStateOf(0f) }
    var dismissTargetScale by remember(file.absolutePath) { mutableFloatStateOf(0.8f) }

    val backdropAlpha = when {
        isDismissing -> lerpFloat(dismissStartBackdropAlpha, 0f, (dismissAnimProgress.value * 1.25f).coerceIn(0f, 1f))
        isOpening -> openAnimProgress.value.coerceIn(0f, 1f)
        else -> (1f - dragProgress * 0.72f).coerceIn(0.28f, 1f)
    }

    fun triggerAnimatedDismiss() {
        val dismissCallback = onDismiss ?: return
        if (isDismissing) return
        isDismissing = true
        isDraggingDismiss = false
        onDraggingDismissChanged(false)
        if (isPlaying) {
            runCatching { if (isPrepared) mediaPlayerRef?.pause() }
            isPlaying = false
        }

        dismissStartTx = 0f
        dismissStartTy = effectiveDismissDragY
        dismissStartScale = dragDismissScale
        dismissStartBackdropAlpha = (1f - dragProgress * 0.72f).coerceIn(0.28f, 1f)

        val bounds = originBounds?.takeIf { it.isVisibleOnScreen(hostView) }
        if (bounds != null && containerSize.width > 0 && containerSize.height > 0) {
            val w = containerSize.width.toFloat()
            val h = containerSize.height.toFloat()
            val effectiveRatio = when {
                hasVideoDimensions -> videoAspectRatio
                bounds.height > 0f -> bounds.width / bounds.height
                else -> 16f / 9f
            }
            val containerRatio = w / h.coerceAtLeast(1f)
            val fittedW = if (effectiveRatio > containerRatio) w else h * effectiveRatio
            val fittedH = if (effectiveRatio > containerRatio) w / effectiveRatio else h
            dismissTargetScale = maxOf(
                bounds.width / fittedW.coerceAtLeast(1f),
                bounds.height / fittedH.coerceAtLeast(1f),
            ).coerceIn(0.12f, 1.0f)
            dismissTargetTx = bounds.center.x - (dialogWindowOrigin.x + w / 2f)
            dismissTargetTy = bounds.center.y - (dialogWindowOrigin.y + h / 2f)
        } else {
            dismissTargetTx = 0f
            dismissTargetTy = dismissStartTy + if (dismissStartTy < 0f) -fallbackExitOffsetPx else fallbackExitOffsetPx
            dismissTargetScale = (dismissStartScale * 0.80f).coerceAtLeast(0.70f)
        }

        scope.launch {
            dismissAnimProgress.animateTo(
                targetValue = 1f,
                animationSpec = spring(dampingRatio = 0.88f, stiffness = 440f),
            )
            dismissCallback()
        }
    }

    LaunchedEffect(dismissRequestToken) {
        if (dismissRequestToken > 0 && onDismiss != null) {
            triggerAnimatedDismiss()
        }
    }

    LaunchedEffect(dragProgress, isDismissing, dismissAnimProgress.value, isOpening, openAnimProgress.value) {
        when {
            isDismissing || isOpening -> onBackdropAlphaChanged?.invoke(backdropAlpha)
            else -> {
                onDismissProgress(dragProgress)
                onBackdropAlphaChanged?.invoke(backdropAlpha)
            }
        }
    }
    val displaySize = if (sizeBytes > 0L) sizeBytes else file.length()
    val trimmedSender = senderName.trim()
    val titleText = trimmedSender.ifBlank { "Video" }
    val subtitleText = listOfNotNull(
        if (trimmedSender.isNotBlank()) "Video" else null,
        pageCounterText,
        if (displaySize > 0L) formatBytes(displaySize) else null,
    ).joinToString(" · ")
    val activePageState by rememberUpdatedState(isActivePage)

    LaunchedEffect(isActivePage) {
        if (!isActivePage && isPlaying) {
            runCatching { if (isPrepared) mediaPlayerRef?.pause() }
            isPlaying = false
            showControls = true
        }
    }

    LaunchedEffect(file.absolutePath, isActivePage) {
        if (isActivePage) {
            ActiveVoicePlaybackController.stopAny()
        }
    }

    LaunchedEffect(skipFeedbackNonce) {
        if (skipFeedbackNonce > 0) {
            delay(650L)
            skipFeedbackSide = 0
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, file.absolutePath) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE && isPlaying) {
                runCatching { if (isPrepared) mediaPlayerRef?.pause() }
                isPlaying = false
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    LaunchedEffect(isPlaying, showControls, isSeeking, isReplyFocused, replyText) {
        if (isPlaying && showControls && !isSeeking && !isReplyFocused && replyText.isBlank()) {
            delay(3200L)
            showControls = false
        }
    }

    LaunchedEffect(isPlaying, mediaPlayerRef, isPrepared, isSeeking) {
        while (isPlaying && isPrepared) {
            val mp = mediaPlayerRef
            if (mp != null && !isSeeking) {
                val dur = runCatching { mp.duration.toLong() }.getOrDefault(0L)
                if (dur > 0L) durationMs = dur
                val pos = runCatching { mp.currentPosition.toLong() }.getOrDefault(0L)
                    .coerceIn(0L, durationMs.coerceAtLeast(1L))
                positionMs = pos
                if (durationMs > 0L) {
                    seekFraction = (pos.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
                }
            }
            delay(16L)
        }
    }

    fun applySpeed(speed: Float) {
        if (!isPrepared) return
        mediaPlayerRef?.let { mp ->
            runCatching {
                mp.playbackParams = mp.playbackParams.setSpeed(speed)
            }
        }
    }

    fun seekBy(deltaMs: Long) {
        val mp = mediaPlayerRef ?: return
        if (!isPrepared) return
        val maxDur = durationMs.coerceAtLeast(0L)
        val targetMs = (positionMs + deltaMs).coerceIn(0L, maxDur)
        positionMs = targetMs
        if (maxDur > 0L) {
            seekFraction = (targetMs.toFloat() / maxDur.toFloat()).coerceIn(0f, 1f)
        }
        isCompleted = false
        runCatching { mp.seekTo(targetMs, MediaPlayer.SEEK_CLOSEST) }
        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        skipFeedbackSide = if (deltaMs < 0L) -1 else 1
        skipFeedbackNonce += 1
    }

    fun togglePlayPause() {
        val mp = mediaPlayerRef ?: return
        if (!isPrepared) return
        if (isPlaying) {
            runCatching { mp.pause() }
            isPlaying = false
            showControls = true
        } else {
            if (isCompleted || (durationMs > 0L && positionMs >= durationMs - 150L)) {
                runCatching { mp.seekTo(0L, MediaPlayer.SEEK_CLOSEST) }
                positionMs = 0L
                seekFraction = 0f
                isCompleted = false
            }
            runCatching {
                mp.start()
                mp.playbackParams = mp.playbackParams.setSpeed(playbackSpeed)
            }
            isPlaying = true
        }
    }

    val speedLabel = when (playbackSpeed) {
        1.5f -> "1.5x"
        2f -> "2x"
        else -> "1x"
    }

    Box(
        modifier = modifier
            .onSizeChanged { containerSize = it }
            .onGloballyPositioned { coords ->
                if (coords.isAttached) {
                    dialogWindowOrigin = coords.boundsOnScreen(hostView).topLeft
                }
            }
            .then(
                if (useOwnBackdrop) {
                    Modifier.background(Color.Black.copy(alpha = backdropAlpha))
                } else {
                    Modifier
                }
            )
            .pointerInput(file.absolutePath) {
                detectTapGestures(
                    onTap = {
                        if (isDismissing || isOpening) return@detectTapGestures
                        if (isReplyFocused) {
                            focusManager.clearFocus()
                            keyboardController?.hide()
                        } else {
                            showControls = !showControls
                        }
                    },
                )
            }
            .then(
                if (onDismiss != null) {
                    Modifier.pointerInput(file.absolutePath) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            if (isDismissing || isOpening) return@awaitEachGesture
                            val touchSlop = viewConfiguration.touchSlop
                            val velocityTracker = VelocityTracker()
                            var draggingDismiss = false
                            var totalDx = 0f
                            var totalDy = 0f

                            while (true) {
                                val event = awaitPointerEvent()
                                val pressedCount = event.changes.count { it.pressed }
                                if (pressedCount == 0 || isDismissing) break

                                val pan = event.calculatePan()
                                totalDx += pan.x
                                totalDy += pan.y

                                if (!draggingDismiss) {
                                    if (abs(totalDx) > touchSlop * 0.75f && abs(totalDx) > abs(totalDy) * 1.05f) {
                                        // Yield to HorizontalPager for smooth horizontal swiping
                                        break
                                    }
                                    if (abs(totalDy) > touchSlop && abs(totalDy) > abs(totalDx) * 1.15f) {
                                        draggingDismiss = true
                                        isDraggingDismiss = true
                                        onDraggingDismissChanged(true)
                                    }
                                }
                                if (draggingDismiss) {
                                    event.changes.firstOrNull()?.let { ch ->
                                        velocityTracker.addPosition(ch.uptimeMillis, ch.position)
                                    }
                                    scope.launch {
                                        dismissDragYAnim.snapTo(dismissDragYAnim.value + pan.y)
                                    }
                                    event.changes.forEach { it.consume() }
                                }
                            }

                            val vy = runCatching { velocityTracker.calculateVelocity().y }.getOrDefault(0f)
                            val currentDragY = dismissDragYAnim.value
                            val fastFlick = abs(vy) > flickVelocityPx && abs(currentDragY) > minFlickDistancePx
                            if (draggingDismiss && (abs(currentDragY) > dismissThresholdPx || fastFlick)) {
                                triggerAnimatedDismiss()
                            } else if (!isDismissing) {
                                isDraggingDismiss = false
                                onDraggingDismissChanged(false)
                                if (dismissDragYAnim.value != 0f) {
                                    scope.launch {
                                        dismissDragYAnim.animateTo(
                                            targetValue = 0f,
                                            animationSpec = spring(dampingRatio = 0.82f, stiffness = 420f),
                                        )
                                    }
                                }
                            }
                            down.id
                        }
                    }
                } else {
                    Modifier
                }
            ),
        contentAlignment = Alignment.Center,
    ) {
        val fittedVideoModifier = if (hasVideoDimensions && containerSize.width > 0 && containerSize.height > 0) {
            val cw = containerSize.width.toFloat()
            val ch = containerSize.height.toFloat()
            val containerRatio = cw / ch
            if (videoAspectRatio > containerRatio) {
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(videoAspectRatio)
            } else {
                Modifier
                    .fillMaxHeight()
                    .aspectRatio(videoAspectRatio)
            }
        } else if (hasVideoDimensions) {
            Modifier
                .fillMaxWidth()
                .aspectRatio(videoAspectRatio)
        } else {
            Modifier.fillMaxSize()
        }

        AndroidView(
            factory = { ctx ->
                TextureView(ctx).apply {
                    isOpaque = false
                    surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                        override fun onSurfaceTextureAvailable(
                            surfaceTexture: SurfaceTexture,
                            width: Int,
                            height: Int,
                        ) {
                            val surface = Surface(surfaceTexture)
                            activeSurfaceRef = surface
                            val mp = MediaPlayer().apply {
                                setAudioAttributes(
                                    AudioAttributes.Builder()
                                        .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                                        .setUsage(AudioAttributes.USAGE_MEDIA)
                                        .build()
                                )
                                setDataSource(file.absolutePath)
                                setSurface(surface)
                                setOnVideoSizeChangedListener { _, vw, vh ->
                                    if (vw > 0 && vh > 0) {
                                        videoAspectRatio = (vw.toFloat() / vh.toFloat()).coerceIn(0.35f, 3.0f)
                                        hasVideoDimensions = true
                                    }
                                }
                                setOnPreparedListener { preparedMp ->
                                    isPrepared = true
                                    val vw = preparedMp.videoWidth
                                    val vh = preparedMp.videoHeight
                                    if (vw > 0 && vh > 0) {
                                        videoAspectRatio = (vw.toFloat() / vh.toFloat()).coerceIn(0.35f, 3.0f)
                                        hasVideoDimensions = true
                                    }
                                    val dur = preparedMp.duration.toLong().coerceAtLeast(0L)
                                    if (dur > 0L) durationMs = dur
                                    runCatching {
                                        val vol = if (isMuted) 0f else 1f
                                        preparedMp.setVolume(vol, vol)
                                    }
                                    playbackError = null
                                    val resumeMs = if (pendingSeekMs >= 0L) pendingSeekMs else positionMs
                                    pendingSeekMs = -1L
                                    if (resumeMs > 0L) {
                                        runCatching { preparedMp.seekTo(resumeMs, MediaPlayer.SEEK_CLOSEST) }
                                    }
                                    if (activePageState && !isDismissing) {
                                        runCatching {
                                            preparedMp.start()
                                            preparedMp.playbackParams =
                                                preparedMp.playbackParams.setSpeed(playbackSpeed)
                                        }
                                        isPlaying = true
                                    } else {
                                        if (resumeMs == 0L) {
                                            runCatching { preparedMp.seekTo(1L, MediaPlayer.SEEK_CLOSEST) }
                                        }
                                        isPlaying = false
                                    }
                                    isCompleted = false
                                }
                                setOnCompletionListener {
                                    isPlaying = false
                                    isCompleted = true
                                    positionMs = durationMs
                                    seekFraction = if (durationMs > 0L) 1f else 0f
                                    showControls = true
                                }
                                setOnErrorListener { _, _, _ ->
                                    isPlaying = false
                                    isPrepared = false
                                    playbackError = "This video couldn't be played yet. Finish downloading to watch."
                                    showControls = true
                                    true
                                }
                                prepareAsync()
                            }
                            mediaPlayerRef = mp
                        }

                        override fun onSurfaceTextureSizeChanged(
                            surfaceTexture: SurfaceTexture,
                            width: Int,
                            height: Int,
                        ) = Unit

                        override fun onSurfaceTextureDestroyed(surfaceTexture: SurfaceTexture): Boolean {
                            isPrepared = false
                            val currentPos = runCatching { mediaPlayerRef?.currentPosition?.toLong() }.getOrNull()
                            if (currentPos != null && currentPos > 0L) {
                                positionMs = currentPos
                            }
                            runCatching {
                                mediaPlayerRef?.setSurface(null)
                                mediaPlayerRef?.stop()
                                mediaPlayerRef?.release()
                            }
                            mediaPlayerRef = null
                            activeSurfaceRef?.release()
                            activeSurfaceRef = null
                            return true
                        }

                        override fun onSurfaceTextureUpdated(surfaceTexture: SurfaceTexture) = Unit
                    }
                }
            },
            onRelease = { textureView ->
                textureView.surfaceTextureListener = null
                isPrepared = false
                runCatching {
                    mediaPlayerRef?.setSurface(null)
                    mediaPlayerRef?.stop()
                    mediaPlayerRef?.release()
                }
                mediaPlayerRef = null
                activeSurfaceRef?.release()
                activeSurfaceRef = null
            },
            modifier = fittedVideoModifier.graphicsLayer {
                val visibleBounds = originBounds?.takeIf { it.isVisibleOnScreen(hostView) }
                val fittedW = size.width
                val fittedH = size.height
                val cw = containerSize.width.toFloat()
                val ch = containerSize.height.toFloat()

                when {
                    isOpening -> {
                        val t = (1f - openAnimProgress.value).coerceIn(0f, 1f)
                        if (visibleBounds != null && fittedW > 0f && fittedH > 0f && cw > 0f && ch > 0f) {
                            val targetScale = maxOf(
                                visibleBounds.width / fittedW.coerceAtLeast(1f),
                                visibleBounds.height / fittedH.coerceAtLeast(1f),
                            ).coerceIn(0.12f, 1.0f)
                            val targetTx = visibleBounds.center.x - (dialogWindowOrigin.x + cw / 2f)
                            val targetTy = visibleBounds.center.y - (dialogWindowOrigin.y + ch / 2f)
                            val s = lerpFloat(1f, targetScale, t)
                            scaleX = s
                            scaleY = s
                            translationX = lerpFloat(0f, targetTx, t)
                            translationY = lerpFloat(0f, targetTy, t)
                            shape = buildMorphClipShape(
                                baseW = fittedW,
                                baseH = fittedH,
                                targetW = visibleBounds.width / targetScale,
                                targetH = visibleBounds.height / targetScale,
                                targetCornerPx = targetCornerPx / targetScale,
                                t = t,
                            )
                            clip = true
                        } else {
                            val s = lerpFloat(0.92f, 1f, openAnimProgress.value)
                            scaleX = s
                            scaleY = s
                            alpha = openAnimProgress.value.coerceIn(0f, 1f)
                        }
                    }
                    isDismissing -> {
                        val t = dismissAnimProgress.value.coerceIn(0f, 1f)
                        val s = lerpFloat(dismissStartScale, dismissTargetScale, t)
                        scaleX = s
                        scaleY = s
                        translationX = lerpFloat(dismissStartTx, dismissTargetTx, t)
                        translationY = lerpFloat(dismissStartTy, dismissTargetTy, t)
                        alpha = if (t > 0.84f) lerpFloat(1f, 0f, (t - 0.84f) / 0.16f) else 1f
                        if (visibleBounds != null && fittedW > 0f && fittedH > 0f) {
                            shape = buildMorphClipShape(
                                baseW = fittedW,
                                baseH = fittedH,
                                targetW = visibleBounds.width / dismissTargetScale.coerceAtLeast(0.12f),
                                targetH = visibleBounds.height / dismissTargetScale.coerceAtLeast(0.12f),
                                targetCornerPx = targetCornerPx / dismissTargetScale.coerceAtLeast(0.12f),
                                t = t,
                            )
                            clip = true
                        }
                    }
                    else -> {
                        scaleX = dragDismissScale
                        scaleY = dragDismissScale
                        translationY = effectiveDismissDragY
                    }
                }
            },
        )

        // Double-tap seek ±10s visual feedback
        AnimatedVisibility(
            visible = skipFeedbackSide != 0,
            enter = fadeIn() + scaleIn(initialScale = 0.82f),
            exit = fadeOut() + scaleOut(targetScale = 0.88f),
            modifier = Modifier
                .align(if (skipFeedbackSide < 0) Alignment.CenterStart else Alignment.CenterEnd)
                .padding(horizontal = 36.dp),
        ) {
            Surface(
                shape = CircleShape,
                color = Color.Black.copy(alpha = 0.62f),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.24f)),
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Icon(
                        imageVector = if (skipFeedbackSide < 0) Icons.Filled.Replay10 else Icons.Filled.Forward10,
                        contentDescription = if (skipFeedbackSide < 0) "Rewind 10 seconds" else "Forward 10 seconds",
                        tint = Color.White,
                        modifier = Modifier.size(28.dp),
                    )
                    Text(
                        text = if (skipFeedbackSide < 0) "-10s" else "+10s",
                        color = Color.White,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }

        // Top floating header bar with gradient scrim
        if (showTopBar) {
            AnimatedVisibility(
                visible = (showControls || !isPlaying) && !isOpening && !isDraggingDismiss && !isDismissing && backdropAlpha > 0.94f,
                enter = fadeIn(animationSpec = tween(140)) + slideInVertically { -it / 2 },
                exit = fadeOut(animationSpec = tween(75)),
                modifier = Modifier.align(Alignment.TopCenter),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    Color.Black.copy(alpha = 0.72f),
                                    Color.Black.copy(alpha = 0.32f),
                                    Color.Transparent,
                                )
                            )
                        )
                        .statusBarsPadding()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            if (onDismiss != null) {
                                Surface(
                                    shape = CircleShape,
                                    color = Color.Black.copy(alpha = 0.48f),
                                    border = BorderStroke(0.8.dp, Color.White.copy(alpha = 0.22f)),
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clickable(
                                            interactionSource = null,
                                            indication = null,
                                            onClick = { triggerAnimatedDismiss() },
                                        ),
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.Filled.Close,
                                            contentDescription = "Close",
                                            tint = Color.White,
                                            modifier = Modifier.size(20.dp),
                                        )
                                    }
                                }
                            }

                            Column(modifier = Modifier.weight(1f, fill = false)) {
                                Text(
                                    text = titleText,
                                    color = Color.White,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (subtitleText.isNotEmpty()) {
                                    Text(
                                        text = subtitleText,
                                        color = Color.White.copy(alpha = 0.74f),
                                        fontSize = 12.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }

                        Spacer(Modifier.width(8.dp))

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = Color.Black.copy(alpha = 0.48f),
                                border = BorderStroke(0.8.dp, Color.White.copy(alpha = 0.22f)),
                                modifier = Modifier.clickable(
                                    interactionSource = null,
                                    indication = null,
                                    onClick = {
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        val nextSpeed = when (playbackSpeed) {
                                            1f -> 1.5f
                                            1.5f -> 2f
                                            else -> 1f
                                        }
                                        playbackSpeed = nextSpeed
                                        if (isPlaying) applySpeed(nextSpeed)
                                    },
                                ),
                            ) {
                                Text(
                                    text = speedLabel,
                                    color = Color.White,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                )
                            }

                            if (onSave != null) {
                                Surface(
                                    shape = CircleShape,
                                    color = Color.Black.copy(alpha = 0.48f),
                                    border = BorderStroke(0.8.dp, Color.White.copy(alpha = 0.22f)),
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clickable(
                                            interactionSource = null,
                                            indication = null,
                                            onClick = onSave,
                                        ),
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        if (isSaving) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(18.dp),
                                                strokeWidth = 2.dp,
                                                color = Color.White,
                                            )
                                        } else {
                                            Icon(
                                                imageVector = if (isSaved) Icons.Filled.Check else Icons.Filled.Download,
                                                contentDescription = if (isSaved) "Saved to Gallery" else "Save to Gallery",
                                                tint = Color.White,
                                                modifier = Modifier.size(20.dp),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        if (playbackError != null) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = Color.Black.copy(alpha = 0.78f),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.24f)),
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(horizontal = 32.dp),
            ) {
                Text(
                    text = playbackError!!,
                    color = Color.White,
                    fontSize = 13.5.sp,
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp),
                )
            }
        }

        // Center Play / Pause / Replay button
        AnimatedVisibility(
            visible = playbackError == null && (showControls || !isPlaying) && !isOpening && !isDraggingDismiss && !isDismissing && backdropAlpha > 0.94f,
            enter = fadeIn(animationSpec = tween(140)) + scaleIn(initialScale = 0.85f),
            exit = fadeOut(animationSpec = tween(75)),
            modifier = Modifier.align(Alignment.Center),
        ) {
            Surface(
                shape = CircleShape,
                color = Color.Black.copy(alpha = 0.58f),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.28f)),
                modifier = Modifier
                    .size(66.dp)
                    .clickable(
                        interactionSource = null,
                        indication = null,
                        onClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            togglePlayPause()
                        },
                    ),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = when {
                            isPlaying -> Icons.Filled.Pause
                            isCompleted -> Icons.Filled.Replay
                            else -> Icons.Filled.PlayArrow
                        },
                        contentDescription = when {
                            isPlaying -> "Pause video"
                            isCompleted -> "Replay video"
                            else -> "Play video"
                        },
                        tint = Color.White,
                        modifier = Modifier.size(34.dp),
                    )
                }
            }
        }

        // Bottom scrubber bar + inline reply input with gradient scrim
        AnimatedVisibility(
            visible = (showControls || !isPlaying || isReplyFocused || replyText.isNotBlank()) &&
                !isOpening && !isDraggingDismiss && !isDismissing && backdropAlpha > 0.94f,
            enter = fadeIn(animationSpec = tween(140)) + slideInVertically { it / 2 },
            exit = fadeOut(animationSpec = tween(75)),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color.Transparent,
                                Color.Black.copy(alpha = 0.36f),
                                Color.Black.copy(alpha = 0.78f),
                            )
                        )
                    )
                    .navigationBarsPadding()
                    .imePadding()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Surface(
                        shape = RoundedCornerShape(22.dp),
                        color = Color.Black.copy(alpha = 0.56f),
                        border = BorderStroke(0.8.dp, Color.White.copy(alpha = 0.18f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = formatDuration(positionMs),
                                color = Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                            )

                            Slider(
                                value = if (isSeeking) {
                                    seekFraction
                                } else if (durationMs > 0L) {
                                    (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
                                } else {
                                    0f
                                },
                                onValueChange = { fraction ->
                                    isSeeking = true
                                    seekFraction = fraction
                                    if (durationMs > 0L) {
                                        positionMs = (fraction * durationMs).toLong()
                                    }
                                },
                                onValueChangeFinished = {
                                    val targetMs = (seekFraction * durationMs.coerceAtLeast(0L)).toLong()
                                    positionMs = targetMs
                                    isCompleted = false
                                    if (isPrepared) {
                                        runCatching { mediaPlayerRef?.seekTo(targetMs, MediaPlayer.SEEK_CLOSEST) }
                                    } else {
                                        pendingSeekMs = targetMs
                                    }
                                    isSeeking = false
                                },
                                colors = SliderDefaults.colors(
                                    thumbColor = MaterialTheme.colorScheme.primary,
                                    activeTrackColor = MaterialTheme.colorScheme.primary,
                                    inactiveTrackColor = Color.White.copy(alpha = 0.28f),
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(28.dp),
                            )

                            Text(
                                text = formatDuration(durationMs),
                                color = Color.White.copy(alpha = 0.78f),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                            )

                            IconButton(
                                onClick = {
                                    val nextMuted = !isMuted
                                    isMuted = nextMuted
                                    val vol = if (nextMuted) 0f else 1f
                                    runCatching { mediaPlayerRef?.setVolume(vol, vol) }
                                },
                                modifier = Modifier.size(32.dp),
                            ) {
                                Icon(
                                    imageVector = if (isMuted) {
                                        Icons.AutoMirrored.Filled.VolumeOff
                                    } else {
                                        Icons.AutoMirrored.Filled.VolumeUp
                                    },
                                    contentDescription = if (isMuted) "Unmute video" else "Mute video",
                                    tint = Color.White,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }

                    if (onReply != null) {
                        FullscreenMediaReplyBar(
                            replyText = replyText,
                            onReplyTextChange = { replyText = it },
                            placeholderText = if (trimmedSender.isNotBlank() && trimmedSender != "You") {
                                "Reply to $trimmedSender..."
                            } else {
                                "Reply..."
                            },
                            onFocusChanged = { isReplyFocused = it },
                            onSend = {
                                val trimmed = replyText.trim()
                                if (trimmed.isNotEmpty()) {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onReply(trimmed) { success, error ->
                                        if (success) {
                                            replyText = ""
                                            Toast.makeText(context, "Reply sent", Toast.LENGTH_SHORT).show()
                                        } else {
                                            Toast.makeText(
                                                context,
                                                error ?: "Could not send reply",
                                                Toast.LENGTH_SHORT,
                                            ).show()
                                        }
                                    }
                                }
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FullscreenMediaReplyBar(
    replyText: String,
    onReplyTextChange: (String) -> Unit,
    placeholderText: String,
    onFocusChanged: (Boolean) -> Unit = {},
    onSend: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val canSend = replyText.isNotBlank()

    Surface(
        shape = RoundedCornerShape(26.dp),
        color = Color.Black.copy(alpha = 0.62f),
        border = BorderStroke(0.8.dp, Color.White.copy(alpha = 0.22f)),
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 6.dp, top = 5.dp, bottom = 5.dp),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            BasicTextField(
                value = replyText,
                onValueChange = onReplyTextChange,
                modifier = Modifier
                    .weight(1f)
                    .padding(vertical = 8.dp)
                    .onFocusChanged { onFocusChanged(it.isFocused) },
                textStyle = MaterialTheme.typography.bodyMedium.copy(
                    color = Color.White,
                    fontSize = 15.sp,
                ),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.Sentences,
                    keyboardType = KeyboardType.Text,
                    imeAction = ImeAction.Send,
                ),
                keyboardActions = KeyboardActions(
                    onSend = {
                        if (canSend) {
                            onSend()
                            focusManager.clearFocus()
                            keyboardController?.hide()
                        }
                    },
                ),
                maxLines = 4,
                decorationBox = { innerTextField ->
                    if (replyText.isEmpty()) {
                        Text(
                            text = placeholderText,
                            color = Color.White.copy(alpha = 0.62f),
                            fontSize = 15.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    innerTextField()
                },
            )

            Surface(
                onClick = {
                    if (canSend) {
                        onSend()
                        focusManager.clearFocus()
                        keyboardController?.hide()
                    }
                },
                enabled = canSend,
                shape = CircleShape,
                color = if (canSend) {
                    MaterialTheme.colorScheme.primary
                } else {
                    Color.White.copy(alpha = 0.14f)
                },
                modifier = Modifier.size(36.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Filled.ArrowUpward,
                        contentDescription = "Send reply",
                        tint = if (canSend) {
                            MaterialTheme.colorScheme.onPrimary
                        } else {
                            Color.White.copy(alpha = 0.45f)
                        },
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun ViewOnceMediaViewerDialog(
    file: File,
    kind: String,
    onOpened: () -> Unit,
    onCleanup: () -> Unit,
    onClose: () -> Unit,
) {
    LaunchedEffect(file.absolutePath) {
        onOpened()
    }

    val handleClose = {
        onCleanup()
        onClose()
    }

    var showChrome by remember(file.absolutePath) { mutableStateOf(true) }
    var backdropAlpha by remember(file.absolutePath) { mutableFloatStateOf(1f) }

    Dialog(
        onDismissRequest = handleClose,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        val view = LocalView.current
        DisposableEffect(view, file.absolutePath) {
            val window = (view.parent as? DialogWindowProvider)?.window
            window?.setBackgroundDrawable(ColorDrawable(android.graphics.Color.TRANSPARENT))
            window?.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            window?.setDimAmount(0f)
            window?.setWindowAnimations(0)
            window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
            onDispose {
                window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            }
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = backdropAlpha)),
            contentAlignment = Alignment.Center,
        ) {
            if (kind == "video") {
                InChatFullscreenVideoPlayer(
                    file = file,
                    onBackdropAlphaChanged = { backdropAlpha = it },
                    onDismiss = handleClose,
                    onSave = null,
                    showTopBar = false,
                    useOwnBackdrop = false,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                InChatZoomablePhoto(
                    file = file,
                    contentDescription = "View once photo",
                    onTap = { showChrome = !showChrome },
                    onDismissProgress = {},
                    onBackdropAlphaChanged = { backdropAlpha = it },
                    onDismiss = handleClose,
                    modifier = Modifier.fillMaxSize(),
                )
            }

            AnimatedVisibility(
                visible = (kind == "video" || showChrome) && backdropAlpha > 0.99f,
                enter = fadeIn(animationSpec = tween(140)),
                exit = fadeOut(animationSpec = tween(75)),
                modifier = Modifier.align(Alignment.TopCenter),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = Color.Black.copy(alpha = 0.62f),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.3f)),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = Color.Transparent,
                                border = BorderStroke(1.2.dp, Color.White),
                                modifier = Modifier.size(18.dp),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        text = "1",
                                        color = Color.White,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                            }
                            Text(
                                text = "View once",
                                color = Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                    }

                    Surface(
                        shape = CircleShape,
                        color = Color.Black.copy(alpha = 0.48f),
                        border = BorderStroke(0.8.dp, Color.White.copy(alpha = 0.22f)),
                        modifier = Modifier
                            .size(40.dp)
                            .clickable(
                                interactionSource = null,
                                indication = null,
                                onClick = handleClose,
                            ),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = "Close view once media",
                                tint = Color.White,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}
