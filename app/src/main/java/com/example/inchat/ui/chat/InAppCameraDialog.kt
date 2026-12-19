package com.example.inchat.ui.chat

import android.Manifest
import android.annotation.SuppressLint
import android.content.pm.PackageManager
import android.graphics.SurfaceTexture
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.net.Uri
import android.view.Surface as AndroidSurface
import android.view.TextureView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.FallbackStrategy
import androidx.camera.video.FileOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FlashAuto
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.GridOff
import androidx.compose.material.icons.filled.GridOn
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Cameraswitch
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.Crop
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.Observer
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil.compose.AsyncImage
import com.example.inchat.ui.theme.GoogleSansFlex
import com.example.inchat.ui.theme.InChatMotion
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt
import kotlin.time.Duration.Companion.milliseconds

private enum class CameraCaptureMode {
    PHOTO,
    VIDEO,
}

private enum class CameraFlashSetting {
    OFF,
    AUTO,
    ON,
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@SuppressLint("MissingPermission")
@Composable
internal fun InAppCameraDialog(
    onDismiss: () -> Unit,
    onSnapConfirmed: (Uri, Boolean, String) -> Unit,
    onError: (String) -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current

    var captureMode by remember { mutableStateOf(CameraCaptureMode.PHOTO) }
    var lensFacing by remember { mutableIntStateOf(CameraSelector.LENS_FACING_BACK) }
    var flashSetting by remember { mutableStateOf(CameraFlashSetting.OFF) }
    var showGrid by remember { mutableStateOf(false) }

    var capturedFile by remember { mutableStateOf<File?>(null) }
    var capturedIsVideo by remember { mutableStateOf(false) }
    var isCapturing by remember { mutableStateOf(false) }
    var viewOnce by remember { mutableStateOf(false) }
    var caption by remember { mutableStateOf("") }
    var showCropOverlay by remember { mutableStateOf(false) }
    var timerSeconds by remember { mutableIntStateOf(0) }
    var timerCountdown by remember { mutableIntStateOf(0) }

    var boundCamera by remember { mutableStateOf<Camera?>(null) }
    var zoomRatio by remember { mutableFloatStateOf(1f) }
    var minZoomRatio by remember { mutableFloatStateOf(1f) }
    var maxZoomRatio by remember { mutableFloatStateOf(4f) }
    var hasFlashUnit by remember { mutableStateOf(false) }

    var focusPoint by remember { mutableStateOf<Offset?>(null) }
    var shutterFlashAlpha by remember { mutableFloatStateOf(0f) }

    var activeRecording by remember { mutableStateOf<Recording?>(null) }
    var isRecordingVideo by remember { mutableStateOf(false) }
    var isRecordingPaused by remember { mutableStateOf(false) }
    var recordingElapsedMs by remember { mutableLongStateOf(0L) }
    var flipSwitchCount by remember { mutableIntStateOf(0) }
    var dialogDismissed by remember { mutableStateOf(false) }
    var videoTrimStartMs by remember { mutableLongStateOf(0L) }
    var videoTrimEndMs by remember { mutableLongStateOf(0L) }
    var videoTotalDurationMs by remember { mutableLongStateOf(0L) }
    var isTrimmingVideo by remember { mutableStateOf(false) }
    var showVideoTrimmer by remember { mutableStateOf(true) }
    val cameraScope = rememberCoroutineScope()

    val audioPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) {
        captureMode = CameraCaptureMode.VIDEO
    }

    val previewView = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
    }
    val photoResolutionSelector = remember {
        ResolutionSelector.Builder()
            .setAspectRatioStrategy(AspectRatioStrategy.RATIO_16_9_FALLBACK_AUTO_STRATEGY)
            .build()
    }
    val videoResolutionSelector = remember {
        ResolutionSelector.Builder()
            .setAspectRatioStrategy(AspectRatioStrategy.RATIO_16_9_FALLBACK_AUTO_STRATEGY)
            .build()
    }
    val imageCapture = remember {
        ImageCapture.Builder()
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
            .setResolutionSelector(photoResolutionSelector)
            .build()
    }
    val videoCapture = remember {
        val recorder = Recorder.Builder()
            .setQualitySelector(
                QualitySelector.from(
                    Quality.HD,
                    FallbackStrategy.lowerQualityOrHigherThan(Quality.SD),
                )
            )
            .setTargetVideoEncodingBitRate(2_600_000)
            .build()
        VideoCapture.withOutput(recorder)
    }

    LaunchedEffect(focusPoint) {
        if (focusPoint != null) {
            delay(1100.milliseconds)
            focusPoint = null
        }
    }

    LaunchedEffect(shutterFlashAlpha) {
        if (shutterFlashAlpha > 0f) {
            delay(90.milliseconds)
            shutterFlashAlpha = 0f
        }
    }

    fun takePhotoNow() {
        isCapturing = true
        shutterFlashAlpha = 0.45f
        val snapDir = File(context.cacheDir, "camera_snaps").apply { mkdirs() }
        val outFile = File(snapDir, "snap_${System.currentTimeMillis()}.jpg")
        val outputOptions = ImageCapture.OutputFileOptions.Builder(outFile).build()
        imageCapture.takePicture(
            outputOptions,
            ContextCompat.getMainExecutor(context),
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                    isCapturing = false
                    capturedIsVideo = false
                    capturedFile = outFile
                }

                override fun onError(exception: ImageCaptureException) {
                    isCapturing = false
                    outFile.delete()
                    onError(exception.localizedMessage ?: "Capture failed.")
                }
            },
        )
    }

    LaunchedEffect(timerCountdown) {
        if (timerCountdown > 0) {
            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            delay(1000.milliseconds)
            if (timerCountdown == 1) {
                timerCountdown = 0
                takePhotoNow()
            } else if (timerCountdown > 1) {
                timerCountdown -= 1
            }
        }
    }

    LaunchedEffect(isRecordingVideo, isRecordingPaused) {
        if (isRecordingVideo && !isRecordingPaused) {
            val baseElapsed = recordingElapsedMs
            val start = System.currentTimeMillis()
            while (isRecordingVideo && !isRecordingPaused) {
                recordingElapsedMs = baseElapsed + (System.currentTimeMillis() - start)
                if (recordingElapsedMs >= 60_000L) {
                    activeRecording?.stop()
                    break
                }
                delay(100.milliseconds)
            }
        } else if (!isRecordingVideo) {
            recordingElapsedMs = 0L
            isRecordingPaused = false
        }
    }

    LaunchedEffect(flashSetting, lensFacing, captureMode, boundCamera) {
        val cam = boundCamera
        if (captureMode == CameraCaptureMode.PHOTO) {
            imageCapture.flashMode = if (lensFacing == CameraSelector.LENS_FACING_BACK && hasFlashUnit) {
                when (flashSetting) {
                    CameraFlashSetting.OFF -> ImageCapture.FLASH_MODE_OFF
                    CameraFlashSetting.AUTO -> ImageCapture.FLASH_MODE_AUTO
                    CameraFlashSetting.ON -> ImageCapture.FLASH_MODE_ON
                }
            } else {
                ImageCapture.FLASH_MODE_OFF
            }
            if (cam != null && hasFlashUnit) {
                runCatching { cam.cameraControl.enableTorch(false) }
            }
        } else if (cam != null && hasFlashUnit && lensFacing == CameraSelector.LENS_FACING_BACK) {
            runCatching {
                cam.cameraControl.enableTorch(flashSetting == CameraFlashSetting.ON)
            }
        }
    }

    DisposableEffect(boundCamera, lifecycleOwner) {
        val cam = boundCamera
        val observer = Observer<androidx.camera.core.ZoomState> { state ->
            zoomRatio = state.zoomRatio
            minZoomRatio = state.minZoomRatio
            maxZoomRatio = state.maxZoomRatio.coerceAtMost(8f)
        }
        cam?.cameraInfo?.zoomState?.observe(lifecycleOwner, observer)
        onDispose {
            cam?.cameraInfo?.zoomState?.removeObserver(observer)
        }
    }

    DisposableEffect(lensFacing, captureMode, capturedFile) {
        var disposed = false
        var provider: ProcessCameraProvider? = null
        if (capturedFile == null) {
            val future = ProcessCameraProvider.getInstance(context)
            future.addListener({
                runCatching {
                    val cameraProvider = future.get()
                    if (disposed) {
                        cameraProvider.unbindAll()
                        return@addListener
                    }
                    provider = cameraProvider
                    val previewSelector = if (captureMode == CameraCaptureMode.PHOTO) {
                        photoResolutionSelector
                    } else {
                        videoResolutionSelector
                    }
                    val preview = Preview.Builder()
                        .setResolutionSelector(previewSelector)
                        .build()
                        .also {
                            it.surfaceProvider = previewView.surfaceProvider
                        }
                    val selector = CameraSelector.Builder()
                        .requireLensFacing(lensFacing)
                        .build()
                    cameraProvider.unbindAll()
                    val useCase = if (captureMode == CameraCaptureMode.PHOTO) {
                        imageCapture
                    } else {
                        videoCapture
                    }
                    val camera = cameraProvider.bindToLifecycle(
                        lifecycleOwner,
                        selector,
                        preview,
                        useCase,
                    )
                    boundCamera = camera
                    hasFlashUnit = camera.cameraInfo.hasFlashUnit()
                }.onFailure { error ->
                    onError(error.localizedMessage ?: "Could not start camera preview.")
                    onDismiss()
                }
            }, ContextCompat.getMainExecutor(context))
        }
        onDispose {
            disposed = true
            timerCountdown = 0
            runCatching { activeRecording?.stop() }
            activeRecording = null
            isRecordingVideo = false
            boundCamera = null
            runCatching { provider?.unbindAll() }
        }
    }

    Dialog(
        onDismissRequest = {
            dialogDismissed = true
            timerCountdown = 0
            runCatching { activeRecording?.stop() }
            capturedFile?.delete()
            onDismiss()
        },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xFF0A0B0E)),
        ) {
            val snapped = capturedFile
            if (snapped == null) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .statusBarsPadding()
                        .navigationBarsPadding(),
                ) {
                    // Rounded M3 Expressive viewfinder viewport
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 6.dp)
                            .clip(RoundedCornerShape(28.dp))
                            .background(Color.Black)
                            .pointerInput(boundCamera) {
                                detectTransformGestures { _, _, zoom, _ ->
                                    val cam = boundCamera ?: return@detectTransformGestures
                                    val nextZoom = (zoomRatio * zoom).coerceIn(minZoomRatio, maxZoomRatio)
                                    cam.cameraControl.setZoomRatio(nextZoom)
                                }
                            }
                            .pointerInput(boundCamera) {
                                detectTapGestures { offset ->
                                    val cam = boundCamera ?: return@detectTapGestures
                                    focusPoint = offset
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    val point = previewView.meteringPointFactory.createPoint(offset.x, offset.y)
                                    val action = FocusMeteringAction.Builder(
                                        point,
                                        FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE,
                                    ).setAutoCancelDuration(3, TimeUnit.SECONDS).build()
                                    runCatching { cam.cameraControl.startFocusAndMetering(action) }
                                }
                            },
                    ) {
                        AndroidView(
                            factory = { previewView },
                            modifier = Modifier.fillMaxSize(),
                        )

                        if (showGrid) {
                            CameraGridOverlay(
                                modifier = Modifier.fillMaxSize(),
                            )
                        }

                        // Subtle top gradient for legibility
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(88.dp)
                                .align(Alignment.TopCenter)
                                .background(
                                    Brush.verticalGradient(
                                        colors = listOf(
                                            Color.Black.copy(alpha = 0.48f),
                                            Color.Transparent,
                                        ),
                                    ),
                                ),
                        )

                        // Focus ring indicator
                        val currentFocus = focusPoint
                        androidx.compose.animation.AnimatedVisibility(
                            visible = currentFocus != null,
                            enter = fadeIn() + scaleIn(initialScale = 1.3f),
                            exit = fadeOut() + scaleOut(targetScale = 0.85f),
                        ) {
                            if (currentFocus != null) {
                                val ringHalfPx = with(density) { 26.dp.toPx() }
                                Box(
                                    modifier = Modifier
                                        .offset {
                                            IntOffset(
                                                (currentFocus.x - ringHalfPx).roundToInt(),
                                                (currentFocus.y - ringHalfPx).roundToInt(),
                                            )
                                        }
                                        .size(52.dp)
                                        .border(1.8.dp, MaterialTheme.colorScheme.primary, CircleShape),
                                )
                            }
                        }

                        // Top bar inside viewfinder: Close & tonal control capsule
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .align(Alignment.TopCenter)
                                .padding(horizontal = 14.dp, vertical = 14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            FilledTonalIconButton(
                                enabled = !isRecordingVideo,
                                onClick = {
                                    dialogDismissed = true
                                    timerCountdown = 0
                                    onDismiss()
                                },
                                shapes = IconButtonDefaults.shapes(),
                                modifier = Modifier.size(42.dp),
                                colors = IconButtonDefaults.filledTonalIconButtonColors(
                                    containerColor = Color.Black.copy(alpha = 0.48f),
                                    contentColor = Color.White,
                                ),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Close,
                                    contentDescription = "Close camera",
                                    modifier = Modifier.size(20.dp),
                                )
                            }

                            AnimatedVisibility(
                                visible = isRecordingVideo,
                                enter = fadeIn() + scaleIn(initialScale = 0.88f),
                                exit = fadeOut() + scaleOut(targetScale = 0.88f),
                            ) {
                                Surface(
                                    shape = CircleShape,
                                    color = Color(0xFFDC2626).copy(alpha = 0.92f),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(7.dp)
                                                .background(Color.White, CircleShape),
                                        )
                                        Text(
                                            text = "${formatCameraDuration(recordingElapsedMs)} / 1:00",
                                            fontFamily = GoogleSansFlex,
                                            color = Color.White,
                                            fontSize = 12.5.sp,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                    }
                                }
                            }

                            Surface(
                                shape = CircleShape,
                                color = Color.Black.copy(alpha = 0.48f),
                                border = BorderStroke(0.8.dp, Color.White.copy(alpha = 0.16f)),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    if (captureMode == CameraCaptureMode.PHOTO) {
                                        Row(
                                            modifier = Modifier
                                                .clip(CircleShape)
                                                .clickable(enabled = !isCapturing && timerCountdown == 0) {
                                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                    timerSeconds = when (timerSeconds) {
                                                        0 -> 3
                                                        3 -> 10
                                                        else -> 0
                                                    }
                                                }
                                                .padding(horizontal = 8.dp, vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Outlined.Timer,
                                                contentDescription = "Self-timer",
                                                tint = if (timerSeconds > 0) MaterialTheme.colorScheme.primary else Color.White,
                                                modifier = Modifier.size(19.dp),
                                            )
                                            if (timerSeconds > 0) {
                                                Text(
                                                    text = "${timerSeconds}s",
                                                    fontFamily = GoogleSansFlex,
                                                    color = MaterialTheme.colorScheme.primary,
                                                    fontSize = 11.sp,
                                                    fontWeight = FontWeight.Bold,
                                                )
                                            }
                                        }
                                    }

                                    IconButton(
                                        onClick = {
                                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            showGrid = !showGrid
                                        },
                                        modifier = Modifier.size(38.dp),
                                    ) {
                                        Icon(
                                            imageVector = if (showGrid) Icons.Filled.GridOn else Icons.Filled.GridOff,
                                            contentDescription = "Toggle grid",
                                            tint = if (showGrid) MaterialTheme.colorScheme.primary else Color.White,
                                            modifier = Modifier.size(19.dp),
                                        )
                                    }

                                    if (lensFacing == CameraSelector.LENS_FACING_BACK && hasFlashUnit) {
                                        IconButton(
                                            onClick = {
                                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                flashSetting = when (flashSetting) {
                                                    CameraFlashSetting.OFF -> CameraFlashSetting.AUTO
                                                    CameraFlashSetting.AUTO -> CameraFlashSetting.ON
                                                    CameraFlashSetting.ON -> CameraFlashSetting.OFF
                                                }
                                            },
                                            modifier = Modifier.size(38.dp),
                                        ) {
                                            Icon(
                                                imageVector = when (flashSetting) {
                                                    CameraFlashSetting.OFF -> Icons.Filled.FlashOff
                                                    CameraFlashSetting.AUTO -> Icons.Filled.FlashAuto
                                                    CameraFlashSetting.ON -> Icons.Filled.FlashOn
                                                },
                                                contentDescription = "Cycle flash mode",
                                                tint = if (flashSetting == CameraFlashSetting.OFF) {
                                                    Color.White
                                                } else {
                                                    MaterialTheme.colorScheme.primary
                                                },
                                                modifier = Modifier.size(19.dp),
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // Zoom presets pill at bottom of viewfinder
                        if (maxZoomRatio > 1.2f && !isRecordingVideo) {
                            Surface(
                                shape = CircleShape,
                                color = Color.Black.copy(alpha = 0.52f),
                                border = BorderStroke(0.8.dp, Color.White.copy(alpha = 0.14f)),
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .padding(bottom = 14.dp),
                            ) {
                                Row(
                                    modifier = Modifier.padding(4.dp),
                                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    val presets = buildList {
                                        if (minZoomRatio <= 0.7f) add(minZoomRatio)
                                        add(1f)
                                        if (maxZoomRatio >= 2f) add(2f)
                                    }
                                    presets.forEach { target ->
                                        val isActive = kotlin.math.abs(zoomRatio - target) < 0.2f
                                        val label = if (isActive && kotlin.math.abs(zoomRatio - target) >= 0.08f) {
                                            String.format(Locale.US, "%.1fx", zoomRatio)
                                        } else if (target < 1f) {
                                            String.format(Locale.US, "%.1fx", target)
                                        } else {
                                            "${target.roundToInt()}x"
                                        }
                                        val pillColor by animateColorAsState(
                                            targetValue = if (isActive) {
                                                MaterialTheme.colorScheme.primaryContainer
                                            } else {
                                                Color.Transparent
                                            },
                                            animationSpec = InChatMotion.effects(),
                                            label = "zoom_preset_bg",
                                        )
                                        Surface(
                                            shape = CircleShape,
                                            color = pillColor,
                                            modifier = Modifier
                                                .clip(CircleShape)
                                                .clickable {
                                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                    boundCamera?.cameraControl?.setZoomRatio(target)
                                                },
                                        ) {
                                            Text(
                                                text = label,
                                                fontFamily = GoogleSansFlex,
                                                color = if (isActive) {
                                                    MaterialTheme.colorScheme.onPrimaryContainer
                                                } else {
                                                    Color.White
                                                },
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // Self-timer countdown number in center
                        if (timerCountdown > 0) {
                            Surface(
                                shape = CircleShape,
                                color = Color.Black.copy(alpha = 0.56f),
                                border = BorderStroke(1.5.dp, Color.White.copy(alpha = 0.35f)),
                                modifier = Modifier
                                    .size(96.dp)
                                    .align(Alignment.Center),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        text = timerCountdown.toString(),
                                        fontFamily = GoogleSansFlex,
                                        color = Color.White,
                                        fontSize = 44.sp,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                            }
                        }

                        // Subtle shutter flash feedback
                        if (shutterFlashAlpha > 0f) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(Color.White.copy(alpha = shutterFlashAlpha)),
                            )
                        }
                    }

                    // Bottom expressive control dock
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 10.dp, bottom = 18.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        // M3 Expressive segmented Photo / Video mode pill
                        Surface(
                            shape = CircleShape,
                            color = Color(0xFF1A1C21),
                            border = BorderStroke(0.8.dp, Color.White.copy(alpha = 0.1f)),
                        ) {
                            Row(
                                modifier = Modifier.padding(4.dp),
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                CameraModeChip(
                                    label = "Photo",
                                    icon = Icons.Outlined.PhotoCamera,
                                    selected = captureMode == CameraCaptureMode.PHOTO,
                                    enabled = !isRecordingVideo && !isCapturing && timerCountdown == 0,
                                    onClick = {
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        captureMode = CameraCaptureMode.PHOTO
                                    },
                                )
                                CameraModeChip(
                                    label = "Video",
                                    icon = Icons.Outlined.Videocam,
                                    selected = captureMode == CameraCaptureMode.VIDEO,
                                    enabled = !isRecordingVideo && !isCapturing && timerCountdown == 0,
                                    onClick = {
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        val hasAudioPerm = ContextCompat.checkSelfPermission(
                                            context,
                                            Manifest.permission.RECORD_AUDIO,
                                        ) == PackageManager.PERMISSION_GRANTED
                                        if (hasAudioPerm) {
                                            captureMode = CameraCaptureMode.VIDEO
                                        } else {
                                            audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                        }
                                    },
                                )
                            }
                        }

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 28.dp),
                        ) {
                            val shutterScale by animateFloatAsState(
                                targetValue = if (isRecordingVideo) 1.08f else 1f,
                                animationSpec = spring(
                                    dampingRatio = Spring.DampingRatioMediumBouncy,
                                    stiffness = Spring.StiffnessMedium,
                                ),
                                label = "shutterScale",
                            )
                            val innerSize by animateDpAsState(
                                targetValue = when {
                                    isRecordingVideo -> 28.dp
                                    isCapturing -> 50.dp
                                    else -> 58.dp
                                },
                                animationSpec = InChatMotion.pressSpring(),
                                label = "shutterInnerSize",
                            )
                            val innerCornerRadius by animateDpAsState(
                                targetValue = if (isRecordingVideo) 8.dp else 29.dp,
                                animationSpec = InChatMotion.pressSpring(),
                                label = "shutterInnerCorner",
                            )
                            val innerColor by animateColorAsState(
                                targetValue = when {
                                    isCapturing -> Color.White.copy(alpha = 0.55f)
                                    captureMode == CameraCaptureMode.VIDEO -> Color(0xFFEF4444)
                                    else -> Color.White
                                },
                                animationSpec = InChatMotion.effects(),
                                label = "shutterInnerColor",
                            )
                            val recordingProgress = if (isRecordingVideo) {
                                (recordingElapsedMs / 60_000f).coerceIn(0f, 1f)
                            } else {
                                0f
                            }

                            // Left slot: Pause/Resume when recording video
                            if (captureMode == CameraCaptureMode.VIDEO && isRecordingVideo) {
                                FilledTonalIconButton(
                                    onClick = {
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        if (isRecordingPaused) {
                                            runCatching { activeRecording?.resume() }
                                            isRecordingPaused = false
                                        } else {
                                            runCatching { activeRecording?.pause() }
                                            isRecordingPaused = true
                                        }
                                    },
                                    shapes = IconButtonDefaults.shapes(),
                                    modifier = Modifier
                                        .size(48.dp)
                                        .align(Alignment.CenterStart),
                                    colors = IconButtonDefaults.filledTonalIconButtonColors(
                                        containerColor = Color(0xFF1F2228),
                                        contentColor = Color.White,
                                    ),
                                ) {
                                    Icon(
                                        imageVector = if (isRecordingPaused) Icons.Filled.PlayArrow else Icons.Filled.Pause,
                                        contentDescription = if (isRecordingPaused) "Resume recording" else "Pause recording",
                                        modifier = Modifier.size(22.dp),
                                    )
                                }
                            }

                            // Morphing Shutter / Video Record button with progress arc
                            Box(
                                modifier = Modifier
                                    .size(76.dp)
                                    .graphicsLayer {
                                        scaleX = shutterScale
                                        scaleY = shutterScale
                                    }
                                    .align(Alignment.Center)
                                    .clip(CircleShape)
                                    .clickable(enabled = !isCapturing) {
                                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                        if (captureMode == CameraCaptureMode.PHOTO) {
                                            if (timerCountdown > 0) {
                                                timerCountdown = 0
                                            } else if (timerSeconds > 0) {
                                                timerCountdown = timerSeconds
                                            } else {
                                                takePhotoNow()
                                            }
                                        } else {
                                            if (isRecordingVideo) {
                                                activeRecording?.stop()
                                            } else {
                                                val snapDir = File(context.cacheDir, "camera_snaps").apply { mkdirs() }
                                                val outFile = File(snapDir, "clip_${System.currentTimeMillis()}.mp4")
                                                val outputOptions = FileOutputOptions.Builder(outFile).build()
                                                val hasAudioPerm = ContextCompat.checkSelfPermission(
                                                    context,
                                                    Manifest.permission.RECORD_AUDIO,
                                                ) == PackageManager.PERMISSION_GRANTED
                                                val pending = videoCapture.output.prepareRecording(context, outputOptions)
                                                    .apply {
                                                        if (hasAudioPerm) withAudioEnabled()
                                                    }
                                                isRecordingVideo = true
                                                isRecordingPaused = false
                                                activeRecording = pending.start(ContextCompat.getMainExecutor(context)) { event ->
                                                    when (event) {
                                                        is VideoRecordEvent.Pause -> isRecordingPaused = true
                                                        is VideoRecordEvent.Resume -> isRecordingPaused = false
                                                        is VideoRecordEvent.Finalize -> {
                                                            isRecordingVideo = false
                                                            isRecordingPaused = false
                                                            activeRecording = null
                                                            if (dialogDismissed) {
                                                                outFile.delete()
                                                            } else if (!event.hasError() && outFile.exists() && outFile.length() > 0L) {
                                                                capturedIsVideo = true
                                                                capturedFile = outFile
                                                            } else {
                                                                outFile.delete()
                                                                onError("Could not save recorded video.")
                                                            }
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                Canvas(modifier = Modifier.fillMaxSize()) {
                                    val ringStroke = 3.5.dp.toPx()
                                    val baseRingColor = if (captureMode == CameraCaptureMode.VIDEO) {
                                        Color(0xFFEF4444).copy(alpha = if (isRecordingVideo) 0.35f else 0.9f)
                                    } else {
                                        Color.White
                                    }
                                    drawCircle(
                                        color = baseRingColor,
                                        radius = (size.minDimension - ringStroke) / 2f,
                                        style = Stroke(width = ringStroke),
                                    )
                                    if (isRecordingVideo && recordingProgress > 0f) {
                                        drawArc(
                                            color = Color(0xFFEF4444),
                                            startAngle = -90f,
                                            sweepAngle = 360f * recordingProgress,
                                            useCenter = false,
                                            style = Stroke(width = ringStroke, cap = StrokeCap.Round),
                                        )
                                    }
                                }

                                Box(
                                    modifier = Modifier
                                        .size(innerSize)
                                        .clip(RoundedCornerShape(innerCornerRadius))
                                        .background(innerColor),
                                )
                            }

                            // Flip front/back camera with spring rotation
                            val flipRotation by animateFloatAsState(
                                targetValue = flipSwitchCount * 180f,
                                animationSpec = InChatMotion.navigationSpring(),
                                label = "cameraFlipRotation",
                            )
                            FilledTonalIconButton(
                                enabled = !isRecordingVideo && !isCapturing && timerCountdown == 0,
                                onClick = {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    flipSwitchCount += 1
                                    lensFacing = if (lensFacing == CameraSelector.LENS_FACING_BACK) {
                                        CameraSelector.LENS_FACING_FRONT
                                    } else {
                                        CameraSelector.LENS_FACING_BACK
                                    }
                                },
                                shapes = IconButtonDefaults.shapes(),
                                modifier = Modifier
                                    .size(48.dp)
                                    .align(Alignment.CenterEnd),
                                colors = IconButtonDefaults.filledTonalIconButtonColors(
                                    containerColor = Color(0xFF1F2228),
                                    contentColor = Color.White,
                                ),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Cameraswitch,
                                    contentDescription = "Switch camera",
                                    modifier = Modifier
                                        .size(22.dp)
                                        .graphicsLayer { rotationY = flipRotation },
                                )
                            }
                        }
                    }
                }
            } else if (showCropOverlay && !capturedIsVideo) {
                PhotoCropOverlay(
                    sourceUri = Uri.fromFile(snapped),
                    onCancel = { showCropOverlay = false },
                    onCropped = { croppedUri ->
                        showCropOverlay = false
                        val croppedFile = croppedUri.path?.let(::File)
                        if (croppedFile != null && croppedFile.exists()) {
                            snapped.delete()
                            capturedFile = croppedFile
                        }
                    },
                    onError = onError,
                )
            } else {
                // Structured 3-zone M3 Expressive Post-Capture Studio
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .statusBarsPadding()
                        .navigationBarsPadding(),
                ) {
                    // 1. Top Action Bar: Retake on left, editor tools on right
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = Color(0xFF1A1C22),
                            border = BorderStroke(0.8.dp, Color.White.copy(alpha = 0.14f)),
                            modifier = Modifier
                                .clip(CircleShape)
                                .clickable(enabled = !isTrimmingVideo) {
                                    snapped.delete()
                                    capturedFile = null
                                    capturedIsVideo = false
                                    viewOnce = false
                                    caption = ""
                                },
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                    contentDescription = "Retake",
                                    tint = Color.White,
                                    modifier = Modifier.size(18.dp),
                                )
                                Text(
                                    text = "Retake",
                                    fontFamily = GoogleSansFlex,
                                    color = Color.White,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }

                        if (!capturedIsVideo) {
                            Surface(
                                shape = CircleShape,
                                color = Color(0xFF1A1C22),
                                border = BorderStroke(0.8.dp, Color.White.copy(alpha = 0.14f)),
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .clickable { showCropOverlay = true },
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
                                        fontFamily = GoogleSansFlex,
                                        color = Color.White,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                            }
                        } else {
                            Surface(
                                shape = CircleShape,
                                color = if (showVideoTrimmer) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    Color(0xFF1A1C22)
                                },
                                border = BorderStroke(
                                    0.8.dp,
                                    if (showVideoTrimmer) {
                                        MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)
                                    } else {
                                        Color.White.copy(alpha = 0.14f)
                                    },
                                ),
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .clickable { showVideoTrimmer = !showVideoTrimmer },
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.ContentCut,
                                        contentDescription = "Toggle video trimmer",
                                        tint = if (showVideoTrimmer) {
                                            MaterialTheme.colorScheme.onPrimaryContainer
                                        } else {
                                            Color.White
                                        },
                                        modifier = Modifier.size(17.dp),
                                    )
                                    Text(
                                        text = "Trim",
                                        fontFamily = GoogleSansFlex,
                                        color = if (showVideoTrimmer) {
                                            MaterialTheme.colorScheme.onPrimaryContainer
                                        } else {
                                            Color.White
                                        },
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                            }
                        }
                    }

                    // 2. Center Media Stage: preserves original aspect ratio with zero control overlap
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 4.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (capturedIsVideo) {
                            androidx.compose.runtime.key(snapped.absolutePath) {
                                InChatVideoPreviewPlayer(
                                    uri = Uri.fromFile(snapped),
                                    modifier = Modifier.fillMaxSize(),
                                    showTrimmer = showVideoTrimmer,
                                    applyStatusBarsPadding = false,
                                    onTrimRangeChanged = { startMs, endMs, totalMs ->
                                        videoTrimStartMs = startMs
                                        videoTrimEndMs = endMs
                                        videoTotalDurationMs = totalMs
                                    },
                                )
                            }
                        } else {
                            AsyncImage(
                                model = snapped,
                                contentDescription = "Snap preview",
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.clip(RoundedCornerShape(24.dp)),
                            )
                        }
                    }

                    // 3. Bottom Composer Dock: Caption + View Once + Primary Send
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .imePadding()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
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
                                enabled = !isTrimmingVideo,
                                onToggle = { viewOnce = !viewOnce },
                            )

                            Button(
                                enabled = !isTrimmingVideo,
                                shapes = ButtonDefaults.shapes(),
                                onClick = {
                                    val sendAsViewOnce = viewOnce
                                    val cleanCaption = caption.trim()
                                    val shouldTrim = capturedIsVideo &&
                                        videoTotalDurationMs > 0L &&
                                        (videoTrimStartMs > 150L || videoTrimEndMs < videoTotalDurationMs - 150L)
                                    if (shouldTrim) {
                                        isTrimmingVideo = true
                                        val startMs = videoTrimStartMs
                                        val endMs = videoTrimEndMs
                                        cameraScope.launch {
                                            val trimmed = trimVideoToCache(
                                                context = context,
                                                sourceUri = Uri.fromFile(snapped),
                                                startMs = startMs,
                                                endMs = endMs,
                                            )
                                            isTrimmingVideo = false
                                            trimmed.onSuccess { trimmedFile ->
                                                snapped.delete()
                                                capturedFile = null
                                                capturedIsVideo = false
                                                viewOnce = false
                                                caption = ""
                                                onSnapConfirmed(Uri.fromFile(trimmedFile), sendAsViewOnce, cleanCaption)
                                                onDismiss()
                                            }.onFailure { err ->
                                                onError(err.localizedMessage ?: "Could not trim video.")
                                            }
                                        }
                                    } else {
                                        capturedFile = null
                                        capturedIsVideo = false
                                        viewOnce = false
                                        caption = ""
                                        onSnapConfirmed(Uri.fromFile(snapped), sendAsViewOnce, cleanCaption)
                                        onDismiss()
                                    }
                                },
                            ) {
                                if (isTrimmingVideo) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        strokeWidth = 2.2.dp,
                                        color = MaterialTheme.colorScheme.onPrimary,
                                    )
                                } else {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Text(
                                            text = "Send",
                                            fontFamily = GoogleSansFlex,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                        Icon(
                                            imageVector = Icons.Rounded.ArrowUpward,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp),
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
}

@Composable
private fun CameraModeChip(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val containerColor by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            Color.Transparent
        },
        animationSpec = InChatMotion.effects(),
        label = "camera_mode_bg",
    )
    val contentColor by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.onPrimaryContainer
        } else {
            Color.White.copy(alpha = 0.68f)
        },
        animationSpec = InChatMotion.effects(),
        label = "camera_mode_fg",
    )
    Surface(
        shape = CircleShape,
        color = containerColor,
        modifier = Modifier
            .clip(CircleShape)
            .clickable(enabled = enabled, onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = label,
                fontFamily = GoogleSansFlex,
                color = contentColor,
                fontSize = 13.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            )
        }
    }
}

@Composable
private fun CameraGridOverlay(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val lineColor = Color.White.copy(alpha = 0.35f)
        val stroke = 1.dp.toPx()
        val thirdW = size.width / 3f
        val thirdH = size.height / 3f
        drawLine(lineColor, Offset(thirdW, 0f), Offset(thirdW, size.height), strokeWidth = stroke)
        drawLine(lineColor, Offset(thirdW * 2f, 0f), Offset(thirdW * 2f, size.height), strokeWidth = stroke)
        drawLine(lineColor, Offset(0f, thirdH), Offset(size.width, thirdH), strokeWidth = stroke)
        drawLine(lineColor, Offset(0f, thirdH * 2f), Offset(size.width, thirdH * 2f), strokeWidth = stroke)
    }
}

@Composable
internal fun InChatVideoPreviewPlayer(
    uri: Uri,
    modifier: Modifier = Modifier,
    showTrimmer: Boolean = true,
    applyStatusBarsPadding: Boolean = true,
    onTrimRangeChanged: (startMs: Long, endMs: Long, totalDurationMs: Long) -> Unit = { _, _, _ -> },
) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val uriKey = uri.toString()
    var mediaPlayer by remember(uriKey) { mutableStateOf<MediaPlayer?>(null) }
    var isPlaying by remember(uriKey) { mutableStateOf(true) }
    var isMuted by remember(uriKey) { mutableStateOf(false) }
    var durationMs by remember(uriKey) { mutableLongStateOf(0L) }
    var positionMs by remember(uriKey) { mutableLongStateOf(0L) }
    var trimStartMs by remember(uriKey) { mutableLongStateOf(0L) }
    var trimEndMs by remember(uriKey) { mutableLongStateOf(0L) }
    var isDraggingHandle by remember(uriKey) { mutableStateOf(false) }
    var videoAspectRatio by remember(uriKey) { mutableStateOf<Float?>(null) }

    val thumbnails by produceState(initialValue = emptyList(), uriKey) {
        value = extractVideoThumbnails(context, uri, count = 8)
    }

    LaunchedEffect(uriKey) {
        val ratio = withContext(Dispatchers.IO) {
            runCatching {
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(context, uri)
                    val w = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
                    val h = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
                    val rotation = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
                    if (w > 0 && h > 0) {
                        val (displayW, displayH) = if (rotation == 90 || rotation == 270) h to w else w to h
                        displayW.toFloat() / displayH.toFloat()
                    } else {
                        null
                    }
                } finally {
                    runCatching { retriever.release() }
                }
            }.getOrNull()
        }
        if (ratio != null && ratio > 0f) {
            videoAspectRatio = ratio
        }
    }

    LaunchedEffect(trimStartMs, trimEndMs, durationMs) {
        if (durationMs > 0L && trimEndMs > trimStartMs) {
            onTrimRangeChanged(trimStartMs, trimEndMs, durationMs)
        }
    }

    LaunchedEffect(isPlaying, mediaPlayer, isDraggingHandle, trimStartMs, trimEndMs, durationMs) {
        while (isPlaying) {
            val mp = mediaPlayer
            if (mp != null && !isDraggingHandle) {
                runCatching {
                    val dur = mp.duration.toLong()
                    if (dur > 0L && durationMs <= 0L) {
                        durationMs = dur
                        trimEndMs = dur
                    }
                    val activeEnd = if (trimEndMs > trimStartMs) trimEndMs else durationMs
                    val pos = mp.currentPosition.toLong().coerceIn(0L, durationMs.coerceAtLeast(1L))
                    if (activeEnd > 0L && pos >= activeEnd) {
                        mp.seekTo(trimStartMs, MediaPlayer.SEEK_CLOSEST)
                        positionMs = trimStartMs
                    } else {
                        positionMs = pos
                    }
                }
            }
            delay(16.milliseconds)
        }
    }

    var activeSurface by remember(uriKey) { mutableStateOf<AndroidSurface?>(null) }

    DisposableEffect(uriKey) {
        onDispose {
            runCatching {
                mediaPlayer?.setSurface(null)
                mediaPlayer?.stop()
                mediaPlayer?.release()
            }
            mediaPlayer = null
            activeSurface?.release()
            activeSurface = null
        }
    }

    BoxWithConstraints(
        modifier = modifier
            .background(Color(0xFF0A0B0E))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) {
                val mp = mediaPlayer ?: return@clickable
                if (mp.isPlaying) {
                    runCatching { mp.pause() }
                    isPlaying = false
                } else {
                    runCatching { mp.start() }
                    isPlaying = true
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        val containerRatio = if (maxHeight > 0.dp) maxWidth / maxHeight else 9f / 16f
        val targetRatio = videoAspectRatio
        val videoSurfaceModifier = when {
            targetRatio == null -> Modifier.fillMaxSize()
            targetRatio > containerRatio ->
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(targetRatio)
                    .clip(RoundedCornerShape(24.dp))
            else ->
                Modifier
                    .fillMaxHeight()
                    .aspectRatio(targetRatio)
                    .clip(RoundedCornerShape(24.dp))
        }

        Box(
            modifier = videoSurfaceModifier.background(Color.Black),
            contentAlignment = Alignment.Center,
        ) {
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
                                val surface = AndroidSurface(surfaceTexture)
                                activeSurface = surface
                                val player = MediaPlayer().apply {
                                    setSurface(surface)
                                    setDataSource(context, uri)
                                    isLooping = true
                                    setOnPreparedListener { mp ->
                                        if (videoAspectRatio == null && mp.videoWidth > 0 && mp.videoHeight > 0) {
                                            videoAspectRatio = mp.videoWidth.toFloat() / mp.videoHeight.toFloat()
                                        }
                                        if (mp.duration > 0) {
                                            val dur = mp.duration.toLong()
                                            durationMs = dur
                                            if (trimEndMs <= 0L) {
                                                trimEndMs = dur
                                            }
                                        }
                                        val vol = if (isMuted) 0f else 1f
                                        mp.setVolume(vol, vol)
                                        mp.start()
                                        isPlaying = true
                                    }
                                    prepareAsync()
                                }
                                mediaPlayer = player
                            }

                            override fun onSurfaceTextureSizeChanged(
                                surfaceTexture: SurfaceTexture,
                                width: Int,
                                height: Int,
                            ) = Unit

                            override fun onSurfaceTextureDestroyed(surfaceTexture: SurfaceTexture): Boolean {
                                runCatching {
                                    mediaPlayer?.setSurface(null)
                                    mediaPlayer?.stop()
                                    mediaPlayer?.release()
                                }
                                mediaPlayer = null
                                activeSurface?.release()
                                activeSurface = null
                                return true
                            }

                            override fun onSurfaceTextureUpdated(surfaceTexture: SurfaceTexture) = Unit
                        }
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )
        }

        AnimatedVisibility(
            visible = !isPlaying,
            enter = fadeIn() + scaleIn(initialScale = 0.85f),
            exit = fadeOut() + scaleOut(targetScale = 0.85f),
            modifier = Modifier.align(Alignment.Center),
        ) {
            Surface(
                shape = CircleShape,
                color = Color.Black.copy(alpha = 0.6f),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.28f)),
                modifier = Modifier.size(64.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Filled.PlayArrow,
                        contentDescription = "Play video",
                        tint = Color.White,
                        modifier = Modifier.size(34.dp),
                    )
                }
            }
        }

        // Video Cutter / Trimmer & Sound toggle at the top
        if (showTrimmer && durationMs > 0L) {
            val safeEndMs = trimEndMs.coerceIn(trimStartMs + 500L.coerceAtMost(durationMs), durationMs)
            val startFraction = (trimStartMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 0.95f)
            val endFraction = (safeEndMs.toFloat() / durationMs.toFloat()).coerceIn(startFraction + 0.02f, 1f)
            val playHeadFraction = (positionMs.toFloat() / durationMs.toFloat()).coerceIn(startFraction, endFraction)
            val isTrimmed = trimStartMs > 150L || safeEndMs < durationMs - 150L
            val trimmedSpanMs = (safeEndMs - trimStartMs).coerceAtLeast(0L)

            Surface(
                shape = RoundedCornerShape(22.dp),
                color = Color.Black.copy(alpha = 0.68f),
                border = BorderStroke(0.8.dp, Color.White.copy(alpha = 0.2f)),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .then(if (applyStatusBarsPadding) Modifier.statusBarsPadding() else Modifier)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            IconButton(
                                onClick = {
                                    val mp = mediaPlayer ?: return@IconButton
                                    if (isPlaying) {
                                        runCatching { mp.pause() }
                                        isPlaying = false
                                    } else {
                                        runCatching {
                                            if (positionMs !in trimStartMs..<safeEndMs) {
                                                mp.seekTo(trimStartMs, MediaPlayer.SEEK_CLOSEST)
                                            }
                                            mp.start()
                                        }
                                        isPlaying = true
                                    }
                                },
                                modifier = Modifier.size(28.dp),
                            ) {
                                Icon(
                                    imageVector = if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                    contentDescription = if (isPlaying) "Pause" else "Play",
                                    tint = Color.White,
                                    modifier = Modifier.size(19.dp),
                                )
                            }
                            Text(
                                text = "${formatCameraDuration(trimStartMs)} – ${formatCameraDuration(safeEndMs)} · ${formatCameraDuration(trimmedSpanMs)}",
                                fontFamily = GoogleSansFlex,
                                color = Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                            )
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (isTrimmed) {
                                Text(
                                    text = "Reset",
                                    fontFamily = GoogleSansFlex,
                                    color = MaterialTheme.colorScheme.primary,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable {
                                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            trimStartMs = 0L
                                            trimEndMs = durationMs
                                            runCatching { mediaPlayer?.seekTo(0L, MediaPlayer.SEEK_CLOSEST) }
                                        }
                                        .padding(horizontal = 6.dp, vertical = 2.dp),
                                )
                            }

                            Surface(
                                shape = CircleShape,
                                color = Color.White.copy(alpha = 0.12f),
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .clickable {
                                        val nextMuted = !isMuted
                                        isMuted = nextMuted
                                        val vol = if (nextMuted) 0f else 1f
                                        runCatching { mediaPlayer?.setVolume(vol, vol) }
                                    },
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Icon(
                                        imageVector = if (isMuted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                                        contentDescription = if (isMuted) "Unmute" else "Mute",
                                        tint = Color.White,
                                        modifier = Modifier.size(15.dp),
                                    )
                                    Text(
                                        text = if (isMuted) "Muted" else "Sound",
                                        fontFamily = GoogleSansFlex,
                                        color = Color.White,
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                            }
                        }
                    }

                    BoxWithConstraints(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(44.dp),
                    ) {
                        val trackWidthPx = with(LocalDensity.current) { maxWidth.toPx() }.coerceAtLeast(1f)
                        val handleWidthDp = 14.dp
                        val handleWidthPx = with(LocalDensity.current) { handleWidthDp.toPx() }
                        val minGapMs = 1000L.coerceAtMost(durationMs)

                        // Thumbnail filmstrip
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color.White.copy(alpha = 0.08f))
                                .pointerInput(durationMs, trimStartMs, safeEndMs) {
                                    detectTapGestures { offset ->
                                        val tappedMs = ((offset.x / trackWidthPx) * durationMs)
                                            .toLong()
                                            .coerceIn(trimStartMs, safeEndMs)
                                        positionMs = tappedMs
                                        runCatching { mediaPlayer?.seekTo(tappedMs, MediaPlayer.SEEK_CLOSEST) }
                                    }
                                },
                        ) {
                            if (thumbnails.isNotEmpty()) {
                                thumbnails.forEach { frame ->
                                    Image(
                                        bitmap = frame,
                                        contentDescription = null,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .weight(1f)
                                            .fillMaxSize(),
                                    )
                                }
                            }
                        }

                        // Dimmed outside regions
                        if (startFraction > 0f) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(startFraction)
                                    .height(44.dp)
                                    .align(Alignment.CenterStart)
                                    .clip(RoundedCornerShape(topStart = 10.dp, bottomStart = 10.dp))
                                    .background(Color.Black.copy(alpha = 0.62f)),
                            )
                        }
                        if (endFraction < 1f) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(1f - endFraction)
                                    .height(44.dp)
                                    .align(Alignment.CenterEnd)
                                    .clip(RoundedCornerShape(topEnd = 10.dp, bottomEnd = 10.dp))
                                    .background(Color.Black.copy(alpha = 0.62f)),
                            )
                        }

                        // Active range top & bottom accent borders
                        val selectedWidthPx = ((endFraction - startFraction) * trackWidthPx).coerceAtLeast(handleWidthPx * 2f)
                        Box(
                            modifier = Modifier
                                .offset { IntOffset((startFraction * trackWidthPx).roundToInt(), 0) }
                                .width(with(LocalDensity.current) { selectedWidthPx.toDp() })
                                .height(44.dp)
                                .border(2.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(8.dp)),
                        )

                        // Playhead line
                        Box(
                            modifier = Modifier
                                .offset { IntOffset((playHeadFraction * trackWidthPx).roundToInt(), 0) }
                                .width(2.dp)
                                .height(44.dp)
                                .background(Color.White, CircleShape),
                        )

                        // Left trim handle
                        Box(
                            modifier = Modifier
                                .offset {
                                    val rawX = startFraction * trackWidthPx
                                    IntOffset(rawX.roundToInt().coerceIn(0, (trackWidthPx - handleWidthPx).roundToInt()), 0)
                                }
                                .width(handleWidthDp)
                                .height(44.dp)
                                .clip(RoundedCornerShape(topStart = 8.dp, bottomStart = 8.dp))
                                .background(MaterialTheme.colorScheme.primary)
                                .pointerInput(durationMs) {
                                    detectHorizontalDragGestures(
                                        onDragStart = {
                                            isDraggingHandle = true
                                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        },
                                        onHorizontalDrag = { change, dragAmount ->
                                            change.consume()
                                            val deltaMs = ((dragAmount / trackWidthPx) * durationMs).toLong()
                                            val nextStart = (trimStartMs + deltaMs).coerceIn(0L, (trimEndMs - minGapMs).coerceAtLeast(0L))
                                            trimStartMs = nextStart
                                            positionMs = nextStart
                                            runCatching { mediaPlayer?.seekTo(nextStart, MediaPlayer.SEEK_CLOSEST) }
                                        },
                                        onDragEnd = { isDraggingHandle = false },
                                        onDragCancel = { isDraggingHandle = false },
                                    )
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(2.dp)
                                    .height(16.dp)
                                    .background(MaterialTheme.colorScheme.onPrimary, CircleShape),
                            )
                        }

                        // Right trim handle
                        Box(
                            modifier = Modifier
                                .offset {
                                    val rawX = endFraction * trackWidthPx - handleWidthPx
                                    IntOffset(rawX.roundToInt().coerceIn(0, (trackWidthPx - handleWidthPx).roundToInt()), 0)
                                }
                                .width(handleWidthDp)
                                .height(44.dp)
                                .clip(RoundedCornerShape(topEnd = 8.dp, bottomEnd = 8.dp))
                                .background(MaterialTheme.colorScheme.primary)
                                .pointerInput(durationMs) {
                                    detectHorizontalDragGestures(
                                        onDragStart = {
                                            isDraggingHandle = true
                                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        },
                                        onHorizontalDrag = { change, dragAmount ->
                                            change.consume()
                                            val deltaMs = ((dragAmount / trackWidthPx) * durationMs).toLong()
                                            val nextEnd = (trimEndMs + deltaMs).coerceIn((trimStartMs + minGapMs).coerceAtMost(durationMs), durationMs)
                                            trimEndMs = nextEnd
                                            positionMs = nextEnd
                                            runCatching { mediaPlayer?.seekTo(nextEnd, MediaPlayer.SEEK_CLOSEST) }
                                        },
                                        onDragEnd = { isDraggingHandle = false },
                                        onDragCancel = { isDraggingHandle = false },
                                    )
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(2.dp)
                                    .height(16.dp)
                                    .background(MaterialTheme.colorScheme.onPrimary, CircleShape),
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun formatCameraDuration(durationMs: Long): String {
    val totalSeconds = (durationMs / 1000L).coerceAtLeast(0L)
    val minutes = totalSeconds / 60L
    val seconds = totalSeconds % 60L
    return String.format(Locale.US, "%d:%02d", minutes, seconds)
}

@Composable
internal fun MediaPreviewCaptionField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = Color.Black.copy(alpha = 0.62f),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.28f)),
        modifier = modifier.fillMaxWidth(),
    ) {
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            textStyle = TextStyle(
                color = Color.White,
                fontSize = 15.sp,
            ),
            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.Sentences,
            ),
            maxLines = 3,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            decorationBox = { innerTextField ->
                if (value.isEmpty()) {
                    Text(
                        text = "Add a caption...",
                        color = Color.White.copy(alpha = 0.62f),
                        fontSize = 15.sp,
                    )
                }
                innerTextField()
            },
        )
    }
}

@Composable
internal fun ViewOnceTogglePill(
    selected: Boolean,
    enabled: Boolean = true,
    onToggle: () -> Unit,
) {
    Surface(
        shape = CircleShape,
        color = if (selected) {
            MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)
        } else {
            Color.Black.copy(alpha = 0.58f)
        },
        border = BorderStroke(
            width = 1.2.dp,
            color = if (selected) {
                MaterialTheme.colorScheme.primary
            } else {
                Color.White.copy(alpha = 0.45f)
            },
        ),
        modifier = Modifier
            .clip(CircleShape)
            .clickable(enabled = enabled, onClick = onToggle),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Surface(
                shape = CircleShape,
                color = if (selected) MaterialTheme.colorScheme.primary else Color.Transparent,
                border = BorderStroke(
                    width = 1.4.dp,
                    color = if (selected) MaterialTheme.colorScheme.primary else Color.White,
                ),
                modifier = Modifier.size(20.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = "1",
                        color = if (selected) MaterialTheme.colorScheme.onPrimary else Color.White,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
            Text(
                text = "View once",
                fontFamily = GoogleSansFlex,
                color = Color.White,
                fontSize = 12.5.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            )
        }
    }
}
