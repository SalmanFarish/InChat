package com.example.inchat.ui.chat

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExitToApp
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.outlined.AdminPanelSettings
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.ExitToApp
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material.icons.outlined.PersonRemove
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.inchat.crypto.EncryptedMediaEnvelope
import com.example.inchat.crypto.EncryptedMessageContentCodec
import com.example.inchat.data.media.toAttachment
import com.example.inchat.data.model.Group
import com.example.inchat.data.model.Message
import com.example.inchat.data.model.User
import com.example.inchat.data.repository.GroupChatRepository
import com.example.inchat.data.repository.UserRepository
import com.example.inchat.ui.components.CompactSearchField
import com.example.inchat.ui.components.InChatActionDialog
import com.example.inchat.ui.components.InChatExpressiveBackButton
import com.example.inchat.ui.components.InChatSnackbarHost
import com.example.inchat.ui.components.inChatOutlinedTextFieldColors
import com.example.inchat.ui.components.showInChatFeedback
import com.example.inchat.ui.profile.InChatProfileAvatar
import com.example.inchat.ui.profile.ProfilePhotoCache
import com.example.inchat.ui.profile.ProfilePhotoScreen
import com.example.inchat.ui.profile.ProfilePhotoViewerDialog
import com.example.inchat.ui.theme.GoogleSansFlex
import com.example.inchat.ui.theme.InChatMotion
import java.io.File
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun GroupInfoScreen(
    currentUserId: String,
    groupId: String,
    groupViewModel: GroupChatViewModel = viewModel(),
    onBackClick: () -> Unit,
    onGroupLeft: () -> Unit = {},
    onOpenPrivateChat: (User) -> Unit = {},
    onViewMoreMediaClick: (initialTab: Int) -> Unit = {},
    onJumpToMessage: (String) -> Unit = {},
) {
    val groupRepository =
        remember { GroupChatRepository() }

    val userRepository =
        remember { UserRepository() }

    LaunchedEffect(groupId, currentUserId) {
        groupViewModel.startListening(
            groupId = groupId,
            currentUserId = currentUserId
        )
    }

    val viewModelGroup by groupViewModel.group.collectAsState()

    val observedGroup by
        groupRepository
            .observeGroup(groupId)
            .collectAsState(initial = viewModelGroup ?: groupRepository.getCachedGroup(groupId))

    val group = observedGroup ?: viewModelGroup ?: groupRepository.getCachedGroup(groupId)

    var memberUsers by
        remember(groupId) {
            mutableStateOf(
                group?.members?.keys
                    .orEmpty()
                    .mapNotNull { uid -> userRepository.getCachedUser(uid)?.let { uid to it } }
                    .toMap()
            )
        }

    val context = LocalContext.current
    LaunchedEffect(currentUserId, groupId) {
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            DisappearingMessagesStore.getTimer(context, currentUserId, groupId)
            ChatLockStore.loadForUser(context, currentUserId)
            ChatMuteStore.loadForUser(context, currentUserId)
            StarredMessagesStore.loadForChat(context, currentUserId, groupId)
        }
    }
    val mutedUntilByChatKey by ChatMuteStore.mutedUntilByChatKey.collectAsState()
    val mutedUntilMs = mutedUntilByChatKey[ChatMuteStore.chatKey(currentUserId, groupId)]
    val isGroupMuted = ChatMuteStore.isMutedValue(mutedUntilMs)
    val disappearingTimers by DisappearingMessagesStore.timersByChatKey.collectAsState()
    val disappearingEnabledAtMap by DisappearingMessagesStore.enabledAtByChatKey.collectAsState()
    val disappearingKey = DisappearingMessagesStore.chatKey(currentUserId, groupId)
    val currentDisappearingTimer = disappearingTimers[disappearingKey] ?: DisappearingTimer.OFF
    val currentDisappearingEnabledAt = disappearingEnabledAtMap[disappearingKey] ?: 0L
    val lockedChatIdsByUid by ChatLockStore.lockedChatIdsByUid.collectAsState()
    val unlockedInSessionByUid by ChatLockStore.unlockedInSessionByUid.collectAsState()
    val isChatLocked = groupId in (lockedChatIdsByUid[currentUserId] ?: emptySet())
    val isSessionUnlocked = groupId in (unlockedInSessionByUid[currentUserId] ?: emptySet())
    var lockErrorMessage by remember(groupId) { mutableStateOf<String?>(null) }

    if (isChatLocked && !isSessionUnlocked) {
        BackHandler(onBack = onBackClick)
        LaunchedEffect(groupId, currentUserId) {
            lockErrorMessage = null
            ChatLockStore.authenticateChatLock(
                context = context,
                title = "Unlock group",
                subtitle = "Confirm your fingerprint or device PIN to view group info",
                onSuccess = {
                    lockErrorMessage = null
                    ChatLockStore.markSessionUnlocked(currentUserId, groupId)
                },
                onError = { err -> lockErrorMessage = err },
            )
        }
        ChatLockGateScreen(
            title = "Group chat",
            errorMessage = lockErrorMessage,
            onUnlockClick = {
                lockErrorMessage = null
                ChatLockStore.authenticateChatLock(
                    context = context,
                    title = "Unlock group",
                    subtitle = "Confirm your fingerprint or device PIN to view group info",
                    onSuccess = {
                        lockErrorMessage = null
                        ChatLockStore.markSessionUnlocked(currentUserId, groupId)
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
        starredByChatKey[StarredMessagesStore.chatKey(currentUserId, groupId)].orEmpty()
    val starredEntries = remember(rawStarredEntries, currentDisappearingTimer, currentDisappearingEnabledAt) {
        rawStarredEntries.filterNot {
            DisappearingMessagesStore.isTimestampExpired(
                timestampMs = it.timestamp,
                timer = currentDisappearingTimer,
                enabledAtMs = currentDisappearingEnabledAt,
            )
        }
    }

    val legacyMessages by groupViewModel.messages.collectAsState()
    val encryptedMessages by groupViewModel.encryptedMessages.collectAsState()
    val sharedMessages = remember(legacyMessages, encryptedMessages, memberUsers, currentDisappearingTimer, currentDisappearingEnabledAt) {
        val legacyIds = legacyMessages.mapTo(mutableSetOf()) { it.id }
        val encryptedRows = encryptedMessages
            .filterNot { it.messageId in legacyIds }
            .map { encrypted ->
                val decoded = EncryptedMessageContentCodec.decode(encrypted.text)
                val senderName = memberUsers[encrypted.senderUserId]?.let { u ->
                    u.displayName.trim().ifBlank { u.username.trim().removePrefix("@") }
                }.orEmpty().ifBlank { "Group member" }
                Message(
                    id = encrypted.messageId,
                    senderId = encrypted.senderUserId,
                    senderNickname = senderName,
                    text = decoded.text,
                    timestamp = encrypted.sentAtMillis,
                    replyTo = decoded.replyTo,
                    attachment = decoded.media?.toAttachment(),
                )
            }
        val combined = (legacyMessages + encryptedRows).sortedWith(
            compareBy<Message> { it.timestamp }.thenBy { it.id }
        )
        DisappearingMessagesStore.filterMessages(combined, currentDisappearingTimer, currentDisappearingEnabledAt)
    }
    val sharedMediaItems = remember(sharedMessages) { extractSharedMediaItems(sharedMessages) }
    val sharedLinkItems = remember(sharedMessages) { extractSharedLinkItems(sharedMessages) }
    var selectedSharedTab by remember { mutableIntStateOf(0) }
    var mediaViewerItem by remember { mutableStateOf<Pair<EncryptedMediaEnvelope, File>?>(null) }

    var showRenameDialog by remember { mutableStateOf(false) }
    var showGroupPhotoEditor by remember { mutableStateOf(false) }
    var showPhotoViewer by remember { mutableStateOf(false) }
    val backdropBlur by animateDpAsState(
        targetValue = if (showPhotoViewer) 22.dp else 0.dp,
        animationSpec = InChatMotion.effects(200),
        label = "group_info_photo_backdrop_blur",
    )
    var isSavingGroupPhoto by remember { mutableStateOf(false) }
    var showLeaveDialog by remember { mutableStateOf(false) }
    var showDisappearingDialog by remember { mutableStateOf(false) }
    var showMuteDialog by remember { mutableStateOf(false) }
    var showStarredDialog by remember { mutableStateOf(false) }
    var actionError by remember { mutableStateOf<String?>(null) }
    var isActionRunning by remember { mutableStateOf(false) }
    var renameText by remember { mutableStateOf("") }
    var showAddMembersDialog by remember { mutableStateOf(false) }
    var memberSearch by remember { mutableStateOf("") }
    var memberSearchResults by remember { mutableStateOf<List<User>>(emptyList()) }
    var selectedMemberTarget by remember { mutableStateOf<Pair<String, User>?>(null) }
    var memberToRemove by remember { mutableStateOf<Pair<String, User>?>(null) }
    var memberListSearch by remember { mutableStateOf("") }
    val snackbarHostState = remember { SnackbarHostState() }
    val snackbarScope = rememberCoroutineScope()

    fun showActionSnackbar(message: String) {
        snackbarScope.launch {
            snackbarHostState.showInChatFeedback(message)
        }
    }

    if (showDisappearingDialog) {
        DisappearingMessagesCardDialog(
            currentTimer = currentDisappearingTimer,
            onSelectTimer = { option ->
                DisappearingMessagesStore.setTimer(
                    context = context,
                    ownerUid = currentUserId,
                    chatId = groupId,
                    timer = option,
                    recordLocalEvent = false,
                )
                val senderNick = userRepository.getCachedUser(currentUserId)?.let { u ->
                    u.displayName.trim().ifBlank { u.username.trim().removePrefix("@") }
                }.orEmpty().ifBlank { "Member" }
                groupViewModel.sendDisappearingTimerUpdate(
                    timer = option,
                    currentUserId = currentUserId,
                    senderNickname = senderNick,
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
                ChatMuteStore.mute(context, currentUserId, groupId, duration)
                showMuteDialog = false
                showActionSnackbar("Muted (${duration.label})")
            },
            onDismiss = { showMuteDialog = false },
        )
    }

    LaunchedEffect(group?.members, memberSearch) {
        val query = memberSearch.trim().removePrefix("@")
        if (query.isBlank()) {
            memberSearchResults = emptyList()
            return@LaunchedEffect
        }
        kotlinx.coroutines.delay(220)
        memberSearchResults =
            runCatching {
                userRepository.searchUsersByUsernamePrefix(
                    prefix = query,
                    currentUserId = currentUserId,
                    limit = 8
                )
            }.getOrDefault(emptyList())
                .filterNot { group?.members?.containsKey(it.uid) == true }
    }

    LaunchedEffect(group?.members) {
        val memberIds =
            group
                ?.members
                ?.keys
                ?.toList()
                .orEmpty()

        if (memberIds.isEmpty()) {
            memberUsers = emptyMap()
            return@LaunchedEffect
        }

        val cached = memberIds.mapNotNull { uid ->
            (memberUsers[uid] ?: userRepository.getCachedUser(uid))?.let { uid to it }
        }.toMap()
        if (cached.isNotEmpty()) {
            memberUsers = cached
        }

        val missingIds = memberIds.filter { it !in cached }
        if (missingIds.isEmpty()) {
            return@LaunchedEffect
        }

        val fetched =
            coroutineScope {
                val photoJob = async(kotlinx.coroutines.Dispatchers.IO) {
                    ProfilePhotoCache.prewarmCacheForIds(memberIds)
                }
                val users = missingIds
                    .map { uid ->
                        async {
                            uid to
                                (
                                    userRepository
                                        .getUserByIdFast(uid)
                                        ?: User(uid = uid)
                                )
                        }
                    }
                    .awaitAll()
                    .toMap()
                photoJob.await()
                users
            }

        memberUsers = cached + fetched
    }

    val actionScope = rememberCoroutineScope()

    selectedMemberTarget?.let { (targetUid, targetUser) ->
        val currentGroup = group
        val isAdmin = currentGroup?.members?.get(currentUserId) == "admin"
        val targetRole = currentGroup?.members?.get(targetUid) ?: "member"
        val isTargetAdmin = targetRole == "admin"
        val isTargetCreator = currentGroup?.createdBy == targetUid
        val displayTitle = targetUser.displayName.trim().ifBlank {
            targetUser.username.trim().removePrefix("@").ifBlank { "Member" }
        }
        val usernameText = targetUser.username.trim().removePrefix("@")

        Dialog(onDismissRequest = { if (!isActionRunning) selectedMemberTarget = null }) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                tonalElevation = 0.dp,
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(bottom = 12.dp),
                    ) {
                        InChatProfileAvatar(
                            profilePhotoUrl = targetUser.profilePhotoData.ifBlank { targetUser.profilePhotoUrl },
                            modifier = Modifier
                                .size(44.dp)
                                .clip(CircleShape),
                            iconSize = 22.dp,
                            contentDescription = displayTitle,
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = displayTitle,
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontFamily = GoogleSansFlex,
                                    fontWeight = FontWeight.SemiBold,
                                ),
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (usernameText.isNotBlank()) {
                                Text(
                                    text = "@$usernameText",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }

                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                    )

                    ChatInfoActionRow(
                        icon = Icons.Outlined.ChatBubbleOutline,
                        title = "Message",
                        subtitle = "Open private chat",
                        showChevron = false,
                        enabled = !isActionRunning,
                        onClick = {
                            selectedMemberTarget = null
                            onOpenPrivateChat(targetUser)
                        },
                    )

                    if (isAdmin && !isTargetCreator) {
                        HorizontalDivider(
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                        )
                        ChatInfoActionRow(
                            icon = Icons.Outlined.AdminPanelSettings,
                            title = if (isTargetAdmin) "Dismiss as admin" else "Make group admin",
                            subtitle = if (isTargetAdmin) {
                                "Change role back to member"
                            } else {
                                "Allow managing group info and members"
                            },
                            showChevron = false,
                            enabled = !isActionRunning,
                            onClick = {
                                val nextRole = if (isTargetAdmin) "member" else "admin"
                                isActionRunning = true
                                actionScope.launch {
                                    groupRepository.setMemberRole(
                                        currentUserId = currentUserId,
                                        groupId = groupId,
                                        memberId = targetUid,
                                        role = nextRole,
                                    ).onSuccess {
                                        isActionRunning = false
                                        selectedMemberTarget = null
                                        showActionSnackbar(
                                            if (nextRole == "admin") "$displayTitle is now an admin"
                                            else "$displayTitle is no longer an admin"
                                        )
                                    }.onFailure { err ->
                                        isActionRunning = false
                                        selectedMemberTarget = null
                                        showActionSnackbar(err.localizedMessage ?: "Could not update role.")
                                    }
                                }
                            },
                        )

                        if ((currentGroup?.members?.size ?: 0) > 2) {
                            HorizontalDivider(
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                            )
                            ChatInfoActionRow(
                                icon = Icons.Outlined.PersonRemove,
                                title = "Remove from group",
                                subtitle = "Remove $displayTitle from this group",
                                destructive = true,
                                showChevron = false,
                                enabled = !isActionRunning,
                                onClick = {
                                    selectedMemberTarget = null
                                    memberToRemove = targetUid to targetUser
                                },
                            )
                        }
                    }
                }
            }
        }
    }

    memberToRemove?.let { (targetUid, targetUser) ->
        val displayTitle = targetUser.displayName.trim().ifBlank {
            targetUser.username.trim().removePrefix("@").ifBlank { "this member" }
        }
        InChatActionDialog(
            title = "Remove $displayTitle?",
            description = "They will no longer be able to read or send new messages in this group.",
            titleIcon = Icons.Outlined.PersonRemove,
            confirmLabel = if (isActionRunning) "Removing…" else "Remove",
            confirmIcon = Icons.Outlined.PersonRemove,
            confirmEnabled = !isActionRunning,
            dismissEnabled = !isActionRunning,
            isLoading = isActionRunning,
            onConfirm = {
                isActionRunning = true
                actionScope.launch {
                    groupRepository.removeMember(
                        currentUserId = currentUserId,
                        groupId = groupId,
                        memberId = targetUid,
                    ).onSuccess {
                        isActionRunning = false
                        memberToRemove = null
                        showActionSnackbar("$displayTitle removed")
                    }.onFailure { err ->
                        isActionRunning = false
                        memberToRemove = null
                        showActionSnackbar(err.localizedMessage ?: "Could not remove member.")
                    }
                }
            },
            onDismiss = {
                if (!isActionRunning) {
                    memberToRemove = null
                }
            },
        )
    }

    if (showAddMembersDialog) {
        InChatActionDialog(
            title = "Add members",
            titleIcon = Icons.Filled.PersonAdd,
            confirmLabel = "Done",
            confirmIcon = Icons.Filled.PersonAdd,
            confirmDestructive = false,
            confirmEnabled = !isActionRunning,
            dismissEnabled = !isActionRunning,
            onConfirm = { showAddMembersDialog = false },
            onDismiss = { if (!isActionRunning) showAddMembersDialog = false },
            content = {
                Column {
                    CompactSearchField(
                        value = memberSearch,
                        onValueChange = { memberSearch = it },
                        placeholder = "Search username",
                        modifier = Modifier.fillMaxWidth(),
                        onClear = { memberSearch = "" }
                    )
                    Spacer(Modifier.height(10.dp))
                    memberSearchResults.forEach { user ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(enabled = !isActionRunning) {
                                    isActionRunning = true
                                    actionScope.launch {
                                        groupRepository.addMembers(
                                            currentUserId = currentUserId,
                                            groupId = groupId,
                                            memberIds = listOf(user.uid)
                                        ).onSuccess {
                                            memberSearch = ""
                                            memberSearchResults = emptyList()
                                            showAddMembersDialog = false
                                        }.onFailure {
                                            actionError = it.message ?: "Could not add member."
                                        }
                                        isActionRunning = false
                                    }
                                }
                                .padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            InChatProfileAvatar(
                                profilePhotoUrl = user.profilePhotoData.ifBlank { user.profilePhotoUrl },
                                modifier = Modifier.size(42.dp),
                                iconSize = 21.dp,
                                contentDescription = null
                            )
                            Column(
                                modifier = Modifier.weight(1f).padding(start = 10.dp)
                            ) {
                                val cleanUsername = user.username.trim().removePrefix("@")
                                Text(
                                    text = user.displayName.trim().ifBlank { cleanUsername }.ifBlank { "InChat user" },
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = if (cleanUsername.isNotBlank()) "@$cleanUsername" else "InChat user",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Icon(
                                imageVector = Icons.Default.PersonAdd,
                                contentDescription = "Add"
                            )
                        }
                    }
                }
            }
        )
    }

    if (showRenameDialog) {
        InChatActionDialog(
            title = "Rename group",
            titleIcon = Icons.Filled.Edit,
            confirmLabel = "Save",
            confirmIcon = Icons.Filled.Edit,
            confirmDestructive = false,
            confirmEnabled = !isActionRunning && renameText.trim().isNotBlank(),
            dismissEnabled = !isActionRunning,
            isLoading = isActionRunning,
            onConfirm = {
                val name = renameText.trim()
                isActionRunning = true
                actionScope.launch {
                    groupRepository
                        .renameGroup(
                            currentUserId = currentUserId,
                            groupId = groupId,
                            newName = name
                        )
                        .onSuccess { showRenameDialog = false }
                        .onFailure {
                            actionError = it.message ?: "Could not rename group."
                        }
                    isActionRunning = false
                }
            },
            onDismiss = { showRenameDialog = false },
            content = {
                OutlinedTextField(
                    colors = inChatOutlinedTextFieldColors(),
                    value = renameText,
                    onValueChange = { renameText = it.take(50) },
                    singleLine = true,
                    label = { Text("Group name") },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        )
    }

    if (showLeaveDialog) {
        InChatActionDialog(
            title = "Leave group?",
            description = "You will stop receiving messages from this group.",
            titleIcon = Icons.Filled.ExitToApp,
            confirmLabel = "Leave",
            confirmIcon = Icons.Filled.ExitToApp,
            confirmEnabled = !isActionRunning,
            dismissEnabled = !isActionRunning,
            isLoading = isActionRunning,
            onConfirm = {
                isActionRunning = true
                actionScope.launch {
                    groupRepository
                        .leaveGroup(
                            currentUserId = currentUserId,
                            groupId = groupId
                        )
                        .onSuccess {
                            showLeaveDialog = false
                            onGroupLeft()
                        }
                        .onFailure {
                            actionError = it.message ?: "Could not leave group."
                        }
                    isActionRunning = false
                }
            },
            onDismiss = { showLeaveDialog = false }
        )
    }

    actionError?.let { message ->
        InChatActionDialog(
            title = "Group",
            description = message,
            confirmLabel = "OK",
            confirmIcon = Icons.Outlined.Info,
            confirmDestructive = false,
            showCancel = false,
            onConfirm = { actionError = null },
            onDismiss = { actionError = null }
        )
    }

    mediaViewerItem?.let { (envelope, file) ->
        SharedMediaViewerDialog(
            envelope = envelope,
            file = file,
            onDismiss = { mediaViewerItem = null }
        )
    }

    if (showStarredDialog) {
        StarredMessagesDialog(
            entries = starredEntries,
            currentUserId = currentUserId,
            fallbackOtherName = group?.name ?: "Group",
            onJumpToMessage = { messageId ->
                showStarredDialog = false
                onJumpToMessage(messageId)
            },
            onUnstar = { messageId ->
                StarredMessagesStore.removeStar(context, currentUserId, groupId, messageId)
            },
            onDismiss = { showStarredDialog = false }
        )
    }

    if (showGroupPhotoEditor) {
        val currentGroupPhoto = group?.let {
            it.groupPhotoData.ifBlank { it.groupPhotoUrl }
        }.orEmpty()
        Dialog(
            onDismissRequest = { if (!isSavingGroupPhoto) showGroupPhotoEditor = false },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            ProfilePhotoScreen(
                currentPhotoData = currentGroupPhoto,
                onBackClick = { if (!isSavingGroupPhoto) showGroupPhotoEditor = false },
                onSavePhoto = { imageBytes ->
                    isSavingGroupPhoto = true
                    actionScope.launch {
                        groupRepository.updateGroupPhoto(
                            currentUserId = currentUserId,
                            groupId = groupId,
                            imageBytes = imageBytes,
                        ).onSuccess {
                            showGroupPhotoEditor = false
                        }.onFailure { error ->
                            actionError = error.message ?: "Could not update group photo."
                        }
                        isSavingGroupPhoto = false
                    }
                },
                onRemovePhoto = {
                    isSavingGroupPhoto = true
                    actionScope.launch {
                        groupRepository.removeGroupPhoto(
                            currentUserId = currentUserId,
                            groupId = groupId,
                        ).onSuccess {
                            showGroupPhotoEditor = false
                        }.onFailure { error ->
                            actionError = error.message ?: "Could not remove group photo."
                        }
                        isSavingGroupPhoto = false
                    }
                },
                isSaving = isSavingGroupPhoto,
                screenTitle = "Group Photo",
                adjustmentTitle = "Adjust group photo",
                adjustmentDescription = "Use the 3×3 grid to frame the group photo. Pinch to zoom and drag to position.",
                removeButtonText = "Remove",
            )
        }
    }

    val groupPhotoForViewer = group?.let { it.groupPhotoData.ifBlank { it.groupPhotoUrl } }.orEmpty()
    if (showPhotoViewer && groupPhotoForViewer.isNotBlank()) {
        ProfilePhotoViewerDialog(
            profilePhotoUrl = groupPhotoForViewer,
            displayName = group?.name.orEmpty().ifBlank { "Group" },
            onDismiss = { showPhotoViewer = false },
        )
    }

    Scaffold(
        modifier = if (backdropBlur > 0.dp) Modifier.blur(backdropBlur) else Modifier,
        containerColor =
            MaterialTheme.colorScheme.background,
        snackbarHost = { InChatSnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "Group info",
                        fontFamily = GoogleSansFlex,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = (-0.3).sp,
                    )
                },
                navigationIcon = {
                    InChatExpressiveBackButton(onClick = onBackClick)
                },
                colors =
                    TopAppBarDefaults.topAppBarColors(
                        containerColor =
                            MaterialTheme.colorScheme.background
                    )
            )
        }
    ) { innerPadding ->

        val currentGroup = group

        if (currentGroup == null) {
            Box(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator()
            }

            return@Scaffold
        }

        GroupInfoContent(
            group = currentGroup,
            currentUserId = currentUserId,
            memberUsers = memberUsers,
            sharedMediaItems = sharedMediaItems,
            sharedLinkItems = sharedLinkItems,
            selectedSharedTab = selectedSharedTab,
            onSelectSharedTab = { selectedSharedTab = it },
            onOpenMediaItem = { envelope, file ->
                mediaViewerItem = envelope to file
            },
            starredCount = starredEntries.size,
            isChatLocked = isChatLocked,
            isGroupMuted = isGroupMuted,
            muteLabel = if (isGroupMuted) {
                "${ChatMuteStore.formatMutedLabel(mutedUntilMs)} · Tap to unmute"
            } else {
                "Off · Silence message alerts for this group"
            },
            disappearingTimerLabel = if (currentDisappearingTimer == DisappearingTimer.OFF) {
                "Off"
            } else {
                "Expire after ${currentDisappearingTimer.label.lowercase()}"
            },
            onDisappearingClick = { showDisappearingDialog = true },
            onMuteClick = {
                if (isGroupMuted) {
                    ChatMuteStore.unmute(context, currentUserId, groupId)
                    showActionSnackbar("Notifications unmuted")
                } else {
                    showMuteDialog = true
                }
            },
            onStarredClick = { showStarredDialog = true },
            onChatLockClick = {
                val nextLocked = !isChatLocked
                ChatLockStore.authenticateChatLock(
                    context = context,
                    title = if (nextLocked) "Lock this group" else "Unlock this group",
                    subtitle = if (nextLocked) {
                        "Confirm your fingerprint or device PIN to lock ${currentGroup.name.ifBlank { "this group" }}"
                    } else {
                        "Confirm your fingerprint or device PIN to unlock ${currentGroup.name.ifBlank { "this group" }}"
                    },
                    onSuccess = {
                        ChatLockStore.setLocked(context, currentUserId, groupId, nextLocked)
                        if (nextLocked) {
                            ChatLockStore.markSessionUnlocked(currentUserId, groupId)
                        }
                        showActionSnackbar(
                            if (nextLocked) "Group locked" else "Group unlocked"
                        )
                    },
                    onError = { err ->
                        showActionSnackbar(err)
                    },
                )
            },
            onAddMembersClick = {
                memberSearch = ""
                showAddMembersDialog = true
            },
            onRenameGroupClick = {
                renameText = currentGroup.name
                showRenameDialog = true
            },
            onEditGroupPhotoClick = {
                showGroupPhotoEditor = true
            },
            onViewGroupPhotoClick = {
                if (groupPhotoForViewer.isNotBlank()) {
                    showPhotoViewer = true
                }
            },
            onViewMoreMediaClick = onViewMoreMediaClick,
            onJumpToMessage = onJumpToMessage,
            onLeaveGroupClick = {
                showLeaveDialog = true
            },
            memberListSearch = memberListSearch,
            onMemberListSearchChange = { memberListSearch = it },
            onMemberClick = { uid, user ->
                if (uid != currentUserId) {
                    selectedMemberTarget = uid to user
                }
            },
            innerPadding = innerPadding
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun GroupInfoContent(
    group: Group,
    currentUserId: String,
    memberUsers: Map<String, User>,
    sharedMediaItems: List<SharedMediaItem>,
    sharedLinkItems: List<SharedLinkItem>,
    selectedSharedTab: Int,
    onSelectSharedTab: (Int) -> Unit,
    onOpenMediaItem: (EncryptedMediaEnvelope, File) -> Unit,
    starredCount: Int,
    isChatLocked: Boolean,
    isGroupMuted: Boolean,
    muteLabel: String,
    disappearingTimerLabel: String,
    onDisappearingClick: () -> Unit,
    onMuteClick: () -> Unit,
    onStarredClick: () -> Unit,
    onChatLockClick: () -> Unit,
    onAddMembersClick: () -> Unit,
    onRenameGroupClick: () -> Unit,
    onEditGroupPhotoClick: () -> Unit,
    onViewGroupPhotoClick: () -> Unit,
    onViewMoreMediaClick: (Int) -> Unit,
    onJumpToMessage: (String) -> Unit,
    onLeaveGroupClick: () -> Unit,
    memberListSearch: String,
    onMemberListSearchChange: (String) -> Unit,
    onMemberClick: (String, User) -> Unit,
    innerPadding: PaddingValues
) {
    val isAdmin = group.members[currentUserId] == "admin"
    val groupPhoto = group.groupPhotoData.ifBlank { group.groupPhotoUrl }
    val creator = memberUsers[group.createdBy]
    val previewMediaItems = remember(sharedMediaItems) { sharedMediaItems.take(6) }
    val previewMediaRows = remember(previewMediaItems) { previewMediaItems.chunked(3) }
    val previewLinkItems = remember(sharedLinkItems) { sharedLinkItems.take(4) }
    val creatorLabel = remember(creator, group.createdBy, currentUserId) {
        when {
            group.createdBy == currentUserId -> "Created by you"
            creator != null -> {
                val name = creator.displayName.trim().ifBlank {
                    creator.username.trim().removePrefix("@")
                }
                if (name.isNotBlank()) "Created by $name" else "Group creator"
            }
            else -> "Group creator"
        }
    }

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
            GroupInfoProfileCard(
                groupName = group.name,
                groupPhoto = groupPhoto,
                memberCount = group.members.size,
                creatorLabel = creatorLabel,
                isAdmin = isAdmin,
                onPhotoClick = {
                    if (groupPhoto.isNotBlank()) {
                        onViewGroupPhotoClick()
                    } else if (isAdmin) {
                        onEditGroupPhotoClick()
                    }
                },
                onEditPhotoClick = onEditGroupPhotoClick,
            )
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (isAdmin) {
                    ChatInfoTopActionButton(
                        icon = Icons.Outlined.PersonAdd,
                        label = "Add",
                        onClick = onAddMembersClick,
                        modifier = Modifier.weight(1f),
                    )
                    ChatInfoTopActionButton(
                        icon = if (isGroupMuted) {
                            Icons.Outlined.NotificationsOff
                        } else {
                            Icons.Outlined.Notifications
                        },
                        label = if (isGroupMuted) "Muted" else "Mute",
                        highlighted = isGroupMuted,
                        onClick = onMuteClick,
                        modifier = Modifier.weight(1f),
                    )
                    ChatInfoTopActionButton(
                        icon = Icons.Outlined.Edit,
                        label = "Rename",
                        onClick = onRenameGroupClick,
                        modifier = Modifier.weight(1f),
                    )
                } else {
                    ChatInfoTopActionButton(
                        icon = if (isGroupMuted) {
                            Icons.Outlined.NotificationsOff
                        } else {
                            Icons.Outlined.Notifications
                        },
                        label = if (isGroupMuted) "Muted" else "Mute",
                        highlighted = isGroupMuted,
                        onClick = onMuteClick,
                        modifier = Modifier.weight(1f),
                    )
                    ChatInfoTopActionButton(
                        icon = Icons.Outlined.StarOutline,
                        label = "Starred",
                        highlighted = starredCount > 0,
                        onClick = onStarredClick,
                        modifier = Modifier.weight(1f),
                    )
                    if (group.createdBy != currentUserId) {
                        ChatInfoTopActionButton(
                            icon = Icons.Outlined.ExitToApp,
                            label = "Leave",
                            onClick = onLeaveGroupClick,
                            modifier = Modifier.weight(1f),
                        )
                    } else {
                        ChatInfoTopActionButton(
                            icon = Icons.Outlined.Timer,
                            label = "Timer",
                            onClick = onDisappearingClick,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }

        item {
            val sortedMembers = remember(group.members, memberUsers, group.createdBy, currentUserId, memberListSearch) {
                val query = memberListSearch.trim().removePrefix("@")
                group.members.entries
                    .map { (uid, role) ->
                        val user = memberUsers[uid] ?: User(uid = uid)
                        Triple(uid, role, user)
                    }
                    .filter { (uid, _, user) ->
                        if (query.isBlank()) true
                        else {
                            val name = user.displayName.trim()
                            val uname = user.username.trim().removePrefix("@")
                            name.contains(query, ignoreCase = true) ||
                                uname.contains(query, ignoreCase = true) ||
                                uid.contains(query, ignoreCase = true)
                        }
                    }
                    .sortedWith(
                        compareBy<Triple<String, String, User>>(
                            { (uid, _, _) -> uid != group.createdBy },
                            { (uid, _, _) -> uid != currentUserId },
                            { (_, role, _) -> role != "admin" },
                            { (_, _, user) ->
                                user.displayName.trim().ifBlank {
                                    user.username.trim().removePrefix("@")
                                }.lowercase()
                            },
                        )
                    )
            }

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ChatInfoSectionLabel("Members (${group.members.size})")
                if (group.members.size >= 5) {
                    CompactSearchField(
                        value = memberListSearch,
                        onValueChange = onMemberListSearchChange,
                        placeholder = "Search members…",
                        modifier = Modifier.fillMaxWidth(),
                        onClear = { onMemberListSearchChange("") },
                    )
                }
                ChatInfoCard {
                    if (sortedMembers.isEmpty()) {
                        Text(
                            text = "No matching members",
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 16.dp),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        sortedMembers.forEachIndexed { index, (memberUid, role, user) ->
                            val isSelf = memberUid == currentUserId
                            val isCreator = memberUid == group.createdBy
                            val isMemberAdmin = role == "admin"
                            val displayName = user.displayName.trim().ifBlank {
                                user.username.trim().removePrefix("@").ifBlank { "Member" }
                            }
                            val usernameText = user.username.trim().removePrefix("@")
                            val photo = user.profilePhotoData.ifBlank { user.profilePhotoUrl }

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable(enabled = !isSelf) {
                                        onMemberClick(memberUid, user)
                                    }
                                    .padding(horizontal = 16.dp, vertical = 11.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                InChatProfileAvatar(
                                    profilePhotoUrl = photo,
                                    modifier = Modifier
                                        .size(38.dp)
                                        .clip(CircleShape),
                                    iconSize = 18.dp,
                                    contentDescription = displayName,
                                )
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = if (isSelf) "$displayName (You)" else displayName,
                                        style = MaterialTheme.typography.titleSmall.copy(
                                            fontFamily = GoogleSansFlex,
                                            fontSize = 14.sp,
                                        ),
                                        fontWeight = FontWeight.Medium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    if (usernameText.isNotBlank()) {
                                        Text(
                                            text = "@$usernameText",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                                if (isCreator || isMemberAdmin) {
                                    Surface(
                                        shape = RoundedCornerShape(50),
                                        color = MaterialTheme.colorScheme.primaryContainer,
                                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                    ) {
                                        Text(
                                            text = if (isCreator) "Creator" else "Admin",
                                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontFamily = GoogleSansFlex,
                                                fontWeight = FontWeight.SemiBold,
                                            ),
                                        )
                                    }
                                }
                            }
                            if (index < sortedMembers.lastIndex) {
                                HorizontalDivider(
                                    modifier = Modifier.padding(horizontal = 16.dp),
                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                                )
                            }
                        }
                    }
                }
            }
        }

        item {
            val showStarredRow = isAdmin
            val showDisappearingRow = isAdmin || group.createdBy != currentUserId
            ChatInfoSectionCard(title = "Privacy & messages") {
                if (showStarredRow) {
                    ChatInfoActionRow(
                        icon = Icons.Outlined.StarOutline,
                        title = "Starred messages",
                        subtitle = if (starredCount == 0) {
                            "No starred messages yet"
                        } else {
                            "$starredCount starred"
                        },
                        highlighted = starredCount > 0,
                        onClick = onStarredClick,
                    )

                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                    )
                }

                ChatInfoActionRow(
                    icon = Icons.Outlined.Lock,
                    title = "Chat lock",
                    subtitle = if (isChatLocked) {
                        "Locked · Require fingerprint or PIN to open"
                    } else {
                        "Off · Lock this group on this device"
                    },
                    highlighted = isChatLocked,
                    onClick = onChatLockClick,
                )

                if (showDisappearingRow) {
                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                    )

                    ChatInfoActionRow(
                        icon = Icons.Outlined.Timer,
                        title = "Disappearing messages",
                        subtitle = disappearingTimerLabel,
                        highlighted = disappearingTimerLabel != "Off",
                        onClick = onDisappearingClick,
                    )
                }
            }
        }

        if (isAdmin && group.createdBy != currentUserId) {
            item {
                ChatInfoSectionCard(title = "Membership") {
                    ChatInfoActionRow(
                        icon = Icons.Outlined.ExitToApp,
                        title = "Leave group",
                        subtitle = "Leave this group",
                        destructive = true,
                        onClick = onLeaveGroupClick,
                    )
                }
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
                    onSelectTab = onSelectSharedTab,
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
                label = "groupInfoSharedTabContent",
            ) { activeTab ->
                if (activeTab == 0) {
                    if (previewMediaRows.isEmpty()) {
                        ChatInfoEmptySharedCard(
                            icon = Icons.Outlined.PhotoLibrary,
                            text = "No photos or videos shared yet",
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
                                                onOpenItem = onOpenMediaItem,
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
                            text = "No links shared yet",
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

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun GroupInfoProfileCard(
    groupName: String,
    groupPhoto: String,
    memberCount: Int,
    creatorLabel: String,
    isAdmin: Boolean,
    onPhotoClick: () -> Unit,
    onEditPhotoClick: () -> Unit,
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
                    GroupAvatar(
                        groupName = groupName,
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(CircleShape)
                            .then(
                                if (groupPhoto.isNotBlank() || isAdmin) {
                                    Modifier.clickable(onClick = onPhotoClick)
                                } else {
                                    Modifier
                                }
                            ),
                        fontSize = 24.sp,
                        groupPhotoUrl = groupPhoto,
                    )
                }

                if (isAdmin) {
                    Surface(
                        onClick = onEditPhotoClick,
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .size(28.dp),
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        border = BorderStroke(
                            width = 2.dp,
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        ),
                        tonalElevation = 0.dp,
                    ) {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PhotoCamera,
                                contentDescription = if (groupPhoto.isBlank()) "Add group photo" else "Change group photo",
                                modifier = Modifier.size(14.dp),
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.width(16.dp))

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    text = groupName.ifBlank { "Group" },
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

                Spacer(Modifier.height(2.dp))

                Text(
                    text = creatorLabel,
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontFamily = GoogleSansFlex,
                        fontSize = 12.5.sp,
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )

                Spacer(Modifier.height(8.dp))

                Surface(
                    shape = RoundedCornerShape(50),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                ) {
                    Text(
                        text = "$memberCount ${if (memberCount == 1) "member" else "members"}",
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontFamily = GoogleSansFlex,
                            fontWeight = FontWeight.SemiBold,
                        ),
                    )
                }
            }
        }
    }
}
