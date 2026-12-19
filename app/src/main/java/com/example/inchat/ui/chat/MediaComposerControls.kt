package com.example.inchat.ui.chat

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.outlined.Crop
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import androidx.core.content.ContextCompat
import coil.compose.AsyncImage
import com.example.inchat.ui.theme.InChatMotion
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

internal class ComposerAttachmentTrayState(
    val includeLocation: Boolean,
    private val onLaunchGallery: () -> Unit,
    private val onLaunchCamera: () -> Unit,
    private val onLaunchDocument: () -> Unit,
    private val onLaunchLocation: () -> Unit,
) {
    fun pickGallery() {
        onLaunchGallery()
    }

    fun openCamera() {
        onLaunchCamera()
    }

    fun pickDocument() {
        onLaunchDocument()
    }

    fun shareLocation() {
        onLaunchLocation()
    }
}

@Composable
internal fun rememberComposerAttachmentTrayState(
    onMediaPicked: (Uri, Boolean, String) -> Unit,
    onError: (String) -> Unit,
    onLocationPicked: ((SharedLocationPayload) -> Unit)? = null,
): ComposerAttachmentTrayState {
    val context = LocalContext.current
    var showInAppCamera by remember { mutableStateOf(false) }
    var showLocationSheet by remember { mutableStateOf(false) }
    var pickedMediaForPreview by remember { mutableStateOf<Uri?>(null) }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            showInAppCamera = true
        } else {
            onError("Camera permission is required to take snaps.")
        }
    }

    val locationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) { grants ->
        val granted = grants[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (granted) {
            showLocationSheet = true
        } else {
            onError("Location permission is required to share your location.")
        }
    }

    val mediaPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            pickedMediaForPreview = uri
        }
    }

    val documentPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            onMediaPicked(uri, false, "")
        }
    }

    val state = remember(onLocationPicked != null) {
        ComposerAttachmentTrayState(
            includeLocation = onLocationPicked != null,
            onLaunchGallery = {
                mediaPicker.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                )
            },
            onLaunchCamera = {
                val hasCameraPerm = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.CAMERA,
                ) == PackageManager.PERMISSION_GRANTED
                if (hasCameraPerm) {
                    showInAppCamera = true
                } else {
                    cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                }
            },
            onLaunchDocument = {
                documentPicker.launch(arrayOf("*/*"))
            },
            onLaunchLocation = {
                val hasLocationPerm = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.ACCESS_FINE_LOCATION,
                ) == PackageManager.PERMISSION_GRANTED ||
                    ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.ACCESS_COARSE_LOCATION,
                    ) == PackageManager.PERMISSION_GRANTED
                if (hasLocationPerm) {
                    showLocationSheet = true
                } else {
                    locationPermissionLauncher.launch(
                        arrayOf(
                            Manifest.permission.ACCESS_FINE_LOCATION,
                            Manifest.permission.ACCESS_COARSE_LOCATION,
                        )
                    )
                }
            },
        )
    }

    if (showLocationSheet && onLocationPicked != null) {
        LocationShareSheet(
            onDismiss = { showLocationSheet = false },
            onSendLocation = { payload ->
                showLocationSheet = false
                onLocationPicked(payload)
            },
        )
    }

    if (showInAppCamera) {
        InAppCameraDialog(
            onDismiss = { showInAppCamera = false },
            onSnapConfirmed = onMediaPicked,
            onError = onError,
        )
    }

    pickedMediaForPreview?.let { previewUri ->
        GalleryMediaSendPreviewDialog(
            uri = previewUri,
            onDismiss = { pickedMediaForPreview = null },
            onError = onError,
            onConfirm = { finalUri, viewOnce, caption ->
                pickedMediaForPreview = null
                onMediaPicked(finalUri, viewOnce, caption)
            },
        )
    }

    return state
}

/**
 * Separate Bitchat-style Gallery and Camera Snap discs placed on the
 * right side of the input field, immediately to the left of the Mic button.
 * Smoothly vanishes when the user starts typing.
 */
@Composable
internal fun MediaComposerControls(
    visible: Boolean,
    enabled: Boolean,
    voiceState: VoiceRecorderState,
    trayState: ComposerAttachmentTrayState,
) {
    val idleVoice = voiceState.phase == VoiceRecorderPhase.IDLE

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(animationSpec = InChatMotion.effects(150)) +
            expandHorizontally(
                animationSpec = InChatMotion.contentSpring(),
                expandFrom = Alignment.End,
            ) +
            scaleIn(initialScale = 0.85f, animationSpec = InChatMotion.contentSpring()),
        exit = fadeOut(animationSpec = InChatMotion.effects(120)) +
            shrinkHorizontally(
                animationSpec = InChatMotion.contentSpring(),
                shrinkTowards = Alignment.End,
            ) +
            scaleOut(targetScale = 0.85f, animationSpec = InChatMotion.contentSpring()),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            modifier = Modifier
                .height(42.dp)
                .padding(start = 6.dp, end = 2.dp),
        ) {
            ExpressiveConnectedMediaButton(
                icon = Icons.Rounded.Image,
                contentDescription = "Attach photo or video",
                enabled = enabled && idleVoice,
                isLeading = true,
                onClick = { trayState.pickGallery() },
            )

            ExpressiveConnectedMediaButton(
                icon = Icons.Rounded.PhotoCamera,
                contentDescription = "Take snap",
                enabled = enabled && idleVoice,
                isLeading = false,
                isTrailing = true,
                onClick = { trayState.openCamera() },
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun ComposerLeftPlusMenuButton(
    visible: Boolean,
    enabled: Boolean,
    voiceState: VoiceRecorderState,
    trayState: ComposerAttachmentTrayState,
    iconTint: Color,
    onBeforeOpenMenu: () -> Unit = {},
) {
    val idleVoice = voiceState.phase == VoiceRecorderPhase.IDLE
    val interactive = enabled && idleVoice
    var menuExpanded by remember { mutableStateOf(false) }

    LaunchedEffect(visible) {
        if (!visible) {
            menuExpanded = false
        }
    }

    val iconRotation by animateFloatAsState(
        targetValue = if (menuExpanded) 45f else 0f,
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "composerPlusMenuRotation",
    )

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(animationSpec = InChatMotion.effects(150)) +
            expandHorizontally(
                animationSpec = InChatMotion.contentSpring(),
                expandFrom = Alignment.Start,
            ) +
            scaleIn(
                initialScale = 0.82f,
                animationSpec = InChatMotion.contentSpring(),
            ),
        exit = fadeOut(animationSpec = InChatMotion.effects(120)) +
            shrinkHorizontally(
                animationSpec = InChatMotion.contentSpring(),
                shrinkTowards = Alignment.Start,
            ) +
            scaleOut(
                targetScale = 0.82f,
                animationSpec = InChatMotion.contentSpring(),
            ),
    ) {
        Box(
            modifier = Modifier.padding(end = 6.dp),
            contentAlignment = Alignment.Center,
        ) {
            FilledTonalIconButton(
                onClick = {
                    onBeforeOpenMenu()
                    menuExpanded = !menuExpanded
                },
                enabled = interactive,
                shapes = IconButtonDefaults.shapes(),
                colors = IconButtonDefaults.filledTonalIconButtonColors(
                    containerColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f),
                    contentColor = iconTint,
                    disabledContainerColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.04f),
                    disabledContentColor = iconTint.copy(alpha = 0.4f),
                ),
                modifier = Modifier.size(42.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = "More attachments",
                    modifier = Modifier
                        .size(22.dp)
                        .graphicsLayer { rotationZ = iconRotation },
                )
            }

            DropdownMenu(
                expanded = menuExpanded,
                onDismissRequest = { menuExpanded = false },
                offset = DpOffset(x = 0.dp, y = (-8).dp),
                modifier = Modifier.widthIn(min = 200.dp, max = 236.dp),
                shape = RoundedCornerShape(24.dp),
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                tonalElevation = 0.dp,
                shadowElevation = 0.dp,
                border = BorderStroke(
                    width = 0.75.dp,
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
                ),
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    ChatOverflowMenuCardItem(
                        label = "File",
                        icon = Icons.Outlined.Description,
                        destructive = false,
                        onClick = {
                            menuExpanded = false
                            trayState.pickDocument()
                        },
                    )
                    if (trayState.includeLocation) {
                        ChatOverflowMenuCardItem(
                            label = "Location",
                            icon = Icons.Outlined.LocationOn,
                            destructive = false,
                            onClick = {
                                menuExpanded = false
                                trayState.shareLocation()
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun GalleryMediaSendPreviewDialog(
    uri: Uri,
    onDismiss: () -> Unit,
    onError: (String) -> Unit,
    onConfirm: (finalUri: Uri, viewOnce: Boolean, caption: String) -> Unit,
) {
    val context = LocalContext.current
    val mimeType = remember(uri) { context.contentResolver.getType(uri)?.lowercase().orEmpty() }
    val isGif = remember(uri, mimeType) {
        mimeType == "image/gif" ||
            (uri.lastPathSegment ?: uri.path).orEmpty().lowercase().endsWith(".gif")
    }
    val isVideo = remember(uri, mimeType) {
        if (mimeType.startsWith("video/")) {
            true
        } else {
            val path = (uri.lastPathSegment ?: uri.path).orEmpty().lowercase()
            path.endsWith(".mp4") ||
                path.endsWith(".mov") ||
                path.endsWith(".mkv") ||
                path.endsWith(".webm") ||
                path.endsWith(".3gp") ||
                path.endsWith(".m4v")
        }
    }
    var currentUri by remember(uri) { mutableStateOf(uri) }
    var viewOnce by remember(uri) { mutableStateOf(false) }
    var caption by remember(uri) { mutableStateOf("") }
    var showCropOverlay by remember(uri) { mutableStateOf(false) }
    var videoTrimStartMs by remember(uri) { mutableLongStateOf(0L) }
    var videoTrimEndMs by remember(uri) { mutableLongStateOf(0L) }
    var videoTotalDurationMs by remember(uri) { mutableLongStateOf(0L) }
    var isTrimmingVideo by remember(uri) { mutableStateOf(false) }
    val previewScope = rememberCoroutineScope()

    fun cleanupOwnedCropTemp(targetUri: Uri) {
        if (targetUri.scheme == "file") {
            val file = targetUri.path?.let(::File)
            if (file != null && file.parentFile?.name == "camera_snaps") {
                file.delete()
            }
        }
    }

    Dialog(
        onDismissRequest = {
            cleanupOwnedCropTemp(currentUri)
            onDismiss()
        },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        if (showCropOverlay && !isVideo) {
            PhotoCropOverlay(
                sourceUri = currentUri,
                onCancel = { showCropOverlay = false },
                onCropped = { croppedUri ->
                    showCropOverlay = false
                    if (croppedUri != currentUri) {
                        cleanupOwnedCropTemp(currentUri)
                    }
                    currentUri = croppedUri
                },
                onError = onError,
            )
            return@Dialog
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black),
        ) {
            if (isVideo) {
                androidx.compose.runtime.key(currentUri.toString()) {
                    InChatVideoPreviewPlayer(
                        uri = currentUri,
                        modifier = Modifier.fillMaxSize(),
                        onTrimRangeChanged = { startMs, endMs, totalMs ->
                            videoTrimStartMs = startMs
                            videoTrimEndMs = endMs
                            videoTotalDurationMs = totalMs
                        },
                    )
                }
            } else {
                AsyncImage(
                    model = currentUri,
                    contentDescription = "Selected photo preview",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize(),
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    shape = CircleShape,
                    color = Color.Black.copy(alpha = 0.56f),
                    border = BorderStroke(0.8.dp, Color.White.copy(alpha = 0.22f)),
                ) {
                    IconButton(
                        onClick = {
                            cleanupOwnedCropTemp(currentUri)
                            onDismiss()
                        },
                        modifier = Modifier.size(40.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = "Cancel",
                            tint = Color.White,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }

                if (!isVideo && !isGif) {
                    Surface(
                        shape = CircleShape,
                        color = Color.Black.copy(alpha = 0.56f),
                        border = BorderStroke(0.8.dp, Color.White.copy(alpha = 0.22f)),
                        modifier = Modifier.clickable { showCropOverlay = true },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Crop,
                                contentDescription = "Crop and rotate",
                                tint = Color.White,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = "Crop",
                                color = Color.White,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                    }
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.BottomCenter)
                    .imePadding()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                MediaPreviewCaptionField(
                    value = caption,
                    onValueChange = { caption = it.take(1000) },
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ViewOnceTogglePill(
                        selected = viewOnce,
                        onToggle = { viewOnce = !viewOnce },
                    )

                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .size(54.dp)
                            .clickable(enabled = !isTrimmingVideo) {
                                val shouldTrim = isVideo &&
                                    videoTotalDurationMs > 0L &&
                                    (videoTrimStartMs > 150L || videoTrimEndMs < videoTotalDurationMs - 150L)
                                if (shouldTrim) {
                                    isTrimmingVideo = true
                                    val startMs = videoTrimStartMs
                                    val endMs = videoTrimEndMs
                                    previewScope.launch {
                                        val trimmed = trimVideoToCache(
                                            context = context,
                                            sourceUri = currentUri,
                                            startMs = startMs,
                                            endMs = endMs,
                                        )
                                        isTrimmingVideo = false
                                        trimmed.onSuccess { trimmedFile ->
                                            onConfirm(Uri.fromFile(trimmedFile), viewOnce, caption.trim())
                                        }.onFailure { err ->
                                            onError(err.localizedMessage ?: "Could not trim video.")
                                        }
                                    }
                                } else {
                                    onConfirm(currentUri, viewOnce, caption.trim())
                                }
                            },
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            if (isTrimmingVideo) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(22.dp),
                                    strokeWidth = 2.4.dp,
                                    color = MaterialTheme.colorScheme.onPrimary,
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Filled.ArrowUpward,
                                    contentDescription = "Send media",
                                    tint = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.size(24.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private enum class RightComposerAction {
    MIC,
    STOP_RECORDING,
    SEND,
    SAVE_EDIT,
}

/**
 * Right-hand Bitchat circular disc: shows Mic when the text field is empty,
 * Stop while recording a voice note, and morphs into the upward Send arrow
 * (or Check when editing) as soon as text is entered.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ComposerMicOrSendButton(
    hasText: Boolean,
    canSendText: Boolean,
    canRecordVoice: Boolean,
    isEditing: Boolean,
    voiceState: VoiceRecorderState,
    onSendText: () -> Unit,
    onPermissionDenied: (String) -> Unit,
    onLongClickSend: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    val gestureScope = rememberCoroutineScope()
    val cancelThresholdPx = with(density) { 112.dp.toPx() }
    var dragOffsetPx by remember { mutableFloatStateOf(0f) }
    var dragOffsetYPx by remember { mutableFloatStateOf(0f) }
    var holdHintTrigger by remember { mutableIntStateOf(0) }
    var showHoldHint by remember { mutableStateOf(false) }
    val tapBounceScale = remember { Animatable(1f) }

    LaunchedEffect(holdHintTrigger) {
        if (holdHintTrigger > 0) {
            showHoldHint = true
            tapBounceScale.snapTo(1.24f)
            tapBounceScale.animateTo(
                targetValue = 1f,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioLowBouncy,
                    stiffness = Spring.StiffnessMediumLow,
                ),
            )
            delay(2_000L)
            showHoldHint = false
        }
    }

    val audioPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            holdHintTrigger += 1
        } else {
            onPermissionDenied("Microphone permission is required for voice notes.")
        }
    }

    val action = when {
        isEditing -> RightComposerAction.SAVE_EDIT
        voiceState.isRecording && !voiceState.isHoldGesture -> RightComposerAction.STOP_RECORDING
        hasText && !voiceState.isRecording -> RightComposerAction.SEND
        else -> RightComposerAction.MIC
    }

    val enabled = when (action) {
        RightComposerAction.SAVE_EDIT, RightComposerAction.SEND -> canSendText
        RightComposerAction.STOP_RECORDING -> true
        RightComposerAction.MIC -> canRecordVoice && (voiceState.phase == VoiceRecorderPhase.IDLE || voiceState.isHoldGesture)
    }

    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val targetScale = when {
        voiceState.isHoldGesture && voiceState.isRecording ->
            1.28f - (voiceState.slideCancelProgress * 0.24f)
        isPressed && enabled -> 0.90f
        else -> 1f
    }
    val scale by animateFloatAsState(
        targetValue = targetScale,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioLowBouncy,
            stiffness = Spring.StiffnessMediumLow,
        ),
        label = "composerRightActionScale",
    )
    val animatedTranslationX by animateFloatAsState(
        targetValue = dragOffsetPx,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioLowBouncy,
            stiffness = Spring.StiffnessMedium,
        ),
        label = "composerMicSlideX",
    )
    val animatedTranslationY by animateFloatAsState(
        targetValue = dragOffsetYPx,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioLowBouncy,
            stiffness = Spring.StiffnessMedium,
        ),
        label = "composerMicSlideY",
    )

    val clearCancelRed = Color(0xFFE53935)
    val isCancelingHold = voiceState.isHoldGesture && voiceState.isRecording && voiceState.slideCancelProgress >= 0.35f
    val targetContainerColor = when {
        isCancelingHold -> clearCancelRed
        voiceState.isHoldGesture && voiceState.isRecording -> MaterialTheme.colorScheme.primary
        action == RightComposerAction.STOP_RECORDING -> clearCancelRed
        action == RightComposerAction.SEND || action == RightComposerAction.SAVE_EDIT -> if (enabled) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.78f)
        }
        else -> if (enabled) {
            MaterialTheme.colorScheme.surfaceContainerHigh
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.52f)
        }
    }
    val containerColor by animateColorAsState(
        targetValue = targetContainerColor,
        animationSpec = InChatMotion.effects(140),
        label = "composerMicContainerColor",
    )

    val targetIconTint = when {
        isCancelingHold -> Color.White
        voiceState.isHoldGesture && voiceState.isRecording -> MaterialTheme.colorScheme.onPrimary
        action == RightComposerAction.STOP_RECORDING -> Color.White
        action == RightComposerAction.SEND || action == RightComposerAction.SAVE_EDIT -> if (enabled) {
            MaterialTheme.colorScheme.onPrimary
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
        }
        else -> if (enabled) {
            MaterialTheme.colorScheme.onSurface
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
        }
    }
    val iconTint by animateColorAsState(
        targetValue = targetIconTint,
        animationSpec = InChatMotion.effects(140),
        label = "composerMicIconTint",
    )

    val useMicHoldGesture =
        (action == RightComposerAction.MIC && enabled) ||
            (voiceState.isRecording && voiceState.isHoldGesture)

    val micTouchModifier = if (useMicHoldGesture) {
        Modifier.pointerInput(useMicHoldGesture, cancelThresholdPx) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val hasPerm = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.RECORD_AUDIO,
                ) == PackageManager.PERMISSION_GRANTED

                if (!hasPerm) {
                    var released = false
                    while (!released) {
                        val event = awaitPointerEvent()
                        if (event.changes.all { !it.pressed }) released = true
                    }
                    audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                    return@awaitEachGesture
                }

                var holdStarted = false
                var crossedCancel = false
                var crossedLock = false
                val lockThresholdPx = cancelThresholdPx * 0.65f
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                val holdJob = gestureScope.launch {
                    delay(170L)
                    holdStarted = true
                    showHoldHint = false
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    voiceState.startRecording(holdGesture = true, locked = false)
                }

                while (true) {
                    val event = awaitPointerEvent()
                    val change = event.changes.firstOrNull { it.id == down.id } ?: event.changes.firstOrNull()
                    if (change == null || !change.pressed) {
                        break
                    }
                    val totalDx = change.position.x - down.position.x
                    val totalDy = change.position.y - down.position.y
                    if (!holdStarted && (totalDx < -18f || totalDy < -18f)) {
                        holdJob.cancel()
                        holdStarted = true
                        showHoldHint = false
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        voiceState.startRecording(holdGesture = true, locked = false)
                    }
                    if (holdStarted) {
                        change.consume()
                        if (totalDy <= -lockThresholdPx && totalDx > -30f) {
                            if (!crossedLock) {
                                crossedLock = true
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                voiceState.lockRecording()
                            }
                            dragOffsetPx = 0f
                            dragOffsetYPx = 0f
                            break
                        }
                        val clamped = totalDx.coerceIn(-cancelThresholdPx * 1.15f, 0f)
                        dragOffsetPx = clamped
                        dragOffsetYPx = if (totalDx > -30f) {
                            totalDy.coerceIn(-lockThresholdPx * 0.45f, 0f)
                        } else {
                            0f
                        }
                        val progress = (-clamped / cancelThresholdPx).coerceIn(0f, 1f)
                        voiceState.slideCancelOffsetPx = clamped
                        voiceState.slideCancelProgress = progress
                        voiceState.slideLockProgress = (-totalDy / lockThresholdPx).coerceIn(0f, 1f)
                        if (progress >= 0.85f && !crossedCancel) {
                            crossedCancel = true
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        } else if (progress < 0.85f) {
                            crossedCancel = false
                        }
                    }
                }

                holdJob.cancel()
                val shouldCancel = voiceState.slideCancelProgress >= 0.85f
                val alreadyLocked = voiceState.isLocked
                dragOffsetPx = 0f
                dragOffsetYPx = 0f

                if (alreadyLocked) {
                    Unit
                } else if (!holdStarted) {
                    // WhatsApp-style quick tap: bounce + floating hold-to-record tooltip instead of snackbar or accidental lock
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    holdHintTrigger += 1
                } else if (shouldCancel) {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    voiceState.cancelOrDiscard()
                } else {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    if (!voiceState.stopAndSend()) {
                        holdHintTrigger += 1
                    }
                }
            }
        }
    } else {
        Modifier.combinedClickable(
            interactionSource = interactionSource,
            indication = null,
            enabled = enabled,
            onClick = {
                when (action) {
                    RightComposerAction.SEND, RightComposerAction.SAVE_EDIT -> onSendText()
                    RightComposerAction.STOP_RECORDING -> voiceState.stopToPreview()
                    RightComposerAction.MIC -> Unit
                }
            },
            onLongClick = if (action == RightComposerAction.SEND && onLongClickSend != null) {
                {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    onLongClickSend()
                }
            } else {
                null
            },
        )
    }

    Box(contentAlignment = Alignment.Center) {
        if (showHoldHint && !voiceState.isRecording) {
            val hintOffsetPx = with(density) { (-54).dp.roundToPx() }
            var tooltipVisible by remember(holdHintTrigger) { mutableStateOf(false) }
            LaunchedEffect(holdHintTrigger) {
                tooltipVisible = true
            }
            Popup(
                alignment = Alignment.TopEnd,
                offset = IntOffset(0, hintOffsetPx),
                properties = PopupProperties(
                    focusable = false,
                    clippingEnabled = false,
                ),
            ) {
                AnimatedVisibility(
                    visible = tooltipVisible,
                    enter = fadeIn(InChatMotion.effects(140)) +
                        scaleIn(
                            initialScale = 0.72f,
                            animationSpec = spring(
                                dampingRatio = Spring.DampingRatioLowBouncy,
                                stiffness = Spring.StiffnessMedium,
                            ),
                        ),
                    exit = fadeOut(InChatMotion.effects(120)) + scaleOut(targetScale = 0.86f),
                ) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.inverseSurface,
                        contentColor = MaterialTheme.colorScheme.inverseOnSurface,
                        shadowElevation = 6.dp,
                    ) {
                        Text(
                            text = "Hold to record, release to send",
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
            }
        }

        val showLockCue =
            voiceState.isRecording &&
                voiceState.isHoldGesture &&
                !voiceState.isLocked &&
                voiceState.slideCancelProgress < 0.25f

        if (showLockCue) {
            val lockProgress = voiceState.slideLockProgress.coerceIn(0f, 1f)
            val popupYOffsetPx = with(density) { (-74).dp.roundToPx() - (lockProgress * 12.dp.toPx()).toInt() }
            Popup(
                alignment = Alignment.TopCenter,
                offset = IntOffset(0, popupYOffsetPx),
                properties = PopupProperties(
                    focusable = false,
                    clippingEnabled = false,
                ),
            ) {
                Surface(
                    shape = RoundedCornerShape(50),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    border = BorderStroke(
                        width = 1.dp,
                        color = if (lockProgress >= 0.6f) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)
                        },
                    ),
                    shadowElevation = 6.dp,
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Lock,
                            contentDescription = "Slide up to lock recording",
                            tint = if (lockProgress >= 0.6f) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                            modifier = Modifier.size(16.dp),
                        )
                        Icon(
                            imageVector = Icons.Filled.KeyboardArrowUp,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(
                                alpha = (0.85f - lockProgress * 0.4f).coerceIn(0.35f, 0.85f),
                            ),
                            modifier = Modifier.size(15.dp),
                        )
                    }
                }
            }
        }

        Surface(
            modifier = Modifier
                .size(52.dp)
                .graphicsLayer {
                    val combinedScale = scale * tapBounceScale.value
                    scaleX = combinedScale
                    scaleY = combinedScale
                    translationX = animatedTranslationX
                    translationY = animatedTranslationY
                }
                .then(micTouchModifier),
            shape = CircleShape,
            color = containerColor,
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(1.dp),
                contentAlignment = Alignment.Center,
            ) {
                AnimatedContent(
                    targetState = action,
                    transitionSpec = {
                        (fadeIn(animationSpec = InChatMotion.effects(140)) +
                            scaleIn(initialScale = 0.78f, animationSpec = InChatMotion.contentSpring()))
                            .togetherWith(
                                fadeOut(animationSpec = InChatMotion.effects(100)) +
                                    scaleOut(targetScale = 0.78f, animationSpec = InChatMotion.contentSpring())
                            )
                    },
                    label = "composerMicSendMorph",
                ) { targetAction ->
                    val icon = when (targetAction) {
                        RightComposerAction.SAVE_EDIT -> Icons.Default.Check
                        RightComposerAction.SEND -> Icons.Filled.ArrowUpward
                        RightComposerAction.STOP_RECORDING -> Icons.Filled.Stop
                        RightComposerAction.MIC -> Icons.Outlined.Mic
                    }
                    val description = when (targetAction) {
                        RightComposerAction.SAVE_EDIT -> "Save edited message"
                        RightComposerAction.SEND -> "Send message"
                        RightComposerAction.STOP_RECORDING -> "Stop and preview voice note"
                        RightComposerAction.MIC -> "Record voice note"
                    }
                    Icon(
                        imageVector = icon,
                        contentDescription = description,
                        modifier = Modifier.size(if (targetAction == RightComposerAction.MIC) 22.dp else 20.dp),
                        tint = iconTint,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ExpressiveConnectedMediaButton(
    icon: ImageVector,
    contentDescription: String,
    enabled: Boolean,
    isLeading: Boolean,
    isTrailing: Boolean = !isLeading,
    iconRotationDegrees: Float = 0f,
    onClick: () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val innerCorner by animateDpAsState(
        targetValue = if (isPressed && enabled) 12.dp else 4.dp,
        animationSpec = InChatMotion.pressSpring(),
        label = "composerMediaInnerCorner",
    )
    val shape = RoundedCornerShape(
        topStart = if (isLeading) 18.dp else innerCorner,
        bottomStart = if (isLeading) 18.dp else innerCorner,
        topEnd = if (isTrailing) 18.dp else innerCorner,
        bottomEnd = if (isTrailing) 18.dp else innerCorner,
    )

    Surface(
        modifier = Modifier
            .size(width = 38.dp, height = 36.dp)
            .clip(shape)
            .clickable(
                interactionSource = interactionSource,
                indication = androidx.compose.material3.ripple(),
                enabled = enabled,
                onClick = onClick,
            ),
        shape = shape,
        color = if (enabled) {
            MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)
        } else {
            MaterialTheme.colorScheme.onSurface.copy(alpha = 0.04f)
        },
        shadowElevation = 0.dp,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                modifier = Modifier
                    .size(20.dp)
                    .graphicsLayer { rotationZ = iconRotationDegrees },
                tint = if (enabled) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                },
            )
        }
    }
}

@Composable
private fun AttachmentSheetTile(
    icon: ImageVector,
    label: String,
    subtitle: String,
    containerColor: Color,
    iconTint: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.65f),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(CircleShape)
                    .background(containerColor),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = iconTint,
                    modifier = Modifier.size(21.dp),
                )
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontWeight = FontWeight.SemiBold,
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
    }
}
