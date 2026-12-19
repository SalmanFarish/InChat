package com.example.inchat.ui.chat

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.core.content.ContextCompat
import com.example.inchat.calls.InChatCallCoordinator
import com.example.inchat.crypto.EncryptedMediaEnvelope
import com.example.inchat.data.model.Message
import com.example.inchat.data.repository.ChatRepository
import com.example.inchat.data.repository.UserRepository
import com.example.inchat.ui.components.InChatActionDialog
import com.example.inchat.ui.components.InChatExpressiveBackButton
import com.example.inchat.ui.components.InChatSnackbarHost
import com.example.inchat.ui.components.showInChatFeedback
import com.example.inchat.ui.profile.InChatProfileAvatar
import com.example.inchat.ui.profile.ProfilePhotoCache
import com.example.inchat.ui.profile.ProfilePhotoViewerDialog
import com.example.inchat.ui.theme.GoogleSansFlex
import com.example.inchat.ui.theme.InChatMotion
import kotlinx.coroutines.launch
import java.io.File

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ChatInfoScreen(
    currentUserId: String,
    otherUserId: String,
    otherUserNickname: String,
    chatViewModel: ChatViewModel,
    onBackClick: () -> Unit,
    currentNickname: String = "",
    onViewMoreMediaClick: (initialTab: Int) -> Unit = {},
    onJumpToMessage: (String) -> Unit = {},
) {
    val userRepository = remember { UserRepository() }
    val otherUser by remember(otherUserId, userRepository) {
        userRepository.observeUser(otherUserId)
    }.collectAsState(initial = userRepository.getCachedUser(otherUserId))

    var diskCachedPhoto by remember(otherUserId) {
        mutableStateOf(userRepository.getCachedPhotoForUser(otherUserId))
    }
    LaunchedEffect(otherUserId) {
        if (otherUserId.isNotBlank() && diskCachedPhoto.isBlank()) {
            diskCachedPhoto = ProfilePhotoCache.getCachedPhotoStringAsync(otherUserId).orEmpty()
        }
    }

    val otherUserProfilePhoto = otherUser
        ?.profilePhotoData
        ?.ifBlank { otherUser?.profilePhotoUrl.orEmpty() }
        ?.ifBlank { diskCachedPhoto }
        ?: diskCachedPhoto
    val otherUsername = otherUser?.username?.trim()?.removePrefix("@").orEmpty()
    val resolvedOtherDisplayName = otherUser
        ?.displayName
        ?.trim()
        ?.takeIf(String::isNotBlank)
        ?: otherUsername.ifBlank { otherUserNickname.trim().removePrefix("@") }.ifBlank { "InChat user" }

    val blockState by chatViewModel.blockState.collectAsState()
    val otherUserPresence by chatViewModel.otherUserPresence.collectAsState()
    val messages by chatViewModel.messages.collectAsState()

    val context = LocalContext.current
    val chatId = remember(currentUserId, otherUserId) {
        ChatRepository().getChatRoomId(currentUserId, otherUserId)
    }
    LaunchedEffect(currentUserId, chatId) {
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            DisappearingMessagesStore.getTimer(context, currentUserId, chatId)
            ChatLockStore.loadForUser(context, currentUserId)
            ChatMuteStore.loadForUser(context, currentUserId)
            StarredMessagesStore.loadForChat(context, currentUserId, chatId)
        }
    }
    val mutedUntilByChatKey by ChatMuteStore.mutedUntilByChatKey.collectAsState()
    val mutedUntilMs = mutedUntilByChatKey[ChatMuteStore.chatKey(currentUserId, chatId)]
    val isChatMuted = ChatMuteStore.isMutedValue(mutedUntilMs)
    val disappearingTimers by DisappearingMessagesStore.timersByChatKey.collectAsState()
    val disappearingEnabledAtMap by DisappearingMessagesStore.enabledAtByChatKey.collectAsState()
    val disappearingKey = DisappearingMessagesStore.chatKey(currentUserId, chatId)
    val currentDisappearingTimer = disappearingTimers[disappearingKey] ?: DisappearingTimer.OFF
    val currentDisappearingEnabledAt = disappearingEnabledAtMap[disappearingKey] ?: 0L
    val lockedChatIdsByUid by ChatLockStore.lockedChatIdsByUid.collectAsState()
    val unlockedInSessionByUid by ChatLockStore.unlockedInSessionByUid.collectAsState()
    val isChatLocked = chatId in (lockedChatIdsByUid[currentUserId] ?: emptySet())
    val isSessionUnlocked = chatId in (unlockedInSessionByUid[currentUserId] ?: emptySet())
    var lockErrorMessage by remember(chatId) { mutableStateOf<String?>(null) }

    if (isChatLocked && !isSessionUnlocked) {
        BackHandler(onBack = onBackClick)
        LaunchedEffect(chatId, currentUserId) {
            lockErrorMessage = null
            ChatLockStore.authenticateChatLock(
                context = context,
                title = "Unlock $resolvedOtherDisplayName",
                subtitle = "Confirm your fingerprint or device PIN to view chat info",
                onSuccess = {
                    lockErrorMessage = null
                    ChatLockStore.markSessionUnlocked(currentUserId, chatId)
                },
                onError = { err -> lockErrorMessage = err },
            )
        }
        ChatLockGateScreen(
            title = resolvedOtherDisplayName.ifBlank { "Chat" },
            errorMessage = lockErrorMessage,
            onUnlockClick = {
                lockErrorMessage = null
                ChatLockStore.authenticateChatLock(
                    context = context,
                    title = "Unlock $resolvedOtherDisplayName",
                    subtitle = "Confirm your fingerprint or device PIN to view chat info",
                    onSuccess = {
                        lockErrorMessage = null
                        ChatLockStore.markSessionUnlocked(currentUserId, chatId)
                    },
                    onError = { err -> lockErrorMessage = err },
                )
            },
            onBackClick = onBackClick,
        )
        return
    }
    val starredByChatKey by StarredMessagesStore.starredByChatKey.collectAsState()
    val rawStarredEntries =
        starredByChatKey[StarredMessagesStore.chatKey(currentUserId, chatId)].orEmpty()
    val starredEntries = remember(rawStarredEntries, currentDisappearingTimer, currentDisappearingEnabledAt) {
        rawStarredEntries.filterNot {
            DisappearingMessagesStore.isTimestampExpired(
                timestampMs = it.timestamp,
                timer = currentDisappearingTimer,
                enabledAtMs = currentDisappearingEnabledAt,
            )
        }
    }

    val activeMessages = remember(messages, currentDisappearingTimer, currentDisappearingEnabledAt) {
        DisappearingMessagesStore.filterMessages(messages, currentDisappearingTimer, currentDisappearingEnabledAt)
    }
    val sharedMediaItems = remember(activeMessages) { extractSharedMediaItems(activeMessages) }
    val sharedLinkItems = remember(activeMessages) { extractSharedLinkItems(activeMessages) }
    val previewMediaItems = remember(sharedMediaItems) { sharedMediaItems.take(6) }
    val previewMediaRows = remember(previewMediaItems) { previewMediaItems.chunked(3) }
    val previewLinkItems = remember(sharedLinkItems) { sharedLinkItems.take(4) }
    var selectedSharedTab by remember { mutableIntStateOf(0) }
    var mediaViewerItem by remember { mutableStateOf<Pair<EncryptedMediaEnvelope, File>?>(null) }

    LaunchedEffect(currentUserId, otherUserId) {
        chatViewModel.startListening(
            currentUserId = currentUserId,
            otherUserId = otherUserId
        )
    }

    var showBlockDialog by remember { mutableStateOf(false) }
    var showDisappearingDialog by remember { mutableStateOf(false) }
    var showMuteDialog by remember { mutableStateOf(false) }
    var showStarredDialog by remember { mutableStateOf(false) }
    var showShareProfileDialog by remember { mutableStateOf(false) }
    var showPhotoViewer by remember { mutableStateOf(false) }
    val backdropBlur by animateDpAsState(
        targetValue = if (showPhotoViewer) 22.dp else 0.dp,
        animationSpec = InChatMotion.effects(200),
        label = "chat_info_photo_backdrop_blur",
    )
    val snackbarHostState = remember { SnackbarHostState() }
    val snackbarScope = rememberCoroutineScope()

    fun showActionSnackbar(message: String) {
        snackbarScope.launch {
            snackbarHostState.showInChatFeedback(message)
        }
    }

    val currentUserCached = remember(currentUserId) { userRepository.getCachedUser(currentUserId) }
    val resolvedCurrentName = currentNickname.ifBlank {
        currentUserCached?.displayName?.trim()?.ifBlank { currentUserCached.username }.orEmpty()
    }
    val resolvedCurrentPhoto = currentUserCached
        ?.profilePhotoData
        ?.ifBlank { currentUserCached.profilePhotoUrl }
        .orEmpty()

    fun launchVoiceCall() {
        InChatCallCoordinator.startOutgoingCall(
            context = context,
            callerUid = currentUserId,
            callerName = resolvedCurrentName,
            callerPhotoUrl = resolvedCurrentPhoto,
            calleeUid = otherUserId,
            calleeName = resolvedOtherDisplayName,
            calleePhotoUrl = otherUserProfilePhoto,
        )
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            launchVoiceCall()
        } else {
            showActionSnackbar("Microphone permission is needed for calls")
        }
    }

    if (showShareProfileDialog) {
        val shareUsername = otherUsername.ifBlank { otherUserNickname }
        val profileMessage = remember(otherUserId, shareUsername, resolvedOtherDisplayName) {
            Message(
                id = "profile_share_$otherUserId",
                senderId = currentUserId,
                senderNickname = resolvedCurrentName.ifBlank { shareUsername },
                text = encodeSharedProfileMessage(
                    uid = otherUserId,
                    username = shareUsername,
                    displayName = resolvedOtherDisplayName,
                ),
                timestamp = System.currentTimeMillis(),
            )
        }
        ForwardMessageDialog(
            message = profileMessage,
            currentUserId = currentUserId,
            currentNickname = resolvedCurrentName.ifBlank { shareUsername },
            excludedChatId = chatId,
            onDismiss = { showShareProfileDialog = false },
            onForwarded = { targetName ->
                showShareProfileDialog = false
                showActionSnackbar("Shared to $targetName")
            },
            onError = { err ->
                showActionSnackbar(err)
            },
        )
    }

    if (showStarredDialog) {
        StarredMessagesDialog(
            entries = starredEntries,
            currentUserId = currentUserId,
            fallbackOtherName = resolvedOtherDisplayName,
            onJumpToMessage = { messageId ->
                showStarredDialog = false
                onJumpToMessage(messageId)
            },
            onUnstar = { messageId ->
                StarredMessagesStore.removeStar(context, currentUserId, chatId, messageId)
            },
            onDismiss = { showStarredDialog = false }
        )
    }

    if (showDisappearingDialog) {
        DisappearingMessagesCardDialog(
            currentTimer = currentDisappearingTimer,
            onSelectTimer = { option ->
                DisappearingMessagesStore.setTimer(
                    context = context,
                    ownerUid = currentUserId,
                    chatId = chatId,
                    timer = option,
                    recordLocalEvent = false,
                )
                chatViewModel.sendDisappearingTimerUpdate(
                    timer = option,
                    currentUserId = currentUserId,
                    senderNickname = resolvedCurrentName.ifBlank { currentNickname },
                    otherUserId = otherUserId,
                )
                showDisappearingDialog = false
                showActionSnackbar(
                    if (option == DisappearingTimer.OFF) {
                        "Disappearing messages turned off"
                    } else {
                        "Disappearing messages set to ${option.label} · Applies to new messages"
                    }
                )
            },
            onDismiss = { showDisappearingDialog = false },
        )
    }

    if (showMuteDialog) {
        MuteDurationDialog(
            onSelectDuration = { duration ->
                ChatMuteStore.mute(context, currentUserId, chatId, duration)
                showMuteDialog = false
                showActionSnackbar("Muted (${duration.label})")
            },
            onDismiss = { showMuteDialog = false },
        )
    }

    if (showBlockDialog) {
        InChatActionDialog(
            title = when (blockState) {
                BlockState.NONE -> "Block $resolvedOtherDisplayName?"
                BlockState.I_BLOCKED_THEM -> "Unblock $resolvedOtherDisplayName?"
                BlockState.THEY_BLOCKED_ME -> "You can't unblock this user"
            },
            description = when (blockState) {
                BlockState.NONE ->
                    "They won't be able to message you, and you won't receive their chat activity."
                BlockState.I_BLOCKED_THEM ->
                    "This will allow messages from this person again."
                BlockState.THEY_BLOCKED_ME ->
                    "This person has blocked you. Only they can change that."
            },
            titleIcon = Icons.Outlined.Block,
            confirmLabel = when (blockState) {
                BlockState.NONE -> "Block"
                BlockState.I_BLOCKED_THEM -> "Unblock"
                BlockState.THEY_BLOCKED_ME -> "OK"
            },
            confirmIcon = Icons.Outlined.Block,
            confirmDestructive = blockState == BlockState.NONE,
            showCancel = blockState != BlockState.THEY_BLOCKED_ME,
            onConfirm = {
                when (blockState) {
                    BlockState.NONE -> chatViewModel.blockUser(
                        currentUserId = currentUserId,
                        otherUserId = otherUserId,
                        otherUsername = otherUserNickname
                    ) { success, error ->
                        showActionSnackbar(
                            if (success) {
                                "User blocked"
                            } else {
                                error ?: "We could not block this person. Please try again."
                            }
                        )
                    }

                    BlockState.I_BLOCKED_THEM -> chatViewModel.unblockUser(
                        currentUserId = currentUserId,
                        otherUserId = otherUserId
                    ) { success, error ->
                        showActionSnackbar(
                            if (success) {
                                "User unblocked"
                            } else {
                                error ?: "We could not unblock this person. Please try again."
                            }
                        )
                    }

                    BlockState.THEY_BLOCKED_ME -> Unit
                }
                showBlockDialog = false
            },
            onDismiss = { showBlockDialog = false }
        )
    }

    mediaViewerItem?.let { (envelope, file) ->
        SharedMediaViewerDialog(
            envelope = envelope,
            file = file,
            onDismiss = { mediaViewerItem = null }
        )
    }

    if (showPhotoViewer && otherUserProfilePhoto.isNotBlank()) {
        ProfilePhotoViewerDialog(
            profilePhotoUrl = otherUserProfilePhoto,
            displayName = resolvedOtherDisplayName,
            onDismiss = { showPhotoViewer = false },
        )
    }

    Scaffold(
        modifier = if (backdropBlur > 0.dp) Modifier.blur(backdropBlur) else Modifier,
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { InChatSnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "Chat info",
                        fontFamily = GoogleSansFlex,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = (-0.3).sp,
                    )
                },
                navigationIcon = {
                    InChatExpressiveBackButton(onClick = onBackClick)
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    scrolledContainerColor = MaterialTheme.colorScheme.background,
                    titleContentColor = MaterialTheme.colorScheme.onBackground,
                    navigationIconContentColor = MaterialTheme.colorScheme.onBackground,
                ),
            )
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(
                start = 16.dp,
                top = 8.dp,
                end = 16.dp,
                bottom = 32.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            item {
                ChatInfoProfileCard(
                    nickname = resolvedOtherDisplayName,
                    username = otherUsername,
                    profilePhoto = otherUserProfilePhoto,
                    presence = otherUserPresence,
                    onPhotoClick = {
                        if (otherUserProfilePhoto.isNotBlank()) {
                            showPhotoViewer = true
                        }
                    },
                )
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    ChatInfoTopActionButton(
                        icon = Icons.Outlined.Call,
                        label = "Call",
                        enabled = blockState == BlockState.NONE,
                        onClick = {
                            if (blockState != BlockState.NONE) {
                                showActionSnackbar("Unblock to start a call")
                                return@ChatInfoTopActionButton
                            }
                            val hasMic = ContextCompat.checkSelfPermission(
                                context,
                                Manifest.permission.RECORD_AUDIO,
                            ) == PackageManager.PERMISSION_GRANTED
                            if (hasMic) {
                                launchVoiceCall()
                            } else {
                                micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                            }
                        },
                        modifier = Modifier.weight(1f),
                    )
                    ChatInfoTopActionButton(
                        icon = if (isChatMuted) {
                            Icons.Outlined.NotificationsOff
                        } else {
                            Icons.Outlined.Notifications
                        },
                        label = if (isChatMuted) "Muted" else "Mute",
                        highlighted = isChatMuted,
                        onClick = {
                            if (isChatMuted) {
                                ChatMuteStore.unmute(context, currentUserId, chatId)
                                showActionSnackbar("Notifications unmuted")
                            } else {
                                showMuteDialog = true
                            }
                        },
                        modifier = Modifier.weight(1f),
                    )
                    ChatInfoTopActionButton(
                        icon = Icons.Outlined.Share,
                        label = "Share",
                        onClick = { showShareProfileDialog = true },
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            item {
                ChatInfoSectionCard(title = "Privacy & messages") {
                    ChatInfoActionRow(
                        icon = Icons.Outlined.Lock,
                        title = "Chat lock",
                        subtitle = if (isChatLocked) {
                            "Locked · Require fingerprint or PIN to open"
                        } else {
                            "Off · Lock this chat on this device"
                        },
                        highlighted = isChatLocked,
                        onClick = {
                            val nextLocked = !isChatLocked
                            ChatLockStore.authenticateChatLock(
                                context = context,
                                title = if (nextLocked) "Lock this chat" else "Unlock this chat",
                                subtitle = if (nextLocked) {
                                    "Confirm your fingerprint or device PIN to lock $resolvedOtherDisplayName"
                                } else {
                                    "Confirm your fingerprint or device PIN to unlock $resolvedOtherDisplayName"
                                },
                                onSuccess = {
                                    ChatLockStore.setLocked(context, currentUserId, chatId, nextLocked)
                                    if (nextLocked) {
                                        ChatLockStore.markSessionUnlocked(currentUserId, chatId)
                                    }
                                    showActionSnackbar(
                                        if (nextLocked) "Chat locked" else "Chat unlocked"
                                    )
                                },
                                onError = { err ->
                                    showActionSnackbar(err)
                                },
                            )
                        },
                    )

                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                    )

                    ChatInfoActionRow(
                        icon = Icons.Outlined.StarOutline,
                        title = "Starred messages",
                        subtitle = if (starredEntries.isEmpty()) {
                            "No starred messages yet"
                        } else {
                            "${starredEntries.size} starred"
                        },
                        highlighted = starredEntries.isNotEmpty(),
                        onClick = { showStarredDialog = true },
                    )

                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                    )

                    ChatInfoActionRow(
                        icon = Icons.Outlined.Timer,
                        title = "Disappearing messages",
                        subtitle = if (currentDisappearingTimer == DisappearingTimer.OFF) {
                            "Off"
                        } else {
                            "Messages expire after ${currentDisappearingTimer.label.lowercase()}"
                        },
                        highlighted = currentDisappearingTimer != DisappearingTimer.OFF,
                        onClick = { showDisappearingDialog = true },
                    )
                }
            }

            item {
                val blockTitle = when (blockState) {
                    BlockState.NONE -> "Block user"
                    BlockState.I_BLOCKED_THEM -> "Unblock user"
                    BlockState.THEY_BLOCKED_ME -> "They blocked you"
                }
                val blockSubtitle = when (blockState) {
                    BlockState.NONE ->
                        "Stop this person from messaging you or seeing your activity."
                    BlockState.I_BLOCKED_THEM ->
                        "Allow messages from this person again"
                    BlockState.THEY_BLOCKED_ME ->
                        "You cannot change another person's block settings."
                }

                ChatInfoSectionCard(title = "Safety") {
                    ChatInfoActionRow(
                        icon = if (blockState == BlockState.I_BLOCKED_THEM) {
                            Icons.Outlined.Person
                        } else {
                            Icons.Outlined.Block
                        },
                        title = blockTitle,
                        subtitle = blockSubtitle,
                        destructive = blockState == BlockState.NONE,
                        enabled = blockState != BlockState.THEY_BLOCKED_ME,
                        showChevron = blockState != BlockState.THEY_BLOCKED_ME,
                        onClick = { showBlockDialog = true },
                    )
                }
            }

            item {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "Media & links",
                            modifier = Modifier.padding(horizontal = 6.dp),
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontFamily = GoogleSansFlex,
                                fontWeight = FontWeight.SemiBold,
                            ),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        TextButton(
                            onClick = { onViewMoreMediaClick(selectedSharedTab) },
                            shapes = ButtonDefaults.shapes(),
                        ) {
                            Text("View more")
                            Spacer(Modifier.width(2.dp))
                            Icon(
                                imageVector = Icons.Outlined.ChevronRight,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                    ChatInfoMediaTabs(
                        selectedTab = selectedSharedTab,
                        mediaCount = sharedMediaItems.size,
                        linksCount = sharedLinkItems.size,
                        onSelectTab = { selectedSharedTab = it },
                    )
                }
            }

            item {
                AnimatedContent(
                    targetState = selectedSharedTab,
                    transitionSpec = {
                        val direction = if (targetState > initialState) 1 else -1
                        (fadeIn(animationSpec = InChatMotion.effects(160)) +
                            slideInHorizontally(
                                initialOffsetX = { width -> direction * (width / 6) },
                                animationSpec = InChatMotion.tabSpring(),
                            ))
                            .togetherWith(
                                fadeOut(animationSpec = InChatMotion.effects(120)) +
                                    slideOutHorizontally(
                                        targetOffsetX = { width -> -direction * (width / 6) },
                                        animationSpec = InChatMotion.tabSpring(),
                                    )
                            )
                            .using(SizeTransform(clip = false))
                    },
                    label = "chatInfoSharedTabContent",
                ) { activeTab ->
                    if (activeTab == 0) {
                        if (previewMediaRows.isEmpty()) {
                            ChatInfoEmptySharedCard(
                                icon = Icons.Outlined.PhotoLibrary,
                                text = "No photos or videos shared yet"
                            )
                        } else {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Column(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    previewMediaRows.forEach { rowItems ->
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            rowItems.forEach { mediaItem ->
                                                SharedMediaThumbnailTile(
                                                    item = mediaItem,
                                                    onOpenItem = { envelope, file ->
                                                        mediaViewerItem = envelope to file
                                                    },
                                                    modifier = Modifier.weight(1f),
                                                )
                                            }
                                            repeat(3 - rowItems.size) {
                                                Spacer(modifier = Modifier.weight(1f))
                                            }
                                        }
                                    }
                                }
                                if (sharedMediaItems.size > previewMediaItems.size) {
                                    FilledTonalButton(
                                        onClick = { onViewMoreMediaClick(0) },
                                        shapes = ButtonDefaults.shapes(),
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Text(
                                            text = "View all ${sharedMediaItems.size} media items",
                                            style = MaterialTheme.typography.labelLarge.copy(
                                                fontFamily = GoogleSansFlex,
                                                fontWeight = FontWeight.SemiBold,
                                            ),
                                        )
                                    }
                                }
                            }
                        }
                    } else {
                        if (previewLinkItems.isEmpty()) {
                            ChatInfoEmptySharedCard(
                                icon = Icons.Outlined.Link,
                                text = "No links shared yet"
                            )
                        } else {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                ChatInfoCard {
                                    previewLinkItems.forEachIndexed { index, linkItem ->
                                        SharedLinkRow(
                                            item = linkItem,
                                            onJumpToMessage = onJumpToMessage,
                                        )
                                        if (index < previewLinkItems.lastIndex) {
                                            HorizontalDivider(
                                                modifier = Modifier.padding(horizontal = 16.dp),
                                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                                            )
                                        }
                                    }
                                }
                                if (sharedLinkItems.size > previewLinkItems.size) {
                                    FilledTonalButton(
                                        onClick = { onViewMoreMediaClick(1) },
                                        shapes = ButtonDefaults.shapes(),
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Text(
                                            text = "View all ${sharedLinkItems.size} links",
                                            style = MaterialTheme.typography.labelLarge.copy(
                                                fontFamily = GoogleSansFlex,
                                                fontWeight = FontWeight.SemiBold,
                                            ),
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
internal fun ChatInfoTopActionButton(
    icon: ImageVector,
    label: String,
    modifier: Modifier = Modifier,
    highlighted: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val containerColor by animateColorAsState(
        targetValue = when {
            !enabled -> MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.6f)
            highlighted -> MaterialTheme.colorScheme.primaryContainer
            else -> MaterialTheme.colorScheme.surfaceContainerHigh
        },
        animationSpec = InChatMotion.effects(180),
        label = "chatInfoTopActionBg",
    )
    val contentColor by animateColorAsState(
        targetValue = when {
            !enabled -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
            highlighted -> MaterialTheme.colorScheme.onPrimaryContainer
            else -> MaterialTheme.colorScheme.onSurface
        },
        animationSpec = InChatMotion.effects(180),
        label = "chatInfoTopActionFg",
    )

    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.height(64.dp),
        shape = RoundedCornerShape(20.dp),
        color = containerColor,
        contentColor = contentColor,
        tonalElevation = 0.dp,
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                modifier = Modifier.size(20.dp),
                tint = if (highlighted) contentColor else MaterialTheme.colorScheme.primary.copy(
                    alpha = if (enabled) 1f else 0.45f,
                ),
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontFamily = GoogleSansFlex,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 12.sp,
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun ChatInfoProfileCard(
    nickname: String,
    username: String,
    profilePhoto: String,
    presence: com.example.inchat.data.model.Presence,
    onPhotoClick: () -> Unit = {},
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 0.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier.size(68.dp),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .border(
                            width = 2.dp,
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.72f),
                            shape = CircleShape,
                        )
                        .padding(3.dp),
                ) {
                    InChatProfileAvatar(
                        profilePhotoUrl = profilePhoto,
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(CircleShape)
                            .then(
                                if (profilePhoto.isNotBlank()) {
                                    Modifier.clickable(onClick = onPhotoClick)
                                } else {
                                    Modifier
                                }
                            ),
                        iconSize = 30.dp,
                        contentDescription = "Profile picture",
                    )
                }

                if (presence.online) {
                    Surface(
                        modifier = Modifier
                            .size(14.dp)
                            .align(Alignment.BottomEnd)
                            .border(
                                width = 2.5.dp,
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                shape = CircleShape,
                            ),
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primary,
                    ) {}
                }
            }

            Spacer(Modifier.width(16.dp))

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    text = nickname.ifBlank { username.ifBlank { "Chat" } },
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontFamily = GoogleSansFlex,
                        fontSize = 19.sp,
                        lineHeight = 24.sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )

                if (username.isNotBlank() && !username.equals(nickname.removePrefix("@"), ignoreCase = true)) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "@$username",
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontFamily = GoogleSansFlex,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                        ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Spacer(Modifier.height(8.dp))

                Surface(
                    shape = RoundedCornerShape(50),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        PresenceStatus(
                            presence = presence,
                            isTyping = false,
                            secondaryColor = MaterialTheme.colorScheme.onSecondaryContainer,
                            accentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun DisappearingMessagesCardDialog(
    currentTimer: DisappearingTimer,
    onSelectTimer: (DisappearingTimer) -> Unit,
    onDismiss: () -> Unit,
) {
    Dialog(onDismissRequest = onDismiss) {
        val visibilityState = remember {
            MutableTransitionState(false).apply { targetState = true }
        }
        AnimatedVisibility(
            visibleState = visibilityState,
            enter = fadeIn(animationSpec = InChatMotion.effects(160)) +
                scaleIn(
                    initialScale = 0.90f,
                    animationSpec = InChatMotion.dialogSpring(),
                ),
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(min = 240.dp, max = 320.dp)
                    .animateContentSize(animationSpec = InChatMotion.sheetContentSpring()),
                shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            contentColor = MaterialTheme.colorScheme.onSurface,
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
            border = BorderStroke(
                width = 0.75.dp,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
            ),
        ) {
            Column(
                modifier = Modifier.padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                ) {
                    Text(
                        text = "Disappearing messages",
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontFamily = GoogleSansFlex,
                            fontSize = 14.sp,
                        ),
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "New messages in this chat will disappear after the selected time.",
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontSize = 11.5.sp,
                            lineHeight = 15.sp,
                        ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                DisappearingTimer.entries.forEach { option ->
                    val selected = currentTimer == option
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(46.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .clickable { onSelectTimer(option) },
                        shape = RoundedCornerShape(14.dp),
                        color = if (selected) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerLow
                        },
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 13.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = if (selected) Icons.Filled.Check else Icons.Outlined.Timer,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                                tint = if (selected) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.primary
                                },
                            )
                            Spacer(Modifier.width(11.dp))
                            Text(
                                text = option.label,
                                style = MaterialTheme.typography.titleSmall.copy(
                                    fontFamily = GoogleSansFlex,
                                    fontSize = 13.sp,
                                ),
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                color = if (selected) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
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
internal fun ChatInfoSectionLabel(text: String) {
    Text(
        text = text,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 6.dp),
        style = MaterialTheme.typography.labelLarge.copy(
            fontFamily = GoogleSansFlex,
            fontWeight = FontWeight.SemiBold,
        ),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
internal fun ChatInfoSectionCard(
    title: String,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        ChatInfoSectionLabel(title)
        ChatInfoCard(content = content)
    }
}

@Composable
internal fun ChatInfoCard(content: @Composable ColumnScope.() -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        tonalElevation = 0.dp,
    ) {
        Column(content = content)
    }
}

@Composable
internal fun ChatInfoActionRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    highlighted: Boolean = false,
    destructive: Boolean = false,
    enabled: Boolean = true,
    showChevron: Boolean = true,
    onClick: () -> Unit,
) {
    val iconContainerColor = when {
        destructive -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.65f)
        highlighted -> MaterialTheme.colorScheme.primaryContainer
        else -> MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val iconTint = when {
        destructive -> MaterialTheme.colorScheme.error
        highlighted -> MaterialTheme.colorScheme.onPrimaryContainer
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Surface(
            modifier = Modifier.size(40.dp),
            shape = RoundedCornerShape(12.dp),
            color = iconContainerColor,
            tonalElevation = 0.dp,
        ) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    modifier = Modifier.size(19.dp),
                    tint = iconTint,
                )
            }
        }

        Spacer(Modifier.width(12.dp))

        Column(
            modifier = Modifier.weight(1f),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall.copy(
                    fontFamily = GoogleSansFlex,
                    fontSize = 14.sp,
                ),
                fontWeight = FontWeight.Medium,
                color = when {
                    !enabled -> MaterialTheme.colorScheme.onSurfaceVariant
                    destructive -> MaterialTheme.colorScheme.error
                    else -> MaterialTheme.colorScheme.onSurface
                },
            )
            Spacer(Modifier.height(3.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall.copy(
                    fontFamily = GoogleSansFlex,
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                ),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        if (showChevron) {
            Spacer(Modifier.width(8.dp))
            Icon(
                imageVector = Icons.Outlined.ChevronRight,
                contentDescription = null,
                modifier = Modifier.size(19.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
internal fun ChatInfoMediaTabs(
    selectedTab: Int,
    mediaCount: Int,
    linksCount: Int,
    onSelectTab: (Int) -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        tonalElevation = 0.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            listOf(
                "Media ($mediaCount)" to 0,
                "Links ($linksCount)" to 1,
            ).forEach { (label, index) ->
                val selected = selectedTab == index
                val pillColor by animateColorAsState(
                    targetValue = if (selected) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        Color.Transparent
                    },
                    animationSpec = InChatMotion.effects(),
                    label = "chat_info_media_tab_bg",
                )
                val textColor by animateColorAsState(
                    targetValue = if (selected) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    animationSpec = InChatMotion.effects(),
                    label = "chat_info_media_tab_fg",
                )
                Surface(
                    onClick = { onSelectTab(index) },
                    modifier = Modifier.weight(1f),
                    shape = CircleShape,
                    color = pillColor,
                    tonalElevation = 0.dp,
                ) {
                    Text(
                        text = label,
                        modifier = Modifier.padding(vertical = 9.dp),
                        textAlign = TextAlign.Center,
                        fontFamily = GoogleSansFlex,
                        fontSize = 13.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        color = textColor,
                    )
                }
            }
        }
    }
}

@Composable
internal fun ChatInfoEmptySharedCard(
    icon: ImageVector,
    text: String,
) {
    ChatInfoCard {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = text,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
