package com.example.inchat.ui.chat

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imeAnimationTarget
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.layout.LayoutCoordinates
import kotlin.math.abs
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.CallMade
import androidx.compose.material.icons.automirrored.filled.CallMissed
import androidx.compose.material.icons.automirrored.filled.CallReceived
import androidx.compose.material.icons.automirrored.outlined.Reply
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import kotlin.math.roundToInt
import com.example.inchat.calls.CallLogEntry
import com.example.inchat.calls.CallOutcome
import com.example.inchat.crypto.EncryptedMessageDeliveryStatus
import com.example.inchat.ui.theme.GoogleSansFlex
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import com.example.inchat.data.media.EncryptedMediaCache
import com.example.inchat.data.media.toMediaEnvelope
import com.example.inchat.ui.theme.InChatMotion
import com.example.inchat.data.model.Message
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.distinctUntilChanged

/**
 * Shared startup state for direct and group conversations. Keeps the message
 * surface intentional while the destination is waiting for its first content.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ChatConversationLoadingState(
    title: String,
    description: String
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        ContainedLoadingIndicator(
            modifier = Modifier.size(56.dp),
        )

        Spacer(Modifier.height(16.dp))

        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface
        )

        Spacer(Modifier.height(5.dp))

        Text(
            text = description,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChatMessageList(
    messages: List<Message>,
    messagesLoaded: Boolean,
    hasOlderMessages: Boolean = false,
    isLoadingOlderMessages: Boolean = false,
    onLoadOlderMessages: () -> Unit = {},
    currentUserId: String,
    otherUserNickname: String,
    blockState: BlockState,
    messagingBlocked: Boolean,
    otherUserDeliveredTimestamp: Long,
    otherUserReadTimestamp: Long,
    pendingMessageIds: Set<String>,
    isConnected: Boolean,
    showSenderNames: Boolean = false,
    senderPhotosByUserId: Map<String, String> = emptyMap(),
    readReceiptsEnabled: Boolean = true,
    newMessagesAfterTimestamp: Long? = null,
    chatTheme: ChatTheme,
    onReply: (Message) -> Unit,
    onMediaReply: ((Message, String, (Boolean, String?) -> Unit) -> Unit)? = null,
    onLongClick: (Message) -> Unit,
    onLongClickWithBounds: ((Message, IntRect?) -> Unit)? = null,
    onReactionClick: (Message, String) -> Unit,
    innerPadding: androidx.compose.foundation.layout.PaddingValues,
    selectedMessageIds: Set<String> = emptySet(),
    selectedCallLogIds: Set<String> = emptySet(),
    actionTargetMessageId: String? = null,
    actionTargetCallLogId: String? = null,
    onToggleMessageSelection: (Message) -> Unit = {},
    onToggleCallLogSelection: (CallLogEntry) -> Unit = {},
    onFailedMessageClick: (Message) -> Unit = {},
    encryptedMessageIds: Set<String> = emptySet(),
    encryptedDeliveryStatuses: Map<String, EncryptedMessageDeliveryStatus> = emptyMap(),
    isOtherUserTyping: Boolean = false,
    searchQuery: String = "",
    activeSearchMatchMessageId: String? = null,
    focusedMessageId: String? = null,
    callLogs: List<CallLogEntry> = emptyList(),
    onCallLogClick: (() -> Unit)? = null,
    onCallLogLongClick: ((CallLogEntry, IntRect?) -> Unit)? = null,
    onCallLogReply: ((CallLogEntry) -> Unit)? = null,
    onSenderClick: ((Message) -> Unit)? = null,
    onMentionClick: ((String) -> Unit)? = null,
    starredMessageIds: Set<String> = emptySet(),
) {

    val newMessagesSeparatorMessageId = remember(
        messages,
        currentUserId,
        newMessagesAfterTimestamp
    ) {
        newMessagesAfterTimestamp?.takeIf { it > 0L }?.let { lastReadTimestamp ->
            messages.firstOrNull { message ->
                message.systemEvent.isBlank() &&
                    message.senderId != currentUserId &&
                    message.timestamp > lastReadTimestamp &&
                    message.timestamp > 0L
            }?.id
        }
    }
    val newMessagesSeparatorIndex = remember(messages, newMessagesSeparatorMessageId) {
        messages.indexOfFirst { it.id == newMessagesSeparatorMessageId }
            .takeIf { it >= 0 }
    }

    val sortedCallLogs = remember(callLogs) { callLogs.sortedBy { it.timestampMs } }

    val itemIndexLookup = remember(
        messages,
        sortedCallLogs,
        newMessagesSeparatorMessageId,
        hasOlderMessages,
    ) {
        val messageIndices = HashMap<String, Int>(messages.size)
        val callIndices = HashMap<String, Int>(sortedCallLogs.size)
        var currentIndex = if (messages.isNotEmpty() && hasOlderMessages) 1 else 0
        var nextCallIdx = 0
        var lastDayTs = 0L

        messages.forEach { msg ->
            while (
                nextCallIdx < sortedCallLogs.size &&
                msg.timestamp > 0L &&
                sortedCallLogs[nextCallIdx].timestampMs < msg.timestamp
            ) {
                val callEntry = sortedCallLogs[nextCallIdx++]
                if (
                    callEntry.timestampMs > 0L &&
                    (lastDayTs <= 0L || !isSameCalendarDay(lastDayTs, callEntry.timestampMs))
                ) {
                    lastDayTs = callEntry.timestampMs
                    currentIndex++
                }
                callIndices[callEntry.id] = currentIndex++
            }
            if (
                msg.timestamp > 0L &&
                (lastDayTs <= 0L || !isSameCalendarDay(lastDayTs, msg.timestamp))
            ) {
                lastDayTs = msg.timestamp
                currentIndex++
            }
            if (msg.id == newMessagesSeparatorMessageId) {
                currentIndex++
            }
            messageIndices[msg.id] = currentIndex++
        }
        while (nextCallIdx < sortedCallLogs.size) {
            val callEntry = sortedCallLogs[nextCallIdx++]
            if (
                callEntry.timestampMs > 0L &&
                (lastDayTs <= 0L || !isSameCalendarDay(lastDayTs, callEntry.timestampMs))
            ) {
                lastDayTs = callEntry.timestampMs
                currentIndex++
            }
            callIndices[callEntry.id] = currentIndex++
        }
        Triple(messageIndices, callIndices, currentIndex)
    }
    val initialItemCount = remember { itemIndexLookup.third }
    val messageItemIndices = itemIndexLookup.first
    val callItemIndices = itemIndexLookup.second
    val effectiveFocusedMessageId = activeSearchMatchMessageId ?: focusedMessageId
    val initialFocusedIndex = effectiveFocusedMessageId?.let { messageItemIndices[it] }

    val listState =
        rememberLazyListState(
            initialFirstVisibleItemIndex = initialFocusedIndex ?: (initialItemCount - 1).coerceAtLeast(0),
            initialFirstVisibleItemScrollOffset = if (initialFocusedIndex != null) {
                0
            } else if (initialItemCount > 0) {
                Int.MAX_VALUE
            } else {
                0
            }
        )

    val isSelectionMode = selectedMessageIds.isNotEmpty() || selectedCallLogIds.isNotEmpty()

    val coroutineScope =
        rememberCoroutineScope()

    var showScrollToLatest by remember {
        mutableStateOf(false)
    }

    var unreadWhileScrolledUpCount by remember {
        mutableIntStateOf(0)
    }

    // Match shadcn's MessageScrollerButton: only show the control when
    // the reader is away from the live edge; never steal scroll focus.
    LaunchedEffect(listState) {
        snapshotFlow {
            listState.canScrollForward
        }
            .distinctUntilChanged()
            .collect { awayFromBottom ->
                showScrollToLatest = awayFromBottom
                if (!awayFromBottom) {
                    unreadWhileScrolledUpCount = 0
                }
            }
    }

    val density = LocalDensity.current
    val context = LocalContext.current
    val downloadStates by EncryptedMediaCache.downloadStates.collectAsState()
    val completedDownloadFiles by remember {
        derivedStateOf {
            downloadStates.mapNotNull { (id, state) -> state.file?.let { id to it } }.toMap()
        }
    }
    val mediaMessages = remember(messages) {
        messages.filter { msg ->
            val att = msg.attachment ?: return@filter false
            !att.viewOnce && (att.type == "photo" || att.type == "video" || att.type == "audio")
        }
    }
    val mediaMessageSignature = remember(mediaMessages) {
        mediaMessages.map { msg -> Triple(msg.id, msg.attachment?.type.orEmpty(), msg.attachment?.storageKey.orEmpty()) }
    }
    val cachedMediaFiles by produceState<Map<String, java.io.File>>(
        initialValue = emptyMap(),
        mediaMessageSignature,
        completedDownloadFiles,
    ) {
        val appContext = context.applicationContext
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            buildMap {
                mediaMessages.forEach { msg ->
                    val att = msg.attachment ?: return@forEach
                    val env = att.toMediaEnvelope() ?: return@forEach
                    val file = completedDownloadFiles[env.mediaId]
                        ?: EncryptedMediaCache.getCachedIfPresent(appContext, env)
                    if (file != null) {
                        put(msg.id, file)
                    }
                }
            }
        }
    }
    val messagesById = remember(messages) { messages.associateBy { it.id } }
    val galleryPages = remember(mediaMessageSignature, cachedMediaFiles, currentUserId, otherUserNickname, showSenderNames, messagingBlocked, onMediaReply) {
        mediaMessages.mapNotNull { msg ->
            val att = msg.attachment ?: return@mapNotNull null
            if (att.viewOnce || (att.type != "photo" && att.type != "video")) {
                return@mapNotNull null
            }
            val env = att.toMediaEnvelope() ?: return@mapNotNull null
            val cached = cachedMediaFiles[msg.id] ?: return@mapNotNull null
            val senderName = if (msg.senderId == currentUserId) {
                "You"
            } else {
                msg.senderNickname.trim().ifBlank {
                    if (showSenderNames) "" else otherUserNickname.trim()
                }
            }
            FullscreenMediaPage(
                file = cached,
                kind = env.kind,
                sizeBytes = env.sizeBytes,
                mimeType = env.mimeType,
                senderName = senderName,
                onReply = if (!messagingBlocked && onMediaReply != null) {
                    { replyText, onResult -> onMediaReply(msg, replyText, onResult) }
                } else {
                    null
                },
            )
        }
    }
    val mediaBoundsMap = remember { mutableMapOf<String, androidx.compose.ui.geometry.Rect>() }
    var autoPlayAudioMessageId by remember { mutableStateOf<String?>(null) }

    // Read IME insets during composition; coroutine effects use this snapshot.
    val imeBottom = WindowInsets.ime.getBottom(density)
    val imeTargetBottom = WindowInsets.imeAnimationTarget.getBottom(density)
    val imeVisible = imeBottom > 0
    val imeAnimatingNow = imeBottom != imeTargetBottom
    var imeRecentlyAnimated by remember { mutableStateOf(false) }
    var lastObservedImeBottom by remember { mutableIntStateOf(imeBottom) }
    LaunchedEffect(imeBottom, imeTargetBottom) {
        val changed = imeBottom != lastObservedImeBottom || imeBottom != imeTargetBottom
        lastObservedImeBottom = imeBottom
        if (changed) {
            imeRecentlyAnimated = true
            if (imeBottom == imeTargetBottom) {
                kotlinx.coroutines.delay(120L)
                imeRecentlyAnimated = false
            }
        }
    }
    val suppressPlacementAnimation = imeAnimatingNow || imeRecentlyAnimated


    var initialMessagesPositioned by
    remember {
        mutableStateOf(messages.isNotEmpty())
    }

    var chatOpenedAtMs by remember {
        mutableStateOf(System.currentTimeMillis())
    }

    var isUserDraggingList by remember {
        mutableStateOf(false)
    }

    var previousMessageCount by
    remember {
        mutableIntStateOf(messages.size)
    }

    var previousLastMessageId by
    remember {
        mutableStateOf<String?>(messages.lastOrNull()?.id)
    }

    var previousCallLogCount by
    remember {
        mutableIntStateOf(callLogs.size)
    }

    var previousHasOlderMessages by
    remember {
        mutableStateOf(hasOlderMessages)
    }

    var previousNewMessagesSeparatorId by
    remember {
        mutableStateOf(newMessagesSeparatorMessageId)
    }

    // Only animate new messages arriving at the live edge after the initial
    // history snapshot has been committed, and never replay on scroll.
    val initialHistoryIds = remember { messages.mapTo(HashSet()) { it.id } }
    val animatedEnterIds = remember { HashSet<String>() }
    var hasCommittedInitialSnapshot by remember { mutableStateOf(messages.isNotEmpty()) }

    if (!hasCommittedInitialSnapshot && messages.isNotEmpty()) {
        messages.forEach { initialHistoryIds.add(it.id) }
        hasCommittedInitialSnapshot = true
    }

    /*
     * Preserve the bottom anchor while the IME animates, but only if
     * the user was already reading the latest messages. A manual drag
     * while the keyboard is open releases this anchor.
     */
    var keepBottomDuringIme by remember {
        mutableStateOf(messages.isNotEmpty() && effectiveFocusedMessageId == null)
    }

    /*
     * Reading this value makes the composable recompose
     * when "Seen just now" changes into "Seen".
     */
    val deliveryStatusClock =
        rememberDeliveryStatusClock(
            otherUserReadTimestamp
        )

    var transientHighlightedMessageId by remember { mutableStateOf<String?>(null) }
    var pendingReplyJumpMessageId by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(listState) {
        listState.interactionSource.interactions.collect { interaction ->
            when (interaction) {
                is DragInteraction.Start -> {
                    isUserDraggingList = true
                    keepBottomDuringIme = false
                }
                is DragInteraction.Stop, is DragInteraction.Cancel -> {
                    isUserDraggingList = false
                }
            }
        }
    }

    suspend fun snapToBottomIfNeeded() {
        val total = listState.layoutInfo.totalItemsCount
        if (total <= 0) return
        val lastIndex = total - 1
        if (!listState.canScrollForward) {
            val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull { it.index == lastIndex }
            val viewportEnd = listState.layoutInfo.viewportEndOffset
            if (lastVisible != null && lastVisible.offset + lastVisible.size <= viewportEnd) {
                return
            }
        }
        listState.scrollToItem(lastIndex, Int.MAX_VALUE)
    }

    suspend fun smoothJumpToIndex(targetIndex: Int, scrollOffset: Int = 0) {
        val total = listState.layoutInfo.totalItemsCount
        if (total <= 0) return
        val clampedTarget = targetIndex.coerceIn(0, total - 1)
        val distance = abs(listState.firstVisibleItemIndex - clampedTarget)
        if (distance > 15) {
            val approachOffset = if (listState.firstVisibleItemIndex > clampedTarget) 6 else -6
            val approachIndex = (clampedTarget + approachOffset).coerceIn(0, total - 1)
            listState.scrollToItem(approachIndex)
        }
        listState.animateScrollToItem(clampedTarget, scrollOffset)
    }

    LaunchedEffect(transientHighlightedMessageId) {
        if (transientHighlightedMessageId != null) {
            kotlinx.coroutines.delay(950L)
            transientHighlightedMessageId = null
        }
    }

    LaunchedEffect(
        pendingReplyJumpMessageId,
        messageItemIndices,
        hasOlderMessages,
        isLoadingOlderMessages,
    ) {
        val targetId = pendingReplyJumpMessageId ?: return@LaunchedEffect
        val targetIdx = messageItemIndices[targetId]
        if (targetIdx != null) {
            pendingReplyJumpMessageId = null
            if (listState.layoutInfo.totalItemsCount == 0) {
                withFrameNanos { }
            }
            val alreadyVisible = listState.layoutInfo.visibleItemsInfo.any { it.key == targetId }
            if (!alreadyVisible) {
                smoothJumpToIndex(targetIdx)
            }
            transientHighlightedMessageId = targetId
        } else if (hasOlderMessages && !isLoadingOlderMessages) {
            onLoadOlderMessages()
        } else if (!hasOlderMessages) {
            pendingReplyJumpMessageId = null
        }
    }

    LaunchedEffect(effectiveFocusedMessageId, messageItemIndices) {
        val targetId = effectiveFocusedMessageId ?: return@LaunchedEffect
        val targetIndex = messageItemIndices[targetId] ?: return@LaunchedEffect
        if (listState.layoutInfo.totalItemsCount == 0) {
            withFrameNanos { }
        }
        val alreadyVisible = listState.layoutInfo.visibleItemsInfo.any { it.key == targetId }
        if (!alreadyVisible) {
            smoothJumpToIndex(targetIndex)
        }
        transientHighlightedMessageId = targetId
    }

    /*
     * =========================================================
     * AUTO SCROLL
     * =========================================================
     *
     * The chat only follows newly received messages when the
     * user is already at (or very close to) the bottom.
     *
     * A newly sent message from the current user is always
     * followed so the sender can immediately see their message.
     */
    LaunchedEffect(
        messagesLoaded,
        hasOlderMessages,
        newMessagesSeparatorMessageId,
        messages.size,
        messages.lastOrNull()?.id,
        isOtherUserTyping,
        callLogs.size
    ) {

        if (
            !messagesLoaded && messages.isEmpty() && callLogs.isEmpty()
        ) {

            return@LaunchedEffect
        }

        if (
            messages.isEmpty()
        ) {

            /*
             * The message list can become empty when navigating
             * to another conversation. The next non-empty list
             * should therefore be treated as a fresh chat load.
             */
            initialMessagesPositioned =
                false

            hasCommittedInitialSnapshot =
                false

            initialHistoryIds.clear()

            animatedEnterIds.clear()

            previousMessageCount =
                0

            previousLastMessageId =
                null

            previousCallLogCount =
                callLogs.size

            previousHasOlderMessages =
                hasOlderMessages

            previousNewMessagesSeparatorId =
                newMessagesSeparatorMessageId

            keepBottomDuringIme =
                false

            return@LaunchedEffect
        }

        /*
         * =====================================================
         * FIRST LOAD
         * =====================================================
         *
         * Always start at the newest message when a conversation
         * is first populated (unless opening directly to a focused message).
         */
        if (
            !initialMessagesPositioned
        ) {
            chatOpenedAtMs = System.currentTimeMillis()
            if (effectiveFocusedMessageId == null) {
                if (listState.layoutInfo.totalItemsCount == 0) {
                    withFrameNanos { }
                }
                snapToBottomIfNeeded()
                keepBottomDuringIme = true
            }

            initialMessagesPositioned =
                true

            previousMessageCount =
                messages.size

            previousLastMessageId =
                messages.lastOrNull()
                    ?.id

            previousCallLogCount =
                callLogs.size

            previousHasOlderMessages =
                hasOlderMessages

            previousNewMessagesSeparatorId =
                newMessagesSeparatorMessageId

            return@LaunchedEffect
        }

        /*
         * =====================================================
         * DETECT LIST CHANGE
         * =====================================================
         *
         * We intentionally don't react to every recomposition.
         * Only a change in message count, newest message ID,
         * call logs, or structural separators matters.
         */
        val currentLastMessageId =
            messages
                .lastOrNull()
                ?.id

        val listChanged =
            messages.size !=
                    previousMessageCount ||
                    currentLastMessageId !=
                    previousLastMessageId
        val callLogsChanged = callLogs.size != previousCallLogCount
        val structureChanged =
            hasOlderMessages != previousHasOlderMessages ||
                newMessagesSeparatorMessageId != previousNewMessagesSeparatorId

        if (
            !listChanged && !callLogsChanged && !structureChanged
        ) {

            return@LaunchedEffect
        }

        if (!listChanged && (callLogsChanged || structureChanged)) {
            previousCallLogCount = callLogs.size
            previousHasOlderMessages = hasOlderMessages
            previousNewMessagesSeparatorId = newMessagesSeparatorMessageId
            if (effectiveFocusedMessageId == null && (!showScrollToLatest || keepBottomDuringIme)) {
                withFrameNanos { }
                val latestItemIndex = listState.layoutInfo.totalItemsCount - 1
                if (latestItemIndex >= 0 && listState.canScrollForward) {
                    listState.scrollToItem(latestItemIndex, Int.MAX_VALUE)
                }
            }
            return@LaunchedEffect
        }

        val newestMessage =
            messages.lastOrNull()

        val newOwnMessage =
            messages.size >
                    previousMessageCount &&
                    newestMessage != null &&
                    newestMessage.id !=
                    previousLastMessageId &&
                    newestMessage.senderId ==
                    currentUserId

        /*
         * =====================================================
         * DETERMINE WHETHER USER IS AT BOTTOM
         * =====================================================
         *
         * LazyColumn contains both day separators and messages,
         * so compare against the actual composed item count.
         *
         * Being one item away from the bottom still counts as
         * "at the bottom" for normal chat behavior.
         */
        val layoutInfo =
            listState.layoutInfo

        val totalItemsCount =
            layoutInfo.totalItemsCount

        val lastVisibleItemIndex =
            layoutInfo
                .visibleItemsInfo
                .lastOrNull()
                ?.index
                ?: -1

        val isNearBottom =
            !listState.canScrollForward ||
                (
                    totalItemsCount > 0 &&
                        lastVisibleItemIndex >=
                        totalItemsCount - 2
                    )

        /*
         * Follow the conversation when:
         *
         * 1. The user is already at the bottom, OR
         * 2. The user just sent a new message themselves.
         *
         * This prevents incoming messages from stealing the
         * user's reading position when they have scrolled upward.
         */
        val isDeletion =
            messages.size < previousMessageCount

        if (
            !isDeletion &&
            (isNearBottom || newOwnMessage)
        ) {
            unreadWhileScrolledUpCount = 0
            val bulkAddition = (messages.size - previousMessageCount) > 1
            val isSettlingAfterOpen = (System.currentTimeMillis() - chatOpenedAtMs) < 800L
            if (newOwnMessage || imeVisible || bulkAddition || isSettlingAfterOpen) {
                // Avoid competing animations while opening, while the keyboard is moving,
                // when the user sends a message, or when a bulk batch arrives.
                withFrameNanos { }
                snapToBottomIfNeeded()
            } else {
                withFrameNanos { }
                val latestItemIndex = listState.layoutInfo.totalItemsCount - 1
                if (latestItemIndex >= 0) {
                    listState.animateScrollToItem(latestItemIndex)
                    snapToBottomIfNeeded()
                }
            }
        } else if (currentLastMessageId != previousLastMessageId) {
            val prevIdx = previousLastMessageId?.let { id ->
                messages.indexOfLast { it.id == id }
            } ?: -1
            val tailStart = if (prevIdx >= 0) prevIdx + 1 else previousMessageCount.coerceAtMost(messages.size)
            val newlyArrivedIncoming = messages
                .subList(tailStart.coerceAtMost(messages.size), messages.size)
                .count { it.senderId != currentUserId && it.systemEvent.isBlank() }
            if (newlyArrivedIncoming > 0) {
                unreadWhileScrolledUpCount += newlyArrivedIncoming
            }
        }

        previousMessageCount =
            messages.size

        previousLastMessageId =
            currentLastMessageId

        previousCallLogCount =
            callLogs.size

        previousHasOlderMessages =
            hasOlderMessages

        previousNewMessagesSeparatorId =
            newMessagesSeparatorMessageId
    }

    /*
     * When typing starts, the indicator is appended as the final LazyColumn
     * item. If the reader was at the latest message immediately beforehand,
     * move to that new final row. Do not pull someone away from older history.
     */
    LaunchedEffect(isOtherUserTyping, messagesLoaded) {
        if (isOtherUserTyping && messagesLoaded && messages.isNotEmpty()) {
            withFrameNanos { }
            val layoutInfo = listState.layoutInfo
            val typingItemIndex = layoutInfo.totalItemsCount - 1
            val lastMessageItemIndex = typingItemIndex - 1
            val lastVisibleIndex = layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
            val wasAtLiveEdge = lastVisibleIndex >= lastMessageItemIndex

            if (typingItemIndex >= 0 && wasAtLiveEdge) {
                listState.animateScrollToItem(typingItemIndex)
                withFrameNanos { }
                listState.scrollToItem(typingItemIndex, Int.MAX_VALUE)
            }
        }
    }

    /*
     * Remember whether the user was already at the bottom while the
     * keyboard is hidden. Do not overwrite this while the IME is
     * opening (imeTargetBottom > 0) or open, because the shrinking
     * viewport can temporarily push the last item out of view before
     * scrollToItem re-anchors it.
     */
    LaunchedEffect(listState, imeVisible, imeTargetBottom) {
        if (!imeVisible && imeTargetBottom == 0) {
            snapshotFlow {
                val layoutInfo = listState.layoutInfo
                val lastVisibleIndex =
                    layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1

                !listState.canScrollForward ||
                    (
                        layoutInfo.totalItemsCount > 0 &&
                            lastVisibleIndex >= layoutInfo.totalItemsCount - 2
                        )
            }.collect { isNearBottom ->
                keepBottomDuringIme = isNearBottom
            }
        } else {
            snapshotFlow {
                listState.layoutInfo.totalItemsCount > 0 && !listState.canScrollForward
            }.collect { atBottom ->
                if (atBottom) {
                    keepBottomDuringIme = true
                }
            }
        }
    }

    val bottomPaddingPx = with(density) { innerPadding.calculateBottomPadding().roundToPx() }

    /*
     * IME insets animate frame by frame. Follow viewport height changes
     * immediately without waiting an extra frame and without cancelling
     * when imeBottom reaches 0 on the final keyboard-close frame.
     */
    LaunchedEffect(listState, messagesLoaded) {
        if (!messagesLoaded) return@LaunchedEffect
        var previousHeight = listState.layoutInfo.viewportSize.height
        snapshotFlow {
            listState.layoutInfo.viewportSize.height
        }
            .distinctUntilChanged()
            .collect { newHeight ->
                val heightChanged = previousHeight > 0 && newHeight != previousHeight
                previousHeight = newHeight
                if (heightChanged && keepBottomDuringIme) {
                    val lastItemIndex =
                        listState.layoutInfo.totalItemsCount - 1

                    if (lastItemIndex >= 0) {
                        listState.scrollToItem(lastItemIndex, Int.MAX_VALUE)
                    }
                }
            }
    }

    /*
     * Re-anchor after IME inset or composer bottom-padding changes settle
     * (e.g. when adjustResize/imePadding or navigation-bar inset exclusion
     * completes on a different frame from viewportSize.height).
     */
    LaunchedEffect(
        messagesLoaded,
        imeBottom,
        imeTargetBottom,
        bottomPaddingPx,
    ) {
        if (!messagesLoaded || !keepBottomDuringIme) return@LaunchedEffect
        if (imeBottom > 0 || imeTargetBottom > 0 || imeRecentlyAnimated) {
            val lastItemIndex = listState.layoutInfo.totalItemsCount - 1
            if (lastItemIndex >= 0 && listState.canScrollForward) {
                listState.scrollToItem(lastItemIndex, Int.MAX_VALUE)
            }
            if (imeBottom == imeTargetBottom) {
                withFrameNanos { }
                val settledLastIndex = listState.layoutInfo.totalItemsCount - 1
                if (keepBottomDuringIme && settledLastIndex >= 0 && listState.canScrollForward) {
                    listState.scrollToItem(settledLastIndex, Int.MAX_VALUE)
                }
            }
        }
    }

    /*
     * Keep the viewport locked to the latest message whenever the user
     * is anchored at the bottom and item heights settle asynchronously
     * (images, link previews, avatars, reactions, font scale, or decrypted
     * rows updating layout height without changing message count).
     */
    LaunchedEffect(listState, messagesLoaded, effectiveFocusedMessageId) {
        if (!messagesLoaded || effectiveFocusedMessageId != null) return@LaunchedEffect
        snapshotFlow {
            Triple(
                listState.layoutInfo.totalItemsCount,
                listState.canScrollForward,
                listState.layoutInfo.visibleItemsInfo.lastOrNull()?.let { it.offset + it.size } ?: 0,
            )
        }
            .distinctUntilChanged()
            .collect { (totalItems, canScrollForward, _) ->
                if (totalItems > 0 && canScrollForward && keepBottomDuringIme && !isUserDraggingList) {
                    snapToBottomIfNeeded()
                }
            }
    }

    CompositionLocalProvider(
        LocalChatMediaGallery provides galleryPages,
        LocalChatMediaBounds provides mediaBoundsMap,
    ) {
    ChatWallpaper(

        theme =
            chatTheme,

        modifier =
            Modifier
                .fillMaxSize()

    ) {

        Box(

            modifier =
                Modifier
                    .fillMaxSize()
        ) {

            if (
                !messagesLoaded && messages.isEmpty() && callLogs.isEmpty()
            ) {

                /*
                 * Keep the wallpaper completely stable while the
                 * first local/Firebase snapshot is being delivered.
                 */
                Box(
                    modifier =
                        Modifier.fillMaxSize()
                )

            } else if (
                messages.isEmpty() && callLogs.isEmpty()
            ) {

                Box(

                    modifier =
                        Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                            .padding(horizontal = 28.dp),

                    contentAlignment =
                        Alignment.Center
                ) {

                    Surface(
                        shape = RoundedCornerShape(22.dp),
                        color = chatTheme.chromeContainerColor.copy(alpha = 0.90f),
                        tonalElevation = 0.dp,
                        shadowElevation = 0.dp,
                    ) {
                        Text(

                            text =
                                when (
                                    blockState
                                ) {

                                    BlockState.I_BLOCKED_THEM ->
                                        "You blocked $otherUserNickname."

                                    BlockState.THEY_BLOCKED_ME ->
                                        "$otherUserNickname has blocked you."

                                    BlockState.NONE ->
                                        "No messages yet.\n" +
                                                "Say hi to $otherUserNickname!"
                                },

                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp),

                            color = chatTheme.chromeOnContainerColor,

                            style = MaterialTheme.typography.bodyMedium,

                            textAlign =
                                TextAlign.Center
                        )
                    }
                }

            } else if (messages.isEmpty()) {
                val sortedCallLogs = remember(callLogs) { callLogs.sortedBy { it.timestampMs } }
                var hasPositionedCallOnly by remember { mutableStateOf(sortedCallLogs.isNotEmpty()) }
                LaunchedEffect(messagesLoaded, sortedCallLogs.size, sortedCallLogs.lastOrNull()?.id) {
                    if (messagesLoaded && sortedCallLogs.isNotEmpty()) {
                        val layoutInfo = listState.layoutInfo
                        val lastVisible = layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
                        val nearBottom = !hasPositionedCallOnly ||
                            (layoutInfo.totalItemsCount > 0 && lastVisible >= layoutInfo.totalItemsCount - 2)
                        if (nearBottom) {
                            if (listState.layoutInfo.totalItemsCount == 0) {
                                withFrameNanos { }
                            }
                            repeat(3) {
                                val lastIdx = (listState.layoutInfo.totalItemsCount - 1).coerceAtLeast(0)
                                if (listState.canScrollForward || !hasPositionedCallOnly) {
                                    listState.scrollToItem(lastIdx, Int.MAX_VALUE)
                                    withFrameNanos { }
                                }
                                if (!listState.canScrollForward) return@repeat
                            }
                            hasPositionedCallOnly = true
                        }
                    }
                }
                val nonTargetCallAlpha by animateFloatAsState(
                    targetValue = if (actionTargetCallLogId != null) 0.30f else 1f,
                    animationSpec = InChatMotion.effects(160),
                    label = "nonTargetCallAlpha"
                )
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 12.dp)
                        .graphicsLayer {
                            alpha = if (hasPositionedCallOnly) 1f else 0f
                        },
                    verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.Bottom),
                    contentPadding = PaddingValues(
                        top = 12.dp + innerPadding.calculateTopPadding(),
                        bottom = 14.dp + innerPadding.calculateBottomPadding(),
                    ),
                ) {
                    var lastCallOnlyDayTimestamp = 0L
                    sortedCallLogs.forEach { callEntry ->
                        if (
                            callEntry.timestampMs > 0L &&
                            (lastCallOnlyDayTimestamp <= 0L ||
                                !isSameCalendarDay(lastCallOnlyDayTimestamp, callEntry.timestampMs))
                        ) {
                            lastCallOnlyDayTimestamp = callEntry.timestampMs
                            item(
                                key = "day_${getDayKey(callEntry.timestampMs)}",
                                contentType = "day_separator",
                            ) {
                                Box(modifier = chatItemAnimation(hasPositionedCallOnly, animatePlacement = !suppressPlacementAnimation).graphicsLayer { alpha = nonTargetCallAlpha }) {
                                    DaySeparator(
                                        timestamp = callEntry.timestampMs,
                                        chatTheme = chatTheme,
                                    )
                                }
                            }
                        }
                        item(
                            key = "empty_call_${callEntry.id}",
                            contentType = "call_log",
                        ) {
                            Box(
                                modifier = chatItemAnimation(hasPositionedCallOnly, animatePlacement = !suppressPlacementAnimation)
                                    .fillMaxWidth()
                                    .zIndex(if (callEntry.id == actionTargetCallLogId) 10f else 0f)
                                    .graphicsLayer {
                                        alpha = if (callEntry.id == actionTargetCallLogId) 1f else nonTargetCallAlpha
                                    }
                            ) {
                                CallHistoryBubbleRow(
                                    entry = callEntry,
                                    chatTheme = chatTheme,
                                    isActionTarget = callEntry.id == actionTargetCallLogId,
                                    isSelected = callEntry.id in selectedCallLogIds,
                                    isSelectionMode = isSelectionMode,
                                    onClick = if (isSelectionMode) {
                                        { onToggleCallLogSelection(callEntry) }
                                    } else {
                                        onCallLogClick
                                    },
                                    onLongClickWithBounds = if (!messagingBlocked && !isSelectionMode) {
                                        onCallLogLongClick?.let { cb ->
                                            { bounds -> cb(callEntry, bounds) }
                                        }
                                    } else {
                                        null
                                    },
                                    onReply = if (!messagingBlocked && !isSelectionMode && onCallLogReply != null) {
                                        { onCallLogReply(callEntry) }
                                    } else {
                                        null
                                    },
                                )
                            }
                        }
                    }
                }

            } else {

                /*
                 * Read the clock so Compose tracks it.
                 */
                if (
                    deliveryStatusClock < 0L
                ) {

                    return@ChatWallpaper
                }

                val nonTargetRowAlpha by animateFloatAsState(
                    targetValue = if (actionTargetMessageId != null || actionTargetCallLogId != null) 0.30f else 1f,
                    animationSpec = InChatMotion.effects(160),
                    label = "nonTargetRowAlpha"
                )

                LazyColumn(

                    state =
                        listState,

                    modifier =
                        Modifier
                            .fillMaxSize()
                            .padding(
                                horizontal =
                                    12.dp
                            )
                            .graphicsLayer {
                                alpha = if (initialMessagesPositioned || effectiveFocusedMessageId != null) 1f else 0f
                            },

                    verticalArrangement =
                        Arrangement.spacedBy(
                            2.dp,
                            Alignment.Bottom
                        ),

                    contentPadding =
                        PaddingValues(
                            top = 12.dp + innerPadding.calculateTopPadding(),
                            bottom = 14.dp + innerPadding.calculateBottomPadding(),
                        )
                ) {

                    if (hasOlderMessages) {
                        item(
                            key = "load_earlier_messages",
                            contentType = "load_earlier_messages"
                        ) {
                            androidx.compose.foundation.layout.Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .graphicsLayer { alpha = nonTargetRowAlpha },
                                contentAlignment = Alignment.Center
                            ) {
                                TextButton(
                                    onClick = onLoadOlderMessages,
                                    enabled = !isLoadingOlderMessages,
                                    colors = ButtonDefaults.textButtonColors(
                                        contentColor = chatTheme.statusAccentColor,
                                    ),
                                ) {
                                    Text(
                                        if (isLoadingOlderMessages) {
                                            "Loading earlier messages…"
                                        } else {
                                            "Load earlier messages"
                                        }
                                    )
                                }
                            }
                        }
                    }

                    var nextCallIndex = 0
                    var lastRenderedDayTimestamp = 0L

                    messages.forEachIndexed {
                            index,
                            message ->

                        while (
                            nextCallIndex < sortedCallLogs.size &&
                            message.timestamp > 0L &&
                            sortedCallLogs[nextCallIndex].timestampMs < message.timestamp
                        ) {
                            val callEntry = sortedCallLogs[nextCallIndex++]
                            if (
                                callEntry.timestampMs > 0L &&
                                (lastRenderedDayTimestamp <= 0L ||
                                    !isSameCalendarDay(lastRenderedDayTimestamp, callEntry.timestampMs))
                            ) {
                                lastRenderedDayTimestamp = callEntry.timestampMs
                                item(
                                    key = "day_${getDayKey(callEntry.timestampMs)}",
                                    contentType = "day_separator"
                                ) {
                                    Box(modifier = chatItemAnimation(initialMessagesPositioned, animatePlacement = !suppressPlacementAnimation).graphicsLayer { alpha = nonTargetRowAlpha }) {
                                        DaySeparator(
                                            timestamp = callEntry.timestampMs,
                                            chatTheme = chatTheme,
                                        )
                                    }
                                }
                            }
                            item(
                                key = "call_${callEntry.id}",
                                contentType = "call_log",
                            ) {
                                Box(
                                    modifier = chatItemAnimation(initialMessagesPositioned, animatePlacement = !suppressPlacementAnimation)
                                        .fillMaxWidth()
                                        .zIndex(if (callEntry.id == actionTargetCallLogId) 10f else 0f)
                                        .graphicsLayer {
                                            alpha = if (callEntry.id == actionTargetCallLogId) 1f else nonTargetRowAlpha
                                        }
                                ) {
                                    CallHistoryBubbleRow(
                                        entry = callEntry,
                                        chatTheme = chatTheme,
                                        isActionTarget = callEntry.id == actionTargetCallLogId,
                                        isSelected = callEntry.id in selectedCallLogIds,
                                        isSelectionMode = isSelectionMode,
                                        onClick = if (isSelectionMode) {
                                            { onToggleCallLogSelection(callEntry) }
                                        } else {
                                            onCallLogClick
                                        },
                                        onLongClickWithBounds = if (!messagingBlocked && !isSelectionMode) {
                                            onCallLogLongClick?.let { cb ->
                                                { bounds -> cb(callEntry, bounds) }
                                            }
                                        } else {
                                            null
                                        },
                                        onReply = if (!messagingBlocked && !isSelectionMode && onCallLogReply != null) {
                                            { onCallLogReply(callEntry) }
                                        } else {
                                            null
                                        },
                                    )
                                }
                            }
                        }

                        val previousMessage =
                            messages
                                .getOrNull(
                                    index - 1
                                )

                        // Calculate each adjacent day comparison once. The
                        // previous-day result is shared by the separator and
                        // message-group checks below.
                        val sameDayAsPrevious =
                            previousMessage != null &&
                                    isSameCalendarDay(
                                        previousMessage.timestamp,
                                        message.timestamp
                                    )

                        val showDaySeparator =
                            message.timestamp > 0L &&
                                (lastRenderedDayTimestamp <= 0L ||
                                    !isSameCalendarDay(lastRenderedDayTimestamp, message.timestamp))

                        val isSystemEvent = message.systemEvent.isNotBlank()
                        val hasCallBefore =
                            previousMessage != null &&
                                nextCallIndex > 0 &&
                                sortedCallLogs[nextCallIndex - 1].timestampMs >= previousMessage.timestamp
                        val isFirstInGroup =
                            isSystemEvent ||
                                    previousMessage == null ||
                                    previousMessage.systemEvent.isNotBlank() ||
                                    previousMessage.senderId != message.senderId ||
                                    !sameDayAsPrevious ||
                                    hasCallBefore

                        val nextMessage = messages.getOrNull(index + 1)
                        val sameDayAsNext =
                            nextMessage != null &&
                                    !isSystemEvent &&
                                    nextMessage.systemEvent.isBlank() &&
                                    nextMessage.senderId == message.senderId &&
                                    isSameCalendarDay(
                                        message.timestamp,
                                        nextMessage.timestamp
                                    )

                        val hasCallAfter =
                            nextMessage != null &&
                                nextMessage.timestamp > 0L &&
                                nextCallIndex < sortedCallLogs.size &&
                                sortedCallLogs[nextCallIndex].timestampMs < nextMessage.timestamp

                        val isLastInGroup =
                            isSystemEvent ||
                                    nextMessage == null ||
                                    nextMessage.systemEvent.isNotBlank() ||
                                    nextMessage.senderId != message.senderId ||
                                    !sameDayAsNext ||
                                    hasCallAfter

                        if (showDaySeparator) {
                            lastRenderedDayTimestamp = message.timestamp
                            item(
                                key = "day_${getDayKey(message.timestamp)}",
                                contentType = "day_separator"
                            ) {
                                Box(modifier = chatItemAnimation(initialMessagesPositioned, animatePlacement = !suppressPlacementAnimation).graphicsLayer { alpha = nonTargetRowAlpha }) {
                                    DaySeparator(
                                        timestamp = message.timestamp,
                                        chatTheme = chatTheme,
                                    )
                                }
                            }
                        }

                        if (message.id == newMessagesSeparatorMessageId) {
                            item(
                                key = "new_messages_${message.id}",
                                contentType = "new_messages_separator"
                            ) {
                                Box(modifier = chatItemAnimation(initialMessagesPositioned, animatePlacement = !suppressPlacementAnimation).graphicsLayer { alpha = nonTargetRowAlpha }) {
                                    NewMessagesSeparator(chatTheme = chatTheme)
                                }
                            }
                        }

                        item(
                            key = message.id,
                            contentType = if (message.systemEvent.isNotBlank()) {
                                "system_event"
                            } else {
                                "message_bubble"
                            }
                        ) {
                            if (message.systemEvent.isNotBlank()) {
                                if (message.systemEvent == "disappearing_messages") {
                                    Box(
                                        modifier = chatItemAnimation(initialMessagesPositioned, animatePlacement = !suppressPlacementAnimation)
                                            .fillMaxWidth()
                                            .graphicsLayer { alpha = nonTargetRowAlpha }
                                            .padding(vertical = 8.dp, horizontal = 20.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Surface(
                                            shape = RoundedCornerShape(16.dp),
                                            color = chatTheme.chromeContainerColor.copy(alpha = 0.92f),
                                            border = BorderStroke(
                                                width = 0.75.dp,
                                                color = chatTheme.secondaryTextColor.copy(alpha = 0.18f),
                                            ),
                                            tonalElevation = 0.dp,
                                            shadowElevation = 0.dp,
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(7.dp),
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Outlined.Timer,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(14.dp),
                                                    tint = chatTheme.statusAccentColor,
                                                )
                                                Text(
                                                    text = message.text,
                                                    fontFamily = GoogleSansFlex,
                                                    fontSize = 11.5.sp,
                                                    lineHeight = 15.sp,
                                                    fontWeight = FontWeight.Medium,
                                                    color = chatTheme.chromeOnContainerColor.copy(alpha = 0.88f),
                                                    textAlign = TextAlign.Center,
                                                )
                                            }
                                        }
                                    }
                                } else {
                                    Box(
                                        modifier = chatItemAnimation(initialMessagesPositioned, animatePlacement = !suppressPlacementAnimation)
                                            .fillMaxWidth()
                                            .graphicsLayer { alpha = nonTargetRowAlpha }
                                            .padding(vertical = 6.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = message.text,
                                            modifier = Modifier.padding(horizontal = 20.dp),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            style = MaterialTheme.typography.labelMedium,
                                            textAlign = TextAlign.Center
                                        )
                                    }
                                }
                            } else {


                            val isMe =
                                message.senderId ==
                                        currentUserId

                            val effectiveReadTimestamp =
                                if (readReceiptsEnabled || showSenderNames) {
                                    otherUserReadTimestamp
                                } else {
                                    0L
                                }

                            val deliveryStatus =
                                if (isMe) {

                                    getMessageDeliveryStatus(

                                        message =
                                            message,

                                        otherUserDeliveredTimestamp =
                                            otherUserDeliveredTimestamp,

                                        otherUserReadTimestamp =
                                            effectiveReadTimestamp,

                                        pendingMessageIds =
                                            pendingMessageIds,

                                        isConnected =
                                            isConnected,

                                        currentTimeMillis =
                                            deliveryStatusClock
                                    )

                                } else {

                                    MessageDeliveryStatus
                                        .NONE
                                }

                            val encryptedDeliveryStatus =
                                if (isMe && message.id in encryptedMessageIds) {
                                    encryptedDeliveryStatuses[message.id]
                                        ?: EncryptedMessageDeliveryStatus.NOT_TRACKED
                                } else {
                                    null
                                }

                            val shouldAnimateEnter = remember(message.id) {
                                val animate =
                                    hasCommittedInitialSnapshot &&
                                        index >= (messages.size - 3).coerceAtLeast(0) &&
                                        message.id !in initialHistoryIds &&
                                        message.id !in animatedEnterIds
                                if (animate) {
                                    animatedEnterIds.add(message.id)
                                }
                                animate
                            }
                            val enterState = remember(message.id) {
                                MutableTransitionState(!shouldAnimateEnter).apply {
                                    targetState = true
                                }
                            }

                            val isJumpedTo = message.id == transientHighlightedMessageId ||
                                message.id == activeSearchMatchMessageId
                            val jumpHighlightAlpha by animateFloatAsState(
                                targetValue = if (isJumpedTo) 0.16f else 0f,
                                animationSpec = tween(durationMillis = if (isJumpedTo) 180 else 550),
                                label = "jumpHighlightAlpha"
                            )

                            Box(
                                modifier = chatItemAnimation(
                                    enabled = initialMessagesPositioned,
                                    animateFadeIn = !shouldAnimateEnter,
                                    animatePlacement = !suppressPlacementAnimation,
                                )
                                    .fillMaxWidth()
                                    .zIndex(if (message.id == actionTargetMessageId) 10f else 0f)
                                    .graphicsLayer {
                                        alpha = if (message.id == actionTargetMessageId) 1f else nonTargetRowAlpha
                                    }
                                    .background(
                                        color = chatTheme.statusAccentColor.copy(alpha = jumpHighlightAlpha),
                                        shape = RoundedCornerShape(12.dp)
                                    )
                            ) {
                            val isSystemEvent = message.systemEvent.isNotBlank()
                            AnimatedVisibility(
                                visibleState = enterState,
                                enter = fadeIn(
                                    animationSpec = InChatMotion.effectsSpring(stiffness = 600f)
                                ) + scaleIn(
                                    initialScale = if (isSystemEvent) 0.90f else 0.88f,
                                    transformOrigin = when {
                                        isSystemEvent -> TransformOrigin(0.5f, 0.5f)
                                        isMe -> TransformOrigin(1f, 1f)
                                        else -> TransformOrigin(0f, 1f)
                                    },
                                    animationSpec = InChatMotion.messageEnterSpring()
                                ) + when {
                                    isSystemEvent -> slideInVertically(
                                        animationSpec = InChatMotion.messageEnterSpring(),
                                        initialOffsetY = { (it * 0.25f).roundToInt() }
                                    )
                                    isMe -> slideInVertically(
                                        animationSpec = InChatMotion.messageEnterSpring(),
                                        initialOffsetY = { (it * 0.40f).roundToInt() }
                                    )
                                    else -> slideInVertically(
                                        animationSpec = InChatMotion.messageEnterSpring(),
                                        initialOffsetY = { (it * 0.28f).roundToInt() }
                                    ) + slideInHorizontally(
                                        animationSpec = InChatMotion.messageEnterSpring(),
                                        initialOffsetX = { (-it * 0.10f).roundToInt() }
                                    )
                                }
                            ) {
                                SwipeableMessageBubble(

                                    message =
                                        message,

                                    repliedMessage =
                                        message.replyTo?.messageId?.let { messagesById[it] },

                                    isMe =
                                        isMe,

                                    isStarred =
                                        message.id in starredMessageIds,

                                    deliveryStatus =
                                        deliveryStatus,

                                    encryptedDeliveryStatus =
                                        encryptedDeliveryStatus,

                                    readTimestamp =
                                        effectiveReadTimestamp,

                                    currentTimeMillis =
                                        deliveryStatusClock,

                                    currentUserId =
                                        currentUserId,

                                    chatTheme =
                                        chatTheme,


                                    isFirstInGroup =
                                        isFirstInGroup,

                                    isLastInGroup =
                                        isLastInGroup,

                                    isGroupChat =
                                        showSenderNames,

                                    senderPhotoUrl =
                                        if (showSenderNames && !isMe) {
                                            senderPhotosByUserId[message.senderId].orEmpty()
                                        } else {
                                            ""
                                        },

                                    showSenderName =
                                        showSenderNames && !isMe && isFirstInGroup,

                                    onSenderClick =
                                        if (showSenderNames && !isMe && onSenderClick != null) {
                                            { onSenderClick(message) }
                                        } else {
                                            null
                                        },

                                    onMentionClick = onMentionClick,

                                    isSelected = message.id in selectedMessageIds,
                                    isActionTarget = message.id == actionTargetMessageId,
                                    isSelectionMode = isSelectionMode,
                                    canSwipeToReply = !messagingBlocked && !isSelectionMode,
                                    isFailedOutgoing = isMe && (
                                        deliveryStatus == MessageDeliveryStatus.WAITING_FOR_CONNECTION ||
                                            encryptedDeliveryStatus == EncryptedMessageDeliveryStatus.FAILED
                                        ),
                                    searchQuery = searchQuery,
                                    isSearchMatchFocused = message.id == effectiveFocusedMessageId || message.id == transientHighlightedMessageId,
                                    shouldAutoPlayAudio = message.id == autoPlayAudioMessageId,
                                    onAutoPlayAudioConsumed = {
                                        if (autoPlayAudioMessageId == message.id) {
                                            autoPlayAudioMessageId = null
                                        }
                                    },
                                    onAudioPlaybackCompleted = {
                                        val currentIdx = messages.indexOfFirst { it.id == message.id }
                                        if (currentIdx >= 0) {
                                            val visibleKeys = listState.layoutInfo.visibleItemsInfo.mapTo(HashSet()) { it.key }
                                            val nextCachedVoice = messages
                                                .subList(currentIdx + 1, messages.size)
                                                .firstOrNull { candidate ->
                                                    val att = candidate.attachment ?: return@firstOrNull false
                                                    if (att.type != "audio" || att.viewOnce) return@firstOrNull false
                                                    if (candidate.id !in visibleKeys) return@firstOrNull false
                                                    candidate.id in cachedMediaFiles
                                                }
                                            if (nextCachedVoice != null) {
                                                autoPlayAudioMessageId = nextCachedVoice.id
                                            }
                                        }
                                    },
                                    onClick = {
                                        if (isSelectionMode) {
                                            onToggleMessageSelection(message)
                                        } else if (
                                            isMe &&
                                            (
                                                deliveryStatus == MessageDeliveryStatus.WAITING_FOR_CONNECTION ||
                                                    encryptedDeliveryStatus == EncryptedMessageDeliveryStatus.FAILED
                                                )
                                        ) {
                                            onFailedMessageClick(message)
                                        }
                                    },

                                    onReply = {
                                        if (
                                            !messagingBlocked &&
                                            !isSelectionMode
                                        ) {
                                            onReply(message)
                                        }
                                    },
                                    onMediaReply = if (!messagingBlocked && !isSelectionMode && onMediaReply != null) {
                                        { replyText, onResult -> onMediaReply(message, replyText, onResult) }
                                    } else {
                                        null
                                    },

                                    onLongClick = {
                                        if (!messagingBlocked) {
                                            if (isSelectionMode) {
                                                onToggleMessageSelection(message)
                                            } else {
                                                onLongClick(message)
                                            }
                                        }
                                    },

                                    onLongClickWithBounds = { bounds ->
                                        if (!messagingBlocked && !isSelectionMode) {
                                            onLongClickWithBounds?.invoke(message, bounds)
                                        }
                                    },

                                    onReactionClick = { reaction ->
                                        if (
                                            !messagingBlocked &&
                                            !isSelectionMode
                                        ) {
                                            onReactionClick(message, reaction)
                                        }
                                    },

                                    onQuotedReplyClick = {
                                            originalMessageId ->

                                        if (originalMessageId.startsWith("call_")) {
                                            val targetCallId = originalMessageId.removePrefix("call_")
                                            val targetIdx = callItemIndices[targetCallId]
                                            if (targetIdx != null) {
                                                coroutineScope.launch {
                                                    smoothJumpToIndex(targetIdx)
                                                }
                                            }
                                        } else {
                                            val targetIdx = messageItemIndices[originalMessageId]
                                            if (targetIdx != null) {
                                                coroutineScope.launch {
                                                    val alreadyVisible = listState.layoutInfo.visibleItemsInfo.any { it.key == originalMessageId }
                                                    if (!alreadyVisible) {
                                                        smoothJumpToIndex(targetIdx)
                                                    }
                                                    transientHighlightedMessageId = originalMessageId
                                                }
                                            } else if (hasOlderMessages) {
                                                pendingReplyJumpMessageId = originalMessageId
                                            }
                                        }
                                    }
                                )
                                }
                            }
                            }
                        }
                    }

                    while (nextCallIndex < sortedCallLogs.size) {
                        val callEntry = sortedCallLogs[nextCallIndex++]
                        if (
                            callEntry.timestampMs > 0L &&
                            (lastRenderedDayTimestamp <= 0L ||
                                !isSameCalendarDay(lastRenderedDayTimestamp, callEntry.timestampMs))
                        ) {
                            lastRenderedDayTimestamp = callEntry.timestampMs
                            item(
                                key = "day_${getDayKey(callEntry.timestampMs)}",
                                contentType = "day_separator"
                            ) {
                                Box(modifier = chatItemAnimation(initialMessagesPositioned, animatePlacement = !suppressPlacementAnimation).graphicsLayer { alpha = nonTargetRowAlpha }) {
                                    DaySeparator(
                                        timestamp = callEntry.timestampMs,
                                        chatTheme = chatTheme,
                                    )
                                }
                            }
                        }
                        item(
                            key = "call_${callEntry.id}",
                            contentType = "call_log",
                        ) {
                                Box(
                                modifier = chatItemAnimation(initialMessagesPositioned, animatePlacement = !suppressPlacementAnimation)
                                    .fillMaxWidth()
                                    .zIndex(if (callEntry.id == actionTargetCallLogId) 10f else 0f)
                                    .graphicsLayer {
                                        alpha = if (callEntry.id == actionTargetCallLogId) 1f else nonTargetRowAlpha
                                    }
                            ) {
                                CallHistoryBubbleRow(
                                    entry = callEntry,
                                    chatTheme = chatTheme,
                                    isActionTarget = callEntry.id == actionTargetCallLogId,
                                    isSelected = callEntry.id in selectedCallLogIds,
                                    isSelectionMode = isSelectionMode,
                                    onClick = if (isSelectionMode) {
                                        { onToggleCallLogSelection(callEntry) }
                                    } else {
                                        onCallLogClick
                                    },
                                    onLongClickWithBounds = if (!messagingBlocked && !isSelectionMode) {
                                        onCallLogLongClick?.let { cb ->
                                            { bounds -> cb(callEntry, bounds) }
                                        }
                                    } else {
                                        null
                                    },
                                    onReply = if (!messagingBlocked && !isSelectionMode && onCallLogReply != null) {
                                        { onCallLogReply(callEntry) }
                                    } else {
                                        null
                                    },
                                )
                            }
                        }
                    }
                    if (isOtherUserTyping && !messagingBlocked) {
                        item(
                            key = "typing_indicator",
                            contentType = "typing_indicator"
                        ) {
                            Box(
                                modifier = chatItemAnimation(
                                    enabled = initialMessagesPositioned,
                                    animatePlacement = !suppressPlacementAnimation,
                                )
                                    .fillMaxWidth()
                                    .graphicsLayer { alpha = nonTargetRowAlpha }
                                    .padding(top = 2.dp, bottom = 8.dp),
                                contentAlignment = Alignment.CenterStart
                            ) {
                                TypingIndicator(chatTheme = chatTheme)
                            }
                        }
                    }
                }
            }

            if (messagesLoaded && (messages.isNotEmpty() || callLogs.isNotEmpty())) {
                val bottomOverlayHeight = innerPadding.calculateBottomPadding()

                AnimatedVisibility(
                    visible = showScrollToLatest && (messages.isEmpty() || initialMessagesPositioned),
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .zIndex(2f)
                        .padding(
                            start = 16.dp,
                            top = 16.dp,
                            end = 16.dp,
                            bottom = 16.dp + bottomOverlayHeight,
                        ),
                    enter = fadeIn(animationSpec = InChatMotion.effectsSpring(stiffness = 560f)) +
                        scaleIn(initialScale = 0.85f, animationSpec = InChatMotion.dialogSpring()),
                    exit = fadeOut(animationSpec = InChatMotion.effects(130)) +
                        scaleOut(targetScale = 0.85f, animationSpec = InChatMotion.effectsSpring(stiffness = 500f))
                ) {
                    val scrollToBottom: () -> Unit = {
                        unreadWhileScrolledUpCount = 0
                        keepBottomDuringIme = true
                        val latestIndex = listState.layoutInfo.totalItemsCount - 1
                        if (latestIndex >= 0) {
                            coroutineScope.launch {
                                if (latestIndex - listState.firstVisibleItemIndex > 15) {
                                    listState.scrollToItem((latestIndex - 8).coerceAtLeast(0))
                                }
                                listState.animateScrollToItem(latestIndex)
                                snapToBottomIfNeeded()
                            }
                        }
                    }

                    Surface(
                        shape = CircleShape,
                        color = chatTheme.chromeContainerColor,
                        contentColor = chatTheme.chromeOnContainerColor,
                        border = BorderStroke(1.dp, chatTheme.secondaryTextColor.copy(alpha = 0.25f)),
                        tonalElevation = 0.dp,
                        shadowElevation = 0.dp,
                        modifier = Modifier.clickable(onClick = scrollToBottom),
                    ) {
                        Row(
                            modifier = Modifier.padding(
                                start = if (unreadWhileScrolledUpCount > 0) 10.dp else 8.dp,
                                end = 8.dp,
                                top = 8.dp,
                                bottom = 8.dp,
                            ),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            if (unreadWhileScrolledUpCount > 0) {
                                Surface(
                                    shape = CircleShape,
                                    color = chatTheme.statusAccentColor,
                                    contentColor = chatTheme.onStatusAccentColor,
                                ) {
                                    Text(
                                        text = if (unreadWhileScrolledUpCount > 99) {
                                            "99+"
                                        } else {
                                            unreadWhileScrolledUpCount.toString()
                                        },
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                        fontFamily = GoogleSansFlex,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                            }
                            Icon(
                                imageVector = Icons.Filled.KeyboardArrowDown,
                                contentDescription = "Jump to latest messages",
                                modifier = Modifier.size(22.dp),
                            )
                        }
                    }
                }

                val edgeOverlayAlpha by animateFloatAsState(
                    targetValue = if (actionTargetMessageId != null || actionTargetCallLogId != null) 0f else 1f,
                    animationSpec = InChatMotion.effects(140),
                    label = "edgeOverlayAlpha"
                )
                val topOverlayHeight = innerPadding.calculateTopPadding()
                val edgeFadeBase = chatTheme.backgroundColor

                if (topOverlayHeight > 0.dp) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .zIndex(1f)
                            .graphicsLayer { alpha = edgeOverlayAlpha }
                            .fillMaxWidth()
                            .height(topOverlayHeight + 30.dp)
                            .background(
                                Brush.verticalGradient(
                                    0.0f to edgeFadeBase.copy(alpha = 0.94f),
                                    0.38f to edgeFadeBase.copy(alpha = 0.82f),
                                    0.72f to edgeFadeBase.copy(alpha = 0.42f),
                                    1.0f to Color.Transparent,
                                )
                            )
                    )
                }

                if (bottomOverlayHeight > 0.dp) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .zIndex(1f)
                            .graphicsLayer { alpha = edgeOverlayAlpha }
                            .fillMaxWidth()
                            .height(bottomOverlayHeight + 28.dp)
                            .background(
                                Brush.verticalGradient(
                                    0.0f to Color.Transparent,
                                    0.28f to edgeFadeBase.copy(alpha = 0.42f),
                                    0.68f to edgeFadeBase.copy(alpha = 0.82f),
                                    1.0f to edgeFadeBase.copy(alpha = 0.94f),
                                )
                            )
                    )
                }
            }

        }
    }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalFoundationApi::class)
@Composable
private fun CallHistoryBubbleRow(
    entry: CallLogEntry,
    chatTheme: ChatTheme,
    isActionTarget: Boolean = false,
    isSelected: Boolean = false,
    isSelectionMode: Boolean = false,
    onClick: (() -> Unit)?,
    onLongClickWithBounds: ((IntRect?) -> Unit)? = null,
    onReply: (() -> Unit)? = null,
) {
    val isMissed = !entry.isOutgoing &&
        (entry.outcome == CallOutcome.MISSED || entry.outcome == CallOutcome.NO_ANSWER)
    val bubbleColor = if (entry.isOutgoing) {
        chatTheme.outgoingBubbleColor
    } else {
        chatTheme.incomingBubbleColor
    }
    val textColor = if (entry.isOutgoing) {
        chatTheme.outgoingTextColor
    } else {
        chatTheme.incomingTextColor
    }
    val icon = when {
        isMissed -> Icons.AutoMirrored.Filled.CallMissed
        entry.isOutgoing -> Icons.AutoMirrored.Filled.CallMade
        else -> Icons.AutoMirrored.Filled.CallReceived
    }
    val iconTint = when {
        isMissed -> MaterialTheme.colorScheme.error
        entry.isOutgoing -> textColor
        else -> chatTheme.statusAccentColor
    }
    val title = when {
        isMissed -> "Missed call"
        entry.outcome == CallOutcome.DECLINED -> "Declined"
        entry.outcome == CallOutcome.NO_ANSWER -> "No answer"
        entry.outcome == CallOutcome.CANCELLED -> "Cancelled"
        else -> "Voice call"
    }
    val durationLabel = if (entry.outcome == CallOutcome.COMPLETED && entry.durationSeconds > 0L) {
        val m = entry.durationSeconds / 60L
        val s = entry.durationSeconds % 60L
        String.format(Locale.US, "%d:%02d", m, s)
    } else {
        null
    }
    val timeLabel = remember(entry.timestampMs) {
        SimpleDateFormat("hh:mm a", Locale.getDefault()).format(Date(entry.timestampMs))
    }
    val subtitle = listOfNotNull(durationLabel, timeLabel).joinToString(" · ")

    val density = LocalDensity.current
    val replyTriggerDistancePx = with(density) { 54.dp.toPx() }
    val replyTravelDistancePx = with(density) { 76.dp.toPx() }

    var replySwipeOffsetPx by remember(entry.id) { mutableFloatStateOf(0f) }
    var replyArmed by remember(entry.id) { mutableStateOf(false) }
    var replyResetJob by remember(entry.id) { mutableStateOf<Job?>(null) }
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

    val bubbleCoordinatesHolder = remember(entry.id) {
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
    val actionScale by animateFloatAsState(
        targetValue = if (isActionTarget) 1.035f else 1f,
        animationSpec = InChatMotion.contentSpring(),
        label = "callBubbleActionScale"
    )
    val actionLiftY by animateDpAsState(
        targetValue = if (isActionTarget) (-4).dp else 0.dp,
        animationSpec = InChatMotion.contentSpring(),
        label = "callBubbleActionLiftY"
    )
    val bubbleShape = androidx.compose.foundation.shape.RoundedCornerShape(24.dp)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp)
            .then(
                if (onReply != null) {
                    Modifier.pointerInput(
                        entry.id,
                        entry.isOutgoing,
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
                                            if (entry.isOutgoing) totalDx < 0f else totalDx > 0f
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
                                    val signedDx = if (entry.isOutgoing) -dx else dx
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
            ),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (isSelectionMode && onClick != null) {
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
                    translationX = if (entry.isOutgoing) {
                        -replySwipeOffsetPx
                    } else {
                        replySwipeOffsetPx
                    }
                }
                .zIndex(1f),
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
                        label = "callChecklistBg"
                    )
                    val checkBorderColor by animateColorAsState(
                        targetValue = if (isSelected) {
                            chatTheme.statusAccentColor
                        } else {
                            chatTheme.secondaryTextColor.copy(alpha = 0.55f)
                        },
                        animationSpec = InChatMotion.effects(150),
                        label = "callChecklistBorder"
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
                            .then(
                                if (onClick != null) {
                                    Modifier.clickable(
                                        interactionSource = null,
                                        indication = null,
                                        onClick = onClick,
                                    )
                                } else {
                                    Modifier
                                }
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

            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = if (entry.isOutgoing) Alignment.CenterEnd else Alignment.CenterStart,
            ) {
            Surface(
                modifier = Modifier
                    .widthIn(min = 200.dp, max = 236.dp)
                    .onGloballyPositioned { coords ->
                        bubbleCoordinatesHolder.coordinates = coords
                    }
                    .graphicsLayer {
                        scaleX = actionScale
                        scaleY = actionScale
                        translationY = actionLiftY.toPx()
                    }
                    .clip(bubbleShape)
                    .combinedClickable(
                        enabled = onClick != null || onLongClickWithBounds != null,
                        interactionSource = null,
                        indication = null,
                        onClick = { onClick?.invoke() },
                        onLongClick = { onLongClickWithBounds?.invoke(currentBubbleBounds()) },
                    ),
                shape = bubbleShape,
                color = bubbleColor,
            ) {
                Row(
                    modifier = Modifier.padding(start = 10.dp, end = 8.dp, top = 7.dp, bottom = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Surface(
                        shape = CircleShape,
                        color = iconTint.copy(alpha = 0.14f),
                        modifier = Modifier.size(28.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = icon,
                                contentDescription = title,
                                tint = iconTint,
                                modifier = Modifier.size(14.dp),
                            )
                        }
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = title,
                            color = textColor,
                            fontFamily = GoogleSansFlex,
                            fontSize = 12.5.sp,
                            fontWeight = androidx.compose.ui.text.font.FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = subtitle,
                            color = textColor.copy(alpha = 0.68f),
                            fontFamily = GoogleSansFlex,
                            fontSize = 10.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (onClick != null && !isSelectionMode) {
                        FilledTonalIconButton(
                            onClick = onClick,
                            modifier = Modifier.size(36.dp),
                            shapes = IconButtonDefaults.shapes(),
                            colors = IconButtonDefaults.filledTonalIconButtonColors(
                                containerColor = if (entry.isOutgoing) {
                                    textColor.copy(alpha = 0.14f)
                                } else {
                                    chatTheme.statusAccentColor.copy(alpha = 0.20f)
                                },
                                contentColor = if (entry.isOutgoing) {
                                    textColor
                                } else {
                                    chatTheme.statusAccentColor
                                },
                            ),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Call,
                                contentDescription = "Call back",
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }
            }
            }
        }

        Surface(
            modifier = Modifier
                .align(if (entry.isOutgoing) Alignment.CenterEnd else Alignment.CenterStart)
                .padding(horizontal = 4.dp)
                .size(38.dp)
                .graphicsLayer {
                    val progress = (replySwipeOffsetPx / replyTravelDistancePx).coerceIn(0f, 1f)
                    alpha = progress
                    scaleX = 0.78f + progress * 0.22f
                    scaleY = 0.78f + progress * 0.22f
                }
                .zIndex(0.5f),
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0f),
        ) {
            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.Reply,
                    contentDescription = "Reply",
                    modifier = Modifier.size(17.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f),
                )
            }
        }
    }
}

private fun LazyItemScope.chatItemAnimation(
    enabled: Boolean,
    animateFadeIn: Boolean = true,
    animatePlacement: Boolean = true,
): Modifier =
    if (enabled) {
        Modifier.animateItem(
            fadeInSpec = if (animateFadeIn) InChatMotion.effectsSpring(stiffness = 580f) else null,
            fadeOutSpec = InChatMotion.effectsSpring(stiffness = 650f),
            placementSpec = if (animatePlacement) InChatMotion.messagePlacementSpring() else null,
        )
    } else {
        Modifier
    }

@Composable
private fun TypingIndicator(chatTheme: ChatTheme) {
    val transition = rememberInfiniteTransition(label = "typing-indicator")
    val dotOffsets = listOf(0, 140, 280).map { delayMs ->
        transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 520, delayMillis = delayMs),
                repeatMode = RepeatMode.Reverse
            ),
            label = "typing-dot-$delayMs"
        ).value
    }

    val enterState = remember {
        MutableTransitionState(false).apply { targetState = true }
    }

    AnimatedVisibility(
        visibleState = enterState,
        enter = fadeIn(animationSpec = InChatMotion.effectsSpring(stiffness = 560f)) +
            scaleIn(
                initialScale = 0.88f,
                transformOrigin = TransformOrigin(0f, 1f),
                animationSpec = InChatMotion.messageEnterSpring(),
            ),
    ) {
        Surface(
            shape = androidx.compose.foundation.shape.RoundedCornerShape(22.dp),
            color = chatTheme.incomingBubbleColor,
            contentColor = chatTheme.incomingTextColor,
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
            modifier = Modifier.padding(top = 2.dp, bottom = 2.dp)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 15.dp, vertical = 13.dp),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                dotOffsets.forEach { progress ->
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .graphicsLayer {
                                translationY = -progress * 4.dp.toPx()
                                alpha = 0.4f + progress * 0.6f
                            }
                            .clip(CircleShape)
                            .background(chatTheme.statusAccentColor)
                    )
                }
            }
        }
    }
}
