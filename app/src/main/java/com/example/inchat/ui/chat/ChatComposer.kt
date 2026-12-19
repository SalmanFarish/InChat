package com.example.inchat.ui.chat

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.content.MediaType
import androidx.compose.foundation.content.ReceiveContentListener
import androidx.compose.foundation.content.consume
import androidx.compose.foundation.content.contentReceiver
import androidx.compose.foundation.content.hasMediaType
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBarsIgnoringVisibility
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.inchat.data.model.Message
import com.example.inchat.data.repository.ChatRepository
import com.example.inchat.ui.theme.InChatMotion
import kotlinx.coroutines.delay
import kotlin.time.Duration.Companion.seconds

@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
fun ChatComposer(
    messageText: String,
    onMessageTextChange: (String) -> Unit,
    currentUserId: String,
    currentNickname: String,
    otherUserId: String,
    otherUserNickname: String,
    chatViewModel: ChatViewModel,
    blockState: BlockState,
    replyingTo: Message?,
    editingMessage: Message?,
    messagingBlocked: Boolean,
    chatReady: Boolean,
    onClearReply: () -> Unit,
    onClearEdit: () -> Unit,
    onActionMessage: (String) -> Unit,
    onMessageSent: () -> Unit,
    chatTheme: ChatTheme = ChatTheme.BITCHAT_GREEN,
) {

    val keyboardController =
        LocalSoftwareKeyboardController.current

    val focusRequester =
        remember {
            FocusRequester()
        }

    var sendingMessage by remember {
        mutableStateOf(false)
    }
    var savingEdit by remember {
        mutableStateOf(false)
    }
    val context = androidx.compose.ui.platform.LocalContext.current
    val sendWithEnter by ChatPreferencesStore.sendWithEnter.collectAsState()
    val voiceState = rememberVoiceRecorderState(
        onVoiceConfirmed = { audioFile ->
            chatViewModel.sendVoiceNote(
                context = context,
                audioFile = audioFile,
                currentUserId = currentUserId,
                senderNickname = currentNickname,
                otherUserId = otherUserId,
            ) { success, error ->
                if (success) {
                    onMessageSent()
                } else {
                    onActionMessage(error ?: "Could not send voice note.")
                }
            }
        },
        onError = onActionMessage,
    )

    var sendAttemptSequence by remember {
        mutableIntStateOf(0)
    }
    val latestSendAttemptSequence by rememberUpdatedState(sendAttemptSequence)
    val latestComposerText by rememberUpdatedState(messageText)

    val chatId = remember(currentUserId, otherUserId) {
        ChatRepository().getChatRoomId(currentUserId, otherUserId)
    }
    val allScheduled by ScheduledMessagesStore.items.collectAsState()
    val scheduledForChat = remember(allScheduled, currentUserId, chatId) {
        allScheduled.filter { it.ownerUid == currentUserId && it.chatId == chatId && !it.isGroup }
    }
    var showScheduleDialog by remember { mutableStateOf(false) }

    LaunchedEffect(currentUserId, chatId, scheduledForChat.size, chatReady, messagingBlocked) {
        while (scheduledForChat.isNotEmpty()) {
            if (chatReady && !messagingBlocked) {
                val due = ScheduledMessagesStore.popDueMessages(context, currentUserId, chatId)
                due.forEach { entry ->
                    chatViewModel.sendMessage(
                        text = entry.text,
                        currentUserId = currentUserId,
                        senderNickname = entry.senderNickname.ifBlank { currentNickname },
                        otherUserId = entry.otherUserId.ifBlank { otherUserId },
                        otherUserNickname = entry.otherUserNickname.ifBlank { otherUserNickname },
                        onQueued = { onMessageSent() },
                        onResult = { success, error ->
                            if (!success) {
                                onActionMessage(error ?: "Could not send scheduled message.")
                            }
                        },
                    )
                }
            }
            delay(10.seconds)
        }
    }

    if (showScheduleDialog) {
        ScheduleMessageBottomSheet(
            messagePreview = messageText.trim(),
            onDismiss = { showScheduleDialog = false },
            onSchedule = { scheduledText, scheduledAtMs ->
                showScheduleDialog = false
                if (scheduledText.isNotBlank()) {
                    ScheduledMessagesStore.schedule(
                        context = context,
                        ownerUid = currentUserId,
                        chatId = chatId,
                        isGroup = false,
                        otherUserId = otherUserId,
                        otherUserNickname = otherUserNickname,
                        senderNickname = currentNickname,
                        text = scheduledText,
                        scheduledAtMs = scheduledAtMs,
                    )
                    if (messageText.trim() == scheduledText) {
                        onMessageTextChange("")
                    }
                    onActionMessage("Message scheduled")
                }
            },
        )
    }

    val attachmentTrayState = rememberComposerAttachmentTrayState(
        onLocationPicked = { payload ->
            val encoded = encodeSharedLocationMessage(
                latitude = payload.latitude,
                longitude = payload.longitude,
                label = payload.label,
                accuracyMeters = payload.accuracyMeters,
                address = payload.address,
            )
            chatViewModel.sendMessage(
                text = encoded,
                currentUserId = currentUserId,
                senderNickname = currentNickname,
                otherUserId = otherUserId,
                otherUserNickname = otherUserNickname,
                onQueued = { onMessageSent() },
                onResult = { success, error ->
                    if (!success) {
                        onActionMessage(error ?: "Could not send location.")
                    }
                },
            )
        },
        onMediaPicked = { uri, viewOnce, previewCaption ->
            val composerCaption = messageText.trim()
            val caption = previewCaption.trim().ifBlank { composerCaption }
            chatViewModel.sendMediaFromUri(
                context = context,
                uri = uri,
                caption = caption,
                viewOnce = viewOnce,
                currentUserId = currentUserId,
                senderNickname = currentNickname,
                otherUserId = otherUserId,
            ) { success, error ->
                if (success) {
                    if (previewCaption.isBlank() && composerCaption.isNotEmpty()) {
                        onMessageTextChange("")
                    }
                    onMessageSent()
                } else {
                    onActionMessage(error ?: "Could not send media.")
                }
            }
        },
        onError = onActionMessage,
    )

    val receiveGifListener = remember(currentUserId, currentNickname, otherUserId, chatReady, messagingBlocked) {
        ReceiveContentListener { transferableContent ->
            if (!transferableContent.hasMediaType(MediaType.Image)) {
                return@ReceiveContentListener transferableContent
            }
            transferableContent.consume { item ->
                val uri = item.uri
                if (uri != null && chatReady && !messagingBlocked) {
                    chatViewModel.sendMediaFromUri(
                        context = context,
                        uri = uri,
                        caption = "",
                        viewOnce = false,
                        currentUserId = currentUserId,
                        senderNickname = currentNickname,
                        otherUserId = otherUserId,
                    ) { success, error ->
                        if (success) {
                            onMessageSent()
                        } else {
                            onActionMessage(error ?: "Could not send GIF.")
                        }
                    }
                    true
                } else {
                    false
                }
            }
        }
    }

    LaunchedEffect(editingMessage?.id) {
        if (editingMessage == null) {
            savingEdit = false
        } else if (voiceState.phase != VoiceRecorderPhase.IDLE) {
            voiceState.cancelOrDiscard()
        }
    }

    LaunchedEffect(messagingBlocked) {
        if (messagingBlocked && voiceState.phase != VoiceRecorderPhase.IDLE) {
            voiceState.cancelOrDiscard()
        }
    }

    /*
     * =========================================================
     * FOCUS REPLY / EDIT
     * =========================================================
     */
    LaunchedEffect(
        replyingTo?.id,
        editingMessage?.id
    ) {

        if (
            !messagingBlocked &&
            (
                    replyingTo != null ||
                            editingMessage != null
                    )
        ) {

            focusRequester
                .requestFocus()

            keyboardController
                ?.show()
        }
    }

    /*
     * =========================================================
     * BACK HANDLER
     * =========================================================
     */
    BackHandler(

        enabled =
            replyingTo != null ||
                    editingMessage != null ||
                    voiceState.phase != VoiceRecorderPhase.IDLE
    ) {

        if (voiceState.phase != VoiceRecorderPhase.IDLE) {
            voiceState.cancelOrDiscard()
        } else if (
            editingMessage != null
        ) {

            onClearEdit()

        } else {
            onClearReply()
        }

        keyboardController?.hide()
    }

    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .windowInsetsPadding(
                    WindowInsets.navigationBarsIgnoringVisibility
                        .only(WindowInsetsSides.Bottom)
                        .exclude(WindowInsets.ime)
                )
                .padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        val showTopBanner =
            (editingMessage != null && !messagingBlocked) ||
                (replyingTo != null && editingMessage == null && !messagingBlocked) ||
                messagingBlocked

        MaterialTheme(
            colorScheme = MaterialTheme.colorScheme.copy(
                primary = chatTheme.statusAccentColor,
                onPrimary = chatTheme.onStatusAccentColor,
                surfaceContainerHigh = chatTheme.chromeContainerColor,
                onSurface = chatTheme.chromeOnContainerColor,
                onSurfaceVariant = chatTheme.secondaryTextColor,
            )
        ) {
            AnimatedVisibility(
                visible = showTopBanner,
                enter =
                    fadeIn(animationSpec = InChatMotion.effects(160)) +
                        expandVertically(
                            animationSpec = InChatMotion.contentSpring()
                        ) +
                        slideInVertically(
                            animationSpec = InChatMotion.navigationSpring(),
                            initialOffsetY = { -it / 3 }
                        ),
                exit =
                    fadeOut(animationSpec = InChatMotion.effects(130)) +
                        shrinkVertically(
                            animationSpec = InChatMotion.contentSpring()
                        ) +
                        slideOutVertically(
                            animationSpec = InChatMotion.navigationSpring(),
                            targetOffsetY = { -it / 3 }
                        )
            ) {
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = chatTheme.chromeContainerColor,
                    contentColor = chatTheme.chromeOnContainerColor,
                    tonalElevation = 0.dp,
                    shadowElevation = 3.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp),
                ) {
                    Column {
                        if (editingMessage != null && !messagingBlocked) {
                            EditComposerPreview(
                                message = editingMessage,
                                onCancel = onClearEdit
                            )
                        } else if (replyingTo != null && !messagingBlocked) {
                            ReplyComposerPreview(
                                message = replyingTo,
                                currentUserId = currentUserId,
                                onCancel = onClearReply
                            )
                        }

                        if (messagingBlocked) {
                            Text(
                                text = getBlockedMessage(blockState, otherUserNickname),
                                modifier = Modifier.padding(
                                    start = 16.dp,
                                    top = 8.dp,
                                    end = 16.dp,
                                    bottom = 8.dp
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            }

            /*
             * =================================================
             * MESSAGE INPUT / INLINE VOICE RECORDER
             * =================================================
             */
            if (messagingBlocked) {
                // Blocked notice is already shown in the top banner above.
            } else {
                val showInlineVoiceBar =
                    editingMessage == null &&
                        (voiceState.phase == VoiceRecorderPhase.PREVIEW ||
                            (voiceState.phase == VoiceRecorderPhase.RECORDING && voiceState.isLocked))
                val showHoldVoicePill =
                    editingMessage == null &&
                        voiceState.phase == VoiceRecorderPhase.RECORDING &&
                        !voiceState.isLocked
                val showMediaControls =
                    editingMessage == null &&
                        messageText.isBlank() &&
                        voiceState.phase == VoiceRecorderPhase.IDLE
                val innerFieldColor = if (chatTheme.isDarkActive()) {
                    chatTheme.backgroundColor.copy(alpha = 0.85f)
                } else {
                    Color.White.copy(alpha = 0.92f)
                }
                val sendEnabled =
                    chatReady &&
                        !sendingMessage &&
                        !savingEdit &&
                        messageText.isNotBlank()

                val handleSendText: () -> Unit = {
                    val text = messageText.trim()
                    if (text.isNotBlank()) {
                        if (editingMessage != null) {
                            if (!savingEdit) {
                                savingEdit = true
                                chatViewModel.editMessage(
                                    messageId = editingMessage.id,
                                    newText = text,
                                    currentUserId = currentUserId,
                                ) { success, error ->
                                    savingEdit = false
                                    if (success) {
                                        onClearEdit()
                                        keyboardController?.hide()
                                    } else {
                                        onActionMessage(error ?: "Could not edit message")
                                    }
                                }
                            }
                        } else {
                            sendingMessage = true
                            sendAttemptSequence += 1
                            val thisSendAttempt = sendAttemptSequence

                            chatViewModel.sendMessage(
                                text = text,
                                currentUserId = currentUserId,
                                senderNickname = currentNickname,
                                otherUserId = otherUserId,
                                otherUserNickname = otherUserNickname,
                                onQueued = {
                                    sendingMessage = false
                                    onMessageSent()
                                },
                                onResult = { success, error ->
                                    sendingMessage = false
                                    if (!success) {
                                        if (
                                            thisSendAttempt == latestSendAttemptSequence &&
                                            latestComposerText.isBlank()
                                        ) {
                                            onMessageTextChange(text)
                                        }
                                        onActionMessage(error ?: "Message could not be sent.")
                                    } else if (!error.isNullOrBlank()) {
                                        onActionMessage(error)
                                    }
                                },
                            )
                        }
                    }
                }

                val composerRowAlpha by animateFloatAsState(
                    targetValue = if (showInlineVoiceBar) 0f else 1f,
                    animationSpec = tween(160),
                    label = "composerRowAlpha",
                )
                val inputPillAlpha by animateFloatAsState(
                    targetValue = if (showHoldVoicePill) 0f else 1f,
                    animationSpec = tween(140),
                    label = "inputPillAlpha",
                )

                Box(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .graphicsLayer { alpha = composerRowAlpha },
                        verticalAlignment = Alignment.Bottom,
                    ) {
                        Box(modifier = Modifier.weight(1f)) {
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 52.dp)
                                    .graphicsLayer { alpha = inputPillAlpha },
                                shape = RoundedCornerShape(26.dp),
                                color = chatTheme.chromeContainerColor,
                                tonalElevation = 0.dp,
                                shadowElevation = 0.dp,
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(5.dp),
                                    verticalAlignment = Alignment.Bottom,
                                ) {
                                    ComposerLeftPlusMenuButton(
                                        visible = showMediaControls,
                                        enabled = chatReady && !sendingMessage,
                                        voiceState = voiceState,
                                        trayState = attachmentTrayState,
                                        iconTint = chatTheme.chromeOnContainerColor,
                                        onBeforeOpenMenu = { keyboardController?.hide() },
                                    )

                                    Surface(
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 42.dp),
                                        shape = RoundedCornerShape(21.dp),
                                        color = innerFieldColor,
                                        tonalElevation = 0.dp,
                                        shadowElevation = 0.dp,
                                    ) {
                                        BasicTextField(
                                            value = messageText,
                                            onValueChange = { updatedText ->
                                                if (voiceState.phase == VoiceRecorderPhase.IDLE) {
                                                    onMessageTextChange(updatedText)
                                                }
                                            },
                                            enabled = !savingEdit,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .contentReceiver(receiveGifListener)
                                                .focusRequester(focusRequester)
                                                .padding(
                                                    horizontal = 16.dp,
                                                    vertical = 10.dp,
                                                ),
                                            textStyle = MaterialTheme.typography.bodyLarge.copy(
                                                color = chatTheme.incomingTextColor,
                                            ),
                                            cursorBrush = SolidColor(chatTheme.statusAccentColor),
                                            keyboardOptions = KeyboardOptions(
                                                capitalization = KeyboardCapitalization.Sentences,
                                                keyboardType = KeyboardType.Text,
                                                imeAction = if (sendWithEnter) ImeAction.Send else ImeAction.Default,
                                            ),
                                            keyboardActions = KeyboardActions(
                                                onSend = {
                                                    if (sendWithEnter && sendEnabled) {
                                                        handleSendText()
                                                    }
                                                },
                                            ),
                                            singleLine = false,
                                            maxLines = 5,
                                            decorationBox = { innerTextField ->
                                                if (messageText.isBlank()) {
                                                    Text(
                                                        text = if (editingMessage != null) {
                                                            "Edit your message..."
                                                        } else {
                                                            "Message"
                                                        },
                                                        style = MaterialTheme.typography.bodyLarge,
                                                        color = chatTheme.secondaryTextColor.copy(alpha = 0.72f),
                                                    )
                                                }
                                                innerTextField()
                                            },
                                        )
                                    }

                                    MediaComposerControls(
                                        visible = showMediaControls,
                                        enabled = chatReady && !sendingMessage,
                                        voiceState = voiceState,
                                        trayState = attachmentTrayState,
                                    )
                                }
                            }

                            androidx.compose.animation.AnimatedVisibility(
                                visible = showHoldVoicePill,
                                enter = fadeIn(animationSpec = tween(140)),
                                exit = fadeOut(animationSpec = tween(120)),
                                modifier = Modifier.matchParentSize(),
                            ) {
                                Surface(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable(
                                            interactionSource = remember { MutableInteractionSource() },
                                            indication = null,
                                            onClick = {},
                                        ),
                                    shape = RoundedCornerShape(26.dp),
                                    color = chatTheme.chromeContainerColor,
                                    tonalElevation = 0.dp,
                                    shadowElevation = 0.dp,
                                ) {
                                    VoiceRecordingHoldPill(state = voiceState)
                                }
                            }
                        }

                        Spacer(modifier = Modifier.width(8.dp))

                        ComposerMicOrSendButton(
                            hasText = messageText.isNotBlank(),
                            canSendText = sendEnabled,
                            canRecordVoice = chatReady && !sendingMessage,
                            isEditing = editingMessage != null,
                            voiceState = voiceState,
                            onSendText = handleSendText,
                            onPermissionDenied = onActionMessage,
                            onLongClickSend = if (editingMessage == null && sendEnabled) {
                                { showScheduleDialog = true }
                            } else {
                                null
                            },
                        )
                    }

                    androidx.compose.animation.AnimatedVisibility(
                        visible = showInlineVoiceBar,
                        enter = fadeIn(animationSpec = tween(160)),
                        exit = fadeOut(animationSpec = tween(120)),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                    onClick = {},
                                ),
                        ) {
                            VoiceNoteInlineBar(state = voiceState)
                        }
                    }
                }
            }
            }
    }
}


/**
 * Compact send control: a soft accent disc with an upward arrow
 * and a restrained press animation. The same control is shared by private and group chats.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun ComposerSendButton(
    enabled: Boolean,
    isEditing: Boolean,
    onClick: () -> Unit
) {
    FilledIconButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.size(44.dp),
        shapes = IconButtonDefaults.shapes(),
        colors = IconButtonDefaults.filledIconButtonColors(
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
            disabledContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f),
            disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        ),
    ) {
        Icon(
            imageVector = if (isEditing) {
                Icons.Default.Check
            } else {
                Icons.Filled.ArrowUpward
            },
            contentDescription = if (isEditing) {
                "Save edited message"
            } else {
                "Send message"
            },
            modifier = Modifier.size(20.dp),
        )
    }
}
