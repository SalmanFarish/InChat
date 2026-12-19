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
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.inchat.data.model.Message
import com.example.inchat.data.model.User
import com.example.inchat.ui.profile.InChatProfileAvatar
import com.example.inchat.ui.theme.InChatMotion
import kotlinx.coroutines.delay
import kotlin.time.Duration.Companion.seconds

private val TRAILING_MENTION_REGEX = Regex("(?:^|\\s)@([A-Za-z0-9_.-]{0,32})$")

@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
fun GroupChatComposer(
    messageText: String,
    onMessageTextChange: (String) -> Unit,
    currentUserId: String,
    currentNickname: String,
    groupId: String = "",
    groupViewModel: GroupChatViewModel,
    mentionCandidates: List<User> = emptyList(),
    replyingTo: Message?,
    editingMessage: Message?,
    onClearReply: () -> Unit,
    onClearEdit: () -> Unit,
    onActionMessage: (String) -> Unit,
    onMessageSent: () -> Unit,
    chatTheme: ChatTheme = ChatTheme.OCEAN_BLUE,
) {

    val keyboardController =
        LocalSoftwareKeyboardController.current
    val focusRequester = remember { FocusRequester() }
    var savingEdit by remember { mutableStateOf(false) }
    var sendingMessage by remember { mutableStateOf(false) }
    val context = androidx.compose.ui.platform.LocalContext.current
    val voiceState = rememberVoiceRecorderState(
        onVoiceConfirmed = { audioFile ->
            groupViewModel.sendVoiceNote(
                context = context,
                audioFile = audioFile,
                currentUserId = currentUserId,
                senderNickname = currentNickname,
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

    LaunchedEffect(editingMessage?.id) {
        if (editingMessage == null) {
            savingEdit = false
        } else if (voiceState.phase != VoiceRecorderPhase.IDLE) {
            voiceState.cancelOrDiscard()
        }
    }

    LaunchedEffect(replyingTo?.id, editingMessage?.id) {
        if (replyingTo != null || editingMessage != null) {
            focusRequester.requestFocus()
            keyboardController?.show()
        }
    }

    val allScheduled by ScheduledMessagesStore.items.collectAsState()
    val scheduledForGroup = remember(allScheduled, currentUserId, groupId) {
        if (groupId.isBlank()) {
            emptyList()
        } else {
            allScheduled.filter { it.ownerUid == currentUserId && it.chatId == groupId && it.isGroup }
        }
    }
    var showScheduleDialog by remember { mutableStateOf(false) }

    LaunchedEffect(currentUserId, groupId, scheduledForGroup.size) {
        while (groupId.isNotBlank() && scheduledForGroup.isNotEmpty()) {
            val due = ScheduledMessagesStore.popDueMessages(context, currentUserId, groupId)
            due.forEach { entry ->
                groupViewModel.sendMessage(
                    text = entry.text,
                    currentUserId = currentUserId,
                    senderNickname = entry.senderNickname.ifBlank { currentNickname },
                    onQueued = { onMessageSent() },
                ) { success, error ->
                    if (!success) {
                        onActionMessage(error ?: "Could not send scheduled message.")
                    }
                }
            }
            delay(10.seconds)
        }
    }

    if (showScheduleDialog && groupId.isNotBlank()) {
        ScheduleMessageBottomSheet(
            messagePreview = messageText.trim(),
            onDismiss = { showScheduleDialog = false },
            onSchedule = { scheduledText, scheduledAtMs ->
                showScheduleDialog = false
                if (scheduledText.isNotBlank()) {
                    ScheduledMessagesStore.schedule(
                        context = context,
                        ownerUid = currentUserId,
                        chatId = groupId,
                        isGroup = true,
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
            groupViewModel.sendMessage(
                text = encoded,
                currentUserId = currentUserId,
                senderNickname = currentNickname,
                onQueued = { onMessageSent() },
            ) { success, error ->
                if (!success) {
                    onActionMessage(error ?: "Could not send location.")
                }
            }
        },
        onMediaPicked = { uri, viewOnce, previewCaption ->
            val composerCaption = messageText.trim()
            val caption = previewCaption.trim().ifBlank { composerCaption }
            groupViewModel.sendMediaFromUri(
                context = context,
                uri = uri,
                caption = caption,
                viewOnce = viewOnce,
                currentUserId = currentUserId,
                senderNickname = currentNickname,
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

    val receiveGifListener = remember(currentUserId, currentNickname, groupId) {
        ReceiveContentListener { transferableContent ->
            if (!transferableContent.hasMediaType(MediaType.Image)) {
                return@ReceiveContentListener transferableContent
            }
            transferableContent.consume { item ->
                val uri = item.uri
                if (uri != null) {
                    groupViewModel.sendMediaFromUri(
                        context = context,
                        uri = uri,
                        caption = "",
                        viewOnce = false,
                        currentUserId = currentUserId,
                        senderNickname = currentNickname,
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

    BackHandler(
        enabled = replyingTo != null ||
            editingMessage != null ||
            voiceState.phase != VoiceRecorderPhase.IDLE
    ) {
        when {
            voiceState.phase != VoiceRecorderPhase.IDLE -> voiceState.cancelOrDiscard()
            editingMessage != null -> onClearEdit()
            else -> onClearReply()
        }
        keyboardController?.hide()
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .windowInsetsPadding(
                WindowInsets.navigationBarsIgnoringVisibility
                    .only(WindowInsetsSides.Bottom)
                    .exclude(WindowInsets.ime)
            )
            .padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        val mentionMatch = remember(messageText, editingMessage, voiceState.phase) {
            if (editingMessage == null && voiceState.phase == VoiceRecorderPhase.IDLE) {
                TRAILING_MENTION_REGEX.find(messageText)
            } else {
                null
            }
        }
        val mentionQuery = mentionMatch?.groupValues?.getOrNull(1).orEmpty()
        val matchingMentions = remember(mentionMatch, mentionQuery, mentionCandidates) {
            if (mentionMatch == null) {
                emptyList()
            } else {
                mentionCandidates
                    .asSequence()
                    .filter { it.username.isNotBlank() }
                    .filter { user ->
                        mentionQuery.isBlank() ||
                            user.username.contains(mentionQuery, ignoreCase = true) ||
                            user.displayName.contains(mentionQuery, ignoreCase = true)
                    }
                    .sortedWith(
                        compareByDescending<User> {
                            it.username.startsWith(mentionQuery, ignoreCase = true)
                        }.thenBy { it.username.lowercase() }
                    )
                    .take(6)
                    .toList()
            }
        }

        AnimatedVisibility(
            visible = matchingMentions.isNotEmpty(),
            enter = fadeIn(animationSpec = InChatMotion.effects(140)) +
                expandVertically(animationSpec = InChatMotion.contentSpring()),
            exit = fadeOut(animationSpec = InChatMotion.effects(110)) +
                shrinkVertically(animationSpec = InChatMotion.contentSpring()),
        ) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                tonalElevation = 0.dp,
                shadowElevation = 4.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 6.dp)
                    .border(
                        width = 1.dp,
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f),
                        shape = RoundedCornerShape(20.dp),
                    ),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 220.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    matchingMentions.forEachIndexed { index, candidate ->
                        val title = candidate.displayName.trim().ifBlank { candidate.username }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    val atIndex = messageText.lastIndexOf('@')
                                    if (atIndex >= 0) {
                                        val updated = messageText.substring(0, atIndex) +
                                            "@${candidate.username} "
                                        onMessageTextChange(updated)
                                        groupViewModel.onTypingChanged(
                                            currentUserId = currentUserId,
                                            isTyping = true,
                                        )
                                        focusRequester.requestFocus()
                                    }
                                }
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            InChatProfileAvatar(
                                profilePhotoUrl = candidate.profilePhotoData.ifBlank {
                                    candidate.profilePhotoUrl
                                },
                                modifier = Modifier.size(34.dp),
                                iconSize = 18.dp,
                                contentDescription = null,
                            )
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = title,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "@${candidate.username}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        if (index < matchingMentions.lastIndex) {
                            HorizontalDivider(
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                            )
                        }
                    }
                }
            }
        }

        val showTopBanner =
            editingMessage != null || (replyingTo != null && editingMessage == null)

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
                enter = fadeIn(animationSpec = InChatMotion.effects(160)) +
                    expandVertically(animationSpec = InChatMotion.contentSpring()) +
                    slideInVertically(
                        animationSpec = InChatMotion.navigationSpring(),
                        initialOffsetY = { -it / 3 }
                    ),
                exit = fadeOut(animationSpec = InChatMotion.effects(130)) +
                    shrinkVertically(animationSpec = InChatMotion.contentSpring()) +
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
                        if (editingMessage != null) {
                            EditComposerPreview(
                                message = editingMessage,
                                onCancel = onClearEdit
                            )
                        } else if (replyingTo != null) {
                            ReplyComposerPreview(
                                message = replyingTo,
                                currentUserId = currentUserId,
                                onCancel = onClearReply
                            )
                        }
                    }
                }
            }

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
            val sendEnabled = messageText.isNotBlank() && !savingEdit && !sendingMessage
            val sendWithEnter by ChatPreferencesStore.sendWithEnter.collectAsState()
            val handleSendText: () -> Unit = {
                val text = messageText.trim()
                if (text.isNotBlank()) {
                    val editing = editingMessage
                    if (editing != null) {
                        if (!savingEdit) {
                            savingEdit = true
                            groupViewModel.editMessage(
                                messageId = editing.id,
                                newText = text,
                                currentUserId = currentUserId
                            ) { success, error ->
                                savingEdit = false
                                if (success) {
                                    onClearEdit()
                                    keyboardController?.hide()
                                } else {
                                    onActionMessage(
                                        error ?: "Could not edit message."
                                    )
                                }
                            }
                        }
                    } else {
                        sendingMessage = true
                        groupViewModel.onTypingChanged(
                            currentUserId = currentUserId,
                            isTyping = false,
                        )
                        groupViewModel.sendMessage(
                            text = text,
                            currentUserId = currentUserId,
                            senderNickname = currentNickname,
                            onQueued = {
                                sendingMessage = false
                                onMessageSent()
                            }
                        ) { success, error ->
                            if (!success) {
                                sendingMessage = false
                                onActionMessage(
                                    error ?: "Could not save message on this device."
                                )
                            } else if (!error.isNullOrBlank()) {
                                onActionMessage(error)
                            }
                        }
                    }
                }
            }

            val composerRowAlpha by animateFloatAsState(
                targetValue = if (showInlineVoiceBar) 0f else 1f,
                animationSpec = tween(160),
                label = "groupComposerRowAlpha",
            )
            val inputPillAlpha by animateFloatAsState(
                targetValue = if (showHoldVoicePill) 0f else 1f,
                animationSpec = tween(140),
                label = "groupInputPillAlpha",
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
                                    enabled = !sendingMessage,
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
                                                if (editingMessage == null) {
                                                    groupViewModel.onTypingChanged(
                                                        currentUserId = currentUserId,
                                                        isTyping = updatedText.isNotBlank(),
                                                    )
                                                }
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
                                            imeAction = if (sendWithEnter) ImeAction.Send else ImeAction.Default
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
                                        }
                                    )
                                }

                                MediaComposerControls(
                                    visible = showMediaControls,
                                    enabled = !sendingMessage,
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
                        canRecordVoice = !sendingMessage,
                        isEditing = editingMessage != null,
                        voiceState = voiceState,
                        onSendText = handleSendText,
                        onPermissionDenied = onActionMessage,
                        onLongClickSend = if (editingMessage == null && sendEnabled && groupId.isNotBlank()) {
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