package com.example.inchat.ui.chat

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import com.example.inchat.notification.ActiveConversationTracker
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.inchat.data.model.Message
import com.example.inchat.data.model.User
import com.example.inchat.crypto.EncryptedMessageContentCodec
import com.example.inchat.data.media.toAttachment
import com.example.inchat.ui.theme.GoogleSansFlex
import com.example.inchat.ui.theme.InChatMotion
import com.example.inchat.ui.components.InChatActionDialog
import com.example.inchat.ui.components.InChatExpressiveBackButton
import com.example.inchat.ui.components.InChatSnackbarHost
import com.example.inchat.ui.components.showInChatFeedback
import com.example.inchat.ui.profile.PublicProfileSheetHost
import com.example.inchat.ui.profile.PublicProfileTarget
import com.example.inchat.data.repository.FirebaseServerClock
import com.example.inchat.data.repository.GroupChatRepository
import com.example.inchat.data.repository.UserRepository
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

@OptIn(
    ExperimentalMaterial3Api::class,
    ExperimentalMaterial3ExpressiveApi::class
)
@Composable
fun GroupChatScreen(
    currentUserId: String,
    currentNickname: String,
    groupId: String,
    groupViewModel: GroupChatViewModel,
    initialFocusMessageId: String? = null,
    onBackClick: () -> Unit,
    onGroupInfoClick: () -> Unit = {},
    onOpenPrivateChat: (User) -> Unit = {},
) {

    val context = LocalContext.current
    LaunchedEffect(currentUserId) {
        if (currentUserId.isNotBlank()) {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                ChatLockStore.loadForUser(context, currentUserId)
            }
        }
    }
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
                subtitle = "Confirm your fingerprint or device PIN to open this group",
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
                    subtitle = "Confirm your fingerprint or device PIN to open this group",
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

    LaunchedEffect(groupId, currentUserId) {
        groupViewModel.startListening(
            groupId = groupId,
            currentUserId = currentUserId
        )
    }

    var readCursorCaptureRequested by remember(groupId, currentUserId) {
        mutableStateOf(true)
    }

    DisposableEffect(groupId, currentUserId) {
        ActiveConversationTracker.setActiveChat(groupId, currentUserId)
        onDispose {
            groupViewModel.onTypingChanged(currentUserId, false)
            ActiveConversationTracker.clearActiveChat(groupId, currentUserId)
        }
    }

    val chatTheme = ChatTheme.OCEAN_BLUE

    val group by groupViewModel.group.collectAsState()
    val cachedConversation by groupViewModel.cachedConversation.collectAsState()
    val resolvedGroupName = group?.name?.trim()?.takeIf { it.isNotBlank() }
        ?: cachedConversation?.groupName?.trim()?.takeIf { it.isNotBlank() }
        ?: "Group"
    val messages by groupViewModel.messages.collectAsState()
    val pendingDeleteForMeIds by groupViewModel.pendingDeleteForMeIds.collectAsState()
    val typingMemberIds by groupViewModel.typingMemberIds.collectAsState()
    val encryptedMessages by groupViewModel.encryptedMessages.collectAsState()
    val pendingEncryptedMessages by groupViewModel.pendingEncryptedMessages.collectAsState()

    // Encrypted history stores sender IDs, so resolve only the senders
    // present in this timeline and never expose raw account IDs in the UI.
    val userRepository = remember { UserRepository() }
    val groupChatRepository = remember { GroupChatRepository() }
    val cachedGroupPhoto by groupChatRepository
        .observeGroupPhoto(groupId)
        .collectAsState(initial = groupChatRepository.getCachedGroupPhoto(groupId))
    // Pending intents are authored locally by the current user and do not
    // carry sender metadata. Only committed encrypted history needs name lookup.
    val encryptedSenderIds = remember(encryptedMessages) {
        encryptedMessages.map { it.senderUserId }
            .filter(String::isNotBlank)
            .toSet()
    }
    val legacySenderIds = remember(messages) {
        messages.map { it.senderId }
            .filter(String::isNotBlank)
            .toSet()
    }
    var groupMembersById by remember(groupId) {
        mutableStateOf(
            group?.members?.keys
                .orEmpty()
                .filter { it != currentUserId }
                .mapNotNull { memberId ->
                    userRepository.getCachedUser(memberId)?.let { memberId to it }
                }
                .toMap()
        )
    }

    LaunchedEffect(groupId, group?.members?.keys, encryptedSenderIds, legacySenderIds, currentUserId) {
        val targetMemberIds = (group?.members?.keys.orEmpty() + encryptedSenderIds + legacySenderIds)
            .filter { it.isNotBlank() && it != currentUserId && it !in groupMembersById }
            .sorted()

        targetMemberIds.chunked(6).forEach { batch ->
            val resolvedBatch = coroutineScope {
                batch.map { memberId ->
                    async {
                        memberId to userRepository.getUserByIdFast(memberId)
                    }
                }.awaitAll()
            }
            groupMembersById = groupMembersById + resolvedBatch.mapNotNull { (memberId, user) ->
                user?.let { memberId to it }
            }
        }
    }

    val groupMemberNames = remember(groupMembersById) {
        groupMembersById.mapValues { (_, user) ->
            user.displayName.trim().takeIf(String::isNotBlank)
                ?: user.username.trim().removePrefix("@").takeIf(String::isNotBlank)
                ?: "Group member"
        }
    }

    val groupMemberPhotos = remember(groupMembersById) {
        groupMembersById.mapValues { (uid, user) ->
            user.profilePhotoData
                .ifBlank { user.profilePhotoUrl }
                .ifBlank { userRepository.getCachedPhotoForUser(uid) }
        }
    }

    val liveTargetMemberIds = remember(group?.members?.keys, encryptedSenderIds, currentUserId) {
        (group?.members?.keys.orEmpty() + encryptedSenderIds)
            .filter { it.isNotBlank() && it != currentUserId }
            .sorted()
    }

    var liveMemberPhotos by remember(groupId) {
        mutableStateOf<Map<String, String>>(emptyMap())
    }

    LaunchedEffect(groupId, liveTargetMemberIds) {
        if (liveTargetMemberIds.isEmpty()) {
            liveMemberPhotos = emptyMap()
            return@LaunchedEffect
        }
        coroutineScope {
            liveTargetMemberIds.forEach { memberId ->
                launch {
                    userRepository.observeUserPhoto(memberId).collect { photo ->
                        if (photo.isNotBlank() || liveMemberPhotos.containsKey(memberId)) {
                            liveMemberPhotos = liveMemberPhotos + (memberId to photo)
                        }
                    }
                }
            }
        }
    }

    val effectiveGroupMemberPhotos = remember(groupMemberPhotos, liveMemberPhotos) {
        groupMemberPhotos + liveMemberPhotos
    }

    val mentionCandidates = remember(groupMembersById, group?.members?.keys, currentUserId) {
        val activeKeys = group?.members?.keys.orEmpty()
        groupMembersById.entries
            .filter { (uid, user) ->
                uid != currentUserId &&
                    (activeKeys.isEmpty() || uid in activeKeys) &&
                    user.username.isNotBlank()
            }
            .map { it.value }
    }

    var profileSheetTarget by remember { mutableStateOf<PublicProfileTarget?>(null) }

    PublicProfileSheetHost(
        target = profileSheetTarget,
        currentUserId = currentUserId,
        currentNickname = currentNickname,
        onStartChatClick = { resolvedUser ->
            profileSheetTarget = null
            onOpenPrivateChat(resolvedUser)
        },
        onDismiss = { profileSheetTarget = null },
    )
    val encryptedMessageIds = remember(messages, encryptedMessages, pendingEncryptedMessages) {
        val legacyIds = messages.mapTo(mutableSetOf()) { it.id }
        buildSet {
            encryptedMessages.forEach { encrypted ->
                if (encrypted.messageId !in legacyIds) add(encrypted.messageId)
            }
            pendingEncryptedMessages.forEach { pending ->
                if (pending.messageId !in legacyIds) add(pending.messageId)
            }
        }
    }
    val displayMessages = remember(
        messages,
        encryptedMessages,
        pendingEncryptedMessages,
        pendingDeleteForMeIds,
        groupMemberNames,
        currentUserId,
        currentNickname
    ) {
        val legacyIds = messages.mapTo(mutableSetOf()) { it.id }
        val committedEncryptedIds = encryptedMessages.mapTo(mutableSetOf()) { it.messageId }
        fun resolveReplyTo(replyTo: com.example.inchat.data.model.ReplyTo?): com.example.inchat.data.model.ReplyTo? {
            if (replyTo == null) return null
            if (replyTo.senderId == currentUserId) return replyTo
            val resolved = groupMemberNames[replyTo.senderId]
            return if (!resolved.isNullOrBlank() && resolved != replyTo.senderNickname) {
                replyTo.copy(senderNickname = resolved)
            } else {
                replyTo
            }
        }
        val encryptedRows = encryptedMessages
            .filterNot { it.messageId in legacyIds }
            .map { encrypted ->
                val decoded = EncryptedMessageContentCodec.decode(encrypted.text)
                val sysEvent = when (decoded.controlType) {
                    "disappearing_timer" -> "disappearing_messages"
                    "pin_message" -> "pin_message"
                    else -> ""
                }
                Message(
                    id = encrypted.messageId,
                    senderId = encrypted.senderUserId,
                    senderNickname =
                        if (encrypted.senderUserId == currentUserId) {
                            currentNickname
                        } else {
                            groupMemberNames[encrypted.senderUserId] ?: "Group member"
                        },
                    text = decoded.text,
                    timestamp = encrypted.sentAtMillis,
                    replyTo = resolveReplyTo(decoded.replyTo),
                    forwarded = decoded.forwarded,
                    attachment = decoded.media?.toAttachment(),
                    systemEvent = sysEvent,
                )
            }
        // A pending local intent is shown immediately while key distribution
        // waits for member-device acknowledgements. The committed encrypted row
        // replaces it once the outbox transaction completes.
        val pendingRows = pendingEncryptedMessages
            .filterNot {
                it.messageId in legacyIds || it.messageId in committedEncryptedIds
            }
            .map { pending ->
                val decoded = EncryptedMessageContentCodec.decode(pending.plaintext)
                Message(
                    id = pending.messageId,
                    senderId = currentUserId,
                    senderNickname = currentNickname,
                    text = decoded.text,
                    timestamp = pending.sentAtMillis,
                    replyTo = resolveReplyTo(decoded.replyTo),
                    forwarded = decoded.forwarded,
                    attachment = decoded.media?.toAttachment(),
                )
            }
        val normalizedLegacyMessages = messages.map { msg ->
            val resolvedName = if (msg.senderId == currentUserId) {
                currentNickname
            } else {
                groupMemberNames[msg.senderId]
            }
            val resolvedReply = resolveReplyTo(msg.replyTo)
            val needsNameUpdate = !resolvedName.isNullOrBlank() && resolvedName != msg.senderNickname
            val needsReplyUpdate = resolvedReply != msg.replyTo
            if (needsNameUpdate || needsReplyUpdate) {
                msg.copy(
                    senderNickname = if (needsNameUpdate) resolvedName!! else msg.senderNickname,
                    replyTo = resolvedReply,
                )
            } else {
                msg
            }
        }
        (normalizedLegacyMessages + encryptedRows + pendingRows)
            .filterNot { it.id in pendingDeleteForMeIds }
            .sortedWith(
                compareBy<Message> { it.timestamp }.thenBy { it.id },
            )
    }
    val messagesLoaded by groupViewModel.messagesLoaded.collectAsState()
    val hasOlderMessages by groupViewModel.hasOlderMessages.collectAsState()
    val isLoadingOlderMessages by groupViewModel.isLoadingOlderMessages.collectAsState()
    val replyingTo by groupViewModel.replyingTo.collectAsState()
    val editingMessage by groupViewModel.editingMessage.collectAsState()
    val pendingMessageIds by groupViewModel.pendingMessageIds.collectAsState()
    val isConnected by groupViewModel.isConnected.collectAsState()
    val groupReadTimestamps by groupViewModel.groupReadTimestamps.collectAsState()
    val groupDeliveredTimestamps by groupViewModel.groupDeliveredTimestamps.collectAsState()
    val newMessagesAfterTimestamp by groupViewModel.newMessagesAfterTimestamp.collectAsState()
    val readCursorInitialized by groupViewModel.readCursorInitialized.collectAsState()

    LaunchedEffect(
        displayMessages,
        currentUserId,
        readCursorCaptureRequested,
        readCursorInitialized
    ) {
        if (!readCursorCaptureRequested || !readCursorInitialized) {
            return@LaunchedEffect
        }

        val newestTimestamp =
            displayMessages
                .filter { it.senderId != currentUserId }
                .maxOfOrNull { it.timestamp }
                ?: 0L

        groupViewModel.markGroupRead(
            currentUserId = currentUserId,
            timestamp = newestTimestamp
        )
    }

    LaunchedEffect(currentUserId, groupId) {
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            DisappearingMessagesStore.getTimer(context, currentUserId, groupId)
            DisappearingMessagesStore.purgeExpiredMessages(context, currentUserId, groupId, isGroup = true)
            PinnedMessageStore.getPinnedMessageId(currentUserId, groupId)
            ChatMuteStore.loadForUser(context, currentUserId)
            StarredMessagesStore.loadForChat(context, currentUserId, groupId)
        }
    }
    val mutedUntilByChatKey by ChatMuteStore.mutedUntilByChatKey.collectAsState()
    val isGroupMuted = ChatMuteStore.isMutedValue(
        mutedUntilByChatKey[ChatMuteStore.chatKey(currentUserId, groupId)]
    )
    val disappearingTimers by DisappearingMessagesStore.timersByChatKey.collectAsState()
    val disappearingEnabledAtMap by DisappearingMessagesStore.enabledAtByChatKey.collectAsState()
    val disappearingEventsMap by DisappearingMessagesStore.eventsByChatKey.collectAsState()
    val disappearingKey = DisappearingMessagesStore.chatKey(currentUserId, groupId)
    val disappearingTimer = disappearingTimers[disappearingKey] ?: DisappearingTimer.OFF
    val disappearingEnabledAt = disappearingEnabledAtMap[disappearingKey] ?: 0L
    val disappearingEvents = disappearingEventsMap[disappearingKey].orEmpty()
    val activeDisplayMessages = remember(displayMessages, disappearingTimer, disappearingEnabledAt, disappearingEvents) {
        val filtered = DisappearingMessagesStore.filterMessages(displayMessages, disappearingTimer, disappearingEnabledAt)
        if (disappearingEvents.isEmpty()) {
            filtered
        } else {
            (filtered + disappearingEvents).sortedWith(
                compareBy<Message> { it.timestamp }.thenBy { it.id }
            )
        }
    }
    val starredByChatKey by StarredMessagesStore.starredByChatKey.collectAsState()
    val starredMessageIds = remember(starredByChatKey, currentUserId, groupId) {
        starredByChatKey[StarredMessagesStore.chatKey(currentUserId, groupId)]
            .orEmpty()
            .mapTo(HashSet()) { it.messageId }
    }

    var messageText by rememberSaveable(currentUserId, groupId) {
        mutableStateOf(ChatDraftStore.getDraft(currentUserId, groupId))
    }
    var draftBeforeEdit by rememberSaveable(groupId) { mutableStateOf<String?>(null) }
    var messageForActions by rememberSaveable(groupId) { mutableStateOf<String?>(null) }
    var messageActionsBounds by remember { mutableStateOf<IntRect?>(null) }
    var actionMessage by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedMessageIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    LaunchedEffect(activeDisplayMessages) {
        if (selectedMessageIds.isNotEmpty()) {
            val visibleIds = activeDisplayMessages.mapTo(HashSet()) { it.id }
            val pruned = selectedMessageIds.intersect(visibleIds)
            if (pruned.size != selectedMessageIds.size) {
                selectedMessageIds = pruned
            }
        }
    }
    var messagesToForward by remember { mutableStateOf<List<Message>>(emptyList()) }
    val pinnedByChatKey by PinnedMessageStore.pinnedByChatKey.collectAsState()
    val pinnedMessageId = pinnedByChatKey["$currentUserId:$groupId"]
        ?: remember(currentUserId, groupId) {
            PinnedMessageStore.getPinnedMessageId(currentUserId, groupId)
        }
    var pinnedFocusMessageId by remember(groupId, initialFocusMessageId) {
        mutableStateOf(initialFocusMessageId?.takeIf { it.isNotBlank() })
    }
    var initialFocusHandled by rememberSaveable(groupId, initialFocusMessageId) {
        mutableStateOf(false)
    }
    LaunchedEffect(initialFocusMessageId, messagesLoaded, hasOlderMessages, isLoadingOlderMessages, activeDisplayMessages.size) {
        val targetId = initialFocusMessageId?.takeIf { it.isNotBlank() } ?: return@LaunchedEffect
        if (messagesLoaded && activeDisplayMessages.none { it.id == targetId } && hasOlderMessages && !isLoadingOlderMessages) {
            groupViewModel.loadOlderMessages()
        }
    }
    LaunchedEffect(initialFocusMessageId, messagesLoaded, activeDisplayMessages.size) {
        if (
            !initialFocusHandled &&
            !initialFocusMessageId.isNullOrBlank() &&
            activeDisplayMessages.any { it.id == initialFocusMessageId }
        ) {
            initialFocusHandled = true
            pinnedFocusMessageId = initialFocusMessageId
        }
    }
    LaunchedEffect(pinnedFocusMessageId, activeDisplayMessages.size) {
        val targetId = pinnedFocusMessageId ?: return@LaunchedEffect
        if (activeDisplayMessages.any { it.id == targetId }) {
            kotlinx.coroutines.delay(2200)
            if (pinnedFocusMessageId == targetId) {
                pinnedFocusMessageId = null
            }
        }
    }
    val pinnedMessage = remember(activeDisplayMessages, pinnedMessageId) {
        pinnedMessageId?.let { id -> activeDisplayMessages.firstOrNull { it.id == id } }
    }
    LaunchedEffect(messagesLoaded, hasOlderMessages, activeDisplayMessages, pinnedMessageId) {
        val currentPinned = pinnedMessageId ?: return@LaunchedEffect
        if (messagesLoaded && !hasOlderMessages && activeDisplayMessages.none { it.id == currentPinned }) {
            PinnedMessageStore.unpinMessage(currentUserId, groupId)
        }
    }
    var isSearching by rememberSaveable(groupId) { mutableStateOf(false) }
    var searchQuery by rememberSaveable(groupId) { mutableStateOf("") }
    var activeSearchMatchIndex by remember(groupId) { mutableIntStateOf(0) }
    var failedMessageForRetry by remember { mutableStateOf<Message?>(null) }
    var showClearChatConfirmation by rememberSaveable { mutableStateOf(false) }
    var showDeleteSelectedForMeConfirmation by rememberSaveable { mutableStateOf(false) }
    var showDeleteSelectedForEveryoneConfirmation by rememberSaveable { mutableStateOf(false) }
    var overflowExpanded by rememberSaveable { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()
    var pendingUndoDeleteIds by remember(groupId) { mutableStateOf<Set<String>>(emptySet()) }

    fun showFeedback(message: String) {
        coroutineScope.launch {
            snackbarHostState.showInChatFeedback(message)
        }
    }

    fun requestDeleteForMeWithUndo(ids: Set<String>) {
        if (ids.isEmpty()) return
        if (pendingUndoDeleteIds.isNotEmpty()) {
            val previousIds = pendingUndoDeleteIds
            pendingUndoDeleteIds = emptySet()
            snackbarHostState.currentSnackbarData?.dismiss()
            groupViewModel.deleteMessagesForMe(previousIds) { _, _ -> }
        }
        val stageError = groupViewModel.stageDeleteForMe(ids)
        if (stageError != null) {
            actionMessage = stageError
            return
        }
        pendingUndoDeleteIds = ids
        coroutineScope.launch {
            val label = if (ids.size == 1) "Message deleted for you" else "${ids.size} messages deleted for you"
            val result = snackbarHostState.showSnackbar(
                message = label,
                actionLabel = "Undo",
                duration = SnackbarDuration.Short,
            )
            if (pendingUndoDeleteIds == ids) {
                pendingUndoDeleteIds = emptySet()
                if (result == SnackbarResult.ActionPerformed) {
                    groupViewModel.undoDeleteForMe(ids)
                } else {
                    groupViewModel.deleteMessagesForMe(ids) { success, error ->
                        if (success) {
                            StarredMessagesStore.removeStars(context, currentUserId, groupId, ids)
                        } else {
                            actionMessage = error ?: "We could not delete this message for you. Please try again."
                        }
                    }
                }
            }
        }
    }

    DisposableEffect(groupId) {
        onDispose {
            if (pendingUndoDeleteIds.isNotEmpty()) {
                val idsToCommit = pendingUndoDeleteIds
                pendingUndoDeleteIds = emptySet()
                groupViewModel.deleteMessagesForMe(idsToCommit) { _, _ -> }
            }
        }
    }

    fun toggleMessageSelection(message: Message) {
        selectedMessageIds = if (message.id in selectedMessageIds) {
            selectedMessageIds - message.id
        } else {
            selectedMessageIds + message.id
        }
    }

    val searchMatchIds = remember(activeDisplayMessages, searchQuery, isSearching) {
        val q = searchQuery.trim()
        if (!isSearching || q.isEmpty()) {
            emptyList()
        } else {
            activeDisplayMessages
                .filter { it.systemEvent.isBlank() && it.text.contains(q, ignoreCase = true) }
                .map { it.id }
                .asReversed()
        }
    }
    val safeSearchMatchIndex = if (searchMatchIds.isEmpty()) 0 else activeSearchMatchIndex.coerceIn(0, searchMatchIds.lastIndex)
    val activeSearchMatchMessageId = searchMatchIds.getOrNull(safeSearchMatchIndex)

    BackHandler {
        if (selectedMessageIds.isNotEmpty()) {
            selectedMessageIds = emptySet()
        } else if (isSearching) {
            isSearching = false
            searchQuery = ""
            activeSearchMatchIndex = 0
        } else {
            onBackClick()
        }
    }

    val actionTarget =
        messageForActions?.let { id ->
            displayMessages.firstOrNull { it.id == id }
        }

    actionTarget?.let { message ->
        val isMember = group?.let { currentUserId in it.members.keys } != false
        val canReact =
            isMember &&
                message.id !in pendingMessageIds &&
                message.systemEvent.isBlank() &&
                message.attachment?.viewOnce != true &&
                message.text != "Unable to decrypt message"

        ChatMessageActionsDialog(
            message = message,
            isOwnMessage = message.senderId == currentUserId,
            anchorBounds = messageActionsBounds,
            isEncryptedMessage = message.id in encryptedMessageIds,
            currentReaction = message.reactions[currentUserId],
            onReact = if (canReact) {
                { reaction ->
                    messageForActions = null
                    messageActionsBounds = null
                    groupViewModel.toggleReaction(
                        messageId = message.id,
                        reaction = reaction,
                        currentUserId = currentUserId,
                    )
                }
            } else {
                null
            },
            reactorNames = groupMemberNames + (currentUserId to "You"),
            readTimestamp =
                groupReadTimestamps.values
                    .filter { it >= message.timestamp && message.timestamp > 0L }
                    .maxOrNull()
                    ?: 0L,
            seenByCount =
                if (message.senderId == currentUserId && message.timestamp > 0L) {
                    groupReadTimestamps.values.count { it >= message.timestamp }
                } else {
                    0
                },
            onReply = {
                messageForActions = null
                messageActionsBounds = null
                if (editingMessage != null) {
                    groupViewModel.clearEditingMessage()
                    messageText = draftBeforeEdit.orEmpty()
                    draftBeforeEdit = null
                }
                groupViewModel.setReplyingTo(message)
            },
            onEdit = {
                messageForActions = null
                messageActionsBounds = null
                if (draftBeforeEdit == null) {
                    draftBeforeEdit = messageText
                }
                messageText = message.text
                groupViewModel.setEditingMessage(
                    message = message,
                    currentUserId = currentUserId
                )
            },
            onDeleteForMe = {
                messageForActions = null
                messageActionsBounds = null
                requestDeleteForMeWithUndo(setOf(message.id))
            },
            onDeleteForEveryone = {
                messageForActions = null
                messageActionsBounds = null
                groupViewModel.deleteMessagesForEveryone(
                    messageIds = setOf(message.id),
                    currentUserId = currentUserId
                ) { success, error ->
                    if (success) {
                        StarredMessagesStore.removeStar(context, currentUserId, groupId, message.id)
                    } else {
                        actionMessage = error ?: "We could not delete this message for everyone. Please try again."
                    }
                }
            },
            onSelectMessages = {
                messageForActions = null
                messageActionsBounds = null
                toggleMessageSelection(message)
            },
            onForward = {
                messageForActions = null
                messageActionsBounds = null
                messagesToForward = listOf(message)
            },
            isPinned = message.id == pinnedMessageId,
            onPinToggle = {
                val wasPinned = message.id == pinnedMessageId
                messageForActions = null
                messageActionsBounds = null
                if (wasPinned) {
                    PinnedMessageStore.unpinMessage(currentUserId, groupId)
                    groupViewModel.sendPinMessageUpdate(
                        targetMessageId = "",
                        currentUserId = currentUserId,
                        senderNickname = currentNickname,
                    )
                    showFeedback("Message unpinned")
                } else {
                    PinnedMessageStore.pinMessage(currentUserId, groupId, message.id)
                    groupViewModel.sendPinMessageUpdate(
                        targetMessageId = message.id,
                        currentUserId = currentUserId,
                        senderNickname = currentNickname,
                    )
                    showFeedback("Message pinned")
                }
            },
            isStarred = message.id in starredMessageIds,
            onStarToggle = {
                val wasStarred = message.id in starredMessageIds
                messageForActions = null
                messageActionsBounds = null
                StarredMessagesStore.toggleStar(context, currentUserId, groupId, message)
                showFeedback(if (wasStarred) "Removed from starred" else "Message starred")
            },
            onDismiss = {
                messageForActions = null
                messageActionsBounds = null
            },
            onCopied = { showFeedback("Copied") }
        )
    }

    if (messagesToForward.isNotEmpty()) {
        ForwardMessageDialog(
            messages = messagesToForward,
            currentUserId = currentUserId,
            currentNickname = currentNickname,
            excludedChatId = groupId,
            onDismiss = { messagesToForward = emptyList() },
            onForwarded = { targetName ->
                messagesToForward = emptyList()
                selectedMessageIds = emptySet()
                showFeedback("Forwarded to $targetName")
            },
            onError = { err ->
                messagesToForward = emptyList()
                actionMessage = err
            },
        )
    }

    actionMessage?.let { message ->
        InChatActionDialog(
            title = "InChat",
            description = message,
            confirmLabel = "OK",
            confirmIcon = Icons.Outlined.Info,
            confirmDestructive = false,
            showCancel = false,
            onConfirm = { actionMessage = null },
            onDismiss = { actionMessage = null }
        )
    }

    ChatWallpaper(
        theme = chatTheme,
        modifier = Modifier.fillMaxSize(),
    ) {
    androidx.compose.runtime.CompositionLocalProvider(LocalDrawChatWallpaper provides false) {
    Scaffold(
        modifier = Modifier.imePadding(),
        snackbarHost = { InChatSnackbarHost(snackbarHostState) },
        containerColor = Color.Transparent,
        topBar = {
            AnimatedContent(
                targetState = when {
                    selectedMessageIds.isNotEmpty() -> 0
                    isSearching -> 1
                    else -> 2
                },
                transitionSpec = {
                    (
                        fadeIn(animationSpec = InChatMotion.effects(150)) +
                            slideInVertically(
                                animationSpec = InChatMotion.navigationSpring(),
                                initialOffsetY = { it / 8 }
                            )
                        ) togetherWith (
                        fadeOut(animationSpec = InChatMotion.effects(110)) +
                            slideOutVertically(
                                animationSpec = InChatMotion.navigationSpring(),
                                targetOffsetY = { -it / 8 }
                            )
                        )
                },
                label = "groupChatTopBar"
            ) { barMode ->
                when (barMode) {
                    0 -> {
                        val selectedMessages = displayMessages.filter { it.id in selectedMessageIds }
                        val now = FirebaseServerClock.now()
                        val selectedAreAllOwn = selectedMessages.size == selectedMessageIds.size &&
                            selectedMessages.all { msg ->
                                msg.id !in encryptedMessageIds &&
                                    msg.senderId == currentUserId &&
                                    msg.timestamp > 0L &&
                                    (now - msg.timestamp).coerceAtLeast(0L) < DELETE_FOR_EVERYONE_WINDOW_MS
                            }
                        val forwardableSelected = selectedMessages
                            .filter { it.systemEvent.isBlank() && it.attachment?.viewOnce != true }
                            .sortedWith(compareBy<Message> { it.timestamp }.thenBy { it.id })
                        MessageSelectionTopBar(
                            selectedCount = selectedMessageIds.size,
                            canDeleteForEveryone = selectedAreAllOwn,
                            canCopy = selectedMessages.any { it.text.isNotBlank() },
                            canForward = forwardableSelected.isNotEmpty(),
                            onClose = { selectedMessageIds = emptySet() },
                            onCopy = {
                                val copiedText = selectedMessages
                                    .sortedBy { it.timestamp }
                                    .mapNotNull { it.text.takeIf(String::isNotBlank) }
                                    .joinToString("\n")
                                if (copiedText.isNotBlank()) {
                                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    clipboard.setPrimaryClip(ClipData.newPlainText("InChat messages", copiedText))
                                    showFeedback("Copied")
                                }
                                selectedMessageIds = emptySet()
                            },
                            onForward = {
                                if (forwardableSelected.isNotEmpty()) {
                                    messagesToForward = forwardableSelected
                                }
                            },
                            onDeleteForMe = {
                                showDeleteSelectedForMeConfirmation = true
                            },
                            onDeleteForEveryone = {
                                showDeleteSelectedForEveryoneConfirmation = true
                            },
                            containerColor = chatTheme.backgroundAccentColor,
                            contentColor = chatTheme.chromeOnContainerColor,
                        )
                    }

                    1 -> {
                        ChatSearchTopBar(
                            query = searchQuery,
                            onQueryChange = {
                                searchQuery = it
                                activeSearchMatchIndex = 0
                            },
                            matchCount = searchMatchIds.size,
                            currentMatchPosition = if (searchMatchIds.isEmpty()) 0 else safeSearchMatchIndex + 1,
                            onPreviousMatch = {
                                if (searchMatchIds.isNotEmpty()) {
                                    activeSearchMatchIndex = (safeSearchMatchIndex + 1) % searchMatchIds.size
                                }
                            },
                            onNextMatch = {
                                if (searchMatchIds.isNotEmpty()) {
                                    activeSearchMatchIndex = (safeSearchMatchIndex - 1 + searchMatchIds.size) % searchMatchIds.size
                                }
                            },
                            onClose = {
                                isSearching = false
                                searchQuery = ""
                                activeSearchMatchIndex = 0
                            },
                            containerColor = chatTheme.backgroundAccentColor,
                            contentColor = chatTheme.chromeOnContainerColor,
                        )
                    }

                    else -> {
                        TopAppBar(
                            navigationIcon = {
                                InChatExpressiveBackButton(
                                    onClick = onBackClick,
                                    containerColor = chatTheme.chromeContainerColor,
                                    contentColor = chatTheme.chromeOnContainerColor,
                                )
                            },
                            title = {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 4.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    val gcBubbleInteraction = remember { MutableInteractionSource() }
                                    val gcBubblePressed by gcBubbleInteraction.collectIsPressedAsState()
                                    val gcBubbleScale = remember { Animatable(1f) }
                                    val gcFastSpatialSpec = MaterialTheme.motionScheme.fastSpatialSpec<Float>()
                                    LaunchedEffect(gcBubblePressed) {
                                        if (gcBubblePressed) {
                                            gcBubbleScale.animateTo(0.94f, animationSpec = tween(70))
                                        } else {
                                            gcBubbleScale.animateTo(1f, animationSpec = gcFastSpatialSpec)
                                        }
                                    }
                                    val gcBubbleColor by animateColorAsState(
                                        targetValue = if (gcBubblePressed) {
                                            chatTheme.statusAccentColor.copy(alpha = 0.20f)
                                        } else {
                                            chatTheme.chromeContainerColor
                                        },
                                        animationSpec = MaterialTheme.motionScheme.fastEffectsSpec(),
                                        label = "gc_header_bubble_color",
                                    )
                                    Surface(
                                        onClick = {
                                            coroutineScope.launch {
                                                gcBubbleScale.animateTo(0.94f, animationSpec = tween(60))
                                                gcBubbleScale.animateTo(1f, animationSpec = gcFastSpatialSpec)
                                            }
                                            onGroupInfoClick()
                                        },
                                        interactionSource = gcBubbleInteraction,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 42.dp)
                                            .graphicsLayer {
                                                scaleX = gcBubbleScale.value
                                                scaleY = gcBubbleScale.value
                                            },
                                        shape = CircleShape,
                                        color = gcBubbleColor,
                                        shadowElevation = 0.dp,
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(
                                                start = 3.dp,
                                                top = 3.dp,
                                                end = 14.dp,
                                                bottom = 3.dp,
                                            ),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            GroupAvatar(
                                                groupName = resolvedGroupName,
                                                modifier = Modifier.size(36.dp),
                                                fontSize = 15.sp,
                                                groupPhotoUrl = group?.groupPhotoData
                                                    ?.ifBlank { group?.groupPhotoUrl.orEmpty() }
                                                    ?.ifBlank { cachedGroupPhoto }
                                                    ?: cachedGroupPhoto,
                                            )

                                            Spacer(Modifier.width(10.dp))

                                            Column(modifier = Modifier.weight(1f)) {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(5.dp),
                                                ) {
                                                    Text(
                                                        text = resolvedGroupName,
                                                        modifier = Modifier.weight(1f, fill = false),
                                                        fontFamily = GoogleSansFlex,
                                                        fontWeight = FontWeight.SemiBold,
                                                        fontSize = 14.5.sp,
                                                        lineHeight = 17.sp,
                                                        color = chatTheme.chromeOnContainerColor,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                    )
                                                    if (disappearingTimer != DisappearingTimer.OFF) {
                                                        Icon(
                                                            imageVector = Icons.Outlined.Timer,
                                                            contentDescription = "Disappearing messages: ${disappearingTimer.label}",
                                                            modifier = Modifier.size(14.dp),
                                                            tint = chatTheme.statusAccentColor,
                                                        )
                                                    }
                                                    if (isGroupMuted) {
                                                        Icon(
                                                            imageVector = Icons.Outlined.NotificationsOff,
                                                            contentDescription = "Muted",
                                                            modifier = Modifier.size(14.dp),
                                                            tint = chatTheme.secondaryTextColor,
                                                        )
                                                    }
                                                }
                                                val typingSummary = when (typingMemberIds.size) {
                                                    0 -> null
                                                    1 -> {
                                                        val typerId = typingMemberIds.first()
                                                        val typerName = groupMemberNames[typerId]
                                                        if (!typerName.isNullOrBlank()) {
                                                            "$typerName is typing…"
                                                        } else {
                                                            "Someone is typing…"
                                                        }
                                                    }
                                                    else -> "${typingMemberIds.size} people typing…"
                                                }
                                                val memberNamesSubtitle = remember(
                                                    group?.members?.keys,
                                                    groupMemberNames,
                                                    currentUserId,
                                                    cachedConversation?.memberCount,
                                                    isConnected,
                                                ) {
                                                    val activeKeys = group?.members?.keys.orEmpty()
                                                    val otherNames = activeKeys
                                                        .asSequence()
                                                        .filter { it != currentUserId }
                                                        .mapNotNull { uid -> groupMemberNames[uid]?.takeIf { it.isNotBlank() } }
                                                        .sortedWith(String.CASE_INSENSITIVE_ORDER)
                                                        .toList()
                                                    val cachedCount = cachedConversation?.memberCount ?: 0L
                                                    when {
                                                        otherNames.isNotEmpty() -> {
                                                            if (currentUserId in activeKeys) {
                                                                (otherNames + "You").joinToString(", ")
                                                            } else {
                                                                otherNames.joinToString(", ")
                                                            }
                                                        }
                                                        activeKeys.size == 1 && currentUserId in activeKeys -> "You"
                                                        activeKeys.isNotEmpty() -> "${activeKeys.size} members"
                                                        cachedCount > 0L -> if (cachedCount == 1L) "1 member" else "$cachedCount members"
                                                        !isConnected -> "Connecting…"
                                                        else -> ""
                                                    }
                                                }
                                                val effectiveSubtitle = typingSummary ?: memberNamesSubtitle
                                                if (effectiveSubtitle.isNotBlank()) {
                                                    Text(
                                                        text = effectiveSubtitle,
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = if (typingSummary != null) {
                                                            chatTheme.statusAccentColor
                                                        } else {
                                                            chatTheme.secondaryTextColor
                                                        },
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            },
                            actions = {
                                Box(modifier = Modifier.padding(end = 8.dp)) {
                                    FilledTonalIconButton(
                                        onClick = { overflowExpanded = true },
                                        shapes = IconButtonDefaults.shapes(),
                                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                                            containerColor = chatTheme.chromeContainerColor,
                                            contentColor = chatTheme.chromeOnContainerColor,
                                        ),
                                        modifier = Modifier.size(width = 50.dp, height = 42.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.MoreVert,
                                            contentDescription = "More group chat options",
                                            modifier = Modifier.size(20.dp),
                                        )
                                    }
                                    ChatOverflowMenu(
                                        expanded = overflowExpanded,
                                        onDismissRequest = { overflowExpanded = false },
                                        onSearchClick = {
                                            isSearching = true
                                            activeSearchMatchIndex = 0
                                        },
                                        onClearChatClick = {
                                            showClearChatConfirmation = true
                                        },
                                    )
                                }
                            },
                            colors = TopAppBarDefaults.topAppBarColors(
                                containerColor = Color.Transparent,
                                scrolledContainerColor = Color.Transparent,
                                titleContentColor = chatTheme.chromeOnContainerColor,
                                navigationIconContentColor = chatTheme.chromeOnContainerColor,
                            )
                        )
                    }
                }
            }
        },
        bottomBar = {
            val isConfirmedRemoved = group?.let { currentUserId !in it.members.keys } == true
            if (isConfirmedRemoved) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    shape = RoundedCornerShape(22.dp),
                    color = chatTheme.chromeContainerColor,
                ) {
                    Text(
                        text = "You are no longer a member of this group.",
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        color = chatTheme.secondaryTextColor,
                    )
                }
            } else {
                GroupChatComposer(
                    messageText = messageText,
                    onMessageTextChange = { updated ->
                        messageText = updated
                        if (editingMessage == null) {
                            ChatDraftStore.setDraft(currentUserId, groupId, updated)
                        }
                    },
                    groupId = groupId,
                    currentUserId = currentUserId,
                    currentNickname = currentNickname,
                    groupViewModel = groupViewModel,
                    mentionCandidates = mentionCandidates,
                    replyingTo = replyingTo?.let { replyMsg ->
                        val resolved = if (replyMsg.senderId != currentUserId) {
                            groupMemberNames[replyMsg.senderId]
                        } else {
                            null
                        }
                        if (!resolved.isNullOrBlank()) replyMsg.copy(senderNickname = resolved) else replyMsg
                    },
                    editingMessage = editingMessage,
                    onClearReply = {
                        groupViewModel.clearReplyingTo()
                    },
                    onClearEdit = {
                        groupViewModel.clearEditingMessage()
                        messageText = draftBeforeEdit.orEmpty()
                        draftBeforeEdit = null
                    },
                    onActionMessage = { actionMessage = it },
                    onMessageSent = {
                        messageText = ""
                        ChatDraftStore.clearDraft(currentUserId, groupId)
                    },
                    chatTheme = chatTheme,
                )
            }
        }
    ) { innerPadding ->

        Box(
            modifier = Modifier.fillMaxSize(),
        ) {
            Box(
                modifier = Modifier.fillMaxSize()
            ) {
        androidx.compose.runtime.key(groupId) {
        ChatMessageList(
            messages = activeDisplayMessages,
            messagesLoaded = messagesLoaded,
            hasOlderMessages = hasOlderMessages,
            isLoadingOlderMessages = isLoadingOlderMessages,
            onLoadOlderMessages = groupViewModel::loadOlderMessages,
            currentUserId = currentUserId,
            searchQuery = if (isSearching) searchQuery else "",
            activeSearchMatchMessageId = activeSearchMatchMessageId,
            focusedMessageId = pinnedFocusMessageId,
            otherUserNickname = resolvedGroupName,
            blockState = BlockState.NONE,
            messagingBlocked = false,
            otherUserDeliveredTimestamp = group?.members?.keys
                .orEmpty()
                .filter { it != currentUserId }
                .map { memberId -> groupDeliveredTimestamps[memberId] ?: 0L }
                .takeIf { it.isNotEmpty() }
                ?.maxOrNull()
                ?: 0L,
            otherUserReadTimestamp = group?.members?.keys
                .orEmpty()
                .filter { it != currentUserId }
                .map { memberId -> groupReadTimestamps[memberId] ?: 0L }
                .takeIf { it.isNotEmpty() }
                ?.maxOrNull()
                ?: 0L,
            pendingMessageIds = pendingMessageIds,
            isConnected = isConnected,
            isOtherUserTyping = typingMemberIds.isNotEmpty(),
            showSenderNames = true,
            senderPhotosByUserId = effectiveGroupMemberPhotos,
            newMessagesAfterTimestamp = newMessagesAfterTimestamp,
            chatTheme = chatTheme,
            onReply = { message ->
                if (editingMessage != null) {
                    groupViewModel.clearEditingMessage()
                    messageText = draftBeforeEdit.orEmpty()
                    draftBeforeEdit = null
                }
                // Replies travel inside the encrypted content envelope.
                // Encrypted messages remain replyable although edit/reaction
                // operations are intentionally unavailable at present.
                groupViewModel.setReplyingTo(message)
            },
            onMediaReply = if (group?.let { currentUserId !in it.members.keys } != true) {
                { targetMessage, replyText, onReplyResult ->
                    var callbackSent = false
                    groupViewModel.sendMessage(
                        text = replyText,
                        currentUserId = currentUserId,
                        senderNickname = currentNickname,
                        replyOverride = targetMessage,
                        onQueued = {
                            if (!callbackSent) {
                                callbackSent = true
                                onReplyResult(true, null)
                            }
                        },
                        onResult = { success, error ->
                            if (!callbackSent) {
                                callbackSent = true
                                onReplyResult(success && error == null, error)
                            } else if (!error.isNullOrBlank()) {
                                actionMessage = error
                            }
                        },
                    )
                }
            } else {
                null
            },
            onLongClick = { message ->
                // A not-yet-distributed encrypted intent is immutable while
                // its key-acknowledgement gate is pending.
                if (message.id !in pendingMessageIds) {
                    messageForActions = message.id
                }
            },
            onLongClickWithBounds = { message, bounds ->
                if (message.id !in pendingMessageIds) {
                    messageActionsBounds = bounds
                    messageForActions = message.id
                }
            },
            onReactionClick = { message, reaction ->
                groupViewModel.toggleReaction(
                    messageId = message.id,
                    reaction = reaction,
                    currentUserId = currentUserId
                )
            },
            innerPadding = PaddingValues(
                top = innerPadding.calculateTopPadding(),
                bottom = innerPadding.calculateBottomPadding(),
            ),
            selectedMessageIds = selectedMessageIds,
            starredMessageIds = starredMessageIds,
            actionTargetMessageId = messageForActions,
            onToggleMessageSelection = ::toggleMessageSelection,
            onFailedMessageClick = { failedMessageForRetry = it },
            onSenderClick = { message ->
                val cached = groupMembersById[message.senderId]
                profileSheetTarget = if (cached != null) {
                    PublicProfileTarget.ByUser(cached)
                } else {
                    PublicProfileTarget.ByUserId(
                        userId = message.senderId,
                        fallbackName = message.senderNickname,
                    )
                }
            },
            onMentionClick = { mentionedUsername ->
                val member = groupMembersById.values.firstOrNull {
                    it.username.equals(mentionedUsername, ignoreCase = true)
                }
                profileSheetTarget = if (member != null) {
                    PublicProfileTarget.ByUser(member)
                } else {
                    PublicProfileTarget.ByUsername(mentionedUsername)
                }
            },
        )
        }
            }
            if (selectedMessageIds.isEmpty() && !isSearching) {
                Column(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .padding(top = innerPadding.calculateTopPadding()),
                ) {
                    PinnedMessageBanner(
                        pinnedMessage = pinnedMessage,
                        onClick = {
                            pinnedMessage?.let { pinnedFocusMessageId = it.id }
                        },
                        onUnpin = {
                            PinnedMessageStore.unpinMessage(currentUserId, groupId)
                            groupViewModel.sendPinMessageUpdate(
                                targetMessageId = "",
                                currentUserId = currentUserId,
                                senderNickname = currentNickname,
                            )
                            showFeedback("Message unpinned")
                        },
                        chatTheme = chatTheme,
                    )
                    DisappearingMessagesBanner(
                        timer = disappearingTimer,
                        onClick = onGroupInfoClick,
                        chatTheme = chatTheme,
                    )
                }
            }
        }

        if (showClearChatConfirmation) {
            ClearChatConfirmationDialog(
                title = "Clear group chat?",
                description = "This will clear the messages from your chat only. Other group members will still see them.",
                onConfirm = {
                    showClearChatConfirmation = false
                    pendingUndoDeleteIds = emptySet()
                    snackbarHostState.currentSnackbarData?.dismiss()
                    groupViewModel.clearChatForMe { success, error ->
                        if (success) {
                            StarredMessagesStore.clearChat(context, currentUserId, groupId)
                        }
                        actionMessage = if (success) {
                            "Your group chat has been cleared."
                        } else {
                            error ?: "We could not clear the group chat. Please try again."
                        }
                    }
                },
                onDismiss = { showClearChatConfirmation = false }
            )
        }

        if (showDeleteSelectedForMeConfirmation) {
            InChatActionDialog(
                title = "Delete these messages for you?",
                description = "These messages will be deleted from your chat only. Other group members will still see them.",
                titleIcon = Icons.Outlined.DeleteSweep,
                confirmLabel = "Delete for me",
                confirmIcon = Icons.Outlined.DeleteSweep,
                onConfirm = {
                    showDeleteSelectedForMeConfirmation = false
                    val ids = selectedMessageIds
                    selectedMessageIds = emptySet()
                    requestDeleteForMeWithUndo(ids)
                },
                onDismiss = { showDeleteSelectedForMeConfirmation = false }
            )
        }

        if (showDeleteSelectedForEveryoneConfirmation) {
            InChatActionDialog(
                title = "Delete these messages for everyone?",
                description = "These messages will be deleted for everyone in this group. You cannot undo this.",
                titleIcon = Icons.Outlined.DeleteSweep,
                confirmLabel = "Delete for everyone",
                confirmIcon = Icons.Outlined.DeleteSweep,
                onConfirm = {
                    showDeleteSelectedForEveryoneConfirmation = false
                    val ids = selectedMessageIds
                    groupViewModel.deleteMessagesForEveryone(ids, currentUserId) { success, error ->
                        selectedMessageIds = emptySet()
                        if (success) {
                            StarredMessagesStore.removeStars(context, currentUserId, groupId, ids)
                        } else {
                            actionMessage = error
                                ?: "We could not delete the selected messages. Please try again."
                        }
                    }
                },
                onDismiss = { showDeleteSelectedForEveryoneConfirmation = false }
            )
        }

        failedMessageForRetry?.let { failedMsg ->
            InChatActionDialog(
                title = "Message not sent",
                description = "This message hasn't been delivered yet. Retry sending it now?",
                titleIcon = Icons.Outlined.Info,
                confirmLabel = "Retry",
                confirmIcon = Icons.Outlined.Info,
                confirmDestructive = false,
                onConfirm = {
                    failedMessageForRetry = null
                    groupViewModel.retryPendingMessage(
                        message = failedMsg,
                        currentUserId = currentUserId,
                        senderNickname = currentNickname
                    ) { success, error ->
                        if (!success) {
                            actionMessage = error ?: "Could not resend this message."
                        }
                    }
                },
                onDismiss = { failedMessageForRetry = null }
            )
        }
    }
    }
    }
}