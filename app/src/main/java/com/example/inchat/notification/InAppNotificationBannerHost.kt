package com.example.inchat.notification

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.example.inchat.calls.CallStatus
import com.example.inchat.calls.InChatCallCoordinator
import com.example.inchat.ui.profile.InChatProfileAvatar
import com.example.inchat.ui.profile.ProfilePhotoCache
import com.example.inchat.ui.theme.GoogleSansFlex
import com.example.inchat.ui.theme.InChatMotion
import com.google.firebase.database.FirebaseDatabase
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun InAppNotificationBannerHost(
    currentUserId: String,
    onBannerClick: (InAppNotificationBanner) -> Unit,
) {
    val banner by InAppNotificationCenter.currentBanner.collectAsState()
    val visibleBanner = banner?.takeIf {
        it.recipientUserId == currentUserId &&
            !ActiveConversationTracker.shouldSuppressNotification(it.chatId, currentUserId)
    }
    var displayedBanner by remember { mutableStateOf<InAppNotificationBanner?>(null) }
    if (visibleBanner != null) {
        displayedBanner = visibleBanner
    }

    LaunchedEffect(visibleBanner?.id) {
        val currentId = visibleBanner?.id ?: return@LaunchedEffect
        delay(4_200L)
        InAppNotificationCenter.dismiss(currentId)
    }

    val scope = rememberCoroutineScope()
    val callState by InChatCallCoordinator.callState.collectAsState()
    val hasMinimizedCallBar =
        callState.isMinimized &&
            callState.status != CallStatus.IDLE &&
            callState.status != CallStatus.INCOMING_RINGING &&
            callState.status != CallStatus.ENDED
    val callBarOffsetDp by animateDpAsState(
        targetValue = if (hasMinimizedCallBar) 64.dp else 0.dp,
        animationSpec = InChatMotion.contentSpring(),
        label = "notificationBannerCallBarOffset",
    )
    val density = LocalDensity.current
    val dismissUpThresholdPx = with(density) { 36.dp.toPx() }
    val dismissUpTravelPx = with(density) { 120.dp.toPx() }
    val dismissSideThresholdPx = with(density) { 88.dp.toPx() }
    val dismissSideTravelPx = with(density) { 320.dp.toPx() }
    val maxDownRubberBandPx = with(density) { 12.dp.toPx() }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .zIndex(50f)
            .statusBarsPadding()
            .padding(top = callBarOffsetDp)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        contentAlignment = Alignment.TopCenter,
    ) {
        AnimatedVisibility(
            visible = visibleBanner != null,
            enter = slideInVertically(
                animationSpec = InChatMotion.dialogSpring(),
                initialOffsetY = { -it - 48 },
            ) + scaleIn(
                initialScale = 0.94f,
                transformOrigin = TransformOrigin(0.5f, 0f),
                animationSpec = InChatMotion.dialogSpring(),
            ) + fadeIn(
                animationSpec = InChatMotion.effectsSpring(stiffness = 600f),
            ),
            exit = slideOutVertically(
                animationSpec = InChatMotion.effectsSpring(stiffness = 460f),
                targetOffsetY = { -it - 48 },
            ) + scaleOut(
                targetScale = 0.94f,
                transformOrigin = TransformOrigin(0.5f, 0f),
                animationSpec = InChatMotion.effectsSpring(stiffness = 460f),
            ) + fadeOut(
                animationSpec = InChatMotion.effects(140),
            ),
        ) {
            displayedBanner?.let { active ->
                val offsetX = remember(active.id) { Animatable(0f) }
                val offsetY = remember(active.id) { Animatable(0f) }
                var dismissing by remember(active.id) { mutableStateOf(false) }

                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .graphicsLayer {
                            translationX = offsetX.value
                            translationY = offsetY.value
                            val xFade = (abs(offsetX.value) / dismissSideTravelPx).coerceIn(0f, 1f)
                            val yFade = ((-offsetY.value) / dismissUpTravelPx).coerceIn(0f, 1f)
                            alpha = (1f - maxOf(xFade, yFade)).coerceIn(0f, 1f)
                        }
                        .pointerInput(active.id) {
                            val dragChannel = Channel<Offset>(Channel.UNLIMITED)
                            coroutineScope {
                                launch {
                                    for (delta in dragChannel) {
                                        if (dismissing) continue
                                        val nextX = offsetX.value + delta.x
                                        val nextY = (offsetY.value + delta.y).coerceAtMost(maxDownRubberBandPx)
                                        offsetX.snapTo(nextX)
                                        offsetY.snapTo(nextY)
                                    }
                                }
                                detectDragGestures(
                                    onDragCancel = {
                                        if (!dismissing) {
                                            scope.launch {
                                                launch { offsetX.animateTo(0f, InChatMotion.contentSpring()) }
                                                launch { offsetY.animateTo(0f, InChatMotion.contentSpring()) }
                                            }
                                        }
                                    },
                                    onDragEnd = {
                                        if (dismissing) return@detectDragGestures
                                        when {
                                            offsetY.value < -dismissUpThresholdPx -> {
                                                dismissing = true
                                                scope.launch {
                                                    offsetY.animateTo(
                                                        -dismissUpTravelPx,
                                                        InChatMotion.effectsSpring(stiffness = 520f),
                                                    )
                                                    InAppNotificationCenter.dismiss(active.id)
                                                }
                                            }
                                            abs(offsetX.value) > dismissSideThresholdPx -> {
                                                dismissing = true
                                                val dir = if (offsetX.value >= 0f) 1f else -1f
                                                scope.launch {
                                                    offsetX.animateTo(
                                                        dir * dismissSideTravelPx,
                                                        InChatMotion.effectsSpring(stiffness = 520f),
                                                    )
                                                    InAppNotificationCenter.dismiss(active.id)
                                                }
                                            }
                                            else -> {
                                                scope.launch {
                                                    launch { offsetX.animateTo(0f, InChatMotion.contentSpring()) }
                                                    launch { offsetY.animateTo(0f, InChatMotion.contentSpring()) }
                                                }
                                            }
                                        }
                                    },
                                    onDrag = { change, dragAmount ->
                                        if (dismissing) return@detectDragGestures
                                        change.consume()
                                        dragChannel.trySend(dragAmount)
                                    },
                                )
                            }
                        }
                        .clip(RoundedCornerShape(24.dp))
                        .clickable(enabled = !dismissing) {
                            InAppNotificationCenter.dismiss(active.id)
                            onBannerClick(active)
                        },
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shadowElevation = 6.dp,
                    border = BorderStroke(
                        width = 1.dp,
                        color = MaterialTheme.colorScheme.outlineVariant,
                    ),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 12.dp, top = 10.dp, end = 6.dp, bottom = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val resolvedPhotoUrl by produceState(
                            initialValue = active.photoUrl,
                            key1 = active.id,
                            key2 = active.otherUserId,
                            key3 = active.isLocked,
                        ) {
                            if (active.isLocked || active.isGroup || active.otherUserId.isBlank()) {
                                value = ""
                                return@produceState
                            }
                            if (value.isNotBlank()) return@produceState
                            val cached = ProfilePhotoCache.getCachedPhotoStringAsync(active.otherUserId).orEmpty()
                            if (cached.isNotBlank()) {
                                value = cached
                                return@produceState
                            }
                            val fetched = withTimeoutOrNull(1_500L) {
                                runCatching {
                                    FirebaseDatabase.getInstance()
                                        .getReference("users")
                                        .child(active.otherUserId)
                                        .child("profilePhotoUrl")
                                        .get()
                                        .await()
                                        .getValue(String::class.java)
                                        .orEmpty()
                                }.getOrDefault("")
                            }.orEmpty()
                            if (fetched.isNotBlank()) {
                                ProfilePhotoCache.savePhotoForUser(active.otherUserId, fetched)
                                value = fetched
                            }
                        }

                        if (!active.isLocked && !active.isGroup && resolvedPhotoUrl.isNotBlank()) {
                            InChatProfileAvatar(
                                profilePhotoUrl = resolvedPhotoUrl,
                                modifier = Modifier
                                    .size(42.dp)
                                    .clip(CircleShape),
                                iconSize = 22.dp,
                                contentDescription = active.title,
                            )
                        } else {
                            Surface(
                                modifier = Modifier.size(42.dp),
                                shape = MaterialShapes.Cookie9Sided.toShape(),
                                color = MaterialTheme.colorScheme.primaryContainer,
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    when {
                                        active.isLocked -> {
                                            Icon(
                                                imageVector = Icons.Outlined.Lock,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                                modifier = Modifier.size(20.dp),
                                            )
                                        }
                                        active.isGroup -> {
                                            Icon(
                                                imageVector = Icons.Outlined.Group,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                                modifier = Modifier.size(20.dp),
                                            )
                                        }
                                        else -> {
                                            val initial = active.title
                                                .trim()
                                                .firstOrNull()
                                                ?.uppercaseChar()
                                                ?.toString()
                                                ?: "I"
                                            Text(
                                                text = initial,
                                                fontFamily = GoogleSansFlex,
                                                fontSize = 17.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        Spacer(Modifier.width(12.dp))

                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = active.title,
                                    fontFamily = GoogleSansFlex,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false),
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = "now",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                            Text(
                                text = active.body,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }

                        IconButton(
                            onClick = { InAppNotificationCenter.dismiss(active.id) },
                            modifier = Modifier.size(34.dp),
                            shapes = IconButtonDefaults.shapes(),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Close,
                                contentDescription = "Dismiss notification",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}
