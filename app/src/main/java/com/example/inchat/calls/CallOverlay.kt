package com.example.inchat.calls

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import androidx.compose.ui.zIndex
import androidx.core.content.ContextCompat
import com.example.inchat.ui.profile.InChatProfileAvatar
import com.example.inchat.ui.theme.GoogleSansFlex
import com.example.inchat.ui.theme.InChatMotion
import kotlinx.coroutines.delay
import java.util.Locale

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun InChatCallOverlay() {
    val callState by InChatCallCoordinator.callState.collectAsState()
    if (callState.status == CallStatus.IDLE) return

    val context = LocalContext.current
    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            InChatCallCoordinator.acceptIncomingCall(context)
        } else {
            InChatCallCoordinator.rejectIncomingCall()
        }
    }

    var elapsedSeconds by remember(callState.callId, callState.connectedAtMs) {
        mutableLongStateOf(0L)
    }

    LaunchedEffect(callState.status, callState.connectedAtMs) {
        if (callState.status == CallStatus.ACTIVE && callState.connectedAtMs > 0L) {
            while (true) {
                elapsedSeconds = ((System.currentTimeMillis() - callState.connectedAtMs) / 1000L)
                    .coerceAtLeast(0L)
                delay(1000L)
            }
        } else {
            elapsedSeconds = 0L
        }
    }

    val statusText = when (callState.status) {
        CallStatus.OUTGOING_RINGING -> if (callState.isPeerRinging) "Ringing…" else "Calling…"
        CallStatus.INCOMING_RINGING -> "Incoming audio call"
        CallStatus.CONNECTING -> "Connecting…"
        CallStatus.ACTIVE -> if (callState.connectionQuality == CallConnectionQuality.RECONNECTING) {
            "Reconnecting…"
        } else {
            formatCallDuration(elapsedSeconds)
        }
        CallStatus.ENDED -> callState.statusNote ?: "Call ended"
        CallStatus.IDLE -> ""
    }

    val statusPhase = Triple(
        callState.status,
        callState.isPeerRinging,
        callState.connectionQuality == CallConnectionQuality.RECONNECTING,
    )

    val canMinimize = callState.status != CallStatus.INCOMING_RINGING && callState.status != CallStatus.ENDED

    if (callState.isMinimized && canMinimize) {
        Popup(
            alignment = Alignment.TopCenter,
            properties = PopupProperties(
                focusable = false,
                clippingEnabled = true,
            ),
        ) {
            MinimizedInCallBar(
                callState = callState,
                statusText = statusText,
                onExpand = { InChatCallCoordinator.setMinimized(false) },
                onToggleMute = { InChatCallCoordinator.toggleMute() },
                onEndCall = { InChatCallCoordinator.endCall() },
            )
        }
        return
    }

    val dialogVisibleState = remember(callState.isMinimized) {
        MutableTransitionState(false).apply { targetState = true }
    }

    Dialog(
        onDismissRequest = {
            if (canMinimize) {
                InChatCallCoordinator.setMinimized(true)
            }
        },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
            dismissOnBackPress = canMinimize,
            dismissOnClickOutside = false,
        ),
    ) {
        AnimatedVisibility(
            visibleState = dialogVisibleState,
            enter = fadeIn(InChatMotion.effectsSpring()) +
                scaleIn(
                    initialScale = 0.96f,
                    animationSpec = InChatMotion.dialogSpring(),
                ),
            exit = fadeOut(InChatMotion.effects(140)),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background)
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(horizontal = 24.dp, vertical = 20.dp),
            ) {
                // Top bar: minimize button + encrypted pill + live connection strength
                Row(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    if (canMinimize) {
                        IconButton(
                            onClick = { InChatCallCoordinator.setMinimized(true) },
                            shapes = IconButtonDefaults.shapes(),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.KeyboardArrowDown,
                                contentDescription = "Minimize call",
                                tint = MaterialTheme.colorScheme.onBackground,
                                modifier = Modifier.size(28.dp),
                            )
                        }
                    } else {
                        Spacer(Modifier.width(48.dp))
                    }

                    Surface(
                        shape = RoundedCornerShape(50),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Lock,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(13.dp),
                            )
                            Text(
                                text = "Encrypted",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontFamily = GoogleSansFlex,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                    }

                    if (callState.status == CallStatus.ACTIVE) {
                        CallConnectionStrengthPill(
                            quality = callState.connectionQuality,
                            rttMs = callState.connectionRttMs,
                        )
                    } else {
                        Spacer(Modifier.width(48.dp))
                    }
                }

                // Center peer avatar with M3 Expressive pulsing rings + emphasized typography
                Column(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(bottom = 48.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    ExpressiveCallAvatar(
                        photoUrl = callState.peerPhotoUrl,
                        peerName = callState.peerName,
                        isRinging = callState.status == CallStatus.INCOMING_RINGING ||
                            callState.status == CallStatus.OUTGOING_RINGING,
                        isActive = callState.status == CallStatus.ACTIVE,
                    )

                    Spacer(Modifier.height(28.dp))

                    Text(
                        text = callState.peerName.ifBlank { "InChat user" },
                        color = MaterialTheme.colorScheme.onBackground,
                        fontFamily = GoogleSansFlex,
                        fontSize = 28.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )

                    Spacer(Modifier.height(10.dp))

                    val statusFadeSpec = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
                    AnimatedContent(
                        targetState = statusPhase,
                        transitionSpec = {
                            fadeIn(statusFadeSpec) togetherWith fadeOut(statusFadeSpec)
                        },
                        label = "callStatusPhase",
                    ) { (phaseStatus, peerRinging, isReconnecting) ->
                        val isErrorStatus = phaseStatus == CallStatus.ACTIVE && isReconnecting
                        val displayStatus = when (phaseStatus) {
                            CallStatus.OUTGOING_RINGING -> if (peerRinging) "Ringing…" else "Calling…"
                            CallStatus.INCOMING_RINGING -> "Incoming audio call"
                            CallStatus.CONNECTING -> "Connecting…"
                            CallStatus.ACTIVE -> if (isReconnecting) {
                                "Reconnecting…"
                            } else {
                                formatCallDuration(elapsedSeconds)
                            }
                            CallStatus.ENDED -> callState.statusNote ?: "Call ended"
                            CallStatus.IDLE -> ""
                        }
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = when {
                                isErrorStatus -> MaterialTheme.colorScheme.errorContainer
                                phaseStatus == CallStatus.ACTIVE -> MaterialTheme.colorScheme.primaryContainer
                                phaseStatus == CallStatus.INCOMING_RINGING -> MaterialTheme.colorScheme.secondaryContainer
                                else -> MaterialTheme.colorScheme.surfaceContainerHigh
                            },
                        ) {
                            Text(
                                text = displayStatus,
                                color = when {
                                    isErrorStatus -> MaterialTheme.colorScheme.onErrorContainer
                                    phaseStatus == CallStatus.ACTIVE -> MaterialTheme.colorScheme.onPrimaryContainer
                                    phaseStatus == CallStatus.INCOMING_RINGING -> MaterialTheme.colorScheme.onSecondaryContainer
                                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                fontFamily = GoogleSansFlex,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                style = TextStyle(fontFeatureSettings = "tnum"),
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                            )
                        }
                    }
                }

                // Bottom call controls
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(bottom = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    if (callState.status == CallStatus.INCOMING_RINGING) {
                        IncomingCallActionDock(
                            onDecline = { InChatCallCoordinator.rejectIncomingCall() },
                            onAccept = {
                                val hasMic = ContextCompat.checkSelfPermission(
                                    context,
                                    Manifest.permission.RECORD_AUDIO,
                                ) == PackageManager.PERMISSION_GRANTED
                                if (hasMic) {
                                    InChatCallCoordinator.acceptIncomingCall(context)
                                } else {
                                    micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                }
                            },
                        )
                    } else if (callState.status != CallStatus.ENDED) {
                        val muteCorner by animateDpAsState(
                            targetValue = if (callState.isMuted) 18.dp else 30.dp,
                            animationSpec = InChatMotion.pressSpring(),
                            label = "muteCorner",
                        )
                        val muteContainerColor by animateColorAsState(
                            targetValue = if (callState.isMuted) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHighest
                            },
                            animationSpec = InChatMotion.effectsSpring(),
                            label = "muteContainerColor",
                        )
                        val muteContentColor by animateColorAsState(
                            targetValue = if (callState.isMuted) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                            animationSpec = InChatMotion.effectsSpring(),
                            label = "muteContentColor",
                        )

                        val speakerCorner by animateDpAsState(
                            targetValue = if (callState.isSpeakerOn) 18.dp else 30.dp,
                            animationSpec = InChatMotion.pressSpring(),
                            label = "speakerCorner",
                        )
                        val speakerContainerColor by animateColorAsState(
                            targetValue = if (callState.isSpeakerOn) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHighest
                            },
                            animationSpec = InChatMotion.effectsSpring(),
                            label = "speakerContainerColor",
                        )
                        val speakerContentColor by animateColorAsState(
                            targetValue = if (callState.isSpeakerOn) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                            animationSpec = InChatMotion.effectsSpring(),
                            label = "speakerContentColor",
                        )

                        Surface(
                            shape = RoundedCornerShape(32.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 18.dp, horizontal = 16.dp),
                                horizontalArrangement = Arrangement.SpaceEvenly,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                CallActionButton(
                                    icon = if (callState.isMuted) Icons.Filled.MicOff else Icons.Filled.Mic,
                                    label = if (callState.isMuted) "Unmute" else "Mute",
                                    containerColor = muteContainerColor,
                                    contentColor = muteContentColor,
                                    width = 60.dp,
                                    height = 60.dp,
                                    shape = RoundedCornerShape(muteCorner),
                                    onClick = { InChatCallCoordinator.toggleMute() },
                                )

                                CallActionButton(
                                    icon = Icons.Filled.CallEnd,
                                    label = "End",
                                    containerColor = MaterialTheme.colorScheme.error,
                                    contentColor = MaterialTheme.colorScheme.onError,
                                    width = 84.dp,
                                    height = 60.dp,
                                    shape = RoundedCornerShape(30.dp),
                                    onClick = { InChatCallCoordinator.endCall() },
                                )

                                CallActionButton(
                                    icon = Icons.AutoMirrored.Filled.VolumeUp,
                                    label = "Speaker",
                                    containerColor = speakerContainerColor,
                                    contentColor = speakerContentColor,
                                    width = 60.dp,
                                    height = 60.dp,
                                    shape = RoundedCornerShape(speakerCorner),
                                    onClick = { InChatCallCoordinator.toggleSpeaker() },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ExpressiveCallAvatar(
    photoUrl: String,
    peerName: String,
    isRinging: Boolean,
    isActive: Boolean,
) {
    val pulseTransition = rememberInfiniteTransition(label = "avatarPulse")
    val outerScale by pulseTransition.animateFloat(
        initialValue = 1.0f,
        targetValue = 1.32f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1600, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "outerScale",
    )
    val outerAlpha by pulseTransition.animateFloat(
        initialValue = 0.42f,
        targetValue = 0.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1600, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "outerAlpha",
    )
    val innerScale by pulseTransition.animateFloat(
        initialValue = 1.0f,
        targetValue = 1.18f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1600, delayMillis = 350, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "innerScale",
    )
    val innerAlpha by pulseTransition.animateFloat(
        initialValue = 0.28f,
        targetValue = 0.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1600, delayMillis = 350, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "innerAlpha",
    )

    Box(
        modifier = Modifier.size(168.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (isRinging) {
            Box(
                modifier = Modifier
                    .size(132.dp)
                    .graphicsLayer {
                        scaleX = outerScale
                        scaleY = outerScale
                        alpha = outerAlpha
                    }
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer),
            )
            Box(
                modifier = Modifier
                    .size(132.dp)
                    .graphicsLayer {
                        scaleX = innerScale
                        scaleY = innerScale
                        alpha = innerAlpha
                    }
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary),
            )
        }

        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            border = BorderStroke(
                width = if (isActive) 2.5.dp else 1.5.dp,
                color = if (isActive || isRinging) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.outlineVariant
                },
            ),
            modifier = Modifier.size(132.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                InChatProfileAvatar(
                    profilePhotoUrl = photoUrl,
                    modifier = Modifier.size(122.dp),
                    iconSize = 56.dp,
                    contentDescription = peerName,
                )
            }
        }
    }
}

@Composable
private fun IncomingCallActionDock(
    onDecline: () -> Unit,
    onAccept: () -> Unit,
) {
    val acceptPulseTransition = rememberInfiniteTransition(label = "acceptPulse")
    val acceptScale by acceptPulseTransition.animateFloat(
        initialValue = 1.0f,
        targetValue = 1.06f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 900, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "acceptScale",
    )

    Surface(
        shape = RoundedCornerShape(36.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 20.dp, horizontal = 24.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CallActionButton(
                icon = Icons.Filled.CallEnd,
                label = "Decline",
                containerColor = MaterialTheme.colorScheme.errorContainer,
                contentColor = MaterialTheme.colorScheme.onErrorContainer,
                width = 76.dp,
                height = 68.dp,
                shape = RoundedCornerShape(24.dp),
                onClick = onDecline,
            )

            Box(
                modifier = Modifier.graphicsLayer {
                    scaleX = acceptScale
                    scaleY = acceptScale
                },
            ) {
                CallActionButton(
                    icon = Icons.Filled.Call,
                    label = "Answer",
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    width = 88.dp,
                    height = 68.dp,
                    shape = RoundedCornerShape(28.dp),
                    onClick = onAccept,
                )
            }
        }
    }
}

@Composable
private fun CallConnectionStrengthPill(
    quality: CallConnectionQuality,
    rttMs: Int?,
) {
    val activeBars = when (quality) {
        CallConnectionQuality.EXCELLENT -> 4
        CallConnectionQuality.GOOD -> 3
        CallConnectionQuality.FAIR -> 2
        CallConnectionQuality.POOR -> 1
        CallConnectionQuality.RECONNECTING -> 0
        CallConnectionQuality.UNKNOWN -> 3
    }
    val accentColor by animateColorAsState(
        targetValue = when (quality) {
            CallConnectionQuality.EXCELLENT,
            CallConnectionQuality.GOOD,
            CallConnectionQuality.UNKNOWN -> MaterialTheme.colorScheme.primary
            CallConnectionQuality.FAIR -> MaterialTheme.colorScheme.tertiary
            CallConnectionQuality.POOR,
            CallConnectionQuality.RECONNECTING -> MaterialTheme.colorScheme.error
        },
        animationSpec = InChatMotion.effectsSpring(),
        label = "signalAccentColor",
    )
    val label = when (quality) {
        CallConnectionQuality.EXCELLENT -> if (rttMs != null) "${rttMs}ms" else "HD"
        CallConnectionQuality.GOOD -> if (rttMs != null) "${rttMs}ms" else "Good"
        CallConnectionQuality.FAIR -> if (rttMs != null) "${rttMs}ms" else "Fair"
        CallConnectionQuality.POOR -> "Weak"
        CallConnectionQuality.RECONNECTING -> "Retry"
        CallConnectionQuality.UNKNOWN -> "HD"
    }

    Surface(
        shape = RoundedCornerShape(50),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Row(
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                modifier = Modifier.height(12.dp),
            ) {
                val barHeights = listOf(4.dp, 6.5.dp, 9.dp, 12.dp)
                barHeights.forEachIndexed { index, barHeight ->
                    val isLit = index < activeBars
                    Box(
                        modifier = Modifier
                            .width(2.5.dp)
                            .height(barHeight)
                            .clip(RoundedCornerShape(50))
                            .background(
                                if (isLit) {
                                    accentColor
                                } else {
                                    MaterialTheme.colorScheme.outlineVariant
                                },
                            ),
                    )
                }
            }
            Text(
                text = label,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontFamily = GoogleSansFlex,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun MinimizedInCallBar(
    callState: CallUiState,
    statusText: String,
    onExpand: () -> Unit,
    onToggleMute: () -> Unit,
    onEndCall: () -> Unit,
) {
    val barVisibleState = remember(callState.callId) {
        MutableTransitionState(false).apply { targetState = true }
    }
    AnimatedVisibility(
        visibleState = barVisibleState,
        enter = slideInVertically(
            initialOffsetY = { -it },
            animationSpec = InChatMotion.dialogSpring(),
        ) + fadeIn(InChatMotion.effectsSpring()),
        exit = slideOutVertically(
            targetOffsetY = { -it },
            animationSpec = InChatMotion.effectsSpring(stiffness = 460f),
        ) + fadeOut(InChatMotion.effects(140)),
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 14.dp, vertical = 8.dp)
            .zIndex(50f),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(50))
                .clickable(onClick = onExpand),
            shape = RoundedCornerShape(50),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            shadowElevation = 0.dp,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                InChatProfileAvatar(
                    profilePhotoUrl = callState.peerPhotoUrl,
                    modifier = Modifier.size(34.dp),
                    iconSize = 18.dp,
                    contentDescription = callState.peerName,
                )
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = callState.peerName.ifBlank { "InChat call" },
                        color = MaterialTheme.colorScheme.onSurface,
                        fontFamily = GoogleSansFlex,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = statusText,
                        color = if (callState.connectionQuality == CallConnectionQuality.RECONNECTING) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.primary
                        },
                        fontFamily = GoogleSansFlex,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                    )
                }

                IconButton(
                    onClick = onToggleMute,
                    modifier = Modifier.size(36.dp),
                    shapes = IconButtonDefaults.shapes(),
                ) {
                    Icon(
                        imageVector = if (callState.isMuted) Icons.Filled.MicOff else Icons.Filled.Mic,
                        contentDescription = if (callState.isMuted) "Unmute" else "Mute",
                        tint = if (callState.isMuted) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                        modifier = Modifier.size(18.dp),
                    )
                }

                Spacer(Modifier.width(4.dp))

                Surface(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onEndCall),
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.error,
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Filled.CallEnd,
                            contentDescription = "End call",
                            tint = MaterialTheme.colorScheme.onError,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CallActionButton(
    icon: ImageVector,
    label: String,
    containerColor: Color,
    contentColor: Color,
    width: Dp,
    height: Dp,
    shape: Shape = CircleShape,
    onClick: () -> Unit,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Surface(
            modifier = Modifier
                .width(width)
                .height(height)
                .clip(shape)
                .clickable(onClick = onClick),
            shape = shape,
            color = containerColor,
            shadowElevation = 0.dp,
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = contentColor,
                    modifier = Modifier.size(26.dp),
                )
            }
        }

        Text(
            text = label,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontFamily = GoogleSansFlex,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}

private fun formatCallDuration(totalSeconds: Long): String {
    val minutes = totalSeconds / 60L
    val seconds = totalSeconds % 60L
    return String.format(Locale.US, "%02d:%02d", minutes, seconds)
}
