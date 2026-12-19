package com.example.inchat.ui.chat

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import coil.compose.AsyncImage
import kotlin.math.abs
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Reply
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import androidx.compose.ui.zIndex
import com.example.inchat.crypto.EncryptedMessageDeliveryStatus
import com.example.inchat.data.model.Message
import com.example.inchat.data.repository.ChatRepository
import com.example.inchat.ui.profile.InChatProfileAvatar
import com.example.inchat.ui.theme.GoogleSansFlex
import com.example.inchat.ui.theme.InChatMotion
import com.example.inchat.ui.theme.ThemePreferences

@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SwipeableMessageBubble(
    message: Message,
    isMe: Boolean,
    deliveryStatus: MessageDeliveryStatus,
    readTimestamp: Long = 0L,
    currentTimeMillis: Long = 0L,
    currentUserId: String,
    chatTheme: ChatTheme,
    onReply: () -> Unit,
    onMediaReply: ((String, (Boolean, String?) -> Unit) -> Unit)? = null,
    onLongClick: () -> Unit,
    onLongClickWithBounds: ((IntRect?) -> Unit)? = null,
    onQuotedReplyClick: (String) -> Unit,
    onReactionClick: (String) -> Unit,
    isFirstInGroup: Boolean = true,
    isLastInGroup: Boolean = true,
    isGroupChat: Boolean = false,
    senderPhotoUrl: String = "",
    showSenderName: Boolean = false,
    onSenderClick: (() -> Unit)? = null,
    onMentionClick: ((String) -> Unit)? = null,
    onClick: () -> Unit = {},
    isSelected: Boolean = false,
    isActionTarget: Boolean = false,
    isSelectionMode: Boolean = false,
    canSwipeToReply: Boolean = true,
    isFailedOutgoing: Boolean = false,
    searchQuery: String = "",
    isSearchMatchFocused: Boolean = false,
    shouldAutoPlayAudio: Boolean = false,
    onAutoPlayAudioConsumed: () -> Unit = {},
    onAudioPlaybackCompleted: () -> Unit = {},
    encryptedDeliveryStatus: EncryptedMessageDeliveryStatus? = null,
    isStarred: Boolean = false,
    repliedMessage: Message? = null,
) {
    val density =
        LocalDensity.current
    val chatFontSizeSp by ThemePreferences.chatFontSizeSp.collectAsState()
    val alwaysShowTimestamps by ChatPreferencesStore.alwaysShowTimestamps.collectAsState()
    val largeEmojiEnabled by ChatPreferencesStore.largeEmoji.collectAsState()
    val messageFontSize = chatFontSizeSp.sp
    val messageLineHeight = (chatFontSizeSp * 1.31f).sp


    val replyTriggerDistancePx =
        with(density) {
            54.dp.toPx()
        }

    val replyTravelDistancePx =
        with(density) {
            76.dp.toPx()
        }

    var replySwipeOffsetPx by remember(message.id) {
        mutableFloatStateOf(0f)
    }
    var replyArmed by remember(message.id) {
        mutableStateOf(false)
    }
    var replyResetJob by remember(message.id) {
        mutableStateOf<Job?>(null)
    }
    var showTimestampOnTap by remember(message.id) {
        mutableStateOf(false)
    }
    val bubbleCoordinatesHolder = remember(message.id) {
        object {
            var coordinates: LayoutCoordinates? = null
        }
    }
    fun currentBubbleBounds(): IntRect? {
        val coords = bubbleCoordinatesHolder.coordinates ?: return null
        if (!coords.isAttached) return null
        val rect = coords.boundsInWindow()
        return IntRect(
            rect.left.roundToInt(),
            rect.top.roundToInt(),
            rect.right.roundToInt(),
            rect.bottom.roundToInt(),
        )
    }
    val latestOnMentionClick by rememberUpdatedState(onMentionClick)
    val triggerLongClick: () -> Unit = {
        if (isSelectionMode) {
            onLongClick()
        } else if (onLongClickWithBounds != null) {
            onLongClickWithBounds.invoke(currentBubbleBounds())
        } else {
            onLongClick()
        }
    }
    val showMetadata = alwaysShowTimestamps || showTimestampOnTap || replySwipeOffsetPx > 12f || isStarred
    val bubbleOnClick = {
        if (isSelectionMode || isFailedOutgoing) {
            onClick()
        } else {
            showTimestampOnTap = !showTimestampOnTap
            onClick()
        }
    }
    val replyHaptics = LocalHapticFeedback.current
    val replyResetScope = rememberCoroutineScope()

    fun settleReplySwipe() {
        val releaseOffset = replySwipeOffsetPx
        replyResetJob?.cancel()
        replyResetJob = replyResetScope.launch {
            animate(
                initialValue = releaseOffset,
                targetValue = 0f,
                animationSpec = spring(
                    dampingRatio = 0.82f,
                    stiffness = Spring.StiffnessMedium
                )
            ) { value, _ ->
                replySwipeOffsetPx = value
            }
        }
    }

    Box(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(top = if (isFirstInGroup) 8.dp else 0.dp)
                /*
                 * This detector handles only the message's
                 * center-directed reply swipe.
                 */
                .then(
                    if (canSwipeToReply) {
                        Modifier.pointerInput(
                            message.id,
                            isMe,
                            replyTriggerDistancePx,
                            replyTravelDistancePx
                        ) {
                            val touchSlop = viewConfiguration.touchSlop
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                var lockDecided = false
                                var lockedHorizontal = false
                                var rawDragPx = 0f
                                var lastX = down.position.x

                                while (true) {
                                    val event = awaitPointerEvent(PointerEventPass.Main)
                                    val change = event.changes.firstOrNull { it.id == down.id }
                                        ?: event.changes.firstOrNull()
                                        ?: break

                                    if (!change.pressed) {
                                        if (lockedHorizontal) {
                                            val shouldReply = replyArmed
                                            replyArmed = false
                                            if (shouldReply) {
                                                onReply()
                                            }
                                            settleReplySwipe()
                                        }
                                        break
                                    }

                                    val dx = change.position.x - lastX
                                    val dy = change.position.y - down.position.y
                                    lastX = change.position.x

                                    if (!lockDecided) {
                                        val totalDx = change.position.x - down.position.x
                                        val totalDy = dy
                                        val absDx = abs(totalDx)
                                        val absDy = abs(totalDy)
                                        if (absDy > touchSlop && absDy >= absDx) {
                                            return@awaitEachGesture
                                        }
                                        if (absDx > touchSlop && absDx > absDy * 1.2f) {
                                            val movingTowardCenter =
                                                if (isMe) totalDx < 0f else totalDx > 0f
                                            if (!movingTowardCenter) {
                                                return@awaitEachGesture
                                            }
                                            lockDecided = true
                                            lockedHorizontal = true
                                            replyArmed = false
                                            replyResetJob?.cancel()
                                            rawDragPx = (absDx - touchSlop).coerceAtLeast(0f)
                                        }
                                    } else if (lockedHorizontal) {
                                        change.consume()
                                        val signedDx = if (isMe) -dx else dx
                                        rawDragPx = (rawDragPx + signedDx).coerceAtLeast(0f)
                                    }

                                    if (lockedHorizontal) {
                                        val nextOffset = if (rawDragPx <= replyTriggerDistancePx) {
                                            rawDragPx
                                        } else {
                                            val extra = rawDragPx - replyTriggerDistancePx
                                            val maxExtra = (replyTravelDistancePx - replyTriggerDistancePx).coerceAtLeast(1f)
                                            val damped = maxExtra * (1f - kotlin.math.exp(-extra / (maxExtra * 1.4f)))
                                            replyTriggerDistancePx + damped
                                        }
                                        replySwipeOffsetPx = nextOffset

                                        val reachedReplyThreshold = nextOffset >= replyTriggerDistancePx
                                        if (reachedReplyThreshold && !replyArmed) {
                                            replyArmed = true
                                            replyHaptics.performHapticFeedback(
                                                HapticFeedbackType.TextHandleMove
                                            )
                                        } else if (!reachedReplyThreshold && replyArmed) {
                                            replyArmed = false
                                        }
                                    }
                                }
                                if (lockedHorizontal) {
                                    replyArmed = false
                                    settleReplySwipe()
                                }
                            }
                        }
                    } else {
                        Modifier
                    }
                )
    ) {
        /* Keep message bubbles comfortably sized on normal screens, with compact WhatsApp-style sizing for visual media. */
        val containerMaxWidth = (LocalConfiguration.current.screenWidthDp.dp - 24.dp).coerceAtLeast(160.dp)
        val selectionReserve = if (isSelectionMode) 34.dp else 0.dp
        val groupAvatarReserve = if (isGroupChat && !isMe) 34.dp else 0.dp
        val availableBubbleWidth =
            (containerMaxWidth - selectionReserve - groupAvatarReserve - 8.dp).coerceAtLeast(120.dp)
        val maxBubbleWidth =
            (containerMaxWidth * 0.80f)
                .coerceAtLeast(68.dp)
                .coerceAtMost(340.dp)
                .coerceAtMost(availableBubbleWidth)
        val isVisualMediaAttachment =
            message.attachment?.type in setOf("photo", "video") &&
                message.attachment?.viewOnce != true
        val isFileAttachment =
            message.attachment?.type == "file" &&
                message.attachment?.viewOnce != true
        val isAudioAttachment = message.attachment?.type == "audio"
        val isViewOnceAttachment = message.attachment?.viewOnce == true
        val effectiveBubbleMaxWidth =
            when {
                isVisualMediaAttachment ->
                    (containerMaxWidth * 0.52f).coerceIn(160.dp, 196.dp).coerceAtMost(availableBubbleWidth)
                isFileAttachment ->
                    (containerMaxWidth * 0.72f).coerceIn(196.dp, 272.dp).coerceAtMost(availableBubbleWidth)
                isAudioAttachment ->
                    (containerMaxWidth * 0.68f).coerceIn(196.dp, 256.dp).coerceAtMost(availableBubbleWidth)
                isViewOnceAttachment ->
                    (containerMaxWidth * 0.62f).coerceIn(120.dp, 224.dp).coerceAtMost(availableBubbleWidth)
                else -> maxBubbleWidth
            }

        /*
         * The timestamp is revealed immediately beside the
         * bubble's trailing edge. This keeps times readable and
         * prevents the bubble or time from being clipped.
         */
        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .then(
                        if (isSelectionMode) {
                            Modifier.clickable(
                                interactionSource = null,
                                indication = null,
                                onClick = onClick,
                            )
                        } else {
                            Modifier
                        }
                    )
                    .graphicsLayer {
                        translationX =
                            if (isMe) {
                                -replySwipeOffsetPx
                            } else {
                                replySwipeOffsetPx
                            }
                    }
                    .zIndex(1f)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AnimatedVisibility(
                    visible = isSelectionMode,
                    enter = fadeIn(InChatMotion.effects(140)) +
                        expandHorizontally(InChatMotion.contentSpring()),
                    exit = fadeOut(InChatMotion.effects(110)) +
                        shrinkHorizontally(InChatMotion.contentSpring()),
                ) {
                    val checkBgColor by animateColorAsState(
                        targetValue = if (isSelected) {
                            chatTheme.statusAccentColor
                        } else {
                            Color.Transparent
                        },
                        animationSpec = InChatMotion.effects(150),
                        label = "messageChecklistBg"
                    )
                    val checkBorderColor by animateColorAsState(
                        targetValue = if (isSelected) {
                            chatTheme.statusAccentColor
                        } else {
                            chatTheme.secondaryTextColor.copy(alpha = 0.55f)
                        },
                        animationSpec = InChatMotion.effects(150),
                        label = "messageChecklistBorder"
                    )
                    Box(
                        modifier = Modifier
                            .padding(start = 2.dp, end = 10.dp)
                            .size(22.dp)
                            .clip(CircleShape)
                            .background(checkBgColor)
                            .border(
                                width = 1.8.dp,
                                color = checkBorderColor,
                                shape = CircleShape,
                            )
                            .clickable(
                                interactionSource = null,
                                indication = null,
                                onClick = onClick,
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (isSelected) {
                            Icon(
                                imageVector = Icons.Default.Check,
                                contentDescription = "Selected",
                                modifier = Modifier.size(14.dp),
                                tint = chatTheme.onStatusAccentColor,
                            )
                        }
                    }
                }

            Box(modifier = Modifier.weight(1f)) {
            Row(
                modifier = Modifier
                    .align(if (isMe) Alignment.CenterEnd else Alignment.CenterStart),
                verticalAlignment = Alignment.Bottom,
            ) {
                val audioWidth = effectiveBubbleMaxWidth
                if (isGroupChat && !isMe) {
                    Box(
                        modifier = Modifier
                            .width(34.dp)
                            .padding(end = 6.dp),
                        contentAlignment = Alignment.BottomCenter,
                    ) {
                        if (isLastInGroup) {
                            if (senderPhotoUrl.isNotBlank()) {
                                InChatProfileAvatar(
                                    profilePhotoUrl = senderPhotoUrl,
                                    modifier = Modifier
                                        .size(28.dp)
                                        .then(
                                            if (onSenderClick != null) {
                                                Modifier.clickable(onClick = onSenderClick)
                                            } else {
                                                Modifier
                                            }
                                        ),
                                    iconSize = 16.dp,
                                    contentDescription = message.senderNickname,
                                )
                            } else {
                                val initials = remember(message.senderNickname) {
                                    message.senderNickname
                                        .trim()
                                        .split(BUBBLE_WHITESPACE_REGEX)
                                        .filter { it.isNotBlank() }
                                        .take(2)
                                        .joinToString("") { it.first().uppercase() }
                                        .ifBlank { "?" }
                                }
                                Surface(
                                    modifier = Modifier
                                        .size(28.dp)
                                        .then(
                                            if (onSenderClick != null) {
                                                Modifier.clickable(onClick = onSenderClick)
                                            } else {
                                                Modifier
                                            }
                                        ),
                                    shape = MaterialShapes.Cookie9Sided.toShape(),
                                    color = chatTheme.chromeContainerColor,
                                    contentColor = chatTheme.chromeOnContainerColor,
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text(
                                            text = initials,
                                            fontFamily = GoogleSansFlex,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            Column(
                modifier =
                    Modifier
                        .then(
                            if (isAudioAttachment) {
                                Modifier.width(audioWidth)
                            } else {
                                Modifier.widthIn(max = effectiveBubbleMaxWidth)
                            }
                        )
            ) {
                // Sender name sits cleanly above the first bubble in a group.
                if (showSenderName && message.senderNickname.isNotBlank()) {
                    Text(
                        text = message.senderNickname,
                        modifier = Modifier
                            .padding(start = 8.dp, bottom = 3.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .then(
                                if (onSenderClick != null) {
                                    Modifier.clickable(onClick = onSenderClick)
                                } else {
                                    Modifier
                                }
                            )
                            .padding(horizontal = 4.dp, vertical = 1.dp),
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFamily = GoogleSansFlex,
                            fontSize = 12.sp,
                            lineHeight = 15.sp,
                            letterSpacing = 0.05.sp
                        ),
                        fontWeight = FontWeight.Medium,
                        color = chatTheme.secondaryTextColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                val groupIncomingBg = chatTheme.incomingBubbleColor
                val groupIncomingText = chatTheme.incomingTextColor
                val outerCorner = 24.dp
                val innerCorner = 10.dp
                val bubbleShape: Shape = if (isMe) {
                    RoundedCornerShape(
                        topStart = outerCorner,
                        bottomStart = outerCorner,
                        topEnd = if (isFirstInGroup) outerCorner else innerCorner,
                        bottomEnd = if (isLastInGroup) outerCorner else innerCorner,
                    )
                } else {
                    RoundedCornerShape(
                        topEnd = outerCorner,
                        bottomEnd = outerCorner,
                        topStart = if (isFirstInGroup) outerCorner else innerCorner,
                        bottomStart = if (isLastInGroup) outerCorner else innerCorner,
                    )
                }
                val nestedMediaShape: Shape = if (isMe) {
                    RoundedCornerShape(
                        topStart = 17.dp,
                        bottomStart = 17.dp,
                        topEnd = if (isFirstInGroup) 17.dp else 7.dp,
                        bottomEnd = if (isLastInGroup) 17.dp else 7.dp,
                    )
                } else {
                    RoundedCornerShape(
                        topEnd = 17.dp,
                        bottomEnd = 17.dp,
                        topStart = if (isFirstInGroup) 17.dp else 7.dp,
                        bottomStart = if (isLastInGroup) 17.dp else 7.dp,
                    )
                }
                val bubbleBackground = if (isMe) {
                    chatTheme.outgoingBubbleColor
                } else {
                    groupIncomingBg
                }
                val targetBubbleAlpha = if (isActionTarget) 0f else 1f
                val bubbleTextColor = if (isMe) {
                    chatTheme.outgoingTextColor
                } else {
                    groupIncomingText
                }

                val sharedProfile = remember(message.text, message.attachment) {
                    if (message.attachment == null) {
                        parseSharedProfileMessage(message.text)
                    } else {
                        null
                    }
                }
                val sharedLocation = remember(message.text, message.attachment) {
                    if (message.attachment == null) {
                        parseSharedLocationMessage(message.text)
                    } else {
                        null
                    }
                }

                val heroKind = remember(
                    message.text,
                    message.attachment,
                    message.replyTo,
                    message.forwarded,
                    searchQuery,
                    sharedProfile,
                    sharedLocation,
                    largeEmojiEnabled,
                ) {
                    if (
                        sharedProfile == null &&
                        sharedLocation == null &&
                        message.attachment == null &&
                        message.replyTo == null &&
                        !message.forwarded &&
                        searchQuery.isBlank()
                    ) {
                        classifyHeroMessage(message.text).let { kind ->
                            if (kind == HeroMessageKind.EMOJI_ONLY && !largeEmojiEnabled) {
                                HeroMessageKind.NONE
                            } else {
                                kind
                            }
                        }
                    } else {
                        HeroMessageKind.NONE
                    }
                }

                val isMediaOnlyVisual =
                    message.attachment?.type in setOf("photo", "video") &&
                        message.attachment?.viewOnce != true &&
                        message.text.isBlank() &&
                        message.replyTo == null

                val isFileOnly =
                    message.attachment?.type == "file" &&
                        message.attachment?.viewOnce != true &&
                        message.text.isBlank() &&
                        message.replyTo == null &&
                        !message.forwarded

                val isLocationOnly =
                    sharedLocation != null &&
                        message.replyTo == null &&
                        !message.forwarded

                val actionShadowElevation = 0.dp
                val effectiveBorderColor = when {
                    isSearchMatchFocused -> chatTheme.statusAccentColor
                    else -> Color.Transparent
                }
                val effectiveBorderWidth = when {
                    isSearchMatchFocused -> 1.6.dp
                    else -> 0.dp
                }

                val linkPreviewsEnabled by LinkPreviewStore.enabled.collectAsState()
                val firstHttpsUrl = remember(
                    message.text,
                    linkPreviewsEnabled,
                    sharedProfile,
                    sharedLocation,
                    message.attachment,
                ) {
                    if (
                        linkPreviewsEnabled &&
                        sharedProfile == null &&
                        sharedLocation == null &&
                        message.attachment == null &&
                        message.text.isNotBlank()
                    ) {
                        extractFirstHttpsUrl(message.text)
                    } else {
                        null
                    }
                }
                var linkPreview by remember(firstHttpsUrl, linkPreviewsEnabled) {
                    mutableStateOf(
                        if (linkPreviewsEnabled && firstHttpsUrl != null) {
                            LinkPreviewStore.getCached(firstHttpsUrl)
                        } else {
                            null
                        }
                    )
                }
                LaunchedEffect(firstHttpsUrl, linkPreviewsEnabled) {
                    linkPreview = if (linkPreviewsEnabled && firstHttpsUrl != null) {
                        LinkPreviewStore.fetchPreview(firstHttpsUrl)
                    } else {
                        null
                    }
                }

                val canInlineMetadata =
                    linkPreview == null &&
                    sharedProfile == null &&
                    sharedLocation == null &&
                        message.attachment == null &&
                        message.replyTo == null &&
                        !message.forwarded &&
                        message.text.isNotBlank() &&
                        !message.text.contains('\n') &&
                        message.text.length <= 24

                if (heroKind != HeroMessageKind.NONE) {
                    Surface(
                        modifier = Modifier
                            .align(if (isMe) Alignment.End else Alignment.Start)
                            .onGloballyPositioned { coords ->
                                bubbleCoordinatesHolder.coordinates = coords
                            }
                            .graphicsLayer {
                                alpha = targetBubbleAlpha
                            }
                            .clip(bubbleShape)
                            .combinedClickable(
                                interactionSource = null,
                                indication = null,
                                onClick = bubbleOnClick,
                                onLongClick = triggerLongClick
                            ),
                        shape = bubbleShape,
                        color = Color.Transparent,
                        tonalElevation = 0.dp,
                        shadowElevation = 0.dp,
                    ) {
                        Text(
                            text = message.text.trim(),
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                            fontFamily = GoogleSansFlex,
                            fontSize = if (heroKind == HeroMessageKind.EMOJI_ONLY) 44.sp else 42.sp,
                            lineHeight = if (heroKind == HeroMessageKind.EMOJI_ONLY) 48.sp else 44.sp,
                            fontWeight = FontWeight.Black,
                            fontStyle = if (heroKind == HeroMessageKind.HERO_WORD) FontStyle.Italic else FontStyle.Normal,
                            letterSpacing = if (heroKind == HeroMessageKind.EMOJI_ONLY) 0.sp else (-1.4).sp,
                            color = chatTheme.statusAccentColor,
                        )
                    }
                    AnimatedVisibility(
                        visible = showMetadata,
                        modifier = Modifier.align(if (isMe) Alignment.End else Alignment.Start),
                        enter = fadeIn(InChatMotion.effects(190)) + expandVertically(InChatMotion.contentSpring()),
                        exit = fadeOut(InChatMotion.effects(150)) + shrinkVertically(InChatMotion.contentSpring()),
                    ) {
                        MessageBubbleMetadata(
                            message = message,
                            isMe = isMe,
                            deliveryStatus = deliveryStatus,
                            readTimestamp = readTimestamp,
                            encryptedDeliveryStatus = encryptedDeliveryStatus,
                            isStarred = isStarred,
                            textColor = chatTheme.secondaryTextColor.copy(alpha = 0.85f),
                            seenTickColor = chatTheme.statusAccentColor,
                            defaultTickColor = chatTheme.secondaryTextColor.copy(alpha = 0.72f),
                            modifier = Modifier.padding(top = 2.dp)
                        )
                    }
                } else {
                Surface(
                    modifier =
                        Modifier
                            // Align the bubble independently from any external elements.
                            .align(if (isMe) Alignment.End else Alignment.Start)
                            .onGloballyPositioned { coords ->
                                bubbleCoordinatesHolder.coordinates = coords
                            }
                            .graphicsLayer {
                                alpha = targetBubbleAlpha
                            }
                            .clip(bubbleShape)
                            .combinedClickable(
                                interactionSource = null,
                                indication = null,
                                onClick = bubbleOnClick,
                                onLongClick = triggerLongClick
                            ),
                    shape = bubbleShape,
                    color = if (isMediaOnlyVisual || isLocationOnly) {
                        Color.Transparent
                    } else {
                        bubbleBackground
                    },
                    border = if (effectiveBorderWidth > 0.dp) {
                        BorderStroke(
                            width = effectiveBorderWidth,
                            color = effectiveBorderColor,
                        )
                    } else {
                        null
                    },
                    tonalElevation = 0.dp,
                    shadowElevation = if (isLocationOnly || isMediaOnlyVisual) 0.dp else actionShadowElevation,
                ) {
                Column(
                    modifier =
                        Modifier
                            .padding(
                                start = when {
                                    isMediaOnlyVisual || isLocationOnly -> 0.dp
                                    isVisualMediaAttachment -> 4.dp
                                    isFileOnly -> 10.dp
                                    isAudioAttachment || isViewOnceAttachment -> 12.dp
                                    else -> 14.dp
                                },
                                end = when {
                                    isMediaOnlyVisual || isLocationOnly -> 0.dp
                                    isVisualMediaAttachment -> 4.dp
                                    isFileOnly -> 12.dp
                                    isAudioAttachment || isViewOnceAttachment -> 12.dp
                                    else -> 14.dp
                                },
                                top = when {
                                    isMediaOnlyVisual || isLocationOnly -> 0.dp
                                    isVisualMediaAttachment -> 4.dp
                                    isFileOnly -> 8.dp
                                    isAudioAttachment || isViewOnceAttachment -> 8.dp
                                    else -> 9.dp
                                },
                                bottom = when {
                                    isMediaOnlyVisual || isLocationOnly -> 0.dp
                                    isVisualMediaAttachment -> 5.dp
                                    isFileOnly -> 8.dp
                                    isAudioAttachment || isViewOnceAttachment -> 8.dp
                                    else -> 9.dp
                                }
                            )
                ) {
                    if (message.forwarded && !isMediaOnlyVisual) {
                        ForwardedPill(
                            containerColor = bubbleTextColor.copy(alpha = 0.09f),
                            contentColor = bubbleTextColor.copy(alpha = 0.78f),
                            modifier = Modifier.padding(bottom = 5.dp),
                        )
                    }

                    message.replyTo?.let { reply ->
                        ReplyMessagePreview(
                            reply = reply,
                            isMe = isMe,
                            chatTheme = chatTheme,
                            currentUserId = currentUserId,
                            repliedMessage = repliedMessage,
                            onClick = {
                                if (isSelectionMode) onClick() else onQuotedReplyClick(reply.messageId)
                            }
                        )
                        Spacer(Modifier.height(4.dp))
                    }

                    message.attachment?.let { attachment ->
                        if (isMediaOnlyVisual) {
                            Box {
                                ChatMediaAttachmentView(
                                    attachment = attachment,
                                    textColor = bubbleTextColor,
                                    modifier = Modifier.fillMaxWidth(),
                                    mediaShape = RectangleShape,
                                    isOwnMessage = isMe,
                                    senderName = if (isMe) "You" else message.senderNickname.trim(),
                                    messageTimestampMs = message.timestamp,
                                    onReply = if (canSwipeToReply && !attachment.viewOnce) onMediaReply else null,
                                    onBubbleTap = bubbleOnClick,
                                    onLongClick = triggerLongClick,
                                    onDoubleClick = {},
                                )
                                if (isSelectionMode) {
                                    Box(
                                        modifier = Modifier
                                            .matchParentSize()
                                            .combinedClickable(
                                                interactionSource = null,
                                                indication = null,
                                                onClick = onClick,
                                                onLongClick = triggerLongClick
                                            )
                                    )
                                }
                                if (message.forwarded) {
                                    ForwardedPill(
                                        containerColor = Color.Black.copy(alpha = 0.48f),
                                        contentColor = Color.White.copy(alpha = 0.94f),
                                        modifier = Modifier
                                            .align(Alignment.TopStart)
                                            .padding(start = 11.dp, top = 10.dp),
                                    )
                                }
                                androidx.compose.animation.AnimatedVisibility(
                                    visible = showMetadata,
                                    modifier = Modifier
                                        .align(Alignment.BottomEnd)
                                        .padding(end = 10.dp, bottom = 10.dp),
                                    enter = fadeIn(InChatMotion.effects(190)),
                                    exit = fadeOut(InChatMotion.effects(150)),
                                ) {
                                    Surface(
                                        shape = RoundedCornerShape(50),
                                        color = Color.Black.copy(alpha = 0.56f),
                                        tonalElevation = 0.dp
                                    ) {
                                        MessageBubbleMetadata(
                                            message = message,
                                            isMe = isMe,
                                            deliveryStatus = deliveryStatus,
                                            readTimestamp = readTimestamp,
                                            encryptedDeliveryStatus = encryptedDeliveryStatus,
                                            textColor = Color.White.copy(alpha = 0.92f),
                                            seenTickColor = Color(0xFF38BDF8),
                                            defaultTickColor = Color.White.copy(alpha = 0.85f),
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                        )
                                    }
                                }
                            }
                        } else {
                            Box {
                                ChatMediaAttachmentView(
                                    attachment = attachment,
                                    textColor = bubbleTextColor,
                                    modifier = if (attachment.viewOnce) {
                                        Modifier
                                    } else {
                                        Modifier.fillMaxWidth()
                                    },
                                    mediaShape = nestedMediaShape,
                                    standaloneFileBubble = isFileOnly,
                                    isOwnMessage = isMe,
                                    senderName = if (isMe) "You" else message.senderNickname.trim(),
                                    messageTimestampMs = message.timestamp,
                                    shouldAutoPlayAudio = shouldAutoPlayAudio,
                                    onAutoPlayAudioConsumed = onAutoPlayAudioConsumed,
                                    onAudioPlaybackCompleted = onAudioPlaybackCompleted,
                                    onReply = if (canSwipeToReply && !attachment.viewOnce) onMediaReply else null,
                                    onBubbleTap = bubbleOnClick,
                                    onLongClick = triggerLongClick,
                                    onDoubleClick = {},
                                )
                                if (isSelectionMode) {
                                    Box(
                                        modifier = Modifier
                                            .matchParentSize()
                                            .combinedClickable(
                                                interactionSource = null,
                                                indication = null,
                                                onClick = onClick,
                                                onLongClick = triggerLongClick
                                            )
                                    )
                                }
                            }
                            if (message.text.isNotBlank()) {
                                Spacer(Modifier.height(6.dp))
                            }
                        }
                    }

                    if (sharedProfile != null) {
                        SharedProfileMessageCard(
                            payload = sharedProfile,
                            isMe = isMe,
                            textColor = bubbleTextColor,
                            chatTheme = chatTheme,
                            enabled = !isSelectionMode,
                            onViewProfile = {
                                if (sharedProfile.username.isNotBlank()) {
                                    onMentionClick?.invoke(sharedProfile.username)
                                }
                            },
                        )
                    } else if (sharedLocation != null) {
                        SharedLocationMessageCard(
                            payload = sharedLocation,
                            isMe = isMe,
                            textColor = bubbleTextColor,
                            chatTheme = chatTheme,
                            enabled = true,
                            shape = if (isLocationOnly) bubbleShape else RoundedCornerShape(12.dp),
                            containerColor = if (isLocationOnly) {
                                bubbleBackground
                            } else {
                                bubbleTextColor.copy(alpha = 0.07f)
                            },
                            onLongClick = triggerLongClick,
                            onSelectionTap = if (isSelectionMode) onClick else null,
                        )
                    } else if (canInlineMetadata) {
                        val mentionColor = if (isMe) bubbleTextColor else chatTheme.statusAccentColor
                        val hasMentionClick = onMentionClick != null
                        val linkifiedText = remember(
                            message.text,
                            searchQuery,
                            isSearchMatchFocused,
                            mentionColor,
                            hasMentionClick,
                            isSelectionMode,
                        ) {
                            linkifyMessageText(
                                text = message.text,
                                searchQuery = searchQuery,
                                isFocusedMatch = isSearchMatchFocused,
                                mentionColor = mentionColor,
                                onMentionClick = if (isSelectionMode || !hasMentionClick) {
                                    null
                                } else {
                                    { username -> latestOnMentionClick?.invoke(username) }
                                },
                                enableLinks = !isSelectionMode,
                            )
                        }
                        val insideTextColor = bubbleTextColor.copy(
                            alpha = if (isMe) 0.72f else 0.65f
                        )
                        val insideSeenColor = chatTheme.statusAccentColor
                        val insideDefaultTickColor = bubbleTextColor.copy(
                            alpha = 0.62f
                        )
                        Row(
                            verticalAlignment = Alignment.Bottom,
                        ) {
                            Text(
                                text = linkifiedText,
                                modifier = Modifier.weight(1f, fill = false),
                                style = MaterialTheme.typography.bodyLarge.copy(
                                    fontFamily = GoogleSansFlex,
                                    fontSize = messageFontSize,
                                    lineHeight = messageLineHeight,
                                    letterSpacing = 0.sp
                                ),
                                color = bubbleTextColor
                            )
                            AnimatedVisibility(
                                visible = showMetadata,
                                enter = fadeIn(InChatMotion.effects(190)) + expandHorizontally(InChatMotion.contentSpring()),
                                exit = fadeOut(InChatMotion.effects(150)) + shrinkHorizontally(InChatMotion.contentSpring()),
                            ) {
                                Row(verticalAlignment = Alignment.Bottom) {
                                    Spacer(Modifier.width(8.dp))
                                    MessageBubbleMetadata(
                                        message = message,
                                        isMe = isMe,
                                        deliveryStatus = deliveryStatus,
                                        readTimestamp = readTimestamp,
                                        encryptedDeliveryStatus = encryptedDeliveryStatus,
                                        isStarred = isStarred,
                                        textColor = insideTextColor,
                                        seenTickColor = insideSeenColor,
                                        defaultTickColor = insideDefaultTickColor,
                                        modifier = Modifier.padding(bottom = 1.dp)
                                    )
                                }
                            }
                        }
                    } else {
                        if (message.text.isNotBlank()) {
                            val mentionColor = if (isMe) bubbleTextColor else chatTheme.statusAccentColor
                            val hasMentionClick = onMentionClick != null
                            val linkifiedText = remember(
                                message.text,
                                searchQuery,
                                isSearchMatchFocused,
                                mentionColor,
                                hasMentionClick,
                                isSelectionMode,
                            ) {
                                linkifyMessageText(
                                    text = message.text,
                                    searchQuery = searchQuery,
                                    isFocusedMatch = isSearchMatchFocused,
                                    mentionColor = mentionColor,
                                    onMentionClick = if (isSelectionMode || !hasMentionClick) {
                                        null
                                    } else {
                                        { username -> latestOnMentionClick?.invoke(username) }
                                    },
                                    enableLinks = !isSelectionMode,
                                )
                            }
                            Text(
                                text = linkifiedText,
                                modifier = if (isVisualMediaAttachment) {
                                    Modifier.padding(horizontal = 6.dp)
                                } else {
                                    Modifier
                                },
                                style = MaterialTheme.typography.bodyLarge.copy(
                                    fontFamily = GoogleSansFlex,
                                    fontSize = messageFontSize,
                                    lineHeight = messageLineHeight,
                                    letterSpacing = 0.sp
                                ),
                                color = bubbleTextColor
                            )
                            linkPreview?.let { preview ->
                                val uriHandler = LocalUriHandler.current
                                Spacer(Modifier.height(8.dp))
                                LinkPreviewCard(
                                    preview = preview,
                                    bubbleTextColor = bubbleTextColor,
                                    accentColor = if (isMe) bubbleTextColor else chatTheme.statusAccentColor,
                                    enabled = !isSelectionMode,
                                    onClick = {
                                        runCatching { uriHandler.openUri(preview.url) }
                                    },
                                )
                            }
                        }
                    }
                }
                }
                }

                // shadcn BubbleReactions: attach the reaction pill to the bubble edge.
                if (message.reactions.isNotEmpty()) {
                    ReactionSummary(
                        reactions = message.reactions,
                        currentUserId = currentUserId,
                        onReactionClick = { reaction ->
                            if (isSelectionMode) {
                                onClick()
                            } else {
                                onReactionClick(reaction)
                            }
                        },
                        modifier = Modifier
                            .graphicsLayer { alpha = targetBubbleAlpha }
                            .padding(top = if (isActionTarget || isMediaOnlyVisual) 4.dp else 2.dp)
                            .offset(y = if (isActionTarget || isMediaOnlyVisual) 0.dp else (-4).dp)
                            .align(if (isMe) Alignment.End else Alignment.Start)
                    )
                }

                if (heroKind == HeroMessageKind.NONE && !isMediaOnlyVisual && !canInlineMetadata) {
                    AnimatedVisibility(
                        visible = showMetadata,
                        modifier = Modifier.align(if (isMe) Alignment.End else Alignment.Start),
                        enter = fadeIn(InChatMotion.effects(190)) + expandVertically(InChatMotion.contentSpring()),
                        exit = fadeOut(InChatMotion.effects(150)) + shrinkVertically(InChatMotion.contentSpring()),
                    ) {
                        MessageBubbleMetadata(
                            message = message,
                            isMe = isMe,
                            deliveryStatus = deliveryStatus,
                            readTimestamp = readTimestamp,
                            encryptedDeliveryStatus = encryptedDeliveryStatus,
                            isStarred = isStarred,
                            textColor = chatTheme.secondaryTextColor.copy(alpha = 0.85f),
                            seenTickColor = chatTheme.statusAccentColor,
                            defaultTickColor = chatTheme.secondaryTextColor.copy(alpha = 0.72f),
                            modifier = Modifier.padding(
                                top = if (message.reactions.isNotEmpty()) 0.dp else 3.dp,
                                start = 4.dp,
                                end = 4.dp,
                            )
                        )
                    }
                }
            }
            }
            }
            }
        }

        /*
         * Reply affordance sits on the outside edge of the message
         * and becomes visible before the trigger point.
         */
        Surface(
            modifier =
                Modifier
                    .align(
                        if (isMe) {
                            Alignment.CenterEnd
                        } else {
                            Alignment.CenterStart
                        }
                    )
                    .padding(
                        horizontal =
                            4.dp
                    )
                    .size(
                        38.dp
                    )
                    .graphicsLayer {
                        val progress =
                            (
                                replySwipeOffsetPx /
                                        replyTravelDistancePx
                                )
                                .coerceIn(
                                    0f,
                                    1f
                                )

                        alpha =
                            progress

                        scaleX =
                            0.78f +
                                    progress *
                                            0.22f

                        scaleY =
                            0.78f +
                                    progress *
                                            0.22f
                    }
                    .zIndex(
                        0.5f
                    ),
            shape =
                CircleShape,
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0f)
        ) {
            Box(
                modifier =
                    Modifier.fillMaxWidth(),
                contentAlignment =
                    Alignment.Center
            ) {
                Icon(
                    imageVector =
                        Icons.AutoMirrored.Outlined.Reply,
                    contentDescription =
                        "Reply",
                    modifier =
                        Modifier.size(
                            17.dp
                        ),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f)
                )
            }
        }
    }
}

@Composable
private fun ForwardedPill(
    containerColor: Color,
    contentColor: Color,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = CircleShape,
        color = containerColor,
        contentColor = contentColor,
        tonalElevation = 0.dp,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.Redo,
                contentDescription = "Forwarded",
                modifier = Modifier.size(12.dp),
                tint = contentColor,
            )
            Text(
                text = "Forwarded",
                fontFamily = GoogleSansFlex,
                fontSize = 10.5.sp,
                lineHeight = 13.sp,
                fontWeight = FontWeight.Medium,
                color = contentColor,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun MessageBubbleMetadata(
    message: Message,
    isMe: Boolean,
    deliveryStatus: MessageDeliveryStatus,
    readTimestamp: Long,
    encryptedDeliveryStatus: EncryptedMessageDeliveryStatus?,
    isStarred: Boolean = false,
    textColor: Color,
    seenTickColor: Color,
    defaultTickColor: Color,
    modifier: Modifier = Modifier
) {
    val metadataStyle = MaterialTheme.typography.labelSmall.copy(
        fontFamily = GoogleSansFlex,
        fontSize = 10.sp,
        lineHeight = 13.sp,
        letterSpacing = 0.1.sp
    )

    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.End,
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (isStarred) {
            Icon(
                imageVector = Icons.Filled.Star,
                contentDescription = "Starred",
                tint = seenTickColor,
                modifier = Modifier.size(11.dp)
            )
            Spacer(Modifier.width(4.dp))
        }

        if (message.edited) {
            Text(
                text = "EDITED",
                style = metadataStyle.copy(letterSpacing = 0.45.sp),
                fontWeight = FontWeight.Medium,
                color = textColor,
                maxLines = 1
            )
            Spacer(Modifier.width(5.dp))
        }

        Text(
            text = formatMessageTime(message.timestamp),
            style = metadataStyle,
            fontWeight = FontWeight.Medium,
            color = textColor,
            maxLines = 1
        )

        if (isMe && encryptedDeliveryStatus != null && encryptedDeliveryStatus != EncryptedMessageDeliveryStatus.NOT_TRACKED) {
            val isEncryptedMessageRead =
                (encryptedDeliveryStatus == EncryptedMessageDeliveryStatus.DELIVERED ||
                    encryptedDeliveryStatus == EncryptedMessageDeliveryStatus.SENT) &&
                    readTimestamp > 0L &&
                    message.timestamp > 0L &&
                    readTimestamp + RECEIPT_CLOCK_TOLERANCE_MS >= message.timestamp
            Spacer(Modifier.width(4.dp))
            EncryptedMessageDeliveryIndicator(
                status = if (isEncryptedMessageRead) {
                    EncryptedMessageDeliveryStatus.DELIVERED
                } else {
                    encryptedDeliveryStatus
                },
                tint = if (isEncryptedMessageRead) seenTickColor else defaultTickColor
            )
        } else if (isMe && deliveryStatus != MessageDeliveryStatus.NONE) {
            Spacer(Modifier.width(4.dp))
            MessageDeliveryIndicator(
                status = deliveryStatus,
                tint = if (
                    deliveryStatus == MessageDeliveryStatus.SEEN_JUST_NOW ||
                    deliveryStatus == MessageDeliveryStatus.SEEN
                ) {
                    seenTickColor
                } else {
                    defaultTickColor
                }
            )
        }
    }
}

@Composable
fun ReactionSummary(
    reactions: Map<String, String>,
    currentUserId: String,
    onReactionClick: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val groupedReactions =
        reactions
            .values
            .groupingBy {
                it
            }
            .eachCount()

    val userReaction =
        reactions[
            currentUserId
        ]

    Surface(
        modifier =
            modifier.animateContentSize(animationSpec = InChatMotion.contentSpring()),
        shape =
            RoundedCornerShape(
                50
            ),
        color =
            MaterialTheme
                .colorScheme
                .surfaceContainerHigh,
        border = BorderStroke(
            width = 0.75.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
        ),
        tonalElevation =
            0.dp
    ) {
        Row(
            modifier =
                Modifier.padding(
                    horizontal =
                        8.dp,
                    vertical =
                        4.dp
                ),
            horizontalArrangement =
                Arrangement.spacedBy(
                    6.dp
                ),
            verticalAlignment =
                Alignment.CenterVertically
        ) {
            ChatRepository
                .SUPPORTED_REACTIONS
                .filter {
                    groupedReactions
                        .containsKey(
                            it
                        )
                }
                .forEach { reaction ->
                    val count =
                        groupedReactions[
                            reaction
                        ] ?: 0

                    val isCurrentUserReaction = userReaction == reaction

                    Text(
                        text = if (count > 1) "$reaction $count" else reaction,
                        modifier = Modifier
                            .clickable(
                                interactionSource = null,
                                indication = LocalIndication.current,
                                onClick = { onReactionClick(reaction) }
                            )
                            .padding(horizontal = 2.dp),
                        fontSize = 14.sp,
                        fontFamily = GoogleSansFlex,
                        fontWeight = if (isCurrentUserReaction) {
                            FontWeight.SemiBold
                        } else {
                            FontWeight.Normal
                        },
                        color = if (isCurrentUserReaction) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        }
                    )
                }
        }
    }
}

@Composable
private fun LinkPreviewCard(
    preview: LinkPreview,
    bubbleTextColor: Color,
    accentColor: Color,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(enabled = enabled, onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        color = bubbleTextColor.copy(alpha = 0.08f),
        border = BorderStroke(0.75.dp, bubbleTextColor.copy(alpha = 0.14f)),
        tonalElevation = 0.dp,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
        ) {
            if (preview.imageUrl.isNotBlank()) {
                AsyncImage(
                    model = preview.imageUrl,
                    contentDescription = preview.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(140.dp),
                )
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 11.dp, vertical = 9.dp),
            ) {
                Text(
                    text = preview.host,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontFamily = GoogleSansFlex,
                        fontSize = 11.sp,
                        lineHeight = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    color = accentColor.copy(alpha = 0.9f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = preview.title,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontFamily = GoogleSansFlex,
                        fontSize = 14.sp,
                        lineHeight = 18.sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    color = bubbleTextColor,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (preview.description.isNotBlank()) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = preview.description,
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontFamily = GoogleSansFlex,
                            fontSize = 12.5.sp,
                            lineHeight = 16.sp,
                        ),
                        color = bubbleTextColor.copy(alpha = 0.76f),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

private fun extractFirstHttpsUrl(text: String): String? {
    val match = MESSAGE_URL_REGEX.find(text) ?: return null
    val raw = match.value.trimEnd('.', ',', ';', ':', ')', ']', '!')
    return raw.takeIf { it.startsWith("https://", ignoreCase = true) }
}

private val MESSAGE_URL_REGEX = Regex("https?://[\\w\\-._~:/?#\\[\\]@!$&'()*+,;=%]+", RegexOption.IGNORE_CASE)
private val MESSAGE_MENTION_REGEX = Regex("(?<=^|[\\s(\\[{\"'.,!?;:])@([A-Za-z0-9_.-]{2,32})")

private fun linkifyMessageText(
    text: String,
    searchQuery: String = "",
    isFocusedMatch: Boolean = false,
    mentionColor: Color = Color.Unspecified,
    onMentionClick: ((String) -> Unit)? = null,
    enableLinks: Boolean = true,
): AnnotatedString {
    val urlMatches = MESSAGE_URL_REGEX.findAll(text).toList()
    val urlRanges = urlMatches.map { it.range }
    val mentionMatches = MESSAGE_MENTION_REGEX.findAll(text).filter { mention ->
        urlRanges.none { urlRange ->
            mention.range.first <= urlRange.last && mention.range.last >= urlRange.first
        }
    }.toList()
    val trimmedQuery = searchQuery.trim()
    val hasQuery = trimmedQuery.isNotEmpty()
    if (urlMatches.isEmpty() && mentionMatches.isEmpty() && !hasQuery) return AnnotatedString(text)
    return buildAnnotatedString {
        append(text)
        urlMatches.forEach { match ->
            val rawUrl = match.value.trimEnd('.', ',', ';', ':', ')', ']', '!')
            if (rawUrl.isNotBlank()) {
                val endIndex = match.range.first + rawUrl.length
                if (enableLinks) {
                    addLink(
                        url = LinkAnnotation.Url(
                            url = rawUrl,
                            styles = TextLinkStyles(
                                style = SpanStyle(textDecoration = TextDecoration.Underline)
                            )
                        ),
                        start = match.range.first,
                        end = endIndex
                    )
                } else {
                    addStyle(
                        style = SpanStyle(textDecoration = TextDecoration.Underline),
                        start = match.range.first,
                        end = endIndex
                    )
                }
            }
        }
        mentionMatches.forEach { match ->
            val username = match.groupValues[1].trimEnd('.', ',', ';', ':', ')', ']', '!')
            if (username.isNotBlank()) {
                val endIndex = match.range.first + 1 + username.length
                val mentionStyle = SpanStyle(
                    color = mentionColor,
                    fontWeight = FontWeight.SemiBold,
                    textDecoration = TextDecoration.Underline,
                )
                if (onMentionClick != null) {
                    addLink(
                        clickable = LinkAnnotation.Clickable(
                            tag = "mention:$username",
                            styles = TextLinkStyles(style = mentionStyle),
                            linkInteractionListener = {
                                onMentionClick(username)
                            },
                        ),
                        start = match.range.first,
                        end = endIndex,
                    )
                } else {
                    addStyle(
                        style = mentionStyle,
                        start = match.range.first,
                        end = endIndex,
                    )
                }
            }
        }
        if (hasQuery) {
            val highlightBg = if (isFocusedMatch) {
                Color(0xFFFACC15)
            } else {
                Color(0xFFFACC15).copy(alpha = 0.45f)
            }
            var startIndex = 0
            while (startIndex < text.length) {
                val found = text.indexOf(trimmedQuery, startIndex, ignoreCase = true)
                if (found < 0) break
                val end = found + trimmedQuery.length
                addStyle(
                    style = SpanStyle(
                        background = highlightBg,
                        color = Color.Black,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    start = found,
                    end = end,
                )
                startIndex = end
            }
        }
    }
}

private enum class HeroMessageKind {
    NONE,
    EMOJI_ONLY,
    HERO_WORD,
}

private fun classifyHeroMessage(text: String): HeroMessageKind {
    val trimmed = text.trim()
    if (trimmed.isEmpty() || trimmed.contains('\n')) return HeroMessageKind.NONE
    if (trimmed.startsWith("@") || trimmed.contains("http", ignoreCase = true)) {
        return HeroMessageKind.NONE
    }

    val noSpaces = trimmed.filterNot { it.isWhitespace() }
    val hasEmojiSymbol = noSpaces.any {
        it.isSurrogate() || Character.getType(it) == Character.OTHER_SYMBOL.toInt()
    }
    if (
        hasEmojiSymbol &&
        noSpaces.none { it.isLetterOrDigit() } &&
        noSpaces.codePointCount(0, noSpaces.length) <= 5
    ) {
        return HeroMessageKind.EMOJI_ONLY
    }

    val hasLetter = trimmed.any { it.isLetter() }
    if (
        hasLetter &&
        trimmed.length in 2..9 &&
        !trimmed.contains(' ') &&
        trimmed == trimmed.uppercase()
    ) {
        return HeroMessageKind.HERO_WORD
    }

    return HeroMessageKind.NONE
}

private val BUBBLE_WHITESPACE_REGEX = Regex("\\s+")
