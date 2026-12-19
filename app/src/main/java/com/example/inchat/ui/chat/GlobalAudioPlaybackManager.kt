package com.example.inchat.ui.chat

import android.media.AudioAttributes
import android.media.MediaPlayer
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.inchat.ui.theme.GoogleSansFlex
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File

internal data class AudioPlaybackSource(
    val title: String,
    val chatRoute: String,
)

internal val LocalAudioPlaybackSource = compositionLocalOf<AudioPlaybackSource?> { null }

internal data class GlobalAudioPlaybackState(
    val mediaId: String = "",
    val filePath: String = "",
    val title: String = "",
    val chatRoute: String = "",
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val playbackSpeed: Float = 1f,
) {
    val isActive: Boolean
        get() = filePath.isNotBlank()
}

internal object GlobalAudioPlaybackManager {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _state = MutableStateFlow(GlobalAudioPlaybackState())
    val state: StateFlow<GlobalAudioPlaybackState> = _state.asStateFlow()

    private val _completedMediaEvents = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val completedMediaEvents: SharedFlow<String> = _completedMediaEvents.asSharedFlow()

    private var mediaPlayer: MediaPlayer? = null
    private var progressJob: Job? = null
    private val stopCallback: () -> Unit = { stopInternal() }

    fun playOrResume(
        mediaId: String,
        file: File,
        durationMs: Long,
        title: String,
        chatRoute: String,
        initialPositionMs: Long = 0L,
        speed: Float = 1f,
        onError: (() -> Unit)? = null,
    ) {
        val current = _state.value
        val existingPlayer = mediaPlayer
        if (current.filePath == file.absolutePath && existingPlayer != null) {
            ActiveVoicePlaybackController.claim(stopCallback)
            runCatching {
                existingPlayer.start()
                existingPlayer.playbackParams = existingPlayer.playbackParams.setSpeed(current.playbackSpeed)
            }.onFailure {
                stopInternal()
                onError?.invoke()
                return
            }
            _state.value = current.copy(
                title = title.ifBlank { current.title },
                chatRoute = chatRoute.ifBlank { current.chatRoute },
                isPlaying = true,
            )
            startProgressTicker()
            return
        }

        stopInternal()
        if (!file.exists()) {
            onError?.invoke()
            return
        }

        ActiveVoicePlaybackController.claim(stopCallback)
        val mp = MediaPlayer()
        runCatching {
            mp.setAudioAttributes(
                AudioAttributes.Builder()
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .build()
            )
            mp.setDataSource(file.absolutePath)
            mp.prepare()
            val resolvedDuration = mp.duration.toLong().coerceAtLeast(durationMs).coerceAtLeast(0L)
            val clampedStart = if (resolvedDuration > 0L) {
                initialPositionMs.coerceIn(0L, resolvedDuration)
            } else {
                initialPositionMs.coerceAtLeast(0L)
            }
            if (clampedStart > 0L) {
                mp.seekTo(clampedStart.toInt())
            }
            mp.setOnCompletionListener {
                val finishedId = _state.value.mediaId
                stopInternal()
                if (finishedId.isNotBlank()) {
                    _completedMediaEvents.tryEmit(finishedId)
                }
            }
            mp.setOnErrorListener { _, _, _ ->
                stopInternal()
                onError?.invoke()
                true
            }
            mp.start()
            runCatching {
                mp.playbackParams = mp.playbackParams.setSpeed(speed)
            }
            mediaPlayer = mp
            _state.value = GlobalAudioPlaybackState(
                mediaId = mediaId,
                filePath = file.absolutePath,
                title = title.ifBlank { "Voice message" },
                chatRoute = chatRoute,
                isPlaying = true,
                positionMs = clampedStart,
                durationMs = resolvedDuration,
                playbackSpeed = speed,
            )
            startProgressTicker()
        }.onFailure {
            runCatching { mp.release() }
            ActiveVoicePlaybackController.release(stopCallback)
            _state.value = GlobalAudioPlaybackState()
            onError?.invoke()
        }
    }

    fun pause() {
        val mp = mediaPlayer ?: return
        val current = _state.value
        if (!current.isPlaying) return
        runCatching { mp.pause() }
        progressJob?.cancel()
        progressJob = null
        val pos = runCatching { mp.currentPosition.toLong() }.getOrDefault(current.positionMs)
        _state.value = current.copy(
            isPlaying = false,
            positionMs = pos.coerceAtLeast(0L),
        )
    }

    fun togglePlayPause() {
        val current = _state.value
        val mp = mediaPlayer ?: return
        if (!current.isActive) return
        if (current.isPlaying) {
            pause()
        } else {
            ActiveVoicePlaybackController.claim(stopCallback)
            runCatching {
                mp.start()
                mp.playbackParams = mp.playbackParams.setSpeed(current.playbackSpeed)
            }.onFailure {
                stopInternal()
                return
            }
            _state.value = current.copy(isPlaying = true)
            startProgressTicker()
        }
    }

    fun seekTo(filePath: String, positionMs: Long) {
        val current = _state.value
        if (current.filePath != filePath) return
        val mp = mediaPlayer ?: return
        val clamped = if (current.durationMs > 0L) {
            positionMs.coerceIn(0L, current.durationMs)
        } else {
            positionMs.coerceAtLeast(0L)
        }
        runCatching { mp.seekTo(clamped.toInt()) }
        _state.value = current.copy(positionMs = clamped)
    }

    fun setSpeed(speed: Float) {
        val current = _state.value
        if (!current.isActive) return
        _state.value = current.copy(playbackSpeed = speed)
        if (current.isPlaying) {
            mediaPlayer?.let { mp ->
                runCatching {
                    mp.playbackParams = mp.playbackParams.setSpeed(speed)
                }
            }
        }
    }

    fun cycleSpeed() {
        val nextSpeed = when (_state.value.playbackSpeed) {
            1f -> 1.5f
            1.5f -> 2f
            else -> 1f
        }
        setSpeed(nextSpeed)
    }

    fun stop() {
        ActiveVoicePlaybackController.release(stopCallback)
        stopInternal()
    }

    private fun stopInternal() {
        progressJob?.cancel()
        progressJob = null
        val mp = mediaPlayer
        mediaPlayer = null
        if (mp != null) {
            runCatching { mp.stop() }
            runCatching { mp.release() }
        }
        _state.value = GlobalAudioPlaybackState()
    }

    private fun startProgressTicker() {
        progressJob?.cancel()
        progressJob = scope.launch {
            while (isActive) {
                val mp = mediaPlayer
                val current = _state.value
                if (mp == null || !current.isPlaying) break
                val dur = runCatching { mp.duration.toLong() }.getOrDefault(current.durationMs)
                    .coerceAtLeast(current.durationMs)
                val pos = runCatching { mp.currentPosition.toLong() }.getOrDefault(current.positionMs)
                    .coerceIn(0L, dur.coerceAtLeast(1L))
                _state.value = current.copy(
                    positionMs = pos,
                    durationMs = dur,
                )
                delay(100L)
            }
        }
    }
}

@Composable
internal fun GlobalAudioPlaybackBar(
    audioState: GlobalAudioPlaybackState,
    onOpenChat: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = LocalHapticFeedback.current
    val progress = if (audioState.durationMs > 0L) {
        (audioState.positionMs.toFloat() / audioState.durationMs.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }
    val speedLabel = when (audioState.playbackSpeed) {
        1.5f -> "1.5x"
        2f -> "2x"
        else -> "1x"
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 0.dp,
            shadowElevation = 6.dp,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(22.dp))
                .clickable(enabled = audioState.chatRoute.isNotBlank()) {
                    onOpenChat(audioState.chatRoute)
                },
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 10.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .clickable {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            GlobalAudioPlaybackManager.togglePlayPause()
                        },
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        AnimatedContent(
                            targetState = audioState.isPlaying,
                            transitionSpec = {
                                (fadeIn() + scaleIn(initialScale = 0.78f)) togetherWith
                                    (fadeOut() + scaleOut(targetScale = 0.78f))
                            },
                            label = "globalAudioPlayIcon",
                        ) { playing ->
                            Icon(
                                imageVector = if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                contentDescription = if (playing) "Pause audio" else "Play audio",
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = audioState.title.ifBlank { "Voice message" },
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontFamily = GoogleSansFlex,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.SemiBold,
                            ),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        val timeText = if (audioState.durationMs > 0L) {
                            "${formatDuration(audioState.positionMs)} / ${formatDuration(audioState.durationMs)}"
                        } else {
                            formatDuration(audioState.positionMs)
                        }
                        Text(
                            text = timeText,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = GoogleSansFlex,
                                fontSize = 11.5.sp,
                            ),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }

                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(3.dp)
                            .clip(CircleShape),
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    )
                }

                Surface(
                    shape = RoundedCornerShape(50),
                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .clickable {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            GlobalAudioPlaybackManager.cycleSpeed()
                        },
                ) {
                    Text(
                        text = speedLabel,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFamily = GoogleSansFlex,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                        ),
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }

                IconButton(
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        GlobalAudioPlaybackManager.stop()
                    },
                    modifier = Modifier.size(32.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = "Stop audio playback",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}
