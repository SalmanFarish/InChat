package com.example.inchat.ui.chat

import android.content.Context
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.inchat.ui.theme.InChatMotion
import kotlinx.coroutines.delay
import java.io.File
import java.util.Locale

internal object ActiveVoicePlaybackController {
    private var stopCurrent: (() -> Unit)? = null

    fun claim(onStop: () -> Unit) {
        if (stopCurrent !== onStop) {
            stopCurrent?.invoke()
            stopCurrent = onStop
        }
    }

    fun release(onStop: () -> Unit) {
        if (stopCurrent === onStop) {
            stopCurrent = null
        }
    }

    fun stopAny() {
        stopCurrent?.invoke()
        stopCurrent = null
    }
}

internal enum class VoiceRecorderPhase {
    IDLE,
    RECORDING,
    PREVIEW,
}

internal class VoiceRecorderState(
    private val context: Context,
    private val onVoiceConfirmed: (File) -> Unit,
    private val onError: (String) -> Unit,
) {
    var phase by mutableStateOf(VoiceRecorderPhase.IDLE)
        private set
    var recordingElapsedMs by mutableLongStateOf(0L)
        internal set
    var isHoldGesture by mutableStateOf(false)
        internal set
    var isLocked by mutableStateOf(false)
        internal set
    var isPaused by mutableStateOf(false)
        private set
    var slideCancelOffsetPx by mutableFloatStateOf(0f)
        internal set
    var slideCancelProgress by mutableFloatStateOf(0f)
        internal set
    var slideLockProgress by mutableFloatStateOf(0f)
        internal set
    var amplitudes by mutableStateOf<List<Float>>(emptyList())
        private set
    var previewFile by mutableStateOf<File?>(null)
        private set
    var previewDurationMs by mutableLongStateOf(0L)
        internal set

    private var recorder: MediaRecorder? = null
    private var recordingFile: File? = null
    private var accumulatedElapsedMs: Long = 0L
    private var segmentStartedAtMs: Long = 0L

    val isRecording: Boolean get() = phase == VoiceRecorderPhase.RECORDING
    val isPreviewing: Boolean get() = phase == VoiceRecorderPhase.PREVIEW

    fun startRecording(holdGesture: Boolean = false, locked: Boolean = !holdGesture) {
        if (phase != VoiceRecorderPhase.IDLE) return
        ActiveVoicePlaybackController.stopAny()
        val outFile = File(context.cacheDir, "voice_${System.currentTimeMillis()}.m4a")
        val mr = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            MediaRecorder(context)
        } else {
            @Suppress("DEPRECATION")
            MediaRecorder()
        }
        runCatching {
            mr.setAudioSource(MediaRecorder.AudioSource.MIC)
            mr.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            mr.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            mr.setAudioEncodingBitRate(32_000)
            mr.setAudioSamplingRate(44_100)
            mr.setMaxFileSize(2L * 1024L * 1024L - 4096L)
            mr.setOnInfoListener { _, what, _ ->
                if (what == MediaRecorder.MEDIA_RECORDER_INFO_MAX_FILESIZE_REACHED) {
                    stopToPreview()
                    onError("Maximum voice note size reached.")
                }
            }
            mr.setOutputFile(outFile.absolutePath)
            mr.prepare()
            mr.start()
            recorder = mr
            recordingFile = outFile
            accumulatedElapsedMs = 0L
            segmentStartedAtMs = System.currentTimeMillis()
            recordingElapsedMs = 0L
            isHoldGesture = holdGesture
            isLocked = locked
            isPaused = false
            slideCancelOffsetPx = 0f
            slideCancelProgress = 0f
            slideLockProgress = 0f
            amplitudes = emptyList()
            phase = VoiceRecorderPhase.RECORDING
        }.onFailure { error ->
            runCatching { mr.release() }
            outFile.delete()
            isHoldGesture = false
            isLocked = false
            slideCancelOffsetPx = 0f
            slideCancelProgress = 0f
            slideLockProgress = 0f
            amplitudes = emptyList()
            onError(error.localizedMessage ?: "Could not start voice recording.")
        }
    }

    fun lockRecording() {
        if (phase == VoiceRecorderPhase.RECORDING) {
            isLocked = true
            isHoldGesture = false
            slideCancelOffsetPx = 0f
            slideCancelProgress = 0f
            slideLockProgress = 0f
        }
    }

    fun togglePauseResume() {
        if (phase != VoiceRecorderPhase.RECORDING) return
        val active = recorder ?: return
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) {
            stopToPreview()
            return
        }
        if (!isPaused) {
            runCatching { active.pause() }.onSuccess {
                accumulatedElapsedMs += (System.currentTimeMillis() - segmentStartedAtMs).coerceAtLeast(0L)
                recordingElapsedMs = accumulatedElapsedMs
                isPaused = true
            }.onFailure {
                onError("Could not pause recording.")
            }
        } else {
            runCatching { active.resume() }.onSuccess {
                segmentStartedAtMs = System.currentTimeMillis()
                isPaused = false
            }.onFailure {
                onError("Could not resume recording.")
            }
        }
    }

    fun stopAndSend(): Boolean {
        if (phase != VoiceRecorderPhase.RECORDING) return false
        val wasPaused = isPaused
        isHoldGesture = false
        isLocked = false
        isPaused = false
        slideCancelOffsetPx = 0f
        slideCancelProgress = 0f
        slideLockProgress = 0f
        amplitudes = emptyList()
        val active = recorder
        val file = recordingFile
        recorder = null
        recordingFile = null
        if (active == null || file == null) {
            accumulatedElapsedMs = 0L
            segmentStartedAtMs = 0L
            phase = VoiceRecorderPhase.IDLE
            return false
        }
        val stoppedCleanly = runCatching { active.stop() }.isSuccess
        runCatching { active.release() }
        val elapsed = if (wasPaused) {
            accumulatedElapsedMs
        } else {
            accumulatedElapsedMs + (System.currentTimeMillis() - segmentStartedAtMs).coerceAtLeast(0L)
        }.coerceAtLeast(0L)
        accumulatedElapsedMs = 0L
        segmentStartedAtMs = 0L
        if (!stoppedCleanly || !file.exists() || file.length() <= 0L || elapsed < 450L) {
            file.delete()
            phase = VoiceRecorderPhase.IDLE
            return false
        }
        recordingElapsedMs = 0L
        previewDurationMs = 0L
        phase = VoiceRecorderPhase.IDLE
        onVoiceConfirmed(file)
        return true
    }

    fun stopToPreview() {
        if (phase != VoiceRecorderPhase.RECORDING) return
        val wasPaused = isPaused
        isHoldGesture = false
        isLocked = false
        isPaused = false
        slideCancelOffsetPx = 0f
        slideCancelProgress = 0f
        slideLockProgress = 0f
        amplitudes = emptyList()
        val active = recorder
        val file = recordingFile
        recorder = null
        recordingFile = null
        if (active == null || file == null) {
            accumulatedElapsedMs = 0L
            segmentStartedAtMs = 0L
            phase = VoiceRecorderPhase.IDLE
            return
        }
        val stoppedCleanly = runCatching { active.stop() }.isSuccess
        runCatching { active.release() }
        val elapsed = if (wasPaused) {
            accumulatedElapsedMs
        } else {
            accumulatedElapsedMs + (System.currentTimeMillis() - segmentStartedAtMs).coerceAtLeast(0L)
        }.coerceAtLeast(0L)
        accumulatedElapsedMs = 0L
        segmentStartedAtMs = 0L
        if (!stoppedCleanly || !file.exists() || file.length() <= 0L || elapsed < 450L) {
            file.delete()
            phase = VoiceRecorderPhase.IDLE
            onError("Voice recording was too short.")
            return
        }
        previewFile = file
        previewDurationMs = readAudioDurationMs(file).takeIf { it > 0L } ?: elapsed
        phase = VoiceRecorderPhase.PREVIEW
    }

    fun cancelOrDiscard() {
        val active = recorder
        recorder = null
        if (active != null) {
            runCatching { active.stop() }
            runCatching { active.release() }
        }
        recordingFile?.delete()
        recordingFile = null
        previewFile?.delete()
        previewFile = null
        accumulatedElapsedMs = 0L
        segmentStartedAtMs = 0L
        recordingElapsedMs = 0L
        previewDurationMs = 0L
        isHoldGesture = false
        isLocked = false
        isPaused = false
        slideCancelOffsetPx = 0f
        slideCancelProgress = 0f
        slideLockProgress = 0f
        amplitudes = emptyList()
        phase = VoiceRecorderPhase.IDLE
    }

    fun confirmSend() {
        val file = previewFile ?: return
        previewFile = null
        accumulatedElapsedMs = 0L
        segmentStartedAtMs = 0L
        recordingElapsedMs = 0L
        previewDurationMs = 0L
        isPaused = false
        phase = VoiceRecorderPhase.IDLE
        onVoiceConfirmed(file)
    }

    fun sampleRecordingState() {
        if (phase == VoiceRecorderPhase.RECORDING && !isPaused) {
            recordingElapsedMs =
                (accumulatedElapsedMs + (System.currentTimeMillis() - segmentStartedAtMs)).coerceAtLeast(0L)
            val rawAmp = runCatching { recorder?.maxAmplitude ?: 0 }.getOrDefault(0)
            val normalized = (rawAmp / 18_000f).coerceIn(0.12f, 1f)
            amplitudes = (amplitudes + normalized).takeLast(24)
        }
    }

    private fun readAudioDurationMs(file: File): Long {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(file.absolutePath)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull()?.coerceAtLeast(0L) ?: 0L
        } catch (_: Exception) {
            0L
        } finally {
            runCatching { retriever.release() }
        }
    }
}

@Composable
internal fun rememberVoiceRecorderState(
    onVoiceConfirmed: (File) -> Unit,
    onError: (String) -> Unit,
): VoiceRecorderState {
    val context = LocalContext.current
    val latestOnVoiceConfirmed = rememberUpdatedState(onVoiceConfirmed)
    val latestOnError = rememberUpdatedState(onError)
    val state = remember(context) {
        VoiceRecorderState(
            context = context.applicationContext,
            onVoiceConfirmed = { file -> latestOnVoiceConfirmed.value(file) },
            onError = { msg -> latestOnError.value(msg) },
        )
    }

    LaunchedEffect(state.phase, state.isPaused) {
        while (state.phase == VoiceRecorderPhase.RECORDING) {
            if (!state.isPaused) {
                state.sampleRecordingState()
            }
            delay(85L)
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, state) {
        val observer = LifecycleEventObserver { _, event ->
            if (
                (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) &&
                state.phase == VoiceRecorderPhase.RECORDING
            ) {
                if (state.isLocked && state.recordingElapsedMs >= 450L) {
                    state.stopToPreview()
                } else {
                    state.cancelOrDiscard()
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    DisposableEffect(state) {
        onDispose {
            state.cancelOrDiscard()
        }
    }

    return state
}

@Composable
internal fun VoiceRecordingHoldPill(
    state: VoiceRecorderState,
    modifier: Modifier = Modifier,
) {
    val pulseTransition = rememberInfiniteTransition(label = "recPulse")
    val pulseScale by pulseTransition.animateFloat(
        initialValue = 0.82f,
        targetValue = 1.24f,
        animationSpec = infiniteRepeatable(
            animation = tween(550),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "recDotScale",
    )
    val cancelProgress = state.slideCancelProgress.coerceIn(0f, 1f)
    val cancelReady = cancelProgress >= 0.85f
    val clearCancelRed = Color(0xFFE53935)
    val trashScale by animateFloatAsState(
        targetValue = if (cancelReady) 1.30f else 0.92f + cancelProgress * 0.22f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioLowBouncy,
            stiffness = Spring.StiffnessMedium,
        ),
        label = "trashScale",
    )
    val lidAngle by animateFloatAsState(
        targetValue = if (cancelReady) -48f else -(cancelProgress * 34f),
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioLowBouncy,
            stiffness = Spring.StiffnessMediumLow,
        ),
        label = "trashLidAngle",
    )
    val binTilt by animateFloatAsState(
        targetValue = if (cancelReady) -10f else 0f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioLowBouncy,
            stiffness = Spring.StiffnessMedium,
        ),
        label = "trashTilt",
    )
    val binColor by animateColorAsState(
        targetValue = if (cancelProgress >= 0.2f) {
            clearCancelRed
        } else {
            clearCancelRed.copy(alpha = 0.85f)
        },
        animationSpec = tween(140),
        label = "trashColor",
    )
    val cancelTextColor = lerp(
        clearCancelRed.copy(alpha = 0.78f),
        clearCancelRed,
        cancelProgress,
    )
    val hintOffsetPx by animateFloatAsState(
        targetValue = state.slideCancelOffsetPx * 0.25f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioLowBouncy,
            stiffness = Spring.StiffnessMedium,
        ),
        label = "hintOffset",
    )

    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .graphicsLayer {
                        scaleX = pulseScale
                        scaleY = pulseScale
                    }
                    .background(MaterialTheme.colorScheme.error, CircleShape),
            )
            Text(
                text = formatRecorderDuration(state.recordingElapsedMs),
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
            )
            LiveWaveformBars(
                amplitudes = state.amplitudes,
                barColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.78f),
                maxBars = 12,
            )
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            modifier = Modifier
                .graphicsLayer {
                    translationX = hintOffsetPx
                }
                .clip(RoundedCornerShape(50))
                .background(
                    if (cancelReady) {
                        clearCancelRed.copy(alpha = 0.16f)
                    } else if (cancelProgress > 0.15f) {
                        clearCancelRed.copy(alpha = 0.08f)
                    } else {
                        Color.Transparent
                    },
                )
                .padding(horizontal = if (cancelProgress > 0.15f) 8.dp else 2.dp, vertical = 4.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(26.dp)
                    .graphicsLayer {
                        scaleX = trashScale
                        scaleY = trashScale
                        rotationZ = binTilt
                    }
                    .background(
                        color = if (cancelReady) {
                            clearCancelRed.copy(alpha = 0.22f)
                        } else {
                            Color.Transparent
                        },
                        shape = CircleShape,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                AnimatedDustbinGlyph(
                    color = binColor,
                    lidAngleDegrees = lidAngle,
                    modifier = Modifier.size(17.dp),
                )
            }

            if (cancelReady) {
                Text(
                    text = "Release to cancel",
                    color = clearCancelRed,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Bold,
                )
            } else {
                Icon(
                    imageVector = Icons.Filled.ChevronLeft,
                    contentDescription = null,
                    tint = cancelTextColor,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = "Slide to cancel",
                    color = cancelTextColor,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

@Composable
private fun AnimatedDustbinGlyph(
    color: Color,
    lidAngleDegrees: Float,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val stroke = 1.6.dp.toPx()

        // Lid + handle rotating from left hinge
        rotate(
            degrees = lidAngleDegrees,
            pivot = Offset(w * 0.16f, h * 0.28f),
        ) {
            drawLine(
                color = color,
                start = Offset(w * 0.14f, h * 0.28f),
                end = Offset(w * 0.86f, h * 0.28f),
                strokeWidth = stroke,
                cap = StrokeCap.Round,
            )
            drawRoundRect(
                color = color,
                topLeft = Offset(w * 0.36f, h * 0.13f),
                size = Size(w * 0.28f, h * 0.15f),
                cornerRadius = CornerRadius(1.5.dp.toPx(), 1.5.dp.toPx()),
                style = Stroke(width = stroke),
            )
        }

        // Can body
        drawRoundRect(
            color = color,
            topLeft = Offset(w * 0.23f, h * 0.35f),
            size = Size(w * 0.54f, h * 0.54f),
            cornerRadius = CornerRadius(2.2.dp.toPx(), 2.2.dp.toPx()),
            style = Stroke(width = stroke),
        )

        // Inner vertical ribs
        drawLine(
            color = color,
            start = Offset(w * 0.41f, h * 0.48f),
            end = Offset(w * 0.41f, h * 0.76f),
            strokeWidth = stroke * 0.85f,
            cap = StrokeCap.Round,
        )
        drawLine(
            color = color,
            start = Offset(w * 0.59f, h * 0.48f),
            end = Offset(w * 0.59f, h * 0.76f),
            strokeWidth = stroke * 0.85f,
            cap = StrokeCap.Round,
        )
    }
}

@Composable
internal fun VoiceNoteInlineBar(
    state: VoiceRecorderState,
    modifier: Modifier = Modifier,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = RoundedCornerShape(24.dp),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp),
    ) {
        when (state.phase) {
            VoiceRecorderPhase.RECORDING -> {
                val pulseTransition = rememberInfiniteTransition(label = "lockedRecPulse")
                val pulseScale by pulseTransition.animateFloat(
                    initialValue = 0.82f,
                    targetValue = 1.24f,
                    animationSpec = infiniteRepeatable(
                        animation = tween(550),
                        repeatMode = RepeatMode.Reverse,
                    ),
                    label = "lockedRecDotScale",
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    IconButton(
                        onClick = { state.cancelOrDiscard() },
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(Color(0xFFE53935).copy(alpha = 0.14f)),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Delete,
                            contentDescription = "Delete recording",
                            tint = Color(0xFFE53935),
                            modifier = Modifier.size(20.dp),
                        )
                    }

                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .graphicsLayer {
                                val s = if (state.isPaused) 1f else pulseScale
                                scaleX = s
                                scaleY = s
                            }
                            .background(
                                if (state.isPaused) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
                                CircleShape,
                            ),
                    )

                    Text(
                        text = if (state.isPaused) {
                            "${formatRecorderDuration(state.recordingElapsedMs)} · Paused"
                        } else {
                            formatRecorderDuration(state.recordingElapsedMs)
                        },
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                    )

                    Box(
                        modifier = Modifier.weight(1f),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        LiveWaveformBars(
                            amplitudes = state.amplitudes,
                            barColor = MaterialTheme.colorScheme.primary.copy(
                                alpha = if (state.isPaused) 0.4f else 0.85f,
                            ),
                            maxBars = 18,
                        )
                    }

                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.7f),
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .clickable { state.togglePauseResume() },
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = if (state.isPaused) Icons.Filled.PlayArrow else Icons.Filled.Pause,
                                contentDescription = if (state.isPaused) "Resume recording" else "Pause recording",
                                tint = if (state.isPaused) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }

                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.7f),
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .clickable { state.stopToPreview() },
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Filled.Stop,
                                contentDescription = "Stop and preview",
                                tint = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }

                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .clickable { state.stopAndSend() },
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Filled.ArrowUpward,
                                contentDescription = "Send voice note",
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(19.dp),
                            )
                        }
                    }
                }
            }

            VoiceRecorderPhase.PREVIEW -> {
                val file = state.previewFile
                if (file != null) {
                    VoicePreviewControlsRow(
                        file = file,
                        initialDurationMs = state.previewDurationMs,
                        onDiscard = { state.cancelOrDiscard() },
                        onSend = { state.confirmSend() },
                    )
                }
            }

            VoiceRecorderPhase.IDLE -> Unit
        }
    }
}

@Composable
private fun LiveWaveformBars(
    amplitudes: List<Float>,
    barColor: androidx.compose.ui.graphics.Color,
    maxBars: Int,
) {
    val visible = amplitudes.takeLast(maxBars)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.5.dp),
        modifier = Modifier.height(22.dp),
    ) {
        visible.forEach { level ->
            val heightDp by animateDpAsState(
                targetValue = (4f + level * 16f).dp,
                animationSpec = tween(durationMillis = 80),
                label = "liveWaveBarHeight",
            )
            Box(
                modifier = Modifier
                    .width(2.5.dp)
                    .height(heightDp)
                    .clip(CircleShape)
                    .background(barColor),
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun VoicePreviewControlsRow(
    file: File,
    initialDurationMs: Long,
    onDiscard: () -> Unit,
    onSend: () -> Unit,
) {
    var isPlaying by remember(file.absolutePath) { mutableStateOf(false) }
    var isPrepared by remember(file.absolutePath) { mutableStateOf(false) }
    var pendingPlay by remember(file.absolutePath) { mutableStateOf(false) }
    var pendingSeekMs by remember(file.absolutePath) { mutableLongStateOf(-1L) }
    var player by remember(file.absolutePath) { mutableStateOf<MediaPlayer?>(null) }
    var totalDurationMs by remember(file.absolutePath) { mutableLongStateOf(initialDurationMs.coerceAtLeast(0L)) }
    var positionMs by remember(file.absolutePath) { mutableLongStateOf(0L) }
    var isSeeking by remember(file.absolutePath) { mutableStateOf(false) }
    var seekFraction by remember(file.absolutePath) { mutableFloatStateOf(0f) }
    var playbackSpeed by remember(file.absolutePath) { mutableFloatStateOf(1f) }

    val stopPlaybackCallback = remember(file.absolutePath) {
        {
            pendingPlay = false
            runCatching { if (isPrepared) player?.pause() }
            isPlaying = false
        }
    }

    fun ensurePlayer(): MediaPlayer? {
        player?.let { return it }
        isPrepared = false
        return runCatching {
            MediaPlayer().apply {
                setDataSource(file.absolutePath)
                setOnPreparedListener { mp ->
                    isPrepared = true
                    if (mp.duration > 0) totalDurationMs = mp.duration.toLong()
                    val targetSeek = if (pendingSeekMs >= 0L) pendingSeekMs else positionMs
                    pendingSeekMs = -1L
                    if (targetSeek > 0L && targetSeek < totalDurationMs) {
                        runCatching { mp.seekTo(targetSeek, MediaPlayer.SEEK_CLOSEST) }
                    }
                    if (pendingPlay) {
                        pendingPlay = false
                        runCatching {
                            mp.playbackParams = mp.playbackParams.setSpeed(playbackSpeed)
                        }
                        runCatching {
                            mp.start()
                            isPlaying = true
                        }.onFailure {
                            isPlaying = false
                            ActiveVoicePlaybackController.release(stopPlaybackCallback)
                        }
                    }
                }
                setOnCompletionListener {
                    isPlaying = false
                    pendingPlay = false
                    positionMs = 0L
                    seekFraction = 0f
                    ActiveVoicePlaybackController.release(stopPlaybackCallback)
                }
                setOnErrorListener { _, _, _ ->
                    isPlaying = false
                    isPrepared = false
                    pendingPlay = false
                    ActiveVoicePlaybackController.release(stopPlaybackCallback)
                    true
                }
                prepareAsync()
            }.also { player = it }
        }.onFailure {
            isPlaying = false
            isPrepared = false
            pendingPlay = false
        }.getOrNull()
    }

    LaunchedEffect(isPlaying, isPrepared, player) {
        while (isPlaying && isPrepared) {
            val mp = player
            if (mp != null && !isSeeking) {
                val dur = runCatching { mp.duration.toLong() }.getOrDefault(0L).coerceAtLeast(totalDurationMs)
                if (dur > 0L) totalDurationMs = dur
                val pos = runCatching { mp.currentPosition.toLong() }.getOrDefault(0L)
                    .coerceIn(0L, totalDurationMs.coerceAtLeast(1L))
                positionMs = pos
                seekFraction = (pos.toFloat() / totalDurationMs.coerceAtLeast(1L).toFloat()).coerceIn(0f, 1f)
            }
            delay(16L)
        }
    }

    DisposableEffect(file.absolutePath) {
        onDispose {
            ActiveVoicePlaybackController.release(stopPlaybackCallback)
            runCatching {
                player?.stop()
                player?.release()
            }
            player = null
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, file.absolutePath) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE && isPlaying) {
                runCatching { player?.pause() }
                isPlaying = false
                ActiveVoicePlaybackController.release(stopPlaybackCallback)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val primaryColor = MaterialTheme.colorScheme.onSurface
    val speedLabel = when (playbackSpeed) {
        1.5f -> "1.5x"
        2f -> "2x"
        else -> "1x"
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        IconButton(
            onClick = {
                runCatching {
                    player?.stop()
                    player?.release()
                }
                player = null
                isPlaying = false
                onDiscard()
            },
            shapes = IconButtonDefaults.shapes(),
            modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background(Color(0xFFE53935).copy(alpha = 0.14f)),
        ) {
            Icon(
                imageVector = Icons.Filled.Delete,
                contentDescription = "Discard voice note",
                tint = Color(0xFFE53935),
                modifier = Modifier.size(19.dp),
            )
        }

        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
            modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .clickable {
                    if (isPlaying) {
                        pendingPlay = false
                        runCatching { if (isPrepared) player?.pause() }
                        isPlaying = false
                        ActiveVoicePlaybackController.release(stopPlaybackCallback)
                    } else {
                        ActiveVoicePlaybackController.claim(stopPlaybackCallback)
                        val mp = ensurePlayer() ?: return@clickable
                        if (!isPrepared) {
                            pendingPlay = true
                        } else {
                            runCatching {
                                if (positionMs > 0L && positionMs < totalDurationMs) {
                                    mp.seekTo(positionMs, MediaPlayer.SEEK_CLOSEST)
                                }
                                runCatching {
                                    mp.playbackParams = mp.playbackParams.setSpeed(playbackSpeed)
                                }
                                mp.start()
                                isPlaying = true
                            }.onFailure {
                                isPlaying = false
                                ActiveVoicePlaybackController.release(stopPlaybackCallback)
                            }
                        }
                    }
                },
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                    contentDescription = if (isPlaying) "Pause preview" else "Play preview",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(19.dp),
                )
            }
        }

        val haptics = LocalHapticFeedback.current
        val waveformBars = remember(file.absolutePath) {
            val seed = file.name.hashCode() xor file.length().toInt()
            val random = java.util.Random(seed.toLong())
            List(24) { idx ->
                val env = kotlin.math.sin((idx / 23f) * Math.PI).toFloat().coerceAtLeast(0.25f)
                (0.2f + random.nextFloat() * 0.8f) * env
            }
        }
        val activeFraction = if (isSeeking) {
            seekFraction
        } else if (totalDurationMs > 0L) {
            (positionMs.toFloat() / totalDurationMs.toFloat()).coerceIn(0f, 1f)
        } else {
            0f
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            val latestTotalDurationMs by rememberUpdatedState(totalDurationMs)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(22.dp)
                    .pointerInput(file.absolutePath) {
                        detectTapGestures { offset ->
                            val dur = latestTotalDurationMs
                            val fraction = (offset.x / size.width.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f)
                            val targetMs = (fraction * dur.coerceAtLeast(0L)).toLong()
                            positionMs = targetMs
                            seekFraction = fraction
                            if (isPrepared) {
                                player?.let { mp ->
                                    runCatching { mp.seekTo(targetMs, MediaPlayer.SEEK_CLOSEST) }
                                }
                            } else {
                                pendingSeekMs = targetMs
                            }
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        }
                    }
                    .pointerInput(file.absolutePath) {
                        detectHorizontalDragGestures(
                            onDragStart = { offset ->
                                val dur = latestTotalDurationMs
                                isSeeking = true
                                val fraction = (offset.x / size.width.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f)
                                seekFraction = fraction
                                if (dur > 0L) {
                                    positionMs = (fraction * dur).toLong()
                                }
                            },
                            onHorizontalDrag = { change, _ ->
                                change.consume()
                                val dur = latestTotalDurationMs
                                val fraction = (change.position.x / size.width.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f)
                                seekFraction = fraction
                                if (dur > 0L) {
                                    positionMs = (fraction * dur).toLong()
                                }
                            },
                            onDragEnd = {
                                val targetMs = (seekFraction * latestTotalDurationMs.coerceAtLeast(0L)).toLong()
                                positionMs = targetMs
                                if (isPrepared) {
                                    player?.let { mp ->
                                        runCatching { mp.seekTo(targetMs, MediaPlayer.SEEK_CLOSEST) }
                                    }
                                } else {
                                    pendingSeekMs = targetMs
                                }
                                isSeeking = false
                            },
                            onDragCancel = {
                                isSeeking = false
                            },
                        )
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
                                if (isPlayed) MaterialTheme.colorScheme.primary else primaryColor.copy(alpha = 0.26f),
                            ),
                    )
                }
            }
            Text(
                text = if (isPlaying || positionMs > 0L) {
                    "${formatRecorderDuration(positionMs)} / ${formatRecorderDuration(totalDurationMs)}"
                } else {
                    "Preview · ${formatRecorderDuration(totalDurationMs)}"
                },
                color = primaryColor.copy(alpha = 0.78f),
                fontSize = 11.sp,
            )
        }

        Surface(
            shape = RoundedCornerShape(10.dp),
            color = primaryColor.copy(alpha = 0.12f),
            modifier = Modifier
                .clip(RoundedCornerShape(10.dp))
                .clickable {
                    playbackSpeed = when (playbackSpeed) {
                        1f -> 1.5f
                        1.5f -> 2f
                        else -> 1f
                    }
                    if (isPlaying) {
                        player?.let { mp ->
                            runCatching {
                                mp.playbackParams = mp.playbackParams.setSpeed(playbackSpeed)
                            }
                        }
                    }
                },
        ) {
            Text(
                text = speedLabel,
                color = primaryColor,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp),
            )
        }

        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .clickable {
                    runCatching {
                        player?.stop()
                        player?.release()
                    }
                    player = null
                    isPlaying = false
                    onSend()
                },
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Filled.ArrowUpward,
                    contentDescription = "Send voice note",
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

private fun formatRecorderDuration(durationMs: Long): String {
    val totalSeconds = (durationMs / 1000L).coerceAtLeast(0L)
    val minutes = totalSeconds / 60L
    val seconds = totalSeconds % 60L
    return String.format(Locale.US, "%d:%02d", minutes, seconds)
}
