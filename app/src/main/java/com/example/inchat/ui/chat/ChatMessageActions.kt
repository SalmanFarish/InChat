package com.example.inchat.ui.chat

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color as AndroidColor
import android.graphics.drawable.ColorDrawable
import android.media.MediaMetadataRetriever
import android.os.Build
import android.view.WindowManager
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.fadeIn
import androidx.compose.animation.scaleIn
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.outlined.Reply
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.DoneAll
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.SelectAll
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import coil.compose.AsyncImage
import com.example.inchat.calls.CallLogEntry
import com.example.inchat.calls.CallOutcome
import com.example.inchat.data.media.EncryptedMediaCache
import com.example.inchat.data.media.toMediaEnvelope
import com.example.inchat.data.model.Message
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import com.example.inchat.data.repository.ChatRepository
import com.example.inchat.data.repository.FirebaseServerClock
import com.example.inchat.ui.components.M3ContentCopyIcon
import kotlinx.coroutines.delay
import com.example.inchat.ui.theme.GoogleSansFlex
import com.example.inchat.ui.theme.InChatMotion
import kotlin.time.Duration.Companion.milliseconds

internal const val DELETE_FOR_EVERYONE_WINDOW_MS = 7L * 24L * 60L * 60L * 1000L

@Composable
fun ChatMessageActionsDialog(
    message: Message,
    isOwnMessage: Boolean,
    anchorBounds: IntRect? = null,
    deliveredTimestamp: Long = 0L,
    readTimestamp: Long = 0L,
    seenByCount: Int = 0,
    onReply: () -> Unit,
    onEdit: () -> Unit,
    onDeleteForMe: () -> Unit,
    onDeleteForEveryone: () -> Unit,
    onSelectMessages: () -> Unit,
    onDismiss: () -> Unit,
    onCopied: () -> Unit,
    onForward: (() -> Unit)? = null,
    isPinned: Boolean = false,
    onPinToggle: (() -> Unit)? = null,
    isStarred: Boolean = false,
    onStarToggle: (() -> Unit)? = null,
    isEncryptedMessage: Boolean = false,
    canReply: Boolean = true,
    currentReaction: String? = null,
    onReact: ((String) -> Unit)? = null,
    reactorNames: Map<String, String> = emptyMap(),
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val configuration = LocalConfiguration.current
    val rootViewHeightPx = LocalView.current.rootView.height
    val currentTime = remember(message.id) {
        mutableLongStateOf(FirebaseServerClock.now())
    }
    val editAgeAtOpen = FirebaseServerClock.now() - message.timestamp

    LaunchedEffect(message.id, message.timestamp, isOwnMessage) {
        if (
            isOwnMessage &&
            message.timestamp > 0L &&
            editAgeAtOpen in 0L until ChatRepository.MESSAGE_EDIT_WINDOW_MS
        ) {
            delay((ChatRepository.MESSAGE_EDIT_WINDOW_MS - editAgeAtOpen).milliseconds)
            currentTime.longValue = FirebaseServerClock.now()
        }
    }

    val isSharedProfile = remember(message.text) {
        parseSharedProfileMessage(message.text) != null
    }
    val editAgeMillis = currentTime.longValue - message.timestamp
    val editAllowed =
        isOwnMessage &&
            !isEncryptedMessage &&
            !isSharedProfile &&
            message.text.isNotBlank() &&
            message.timestamp > 0L &&
            editAgeMillis in 0L until ChatRepository.MESSAGE_EDIT_WINDOW_MS

    val copiedState = remember(message.id) { mutableStateOf(false) }
    val showInfoState = remember(message.id) {
        mutableStateOf(false)
    }
    val confirmingDeleteState = remember(message.id) {
        mutableStateOf(false)
    }
    val confirmingDeleteForMeState = remember(message.id) {
        mutableStateOf(false)
    }
    // Keep the action menu on the same side as its message instead of
    // changing sides randomly between long presses.
    val popupOnLeft = remember(message.id, isOwnMessage) {
        !isOwnMessage
    }
    val edgeMarginPx = with(density) { 14.dp.roundToPx() }
    val topBarClearancePx = with(density) { 80.dp.roundToPx() }
    val bottomBarClearancePx = with(density) { 84.dp.roundToPx() }
    val safeDrawingInsets = WindowInsets.safeDrawing
    val topMarginPx = edgeMarginPx + safeDrawingInsets.getTop(density) + topBarClearancePx
    val bottomMarginPx = edgeMarginPx + safeDrawingInsets.getBottom(density) + bottomBarClearancePx
    val gapPx = with(density) { 12.dp.roundToPx() }
    val gapAbovePx = with(density) { 16.dp.roundToPx() }
    val showReactionBar =
        onReact != null &&
            !showInfoState.value &&
            !confirmingDeleteState.value &&
            !confirmingDeleteForMeState.value
    val showForward =
        onForward != null &&
            message.attachment?.viewOnce != true &&
            (message.text.isNotBlank() || message.attachment != null)
    val showPin =
        onPinToggle != null &&
            message.attachment?.viewOnce != true &&
            (message.text.isNotBlank() || message.attachment != null)
    val showCopy = message.text.isNotBlank() && !isSharedProfile
    val showQuickRow = canReply || showCopy || showForward || showPin
    val showStar = onStarToggle != null && message.attachment?.viewOnce != true
    val showSelectMessages = !isEncryptedMessage
    val showDeleteForEveryone =
        isOwnMessage &&
            !isEncryptedMessage &&
            message.timestamp > 0L &&
            (currentTime.longValue - message.timestamp).coerceAtLeast(0L) < DELETE_FOR_EVERYONE_WINDOW_MS
    val reactionBarReserveDp = if (onReact != null) 58.dp else 0.dp
    val windowHeightPx = if (rootViewHeightPx > 0) {
        rootViewHeightPx
    } else {
        with(density) { configuration.screenHeightDp.dp.roundToPx() }
    }
    val safeWindowDp = with(density) {
        (windowHeightPx - topMarginPx - bottomMarginPx).coerceAtLeast(0).toDp()
    }
    val maxMenuHeightDp = remember(
        safeWindowDp,
        reactionBarReserveDp,
    ) {
        (safeWindowDp - reactionBarReserveDp).coerceAtLeast(160.dp)
    }

    val isClosing = remember(message.id) { mutableStateOf(false) }
    val pendingAction = remember(message.id) { mutableStateOf<(() -> Unit)?>(null) }
    val openProgress = remember(message.id) { Animatable(0f) }

    LaunchedEffect(message.id) {
        openProgress.animateTo(
            targetValue = 1f,
            animationSpec = InChatMotion.dialogSpring(),
        )
    }

    LaunchedEffect(isClosing.value) {
        if (isClosing.value) {
            openProgress.animateTo(
                targetValue = 0f,
                animationSpec = InChatMotion.effects(durationMillis = 160),
            )
            val action = pendingAction.value
            pendingAction.value = null
            if (action != null) {
                action()
            } else {
                onDismiss()
            }
        }
    }

    val requestDismiss: () -> Unit = {
        if (!isClosing.value) {
            pendingAction.value = null
            isClosing.value = true
        }
    }
    val runThenClose: (() -> Unit) -> Unit = { action ->
        if (!isClosing.value) {
            pendingAction.value = action
            isClosing.value = true
        }
    }

    val normalizedAttachmentType = remember(message.attachment?.type) {
        message.attachment?.type?.trim()?.lowercase(Locale.ROOT).orEmpty()
    }
    val isFileAttachmentType = normalizedAttachmentType in setOf("file", "document", "pdf")
    val isAudioAttachmentType = normalizedAttachmentType in setOf("audio", "voice")
    val isVisualMediaPopup =
        normalizedAttachmentType in setOf("photo", "video") &&
            message.attachment?.viewOnce != true

    val cachedMediaFile by produceState<File?>(
        initialValue = null,
        message.id,
        isVisualMediaPopup,
    ) {
        if (!isVisualMediaPopup) {
            value = null
            return@produceState
        }
        val env = message.attachment?.toMediaEnvelope()
        if (env == null) {
            value = null
            return@produceState
        }
        val appContext = context.applicationContext
        value = withContext(Dispatchers.IO) {
            EncryptedMediaCache.getCachedIfPresent(appContext, env)
        }
    }

    val cachedVideoThumb by produceState<ImageBitmap?>(
        initialValue = null,
        cachedMediaFile,
        normalizedAttachmentType,
    ) {
        if (normalizedAttachmentType != "video" || cachedMediaFile == null) {
            value = null
            return@produceState
        }
        val file = cachedMediaFile ?: return@produceState
        value = withContext(Dispatchers.IO) {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(file.absolutePath)
                retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    ?.asImageBitmap()
            } catch (_: Throwable) {
                null
            } finally {
                runCatching { retriever.release() }
            }
        }
    }

    val reactionBarContent: @Composable () -> Unit = {
        if (showReactionBar && onReact != null) {
            Surface(
                shape = RoundedCornerShape(50),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = MaterialTheme.colorScheme.onSurface,
                tonalElevation = 0.dp,
                shadowElevation = 0.dp,
                border = BorderStroke(
                    width = 0.75.dp,
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
                ),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 5.dp),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ChatRepository.SUPPORTED_REACTIONS.forEach { emoji ->
                        val isSelected = currentReaction == emoji
                        val chipColor by animateColorAsState(
                            targetValue = if (isSelected) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                Color.Transparent
                            },
                            animationSpec = InChatMotion.effects(160),
                            label = "reactionPickerChipColor",
                        )
                        val chipScale by animateFloatAsState(
                            targetValue = if (isSelected) 1.08f else 1f,
                            animationSpec = InChatMotion.contentSpring(),
                            label = "reactionPickerChipScale",
                        )
                        Surface(
                            modifier = Modifier
                                .size(36.dp)
                                .graphicsLayer {
                                    scaleX = chipScale
                                    scaleY = chipScale
                                }
                                .clip(CircleShape)
                                .clickable { runThenClose { onReact(emoji) } },
                            shape = CircleShape,
                            color = chipColor,
                            tonalElevation = 0.dp,
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = emoji,
                                    fontSize = 20.sp,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    val actionMenuCardContent: @Composable () -> Unit = {
        Surface(
            modifier = Modifier
                .widthIn(
                    min = 248.dp,
                    max = 264.dp
                )
                .heightIn(max = maxMenuHeightDp)
                .animateContentSize(animationSpec = InChatMotion.contentSpring()),
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            contentColor = MaterialTheme.colorScheme.onSurface,
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
            border = BorderStroke(
                width = 0.75.dp,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)
            )
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                if (showInfoState.value) {
                    MessageInfoContent(
                        message = message,
                        isOwnMessage = isOwnMessage,
                        deliveredTimestamp = deliveredTimestamp,
                        readTimestamp = readTimestamp,
                        seenByCount = seenByCount,
                        reactorNames = reactorNames,
                        onBack = { showInfoState.value = false }
                    )
                } else if (confirmingDeleteState.value || confirmingDeleteForMeState.value) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 8.dp)
                    ) {
                        Text(
                            text = if (confirmingDeleteForMeState.value) {
                                "Delete this message for you?"
                            } else {
                                "Delete this message for everyone?"
                            },
                            style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.sp),
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(Modifier.height(5.dp))
                        Text(
                            text = if (confirmingDeleteForMeState.value) {
                                "It will disappear from your chat only."
                            } else {
                                "This message will be removed from all participants' chats."
                            },
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontSize = 11.sp,
                                lineHeight = 15.sp
                            ),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    MessageActionRow(
                        icon = Icons.Default.Clear,
                        title = "Cancel",
                        onClick = {
                            confirmingDeleteState.value = false
                            confirmingDeleteForMeState.value = false
                        }
                    )
                    MessageActionRow(
                        icon = Icons.Outlined.DeleteOutline,
                        title = if (confirmingDeleteForMeState.value) "Delete for me" else "Delete for everyone",
                        destructive = true,
                        onClick = {
                            val deleteAction = if (confirmingDeleteForMeState.value) onDeleteForMe else onDeleteForEveryone
                            runThenClose(deleteAction)
                        }
                    )
                } else {
                    if (showQuickRow) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            if (canReply) {
                                QuickMessageActionTile(
                                    icon = Icons.AutoMirrored.Outlined.Reply,
                                    label = "Reply",
                                    onClick = { runThenClose(onReply) },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            if (showCopy) {
                                QuickMessageActionTile(
                                    icon = if (copiedState.value) Icons.Outlined.Check else M3ContentCopyIcon,
                                    label = if (copiedState.value) "Copied" else "Copy",
                                    highlighted = copiedState.value,
                                    onClick = {
                                        val clipboard =
                                            context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                        clipboard.setPrimaryClip(
                                            ClipData.newPlainText("InChat message", message.text)
                                        )
                                        copiedState.value = true
                                        onCopied()
                                    },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            if (showForward) {
                                QuickMessageActionTile(
                                    icon = Icons.AutoMirrored.Filled.Send,
                                    label = "Forward",
                                    onClick = { runThenClose(onForward!!) },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            if (showPin) {
                                QuickMessageActionTile(
                                    icon = Icons.Outlined.PushPin,
                                    label = if (isPinned) "Unpin" else "Pin",
                                    highlighted = isPinned,
                                    onClick = { runThenClose(onPinToggle!!) },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }

                    MessageActionRow(
                        icon = Icons.Outlined.Info,
                        title = "Info",
                        onClick = { showInfoState.value = true }
                    )
                    if (showStar) {
                        MessageActionRow(
                            icon = if (isStarred) Icons.Filled.Star else Icons.Outlined.StarOutline,
                            title = if (isStarred) "Unstar" else "Star",
                            onClick = { runThenClose(onStarToggle!!) }
                        )
                    }
                    if (editAllowed) {
                        MessageActionRow(
                            icon = Icons.Outlined.Edit,
                            title = "Edit",
                            onClick = { runThenClose(onEdit) }
                        )
                    }
                    if (showSelectMessages) {
                        MessageActionRow(
                            icon = Icons.Outlined.SelectAll,
                            title = "Select messages",
                            onClick = { runThenClose(onSelectMessages) }
                        )
                    }
                    MessageActionRow(
                        icon = Icons.Outlined.DeleteOutline,
                        title = "Delete for me",
                        onClick = { confirmingDeleteForMeState.value = true }
                    )
                    if (showDeleteForEveryone) {
                        MessageActionRow(
                            icon = Icons.Outlined.DeleteOutline,
                            title = "Delete for everyone",
                            destructive = true,
                            onClick = { confirmingDeleteState.value = true }
                        )
                    }
                }
            }
        }
    }

    val blurRadiusPx = with(density) { 18.dp.roundToPx() }
    val previewWidthDp = (configuration.screenWidthDp.dp * 0.72f).coerceIn(200.dp, 290.dp)
    val previewMaxHeightDp = (configuration.screenHeightDp.dp * 0.34f).coerceIn(160.dp, 290.dp)
    val safeTopPx = safeDrawingInsets.getTop(density) + with(density) { 14.dp.roundToPx() }
    val safeBottomInsetPx = safeDrawingInsets.getBottom(density) + with(density) { 14.dp.roundToPx() }
    val overlayHorizontalMarginPx = with(density) { 16.dp.roundToPx() }
    val overlayGapPx = with(density) { 10.dp.roundToPx() }
    val reactionSlidePx = with(density) { 10.dp.toPx() }
    val menuSlidePx = with(density) { 8.dp.toPx() }
    val sharedProfilePayload = remember(message.text, message.attachment) {
        if (message.attachment == null) parseSharedProfileMessage(message.text) else null
    }
    val sharedLocationPayload = remember(message.text, message.attachment) {
        if (message.attachment == null) parseSharedLocationMessage(message.text) else null
    }
    val hasPreviewContent = when {
        isVisualMediaPopup -> true
        message.attachment?.viewOnce == true -> true
        isAudioAttachmentType -> true
        isFileAttachmentType -> true
        sharedLocationPayload != null -> true
        sharedProfilePayload != null -> true
        message.text.isNotBlank() -> true
        else -> false
    }

    val rawProgress = openProgress.value
    val effectProgress = rawProgress.coerceIn(0f, 1f)
    val previewAlpha = if (isClosing.value) {
        (effectProgress * 1.45f).coerceIn(0f, 1f)
    } else {
        (effectProgress * 2.4f).coerceIn(0f, 1f)
    }
    val chromeAlpha = if (isClosing.value) {
        (effectProgress * 1.85f - 0.85f).coerceIn(0f, 1f)
    } else {
        (effectProgress * 1.2f).coerceIn(0f, 1f)
    }
    val anchorPreviewWidthDp = anchorBounds?.let { bounds ->
        with(density) { bounds.width.toDp() }.coerceIn(172.dp, previewWidthDp)
    }
    val anchorPreviewHeightDp = anchorBounds?.let { bounds ->
        with(density) { bounds.height.toDp() }.coerceIn(120.dp, previewMaxHeightDp)
    }
    val lastBlurPx = remember(message.id) { mutableIntStateOf(-1) }
    val windowInitialized = remember(message.id) { mutableStateOf(false) }

    Dialog(
        onDismissRequest = requestDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        val dialogWindow = (LocalView.current.parent as? DialogWindowProvider)?.window
        SideEffect {
            dialogWindow?.let { win ->
                if (!windowInitialized.value) {
                    win.setBackgroundDrawable(ColorDrawable(AndroidColor.TRANSPARENT))
                    win.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
                    win.setDimAmount(0f)
                    win.setWindowAnimations(0)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        win.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
                    }
                    windowInitialized.value = true
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    val rawBlurPx = (blurRadiusPx * effectProgress).toInt().coerceIn(0, blurRadiusPx)
                    val targetBlurPx = when {
                        rawBlurPx <= 0 -> 0
                        rawBlurPx >= blurRadiusPx -> blurRadiusPx
                        else -> (rawBlurPx / 6) * 6
                    }
                    if (lastBlurPx.intValue != targetBlurPx) {
                        val attrs = win.attributes
                        attrs.blurBehindRadius = targetBlurPx
                        win.attributes = attrs
                        lastBlurPx.intValue = targetBlurPx
                    }
                }
            }
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.50f * effectProgress))
                .clickable(
                    interactionSource = null,
                    indication = null,
                    onClick = requestDismiss,
                ),
        ) {
            Layout(
                modifier = Modifier.fillMaxSize(),
                content = {
                    Box(
                        modifier = Modifier.graphicsLayer {
                            val s = 0.86f + 0.14f * rawProgress
                            scaleX = s
                            scaleY = s
                            translationY = reactionSlidePx * (1f - rawProgress)
                            alpha = chromeAlpha
                            transformOrigin = TransformOrigin(
                                pivotFractionX = if (popupOnLeft) 0.16f else 0.84f,
                                pivotFractionY = 1f,
                            )
                        },
                    ) {
                        reactionBarContent()
                    }

                    Box(
                        modifier = Modifier
                            .graphicsLayer {
                                val baseScale = if (isVisualMediaPopup) 0.93f else 0.96f
                                val s = baseScale + (1f - baseScale) * rawProgress
                                scaleX = s
                                scaleY = s
                                alpha = previewAlpha
                                transformOrigin = TransformOrigin(
                                    pivotFractionX = if (popupOnLeft) 0.18f else 0.82f,
                                    pivotFractionY = 0.5f,
                                )
                            },
                    ) {
                        when {
                            isVisualMediaPopup -> {
                                val isVideo = normalizedAttachmentType == "video"
                                val sizeLabel = formatOverlayFileSize(message.attachment?.sizeBytes ?: 0L)
                                val fallbackLabel = when {
                                    isVideo && sizeLabel.isNotBlank() -> "Video · $sizeLabel"
                                    isVideo -> "Video"
                                    sizeLabel.isNotBlank() -> "Photo · $sizeLabel"
                                    else -> "Photo"
                                }
                                val targetWidthModifier = if (anchorPreviewWidthDp != null) {
                                    Modifier.width(anchorPreviewWidthDp)
                                } else {
                                    Modifier.widthIn(max = previewWidthDp)
                                }
                                val mediaHeightModifier = if (anchorPreviewHeightDp != null) {
                                    Modifier.height(anchorPreviewHeightDp)
                                } else {
                                    Modifier.heightIn(min = 160.dp, max = previewMaxHeightDp)
                                }
                                val hasLoadedVisual = if (isVideo) {
                                    cachedVideoThumb != null
                                } else {
                                    cachedMediaFile != null
                                }
                                Surface(
                                    modifier = targetWidthModifier
                                        .heightIn(max = previewMaxHeightDp)
                                        .clip(RoundedCornerShape(20.dp))
                                        .clickable(
                                            interactionSource = null,
                                            indication = null,
                                            onClick = {},
                                        ),
                                    shape = RoundedCornerShape(20.dp),
                                    color = if (message.text.isNotBlank()) {
                                        if (isOwnMessage) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh
                                    } else {
                                        MaterialTheme.colorScheme.surfaceContainerHigh
                                    },
                                    border = BorderStroke(
                                        width = 0.75.dp,
                                        color = Color.White.copy(alpha = 0.14f),
                                    ),
                                    tonalElevation = 0.dp,
                                    shadowElevation = 0.dp,
                                ) {
                                    Column {
                                        Crossfade(
                                            targetState = hasLoadedVisual,
                                            animationSpec = InChatMotion.effects(durationMillis = 160),
                                            label = "mediaPreviewCrossfade",
                                        ) { showMedia ->
                                            if (showMedia) {
                                                Box(contentAlignment = Alignment.Center) {
                                                    if (isVideo) {
                                                        val thumb = cachedVideoThumb
                                                        if (thumb != null) {
                                                            Image(
                                                                bitmap = thumb,
                                                                contentDescription = "Video preview",
                                                                contentScale = ContentScale.Crop,
                                                                modifier = Modifier
                                                                    .fillMaxWidth()
                                                                    .then(mediaHeightModifier),
                                                            )
                                                        }
                                                    } else {
                                                        AsyncImage(
                                                            model = cachedMediaFile,
                                                            contentDescription = "Photo preview",
                                                            contentScale = ContentScale.Crop,
                                                            modifier = Modifier
                                                                .fillMaxWidth()
                                                                .then(mediaHeightModifier),
                                                        )
                                                    }
                                                    if (isVideo) {
                                                        Surface(
                                                            shape = CircleShape,
                                                            color = Color.Black.copy(alpha = 0.52f),
                                                            modifier = Modifier.size(44.dp),
                                                        ) {
                                                            Box(contentAlignment = Alignment.Center) {
                                                                Icon(
                                                                    imageVector = Icons.Filled.PlayArrow,
                                                                    contentDescription = "Video",
                                                                    tint = Color.White,
                                                                    modifier = Modifier.size(26.dp),
                                                                )
                                                            }
                                                        }
                                                    }
                                                }
                                            } else {
                                                Box(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .then(mediaHeightModifier)
                                                        .background(
                                                            if (isOwnMessage) {
                                                                MaterialTheme.colorScheme.primaryContainer
                                                            } else {
                                                                MaterialTheme.colorScheme.surfaceContainerHigh
                                                            },
                                                        ),
                                                    contentAlignment = Alignment.Center,
                                                ) {
                                                    Row(
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                    ) {
                                                        Icon(
                                                            imageVector = if (isVideo) Icons.Outlined.Videocam else Icons.Outlined.Image,
                                                            contentDescription = null,
                                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                            modifier = Modifier.size(20.dp),
                                                        )
                                                        Text(
                                                            text = fallbackLabel,
                                                            style = MaterialTheme.typography.bodySmall.copy(
                                                                fontFamily = GoogleSansFlex,
                                                                fontSize = 13.sp,
                                                            ),
                                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                        if (message.text.isNotBlank()) {
                                            Text(
                                                text = message.text.trim(),
                                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                                style = MaterialTheme.typography.bodySmall.copy(
                                                    fontFamily = GoogleSansFlex,
                                                    fontSize = 13.sp,
                                                    lineHeight = 18.sp,
                                                ),
                                                color = if (isOwnMessage) {
                                                    MaterialTheme.colorScheme.onPrimaryContainer
                                                } else {
                                                    MaterialTheme.colorScheme.onSurface
                                                },
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                }
                            }

                            message.attachment?.viewOnce == true -> {
                                MessageOverlayChipPreview(
                                    icon = Icons.Outlined.Lock,
                                    label = if (normalizedAttachmentType == "video") "View once video" else "View once photo",
                                    isOwnMessage = isOwnMessage,
                                    maxWidth = previewWidthDp,
                                )
                            }

                            isAudioAttachmentType -> {
                                MessageOverlayChipPreview(
                                    icon = Icons.Outlined.Mic,
                                    label = "Voice message",
                                    isOwnMessage = isOwnMessage,
                                    maxWidth = previewWidthDp,
                                )
                            }

                            isFileAttachmentType -> {
                                MessageOverlayFilePreview(
                                    fileName = message.attachment?.fileName?.ifBlank { "Document" } ?: "Document",
                                    mimeType = message.attachment?.mimeType.orEmpty(),
                                    sizeBytes = message.attachment?.sizeBytes ?: 0L,
                                    caption = message.text.trim(),
                                    isOwnMessage = isOwnMessage,
                                    maxWidth = previewWidthDp,
                                )
                            }

                            sharedLocationPayload != null -> {
                                MessageOverlayChipPreview(
                                    icon = Icons.Outlined.LocationOn,
                                    label = formatSharedLocationPreview(message.text),
                                    isOwnMessage = isOwnMessage,
                                    maxWidth = previewWidthDp,
                                )
                            }

                            sharedProfilePayload != null -> {
                                MessageOverlayChipPreview(
                                    icon = Icons.Outlined.Person,
                                    label = formatSharedProfilePreview(message.text),
                                    isOwnMessage = isOwnMessage,
                                    maxWidth = previewWidthDp,
                                )
                            }

                            message.text.isNotBlank() -> {
                                val bubbleBg = if (isOwnMessage) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerHigh
                                }
                                val bubbleContent = if (isOwnMessage) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                }
                                Surface(
                                    modifier = Modifier
                                        .widthIn(max = previewWidthDp)
                                        .heightIn(max = previewMaxHeightDp)
                                        .clickable(
                                            interactionSource = null,
                                            indication = null,
                                            onClick = {},
                                        ),
                                    shape = RoundedCornerShape(20.dp),
                                    color = bubbleBg,
                                    contentColor = bubbleContent,
                                    tonalElevation = 0.dp,
                                    shadowElevation = 0.dp,
                                    border = BorderStroke(
                                        width = 0.75.dp,
                                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                                    ),
                                ) {
                                    Text(
                                        text = message.text.trim(),
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                        style = MaterialTheme.typography.bodyMedium.copy(
                                            fontFamily = GoogleSansFlex,
                                            fontSize = 14.5.sp,
                                            lineHeight = 20.sp,
                                        ),
                                        color = bubbleContent,
                                        maxLines = 6,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }

                    Box(
                        modifier = Modifier.graphicsLayer {
                            val s = 0.92f + 0.08f * rawProgress
                            scaleX = s
                            scaleY = s
                            translationY = -menuSlidePx * (1f - rawProgress)
                            alpha = chromeAlpha
                            transformOrigin = TransformOrigin(
                                pivotFractionX = if (popupOnLeft) 0.16f else 0.84f,
                                pivotFractionY = 0f,
                            )
                        },
                    ) {
                        actionMenuCardContent()
                    }
                },
            ) { measurables, constraints ->
                val containerW = constraints.maxWidth
                val containerH = constraints.maxHeight
                val childConstraints = Constraints(
                    minWidth = 0,
                    maxWidth = (containerW - overlayHorizontalMarginPx * 2).coerceAtLeast(0),
                    minHeight = 0,
                    maxHeight = containerH,
                )
                val reactionPlaceable = measurables[0].measure(childConstraints)
                val previewPlaceable = measurables[1].measure(childConstraints)
                val menuPlaceable = measurables[2].measure(childConstraints)

                val reactionH = if (showReactionBar) reactionPlaceable.height else 0
                val previewH = if (hasPreviewContent) previewPlaceable.height else 0
                val menuH = menuPlaceable.height

                val safeTop = safeTopPx.coerceAtLeast(0)
                val safeBottom = (containerH - safeBottomInsetPx).coerceAtLeast(safeTop)
                val availableH = (safeBottom - safeTop).coerceAtLeast(0)

                val reactionSlotH = if (reactionH > 0) reactionH + overlayGapPx else 0
                val previewSlotH = if (previewH > 0) previewH + overlayGapPx else 0
                val totalStackH = reactionSlotH + previewSlotH + menuH

                val desiredPreviewTop = anchorBounds?.top ?: ((safeTop + safeBottom - previewH) / 2)
                val desiredStackTop = if (anchorBounds != null) {
                    desiredPreviewTop - reactionSlotH
                } else {
                    safeTop + ((availableH - totalStackH) / 2)
                }

                val targetStackTop = if (totalStackH <= availableH) {
                    desiredStackTop.coerceIn(safeTop, safeBottom - totalStackH)
                } else {
                    safeTop
                }

                // Interpolate only the minimal vertical shift needed when a bubble
                // sits too close to the top or bottom edge; bubbles already in the
                // clear stay locked in place (0px lift).
                val liftDelta = targetStackTop - desiredStackTop
                val currentStackTop = if (anchorBounds != null && liftDelta != 0) {
                    desiredStackTop + (liftDelta * rawProgress).toInt()
                } else {
                    targetStackTop
                }

                val reactionY = currentStackTop
                val previewY = if (totalStackH <= availableH) {
                    currentStackTop + reactionSlotH
                } else {
                    (safeTop + reactionSlotH).coerceAtMost((safeBottom - menuH - previewSlotH).coerceAtLeast(safeTop))
                }
                val menuY = if (totalStackH <= availableH) {
                    previewY + previewSlotH
                } else {
                    (safeBottom - menuH).coerceAtLeast(safeTop)
                }

                fun xFor(width: Int): Int {
                    val maxX = (containerW - width - overlayHorizontalMarginPx)
                        .coerceAtLeast(overlayHorizontalMarginPx)
                    val rawX = when {
                        anchorBounds != null && popupOnLeft -> anchorBounds.left
                        anchorBounds != null -> anchorBounds.right - width
                        popupOnLeft -> overlayHorizontalMarginPx
                        else -> maxX
                    }
                    return rawX.coerceIn(overlayHorizontalMarginPx, maxX)
                }

                layout(containerW, containerH) {
                    if (reactionH > 0) {
                        reactionPlaceable.placeRelative(x = xFor(reactionPlaceable.width), y = reactionY)
                    }
                    if (previewH > 0) {
                        previewPlaceable.placeRelative(x = xFor(previewPlaceable.width), y = previewY)
                    }
                    menuPlaceable.placeRelative(x = xFor(menuPlaceable.width), y = menuY)
                }
            }
        }
    }
}

@Composable
private fun MessageOverlayFilePreview(
    fileName: String,
    mimeType: String,
    sizeBytes: Long,
    caption: String,
    isOwnMessage: Boolean,
    maxWidth: androidx.compose.ui.unit.Dp,
) {
    val bubbleBg = if (isOwnMessage) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val bubbleContent = if (isOwnMessage) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    val extension = remember(fileName, mimeType) {
        fileName.substringAfterLast('.', "")
            .takeIf { it.isNotBlank() && it.length <= 6 }
            ?.uppercase(Locale.ROOT)
            ?: mimeType.substringAfterLast('/', "")
                .takeIf { it.isNotBlank() && it.length <= 6 }
                ?.uppercase(Locale.ROOT)
            ?: "FILE"
    }
    val subtitle = remember(extension, sizeBytes) {
        val formattedSize = formatOverlayFileSize(sizeBytes)
        if (formattedSize.isNotBlank()) "$extension · $formattedSize" else extension
    }
    Surface(
        modifier = Modifier
            .widthIn(min = 196.dp, max = maxWidth)
            .clickable(
                interactionSource = null,
                indication = null,
                onClick = {},
            ),
        shape = RoundedCornerShape(20.dp),
        color = bubbleBg,
        contentColor = bubbleContent,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        border = BorderStroke(
            width = 0.75.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
        ),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = bubbleContent.copy(alpha = 0.12f),
                    modifier = Modifier.size(40.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Outlined.Description,
                            contentDescription = null,
                            tint = bubbleContent,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
                Column(
                    modifier = Modifier.weight(1f, fill = false),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = fileName,
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontFamily = GoogleSansFlex,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                        ),
                        color = bubbleContent,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFamily = GoogleSansFlex,
                            fontSize = 11.5.sp,
                        ),
                        color = bubbleContent.copy(alpha = 0.72f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (caption.isNotBlank()) {
                Text(
                    text = caption,
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontFamily = GoogleSansFlex,
                        fontSize = 13.sp,
                        lineHeight = 18.sp,
                    ),
                    color = bubbleContent,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

private fun formatOverlayFileSize(bytes: Long): String {
    if (bytes <= 0L) return ""
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format(Locale.US, "%.0f KB", kb.coerceAtLeast(1.0))
    val mb = kb / 1024.0
    if (mb < 1024.0) return String.format(Locale.US, "%.1f MB", mb)
    return String.format(Locale.US, "%.1f GB", mb / 1024.0)
}

@Composable
private fun MessageOverlayChipPreview(
    icon: ImageVector,
    label: String,
    isOwnMessage: Boolean,
    maxWidth: androidx.compose.ui.unit.Dp,
) {
    val bubbleBg = if (isOwnMessage) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val bubbleContent = if (isOwnMessage) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    Surface(
        modifier = Modifier
            .widthIn(max = maxWidth)
            .clickable(
                interactionSource = null,
                indication = null,
                onClick = {},
            ),
        shape = RoundedCornerShape(20.dp),
        color = bubbleBg,
        contentColor = bubbleContent,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        border = BorderStroke(
            width = 0.75.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
        ),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = bubbleContent,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontFamily = GoogleSansFlex,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                ),
                color = bubbleContent,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
fun CallLogActionsDialog(
    entry: CallLogEntry,
    anchorBounds: IntRect? = null,
    onReply: () -> Unit,
    onCallBack: (() -> Unit)? = null,
    onSelectMessages: (() -> Unit)? = null,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
    canReply: Boolean = true,
) {
    val density = LocalDensity.current
    val configuration = LocalConfiguration.current
    val rootViewHeightPx = LocalView.current.rootView.height
    val popupOnLeft = remember(entry.id, entry.isOutgoing) { !entry.isOutgoing }
    val edgeMarginPx = with(density) { 14.dp.roundToPx() }
    val topBarClearancePx = with(density) { 80.dp.roundToPx() }
    val bottomBarClearancePx = with(density) { 84.dp.roundToPx() }
    val safeDrawingInsets = WindowInsets.safeDrawing
    val topMarginPx = edgeMarginPx + safeDrawingInsets.getTop(density) + topBarClearancePx
    val bottomMarginPx = edgeMarginPx + safeDrawingInsets.getBottom(density) + bottomBarClearancePx
    val gapPx = with(density) { 12.dp.roundToPx() }
    val gapAbovePx = with(density) { 16.dp.roundToPx() }
    val maxMenuHeightDp = remember(
        configuration.screenHeightDp,
        rootViewHeightPx,
        density,
        topMarginPx,
        bottomMarginPx,
    ) {
        val windowHeightPx = if (rootViewHeightPx > 0) {
            rootViewHeightPx
        } else {
            with(density) { configuration.screenHeightDp.dp.roundToPx() }
        }
        val safeWindowDp = with(density) {
            (windowHeightPx - topMarginPx - bottomMarginPx).coerceAtLeast(0).toDp()
        }
        safeWindowDp.coerceAtLeast(140.dp)
    }
    val positionProvider = remember(popupOnLeft, anchorBounds, edgeMarginPx, topMarginPx, bottomMarginPx, gapPx, gapAbovePx) {
        MessageActionsPopupPositionProvider(
            preferLeft = popupOnLeft,
            anchorBounds = anchorBounds,
            edgeMarginPx = edgeMarginPx,
            topMarginPx = topMarginPx,
            bottomMarginPx = bottomMarginPx,
            gapPx = gapPx,
            gapAbovePx = gapAbovePx
        )
    }
    val popupEnterState = remember(entry.id) {
        MutableTransitionState(false).apply { targetState = true }
    }
    val callSummary = remember(entry.id, entry.outcome, entry.durationSeconds, entry.timestampMs) {
        val isMissed = !entry.isOutgoing &&
            (entry.outcome == CallOutcome.MISSED || entry.outcome == CallOutcome.NO_ANSWER)
        val label = when {
            isMissed -> "Missed call"
            entry.outcome == CallOutcome.DECLINED -> "Declined call"
            entry.outcome == CallOutcome.NO_ANSWER -> "No answer"
            entry.outcome == CallOutcome.CANCELLED -> "Cancelled call"
            entry.outcome == CallOutcome.COMPLETED && entry.durationSeconds > 0L -> {
                val m = entry.durationSeconds / 60L
                val s = entry.durationSeconds % 60L
                String.format(Locale.US, "Voice call · %d:%02d", m, s)
            }
            else -> "Voice call"
        }
        val time = SimpleDateFormat("hh:mm a", Locale.getDefault()).format(Date(entry.timestampMs))
        "$label ($time)"
    }

    Popup(
        popupPositionProvider = positionProvider,
        onDismissRequest = onDismiss,
        properties = PopupProperties(
            focusable = true,
            dismissOnBackPress = true,
            dismissOnClickOutside = true,
            clippingEnabled = false,
        )
    ) {
        AnimatedVisibility(
            visibleState = popupEnterState,
            enter = fadeIn(animationSpec = InChatMotion.effects(140)) +
                scaleIn(
                    initialScale = 0.94f,
                    animationSpec = InChatMotion.navigationSpring()
                ),
            label = "callLogActionPopup"
        ) {
            Surface(
                modifier = Modifier
                    .widthIn(min = 212.dp, max = 248.dp)
                    .heightIn(max = maxMenuHeightDp),
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = MaterialTheme.colorScheme.onSurface,
                tonalElevation = 0.dp,
                shadowElevation = 0.dp,
                border = BorderStroke(
                    width = 0.75.dp,
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)
                )
            ) {
                Column(
                    modifier = Modifier
                        .verticalScroll(rememberScrollState())
                        .padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = callSummary,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        if (canReply) {
                            QuickMessageActionTile(
                                icon = Icons.AutoMirrored.Outlined.Reply,
                                label = "Reply",
                                onClick = onReply,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        if (onCallBack != null) {
                            QuickMessageActionTile(
                                icon = Icons.Rounded.Call,
                                label = "Call back",
                                onClick = onCallBack,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                    if (onSelectMessages != null) {
                        MessageActionRow(
                            icon = Icons.Outlined.SelectAll,
                            title = "Select messages",
                            onClick = onSelectMessages
                        )
                    }
                    MessageActionRow(
                        icon = Icons.Outlined.DeleteOutline,
                        title = "Delete",
                        destructive = true,
                        onClick = onDelete
                    )
                }
            }
        }
    }
}

private class MessageActionsPopupPositionProvider(
    private val preferLeft: Boolean,
    private val anchorBounds: IntRect?,
    private val edgeMarginPx: Int,
    private val topMarginPx: Int = edgeMarginPx,
    private val bottomMarginPx: Int = edgeMarginPx,
    private val gapPx: Int,
    private val gapAbovePx: Int = gapPx,
    private val initialPlaceBelow: Boolean? = null,
) : PopupPositionProvider {
    private var lockedPlaceBelow: Boolean? = initialPlaceBelow
    private var lockedAnchorY: Int? = null

    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize
    ): IntOffset {
        val targetBounds = this.anchorBounds ?: anchorBounds
        val maxX = (windowSize.width - popupContentSize.width - edgeMarginPx)
            .coerceAtLeast(edgeMarginPx)
        val x = if (this.anchorBounds != null) {
            val rawX = if (preferLeft) {
                targetBounds.left
            } else {
                targetBounds.right - popupContentSize.width
            }
            rawX.coerceIn(edgeMarginPx, maxX)
        } else {
            if (preferLeft) edgeMarginPx else maxX
        }
        val maxY = (windowSize.height - popupContentSize.height - bottomMarginPx)
            .coerceAtLeast(topMarginPx)
        val y = if (this.anchorBounds != null) {
            val spaceBelow = (windowSize.height - bottomMarginPx) - (targetBounds.bottom + gapPx)
            val spaceAbove = (targetBounds.top - gapAbovePx) - topMarginPx
            // Lock vertical side on first placement so switching to Info or
            // Delete confirmation doesn't flip the popup to the bottom.
            val placeBelow = lockedPlaceBelow ?: when {
                spaceBelow >= popupContentSize.height -> true
                spaceAbove >= popupContentSize.height -> false
                else -> false
            }.also {
                if (popupContentSize.height > 0) {
                    lockedPlaceBelow = it
                }
            }

            if (placeBelow && spaceBelow >= popupContentSize.height) {
                (targetBounds.bottom + gapPx).coerceIn(topMarginPx, maxY)
            } else if (!placeBelow && spaceAbove >= popupContentSize.height) {
                (targetBounds.top - gapAbovePx - popupContentSize.height).coerceIn(topMarginPx, maxY)
            } else {
                // Tall or mid-screen bubble: allow controlled overlap so all
                // menu rows remain visible and the reaction bar stays near
                // the lower visible edge / user's thumb.
                val bottomLimit = (windowSize.height - bottomMarginPx).coerceAtLeast(topMarginPx)
                val minBottom = (topMarginPx + popupContentSize.height).coerceAtMost(bottomLimit)
                val preferredBottom = lockedAnchorY ?: targetBounds.bottom
                    .coerceIn(minBottom, bottomLimit)
                    .also {
                        if (popupContentSize.height > 0) {
                            lockedAnchorY = it
                        }
                    }
                (preferredBottom - popupContentSize.height).coerceIn(topMarginPx, maxY)
            }
        } else {
            (targetBounds.center.y - popupContentSize.height / 2)
                .coerceIn(topMarginPx, maxY)
        }
        return IntOffset(x, y)
    }
}

@Composable
private fun QuickMessageActionTile(
    icon: ImageVector,
    label: String,
    highlighted: Boolean = false,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val containerColor = if (highlighted) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f)
    }
    val contentColor = if (highlighted) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.onSecondaryContainer
    }
    Surface(
        modifier = modifier
            .height(50.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        color = containerColor,
        contentColor = contentColor
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 4.dp, vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                modifier = Modifier.size(18.dp),
                tint = contentColor
            )
            Spacer(Modifier.height(3.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun MessageActionRow(
    icon: ImageVector,
    title: String,
    destructive: Boolean = false,
    onClick: () -> Unit
) {
    val foreground = if (destructive) {
        MaterialTheme.colorScheme.error
    } else {
        MaterialTheme.colorScheme.primary
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .height(44.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        color = if (destructive) {
            MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        }
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 13.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = foreground
            )
            Spacer(Modifier.width(11.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall.copy(fontSize = 13.sp),
                fontWeight = FontWeight.Medium,
                color = if (destructive) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSurface
                }
            )
        }
    }
}


@Composable
private fun MessageInfoContent(
    message: Message,
    isOwnMessage: Boolean,
    deliveredTimestamp: Long,
    readTimestamp: Long,
    seenByCount: Int,
    reactorNames: Map<String, String> = emptyMap(),
    onBack: () -> Unit
) {
    val isDelivered =
        isOwnMessage &&
            deliveredTimestamp > 0L &&
            message.timestamp > 0L &&
            deliveredTimestamp >= message.timestamp

    val isSeen =
        isOwnMessage &&
            readTimestamp > 0L &&
            message.timestamp > 0L &&
            readTimestamp >= message.timestamp

    val infoPreviewText = if (message.text.isNotBlank()) {
        formatSharedLocationPreview(formatSharedProfilePreview(message.text))
    } else {
        val isViewOnce = message.attachment?.viewOnce == true
        when (message.attachment?.type?.trim()?.lowercase(Locale.ROOT)) {
            "photo" -> if (isViewOnce) "View once photo" else "Photo"
            "video" -> if (isViewOnce) "View once video" else "Video"
            "audio", "voice" -> "Voice message"
            "file", "document", "pdf" -> message.attachment?.fileName?.ifBlank { "Document" } ?: "Document"
            else -> "No text content"
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 2.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                modifier = Modifier
                    .size(30.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(onClick = onBack),
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back to actions",
                        modifier = Modifier.size(16.dp),
                        tint = MaterialTheme.colorScheme.onSurface
                    )
                }
            }

            Spacer(Modifier.width(8.dp))

            Text(
                text = "Message info",
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.titleSmall.copy(
                    fontFamily = GoogleSansFlex,
                    fontSize = 14.sp
                ),
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )

            Surface(
                shape = RoundedCornerShape(50),
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Lock,
                        contentDescription = null,
                        modifier = Modifier.size(11.dp),
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = "E2EE",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFamily = GoogleSansFlex,
                            fontSize = 10.sp
                        ),
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }

        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(
                width = 0.75.dp,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
            )
        ) {
            Text(
                text = infoPreviewText,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                style = MaterialTheme.typography.bodySmall.copy(
                    fontFamily = GoogleSansFlex,
                    fontSize = 12.5.sp,
                    lineHeight = 17.sp
                ),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis
            )
        }

        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 11.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(9.dp)
            ) {
                MessageInfoRow(
                    icon = Icons.Outlined.Schedule,
                    label = if (isOwnMessage) "Sent" else "Received",
                    value = formatMessageTime(message.timestamp)
                )

                if (isOwnMessage) {
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
                    )
                    MessageInfoRow(
                        icon = Icons.Outlined.DoneAll,
                        label = "Delivered",
                        value = if (isDelivered) {
                            formatMessageTime(deliveredTimestamp)
                        } else {
                            "Pending delivery"
                        },
                        highlighted = isDelivered
                    )

                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
                    )
                    MessageInfoRow(
                        icon = Icons.Outlined.Visibility,
                        label = "Read",
                        value = when {
                            !isSeen -> "Not read yet"
                            seenByCount > 1 -> "Read by $seenByCount · ${formatMessageTime(readTimestamp)}"
                            else -> formatMessageTime(readTimestamp)
                        },
                        highlighted = isSeen
                    )
                }

                if (message.edited) {
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
                    )
                    MessageInfoRow(
                        icon = Icons.Outlined.Edit,
                        label = "Edited",
                        value = "Yes"
                    )
                }
            }
        }

        if (message.reactions.isNotEmpty()) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    Text(
                        text = "Reactions",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    message.reactions.entries.forEach { (uid, emoji) ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = reactorNames[uid]?.takeIf { it.isNotBlank() } ?: "User",
                                modifier = Modifier.weight(1f),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = emoji,
                                fontSize = 16.sp,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MessageInfoRow(
    icon: ImageVector,
    label: String,
    value: String,
    highlighted: Boolean = false
) {
    val valueColor by animateColorAsState(
        targetValue = if (highlighted) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.onSurface
        },
        animationSpec = InChatMotion.effects(170),
        label = "messageInfoValueColor"
    )

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Surface(
            modifier = Modifier.size(32.dp),
            shape = RoundedCornerShape(11.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.62f)
        ) {
            androidx.compose.foundation.layout.Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = if (highlighted) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
            }
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .padding(start = 9.dp),
            verticalArrangement = Arrangement.spacedBy(1.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            AnimatedContent(
                targetState = value.ifBlank { "—" },
                transitionSpec = {
                    fadeIn(animationSpec = InChatMotion.effects(190)) togetherWith
                        fadeOut(animationSpec = InChatMotion.effects(140))
                },
                label = "messageInfoValue"
            ) { displayedValue ->
                Text(
                    text = displayedValue,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium,
                    color = valueColor,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                )
            }
        }
    }
}
