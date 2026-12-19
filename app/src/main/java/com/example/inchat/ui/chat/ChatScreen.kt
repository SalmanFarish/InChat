package com.example.inchat.ui.chat

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import com.example.inchat.calls.CallHistoryStore
import com.example.inchat.calls.CallLogEntry
import com.example.inchat.calls.CallOutcome
import com.example.inchat.calls.InChatCallCoordinator
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Info
import com.example.inchat.ui.components.InChatActionDialog
import com.example.inchat.ui.components.InChatSnackbarHost
import com.example.inchat.ui.components.showInChatFeedback
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.inchat.data.model.Message
import com.example.inchat.data.model.User
import com.example.inchat.data.repository.ChatAppearanceRepository
import com.example.inchat.data.repository.ChatRequestStatus
import com.example.inchat.data.repository.FirebaseServerClock
import com.example.inchat.data.repository.UserRepository
import com.example.inchat.data.repository.ChatRepository
import com.example.inchat.notification.ActiveConversationTracker
import com.example.inchat.ui.profile.PublicProfileSheetHost
import com.example.inchat.ui.profile.PublicProfileTarget
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import com.example.inchat.ui.theme.InChatMotion

@OptIn(
    ExperimentalMaterial3Api::class,
    ExperimentalFoundationApi::class
)
@Composable
fun ChatScreen(
    currentUserId: String,
    currentNickname: String,
    otherUserId: String,
    otherUserNickname: String,
    chatViewModel: ChatViewModel,
    initialFocusMessageId: String? = null,
    onBackClick: () -> Unit,
    onChatInfoClick: () -> Unit,
    onOpenPrivateChat: (User) -> Unit = {},
) {

    var profileSheetTarget by remember { mutableStateOf<PublicProfileTarget?>(null) }

    PublicProfileSheetHost(
        target = profileSheetTarget,
        currentUserId = currentUserId,
        currentNickname = currentNickname,
        onStartChatClick = { resolvedUser ->
            profileSheetTarget = null
            if (resolvedUser.uid != otherUserId && resolvedUser.uid != currentUserId) {
                onOpenPrivateChat(resolvedUser)
            }
        },
        onDismiss = { profileSheetTarget = null },
    )

    val context =
        LocalContext.current

    val keyboardController =
        LocalSoftwareKeyboardController.current

    val appearanceRepository =
        remember {
            ChatAppearanceRepository()
        }

    val userRepository =
        remember {
            UserRepository()
        }

    var otherUser by remember(otherUserId) {
        mutableStateOf(userRepository.getCachedUser(otherUserId))
    }
    LaunchedEffect(otherUserId) {
        val fetched = userRepository.getUserByIdFast(otherUserId)
        if (fetched != null) {
            otherUser = fetched
        }
    }
    val resolvedOtherDisplayName = otherUser
        ?.displayName
        ?.trim()
        ?.takeIf(String::isNotBlank)
        ?: otherUserNickname

    var otherUserProfilePhoto by
    remember(
        otherUserId
    ) {
        mutableStateOf(userRepository.getCachedPhotoForUser(otherUserId))
    }
    var currentUserProfilePhoto by
    remember(
        currentUserId
    ) {
        mutableStateOf(userRepository.getCachedPhotoForUser(currentUserId))
    }

    val chatId =
        remember(
            currentUserId,
            otherUserId
        ) {

            ChatRepository()
                .getChatRoomId(
                    currentUserId,
                    otherUserId
                )
        }

    LaunchedEffect(currentUserId) {
        if (currentUserId.isNotBlank()) {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                ChatLockStore.loadForUser(context, currentUserId)
            }
        }
    }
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
                subtitle = "Confirm your fingerprint or device PIN to open this chat",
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
                    subtitle = "Confirm your fingerprint or device PIN to open this chat",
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

    val readyChatId by
    chatViewModel
        .readyChatId
        .collectAsState()

    val chatInitializationError by
    chatViewModel
        .chatInitializationError
        .collectAsState()

    // Do not reuse the previous conversation's ready state during navigation.
    val chatReady = readyChatId == chatId

    /*
     * The first-time chat record must exist before subscribing to
     * themeId. Theme reads are protected by the chat participant rules.
     */
    val cachedThemeId = remember(chatId) {
        appearanceRepository.getCachedTheme(chatId)
    }

    val chatThemeFlow =
        remember(chatId, chatReady) {
            if (chatReady) {
                appearanceRepository.observeTheme(chatId)
            } else {
                flowOf(cachedThemeId)
            }
        }

    val chatThemeId by
    chatThemeFlow.collectAsState(
        initial = cachedThemeId
    )

    val chatTheme =
        ChatTheme.fromId(
            id = chatThemeId,
            defaultTheme = ChatTheme.OCEAN_BLUE
        )

    LaunchedEffect(
        otherUserId
    ) {
        userRepository
            .observeUserPhoto(otherUserId)
            .collect { photo ->
                otherUserProfilePhoto = photo
            }
    }

    LaunchedEffect(
        currentUserId
    ) {
        userRepository
            .observeUserPhoto(currentUserId)
            .collect { photo ->
                currentUserProfilePhoto = photo
            }
    }

    LaunchedEffect(
        currentUserId,
        otherUserId,
        otherUserNickname
    ) {
        chatViewModel.startListening(
            currentUserId =
                currentUserId,
            otherUserId =
                otherUserId,
            otherUserNickname =
                otherUserNickname
        )
    }

    val messages by
    chatViewModel
        .messages
        .collectAsState()

    val messagesLoaded by
    chatViewModel
        .messagesLoaded
        .collectAsState()

    val hasOlderMessages by
        chatViewModel.hasOlderMessages.collectAsState()

    val isLoadingOlderMessages by
        chatViewModel.isLoadingOlderMessages.collectAsState()

    DisposableEffect(chatViewModel, currentUserId, chatId) {
        ActiveConversationTracker.setActiveChat(chatId, currentUserId)
        chatViewModel.setChatVisible(currentUserId, true)
        onDispose {
            chatViewModel.onTypingChanged(currentUserId, false)
            ActiveConversationTracker.clearActiveChat(chatId, currentUserId)
            chatViewModel.setChatVisible(currentUserId, false)
        }
    }

    val otherUserDeliveredTimestamp by chatViewModel.otherUserDeliveredTimestamp.collectAsState()

    val otherUserReadTimestamp by
    chatViewModel
        .otherUserReadTimestamp
        .collectAsState()

    val newMessagesAfterTimestamp by
        chatViewModel.newMessagesAfterTimestamp.collectAsState()

    val otherUserPresence by
    chatViewModel
        .otherUserPresence
        .collectAsState()

    val otherUserTyping by
    chatViewModel
        .otherUserTyping
        .collectAsState()

    val blockState by
    chatViewModel
        .blockState
        .collectAsState()

    val requestState by
    chatViewModel
        .requestState
        .collectAsState()

    val isConnected by
    chatViewModel
        .isConnected
        .collectAsState()

    val readReceiptsEnabled by
    chatViewModel
        .readReceiptsEnabled
        .collectAsState()

    val pendingMessageIds by
    chatViewModel
        .pendingMessageIds
        .collectAsState()

    val encryptedMessageIds by
    chatViewModel
        .encryptedMessageIds
        .collectAsState()

    val encryptedDeliveryStatuses by
    chatViewModel
        .encryptedDeliveryStatuses
        .collectAsState()

    val replyingTo by
    chatViewModel
        .replyingTo
        .collectAsState()

    val editingMessage by
    chatViewModel
        .editingMessage
        .collectAsState()

    val messagingBlocked =
        blockState !=
                BlockState.NONE

    val canCall =
        !messagingBlocked && requestState.canCall

    val canSendMessages =
        !messagingBlocked &&
            requestState.status != ChatRequestStatus.PENDING_INCOMING &&
            requestState.status != ChatRequestStatus.DECLINED

    // Keep an in-progress draft across navigation, activity recreation, and app restarts.
    var messageText by rememberSaveable(currentUserId, chatId) {
        mutableStateOf(ChatDraftStore.getDraft(currentUserId, chatId))
    }

    var draftBeforeEdit by rememberSaveable(chatId) {
        mutableStateOf<String?>(null)
    }


    var messageForActions by
    remember {
        mutableStateOf<Message?>(
            null
        )
    }
    var messageActionsBounds by
    remember {
        mutableStateOf<IntRect?>(
            null
        )
    }
    var callLogForActions by remember { mutableStateOf<CallLogEntry?>(null) }
    var callLogActionsBounds by remember { mutableStateOf<IntRect?>(null) }

    var actionMessage by
    remember {
        mutableStateOf<String?>(
            null
        )
    }

    LaunchedEffect(currentUserId, chatId, messagesLoaded) {
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            DisappearingMessagesStore.getTimer(context, currentUserId, chatId)
            DisappearingMessagesStore.purgeExpiredMessages(
                context = context,
                ownerUid = currentUserId,
                chatId = chatId,
                isGroup = false,
                messagesForMediaCleanup = messages,
            )
            PinnedMessageStore.getPinnedMessageId(currentUserId, chatId)
            ChatMuteStore.loadForUser(context, currentUserId)
            StarredMessagesStore.loadForChat(context, currentUserId, chatId)
        }
    }
    val mutedUntilByChatKey by ChatMuteStore.mutedUntilByChatKey.collectAsState()
    val isChatMuted = ChatMuteStore.isMutedValue(
        mutedUntilByChatKey[ChatMuteStore.chatKey(currentUserId, chatId)]
    )
    val disappearingTimers by DisappearingMessagesStore.timersByChatKey.collectAsState()
    val disappearingEnabledAtMap by DisappearingMessagesStore.enabledAtByChatKey.collectAsState()
    val disappearingEventsMap by DisappearingMessagesStore.eventsByChatKey.collectAsState()
    val disappearingKey = DisappearingMessagesStore.chatKey(currentUserId, chatId)
    val disappearingTimer = disappearingTimers[disappearingKey] ?: DisappearingTimer.OFF
    val disappearingEnabledAt = disappearingEnabledAtMap[disappearingKey] ?: 0L
    val disappearingEvents = disappearingEventsMap[disappearingKey].orEmpty()
    val activeMessages = remember(
        messages,
        disappearingTimer,
        disappearingEnabledAt,
        disappearingEvents,
        resolvedOtherDisplayName,
        currentUserId,
    ) {
        val filtered = DisappearingMessagesStore.filterMessages(messages, disappearingTimer, disappearingEnabledAt)
        val combined = if (disappearingEvents.isEmpty()) {
            filtered
        } else {
            (filtered + disappearingEvents).sortedWith(
                compareBy<Message> { it.timestamp }.thenBy { it.id }
            )
        }
        if (resolvedOtherDisplayName.isBlank()) {
            combined
        } else {
            combined.map { msg ->
                val reply = msg.replyTo
                if (reply != null && reply.senderId != currentUserId && reply.senderNickname != resolvedOtherDisplayName) {
                    msg.copy(replyTo = reply.copy(senderNickname = resolvedOtherDisplayName))
                } else {
                    msg
                }
            }
        }
    }
    val starredByChatKey by StarredMessagesStore.starredByChatKey.collectAsState()
    val starredMessageIds = remember(starredByChatKey, currentUserId, chatId) {
        starredByChatKey[StarredMessagesStore.chatKey(currentUserId, chatId)]
            .orEmpty()
            .mapTo(HashSet()) { it.messageId }
    }

    var selectedMessageIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var selectedCallLogIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    LaunchedEffect(activeMessages) {
        if (selectedMessageIds.isNotEmpty()) {
            val visibleIds = activeMessages.mapTo(HashSet()) { it.id }
            val pruned = selectedMessageIds.intersect(visibleIds)
            if (pruned.size != selectedMessageIds.size) {
                selectedMessageIds = pruned
            }
        }
    }
    var messagesToForward by remember { mutableStateOf<List<Message>>(emptyList()) }
    val pinnedByChatKey by PinnedMessageStore.pinnedByChatKey.collectAsState()
    val pinnedMessageId = pinnedByChatKey["$currentUserId:$chatId"]
        ?: remember(currentUserId, chatId) {
            PinnedMessageStore.getPinnedMessageId(currentUserId, chatId)
        }
    var pinnedFocusMessageId by remember(chatId, initialFocusMessageId) {
        mutableStateOf(initialFocusMessageId?.takeIf { it.isNotBlank() })
    }
    var initialFocusHandled by rememberSaveable(chatId, initialFocusMessageId) {
        mutableStateOf(false)
    }
    LaunchedEffect(initialFocusMessageId, messagesLoaded, hasOlderMessages, isLoadingOlderMessages, activeMessages.size) {
        val targetId = initialFocusMessageId?.takeIf { it.isNotBlank() } ?: return@LaunchedEffect
        if (messagesLoaded && activeMessages.none { it.id == targetId } && hasOlderMessages && !isLoadingOlderMessages) {
            chatViewModel.loadOlderMessages()
        }
    }
    LaunchedEffect(initialFocusMessageId, messagesLoaded, activeMessages.size) {
        if (
            !initialFocusHandled &&
            !initialFocusMessageId.isNullOrBlank() &&
            activeMessages.any { it.id == initialFocusMessageId }
        ) {
            initialFocusHandled = true
            pinnedFocusMessageId = initialFocusMessageId
        }
    }
    LaunchedEffect(pinnedFocusMessageId, activeMessages.size) {
        val targetId = pinnedFocusMessageId ?: return@LaunchedEffect
        if (activeMessages.any { it.id == targetId }) {
            kotlinx.coroutines.delay(2200)
            if (pinnedFocusMessageId == targetId) {
                pinnedFocusMessageId = null
            }
        }
    }
    val pinnedMessage = remember(activeMessages, pinnedMessageId) {
        pinnedMessageId?.let { id -> activeMessages.firstOrNull { it.id == id } }
    }
    LaunchedEffect(messagesLoaded, hasOlderMessages, activeMessages, pinnedMessageId) {
        val currentPinned = pinnedMessageId ?: return@LaunchedEffect
        if (messagesLoaded && !hasOlderMessages && activeMessages.none { it.id == currentPinned }) {
            PinnedMessageStore.unpinMessage(currentUserId, chatId)
        }
    }
    var isSearching by rememberSaveable(chatId) { mutableStateOf(false) }
    var searchQuery by rememberSaveable(chatId) { mutableStateOf("") }
    var activeSearchMatchIndex by remember(chatId) { mutableIntStateOf(0) }
    var failedMessageForRetry by remember { mutableStateOf<Message?>(null) }
    var showClearChatConfirmation by remember { mutableStateOf(false) }
    var showDeleteSelectedForMeConfirmation by remember { mutableStateOf(false) }
    var showDeleteSelectedForEveryoneConfirmation by remember { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()
    var pendingUndoDeleteIds by remember(chatId) { mutableStateOf<Set<String>>(emptySet()) }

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
            chatViewModel.deleteMessagesForMe(previousIds) { _, _ -> }
        }
        val stageError = chatViewModel.stageDeleteForMe(ids)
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
                    chatViewModel.undoDeleteForMe(ids)
                } else {
                    chatViewModel.deleteMessagesForMe(ids) { success, error ->
                        if (success) {
                            StarredMessagesStore.removeStars(context, currentUserId, chatId, ids)
                        } else {
                            actionMessage = error ?: "We could not delete this message for you. Please try again."
                        }
                    }
                }
            }
        }
    }

    DisposableEffect(chatId) {
        onDispose {
            if (pendingUndoDeleteIds.isNotEmpty()) {
                val idsToCommit = pendingUndoDeleteIds
                pendingUndoDeleteIds = emptySet()
                chatViewModel.deleteMessagesForMe(idsToCommit) { _, _ -> }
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

    fun toggleCallLogSelection(entry: CallLogEntry) {
        selectedCallLogIds = if (entry.id in selectedCallLogIds) {
            selectedCallLogIds - entry.id
        } else {
            selectedCallLogIds + entry.id
        }
    }

    val searchMatchIds = remember(activeMessages, searchQuery, isSearching) {
        val q = searchQuery.trim()
        if (!isSearching || q.isEmpty()) {
            emptyList()
        } else {
            activeMessages
                .filter { it.systemEvent.isBlank() && it.text.contains(q, ignoreCase = true) }
                .map { it.id }
                .asReversed()
        }
    }
    val safeSearchMatchIndex = if (searchMatchIds.isEmpty()) 0 else activeSearchMatchIndex.coerceIn(0, searchMatchIds.lastIndex)
    val activeSearchMatchMessageId = searchMatchIds.getOrNull(safeSearchMatchIndex)

    BackHandler {
        if (selectedMessageIds.isNotEmpty() || selectedCallLogIds.isNotEmpty()) {
            selectedMessageIds = emptySet()
            selectedCallLogIds = emptySet()
        } else if (isSearching) {
            isSearching = false
            searchQuery = ""
            activeSearchMatchIndex = 0
        } else {
            onBackClick()
        }
    }

    LaunchedEffect(chatInitializationError) {
        if (!chatInitializationError.isNullOrBlank()) {
            actionMessage =
                "Couldn't open this conversation: $chatInitializationError"
        }
    }

    val callMicPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            InChatCallCoordinator.startOutgoingCall(
                context = context,
                callerUid = currentUserId,
                callerName = currentNickname,
                callerPhotoUrl = currentUserProfilePhoto,
                calleeUid = otherUserId,
                calleeName = otherUserNickname,
                calleePhotoUrl = otherUserProfilePhoto,
            )
        } else {
            actionMessage = "Microphone permission is required for audio calls."
        }
    }

    fun startCallWithMicCheck() {
        val hasMic = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED
        if (hasMic) {
            InChatCallCoordinator.startOutgoingCall(
                context = context,
                callerUid = currentUserId,
                callerName = currentNickname,
                callerPhotoUrl = currentUserProfilePhoto,
                calleeUid = otherUserId,
                calleeName = otherUserNickname,
                calleePhotoUrl = otherUserProfilePhoto,
            )
        } else {
            callMicPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    fun clearReplyMode() {

        chatViewModel
            .clearReplyingTo()

        keyboardController
            ?.hide()
    }

    fun clearEditMode() {
        chatViewModel.clearEditingMessage()
        messageText = draftBeforeEdit.orEmpty()
        draftBeforeEdit = null
        keyboardController?.hide()
    }

    /*
     * =========================================================
     * MESSAGE ACTIONS
     * =========================================================
     */
    if (
        messageForActions != null
    ) {

        val message =
            messageForActions!!
        val canReact =
            canSendMessages &&
                message.id !in pendingMessageIds &&
                message.systemEvent.isBlank() &&
                message.attachment?.viewOnce != true &&
                message.text != "Unable to decrypt message"

        ChatMessageActionsDialog(

            message =
                message,

            isOwnMessage =
                message.senderId ==
                        currentUserId,
            anchorBounds = messageActionsBounds,
            isEncryptedMessage = chatViewModel.isEncryptedMessageForActions(message.id),
            deliveredTimestamp = otherUserDeliveredTimestamp,
            readTimestamp = otherUserReadTimestamp,
            currentReaction = message.reactions[currentUserId],
            onReact = if (canReact) {
                { reaction ->
                    messageForActions = null
                    messageActionsBounds = null
                    chatViewModel.toggleReaction(
                        messageId = message.id,
                        reaction = reaction,
                        currentUserId = currentUserId,
                    )
                }
            } else {
                null
            },
            reactorNames = mapOf(
                currentUserId to "You",
                otherUserId to resolvedOtherDisplayName,
            ),
            onReply = {

                messageForActions =
                    null
                messageActionsBounds =
                    null

                if (editingMessage != null) {
                    chatViewModel.clearEditingMessage()
                    messageText = draftBeforeEdit.orEmpty()
                    draftBeforeEdit = null
                }

                chatViewModel
                    .setReplyingTo(
                        message
                    )
            },

            onEdit = {
                messageForActions = null
                messageActionsBounds = null

                if (draftBeforeEdit == null) {
                    draftBeforeEdit = messageText
                }
                messageText = message.text

                chatViewModel.setEditingMessage(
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
                chatViewModel.deleteMessagesForEveryone(
                    messageIds = setOf(message.id),
                    currentUserId = currentUserId
                ) { success, error ->
                    if (success) {
                        StarredMessagesStore.removeStar(context, currentUserId, chatId, message.id)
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
                    PinnedMessageStore.unpinMessage(currentUserId, chatId)
                    chatViewModel.sendPinMessageUpdate(
                        targetMessageId = "",
                        currentUserId = currentUserId,
                        senderNickname = currentNickname,
                        otherUserId = otherUserId,
                    )
                    showFeedback("Message unpinned")
                } else {
                    PinnedMessageStore.pinMessage(currentUserId, chatId, message.id)
                    chatViewModel.sendPinMessageUpdate(
                        targetMessageId = message.id,
                        currentUserId = currentUserId,
                        senderNickname = currentNickname,
                        otherUserId = otherUserId,
                    )
                    showFeedback("Message pinned")
                }
            },
            isStarred = message.id in starredMessageIds,
            onStarToggle = {
                val wasStarred = message.id in starredMessageIds
                messageForActions = null
                messageActionsBounds = null
                StarredMessagesStore.toggleStar(context, currentUserId, chatId, message)
                showFeedback(if (wasStarred) "Removed from starred" else "Message starred")
            },

            onDismiss = {

                messageForActions =
                    null
                messageActionsBounds =
                    null
            },

            onCopied = { showFeedback("Copied") },
            canReply = canSendMessages,
        )
    }

    fun replyToCallLog(entry: CallLogEntry) {
        if (!canSendMessages) return
        val isMissed = !entry.isOutgoing &&
            (entry.outcome == CallOutcome.MISSED || entry.outcome == CallOutcome.NO_ANSWER)
        val callLabel = when {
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
        val callTime = SimpleDateFormat("hh:mm a", Locale.getDefault()).format(Date(entry.timestampMs))
        if (editingMessage != null) {
            chatViewModel.clearEditingMessage()
            messageText = draftBeforeEdit.orEmpty()
            draftBeforeEdit = null
        }
        chatViewModel.setReplyingTo(
            Message(
                id = "call_${entry.id}",
                senderId = if (entry.isOutgoing) currentUserId else otherUserId,
                senderNickname = if (entry.isOutgoing) currentNickname else resolvedOtherDisplayName,
                text = "$callLabel · $callTime",
                timestamp = entry.timestampMs,
            )
        )
    }

    callLogForActions?.let { entry ->
        CallLogActionsDialog(
            entry = entry,
            anchorBounds = callLogActionsBounds,
            onReply = {
                callLogForActions = null
                callLogActionsBounds = null
                replyToCallLog(entry)
            },
            onCallBack = if (canCall) {
                {
                    callLogForActions = null
                    callLogActionsBounds = null
                    startCallWithMicCheck()
                }
            } else {
                null
            },
            onSelectMessages = {
                callLogForActions = null
                callLogActionsBounds = null
                toggleCallLogSelection(entry)
            },
            onDelete = {
                callLogForActions = null
                callLogActionsBounds = null
                CallHistoryStore.deleteCall(context, currentUserId, otherUserId, entry.id)
            },
            onDismiss = {
                callLogForActions = null
                callLogActionsBounds = null
            },
            canReply = canSendMessages,
        )
    }

    /*
     * =========================================================
     * ACTION MESSAGE
     * =========================================================
     */
    if (messagesToForward.isNotEmpty()) {
        ForwardMessageDialog(
            messages = messagesToForward,
            currentUserId = currentUserId,
            currentNickname = currentNickname,
            excludedChatId = chatId,
            onDismiss = { messagesToForward = emptyList() },
            onForwarded = { targetName ->
                messagesToForward = emptyList()
                selectedMessageIds = emptySet()
                selectedCallLogIds = emptySet()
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
    /*
     * =========================================================
     * MAIN SCREEN
     * =========================================================
     */
    ChatWallpaper(
        theme = chatTheme,
        modifier = Modifier.fillMaxSize(),
    ) {
    androidx.compose.runtime.CompositionLocalProvider(LocalDrawChatWallpaper provides false) {
    androidx.compose.material3.Scaffold(

        modifier = Modifier.imePadding(),

        snackbarHost = { InChatSnackbarHost(snackbarHostState) },

        containerColor = androidx.compose.ui.graphics.Color.Transparent,

        topBar = {
            AnimatedContent(
                targetState = selectedMessageIds.isNotEmpty() || selectedCallLogIds.isNotEmpty(),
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
                label = "directChatTopBar"
            ) { selectingMessages ->
                if (selectingMessages) {
                    val selectedMessages = activeMessages.filter { it.id in selectedMessageIds }
                    val now = FirebaseServerClock.now()
                    val selectedAreAllOwn =
                        selectedCallLogIds.isEmpty() &&
                            selectedMessages.size == selectedMessageIds.size &&
                            selectedMessages.all { msg ->
                                msg.senderId == currentUserId &&
                                    msg.timestamp > 0L &&
                                    (now - msg.timestamp).coerceAtLeast(0L) < DELETE_FOR_EVERYONE_WINDOW_MS
                            }
                    val forwardableSelected = selectedMessages
                        .filter { it.systemEvent.isBlank() && it.attachment?.viewOnce != true }
                        .sortedWith(compareBy<Message> { it.timestamp }.thenBy { it.id })
                    MessageSelectionTopBar(
                        selectedCount = selectedMessageIds.size + selectedCallLogIds.size,
                        canDeleteForEveryone = selectedAreAllOwn,
                        canCopy = selectedMessages.any { it.text.isNotBlank() },
                        canForward = selectedCallLogIds.isEmpty() && forwardableSelected.isNotEmpty(),
                        onClose = {
                            selectedMessageIds = emptySet()
                            selectedCallLogIds = emptySet()
                        },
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
                            selectedCallLogIds = emptySet()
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
                        containerColor = chatTheme.backgroundColor,
                        contentColor = chatTheme.chromeOnContainerColor,
                    )
                } else if (isSearching) {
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
                        containerColor = chatTheme.backgroundColor,
                        contentColor = chatTheme.chromeOnContainerColor,
                    )
                } else {
                    ChatTopBar(
                        otherUserNickname = resolvedOtherDisplayName,
                        otherUserProfilePhoto = otherUserProfilePhoto,
                        otherUserPresence = otherUserPresence,
                        blockState = blockState,
                        onBackClick = onBackClick,
                        onChatInfoClick = onChatInfoClick,
                        onAudioCallClick = if (canCall) ::startCallWithMicCheck else null,
                        onSearchClick = {
                            isSearching = true
                            activeSearchMatchIndex = 0
                        },
                        onClearChatClick = {
                            showClearChatConfirmation = true
                        },
                        isMuted = isChatMuted,
                        disappearingTimer = disappearingTimer,
                        chatTheme = chatTheme,
                    )
                }
            }
        },

        bottomBar = {

            when {
                !messagingBlocked && requestState.status == ChatRequestStatus.PENDING_INCOMING -> {
                    MessageRequestActionBar(
                        otherUserNickname = resolvedOtherDisplayName,
                        onAccept = {
                            chatViewModel.acceptChatRequest(
                                currentUserId = currentUserId,
                                otherUserId = otherUserId,
                            ) { success, err ->
                                if (!success) {
                                    actionMessage = err ?: "Could not accept request."
                                }
                            }
                        },
                        onDecline = {
                            chatViewModel.declineChatRequest(
                                currentUserId = currentUserId,
                                otherUserId = otherUserId,
                            ) { success, err ->
                                if (success) {
                                    onBackClick()
                                } else {
                                    actionMessage = err ?: "Could not decline request."
                                }
                            }
                        },
                        onBlock = {
                            chatViewModel.blockUser(
                                currentUserId = currentUserId,
                                otherUserId = otherUserId,
                                otherUsername = otherUserNickname,
                            ) { success, err ->
                                if (!success) {
                                    actionMessage = err ?: "Could not block user."
                                }
                            }
                        },
                    )
                }

                !messagingBlocked && requestState.status == ChatRequestStatus.DECLINED -> {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                    ) {
                        Text(
                            text = "Message request declined. Calling and messaging are disabled.",
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                    }
                }

                else -> {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        if (!messagingBlocked && requestState.status == ChatRequestStatus.PENDING_OUTGOING) {
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 4.dp),
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f),
                            ) {
                                Text(
                                    text = "Message request sent · Voice calls unlock after acceptance",
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center,
                                )
                            }
                        }

                        ChatComposer(

                            messageText =
                                messageText,

                            onMessageTextChange = {
                                    newText ->

                                if (
                                    !messagingBlocked
                                ) {

                                    messageText =
                                        newText

                                    if (
                                        editingMessage ==
                                        null
                                    ) {
                                        ChatDraftStore.setDraft(currentUserId, chatId, newText)

                                        chatViewModel
                                            .onTypingChanged(

                                                currentUserId =
                                                    currentUserId,

                                                isTyping =
                                                    newText.isNotBlank()
                                            )
                                    }
                                }
                            },

                            currentUserId =
                                currentUserId,

                            currentNickname =
                                currentNickname,

                            otherUserId =
                                otherUserId,

                            otherUserNickname =
                                resolvedOtherDisplayName,

                            chatViewModel =
                                chatViewModel,

                            blockState =
                                blockState,

                            replyingTo =
                                replyingTo?.let { replyMsg ->
                                    if (replyMsg.senderId != currentUserId && resolvedOtherDisplayName.isNotBlank()) {
                                        replyMsg.copy(senderNickname = resolvedOtherDisplayName)
                                    } else {
                                        replyMsg
                                    }
                                },

                            editingMessage =
                                editingMessage,

                            messagingBlocked =
                                messagingBlocked,

                            chatReady =
                                chatReady,

                            onClearReply =
                                ::clearReplyMode,

                            onClearEdit =
                                ::clearEditMode,

                            onActionMessage = {
                                    message ->

                                actionMessage =
                                    message
                            },

                            onMessageSent = {

                                messageText =
                                    ""
                                ChatDraftStore.clearDraft(currentUserId, chatId)

                                chatViewModel
                                    .onTypingChanged(

                                        currentUserId =
                                            currentUserId,

                                        isTyping =
                                            false
                                    )

                                chatViewModel
                                    .clearReplyingTo()
                            },
                            chatTheme = chatTheme,
                        )
                    }
                }
            }
        }

    ) { innerPadding ->

        Box(
            modifier = Modifier.fillMaxSize(),
        ) {
            Box(
                modifier = Modifier.fillMaxSize()
            ) {
        if (chatTheme != null) {
            val callHistoryMap by CallHistoryStore.historyByChatKey.collectAsState()
            val callHistoryKey = remember(currentUserId, otherUserId) {
                CallHistoryStore.chatKey(currentUserId, otherUserId)
            }
            LaunchedEffect(currentUserId, otherUserId) {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    CallHistoryStore.loadForChat(context, currentUserId, otherUserId)
                }
            }
            val rawCallLogs = callHistoryMap[callHistoryKey].orEmpty()
            val chatCallLogs = remember(rawCallLogs, disappearingTimer, disappearingEnabledAt) {
                rawCallLogs.filterNot {
                    DisappearingMessagesStore.isTimestampExpired(
                        timestampMs = it.timestampMs,
                        timer = disappearingTimer,
                        enabledAtMs = disappearingEnabledAt,
                    )
                }
            }
            LaunchedEffect(chatCallLogs) {
                if (selectedCallLogIds.isNotEmpty()) {
                    val visibleCallIds = chatCallLogs.mapTo(HashSet()) { it.id }
                    val pruned = selectedCallLogIds.intersect(visibleCallIds)
                    if (pruned.size != selectedCallLogIds.size) {
                        selectedCallLogIds = pruned
                    }
                }
            }

            androidx.compose.runtime.key(chatId) {
            ChatMessageList(

                messages =
                    activeMessages,

                messagesLoaded =
                    messagesLoaded,

                hasOlderMessages = hasOlderMessages,
                isLoadingOlderMessages = isLoadingOlderMessages,
                onLoadOlderMessages = chatViewModel::loadOlderMessages,

                currentUserId =
                    currentUserId,

                otherUserNickname =
                    resolvedOtherDisplayName,

                blockState =
                    blockState,

                messagingBlocked =
                    messagingBlocked,

                otherUserDeliveredTimestamp = otherUserDeliveredTimestamp,

                otherUserReadTimestamp =
                    otherUserReadTimestamp,

                pendingMessageIds =
                    pendingMessageIds,

                encryptedMessageIds =
                    encryptedMessageIds,

                encryptedDeliveryStatuses =
                    encryptedDeliveryStatuses,

                isConnected =
                    isConnected,

                readReceiptsEnabled =
                    readReceiptsEnabled,

                newMessagesAfterTimestamp = newMessagesAfterTimestamp,

                isOtherUserTyping =
                    otherUserTyping,

                chatTheme =
                    chatTheme,

                onReply = {
                        message ->

                    if (
                        canSendMessages
                    ) {

                        if (editingMessage != null) {
                            chatViewModel.clearEditingMessage()
                            messageText = draftBeforeEdit.orEmpty()
                            draftBeforeEdit = null
                        }

                        chatViewModel
                            .setReplyingTo(
                                message
                            )
                    }
                },

                onMediaReply = if (canSendMessages) {
                    { targetMessage, replyText, onReplyResult ->
                        var callbackSent = false
                        chatViewModel.sendMessage(
                            text = replyText,
                            currentUserId = currentUserId,
                            senderNickname = currentNickname,
                            otherUserId = otherUserId,
                            otherUserNickname = otherUserNickname,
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

                onLongClick = {
                        message ->

                    if (
                        !messagingBlocked
                    ) {

                        messageForActions =
                            message
                    }
                },
                onLongClickWithBounds = { message, bounds ->
                    if (!messagingBlocked) {
                        messageActionsBounds = bounds
                        messageForActions = message
                    }
                },

                onReactionClick = {
                        message,
                        reaction ->

                    if (
                        canSendMessages
                    ) {

                        chatViewModel
                            .toggleReaction(
                                messageId =
                                    message.id,
                                reaction =
                                    reaction,
                                currentUserId =
                                    currentUserId,
                                onResult = { _, error ->
                                    if (!error.isNullOrBlank()) {
                                        actionMessage = error
                                    }
                                }
                            )
                    }
                },

                innerPadding = androidx.compose.foundation.layout.PaddingValues(
                    top = innerPadding.calculateTopPadding(),
                    bottom = innerPadding.calculateBottomPadding(),
                ),

                selectedMessageIds = selectedMessageIds,
                selectedCallLogIds = selectedCallLogIds,
                starredMessageIds = starredMessageIds,
                actionTargetMessageId = messageForActions?.id,
                actionTargetCallLogId = callLogForActions?.id,
                onToggleMessageSelection = ::toggleMessageSelection,
                onToggleCallLogSelection = ::toggleCallLogSelection,
                onFailedMessageClick = { failedMessageForRetry = it },
                searchQuery = if (isSearching) searchQuery else "",
                activeSearchMatchMessageId = activeSearchMatchMessageId,
                focusedMessageId = pinnedFocusMessageId,
                callLogs = chatCallLogs,
                onCallLogClick = if (canCall) ::startCallWithMicCheck else null,
                onCallLogLongClick = { entry, bounds ->
                    if (!messagingBlocked && selectedMessageIds.isEmpty() && selectedCallLogIds.isEmpty()) {
                        callLogActionsBounds = bounds
                        callLogForActions = entry
                    }
                },
                onCallLogReply = if (canSendMessages) ::replyToCallLog else null,
                onMentionClick = { mentionedUsername ->
                    profileSheetTarget = if (mentionedUsername.equals(otherUserNickname, ignoreCase = true)) {
                        PublicProfileTarget.ByUserId(
                            userId = otherUserId,
                            fallbackName = otherUserNickname,
                        )
                    } else {
                        PublicProfileTarget.ByUsername(mentionedUsername)
                    }
                },
            )
            }
        } else {
            androidx.compose.foundation.layout.Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                ChatConversationLoadingState(
                    title = "Opening chat",
                    description = "Loading your messages"
                )
            }
        }
            }
            if (selectedMessageIds.isEmpty() && selectedCallLogIds.isEmpty() && !isSearching) {
                Column(
                    modifier = Modifier
                        .align(androidx.compose.ui.Alignment.TopCenter)
                        .fillMaxWidth()
                        .padding(top = innerPadding.calculateTopPadding()),
                ) {
                    PinnedMessageBanner(
                        pinnedMessage = pinnedMessage,
                        onClick = {
                            pinnedMessage?.let { pinnedFocusMessageId = it.id }
                        },
                        onUnpin = {
                            PinnedMessageStore.unpinMessage(currentUserId, chatId)
                            chatViewModel.sendPinMessageUpdate(
                                targetMessageId = "",
                                currentUserId = currentUserId,
                                senderNickname = currentNickname,
                                otherUserId = otherUserId,
                            )
                            showFeedback("Message unpinned")
                        },
                        chatTheme = chatTheme,
                    )
                    DisappearingMessagesBanner(
                        timer = disappearingTimer,
                        onClick = onChatInfoClick,
                        chatTheme = chatTheme,
                    )
                }
            }
        }

    if (showClearChatConfirmation) {
        ClearChatConfirmationDialog(
            title = "Clear chat?",
            description = "This will clear the messages from your chat only. The other person will still see them.",
            onConfirm = {
                showClearChatConfirmation = false
                pendingUndoDeleteIds = emptySet()
                snackbarHostState.currentSnackbarData?.dismiss()
                chatViewModel.clearChatForMe { success, error ->
                    if (success) {
                        StarredMessagesStore.clearChat(context, currentUserId, chatId)
                        actionMessage = "Your chat has been cleared."
                    } else {
                        actionMessage = error ?: "We could not clear your chat. Please try again."
                    }
                }
            },
            onDismiss = { showClearChatConfirmation = false }
        )
    }

    if (showDeleteSelectedForMeConfirmation) {
        val deleteTitle = when {
            selectedMessageIds.isEmpty() && selectedCallLogIds.size == 1 -> "Delete this call from history?"
            selectedMessageIds.isEmpty() -> "Delete these call entries?"
            else -> "Delete these messages for you?"
        }
        val deleteDescription = if (selectedMessageIds.isEmpty()) {
            "These call entries will be removed from your chat history."
        } else {
            "These messages will be deleted from your chat only. Other people will still see them."
        }
        InChatActionDialog(
            title = deleteTitle,
            description = deleteDescription,
            titleIcon = Icons.Outlined.DeleteSweep,
            confirmLabel = if (selectedMessageIds.isEmpty()) "Delete" else "Delete for me",
            confirmIcon = Icons.Outlined.DeleteSweep,
            onConfirm = {
                showDeleteSelectedForMeConfirmation = false
                val ids = selectedMessageIds
                val callIds = selectedCallLogIds
                selectedMessageIds = emptySet()
                selectedCallLogIds = emptySet()
                if (callIds.isNotEmpty()) {
                    CallHistoryStore.deleteCalls(context, currentUserId, otherUserId, callIds)
                }
                if (ids.isNotEmpty()) {
                    requestDeleteForMeWithUndo(ids)
                }
            },
            onDismiss = { showDeleteSelectedForMeConfirmation = false }
        )
    }

        if (showDeleteSelectedForEveryoneConfirmation) {
        InChatActionDialog(
            title = "Delete these messages for everyone?",
            description = "These messages will be deleted for everyone. You cannot undo this.",
            titleIcon = Icons.Outlined.DeleteSweep,
            confirmLabel = "Delete for everyone",
            confirmIcon = Icons.Outlined.DeleteSweep,
            onConfirm = {
                showDeleteSelectedForEveryoneConfirmation = false
                val ids = selectedMessageIds
                chatViewModel.deleteMessagesForEveryone(ids, currentUserId) { success, error ->
                    selectedMessageIds = emptySet()
                    if (success) {
                        StarredMessagesStore.removeStars(context, currentUserId, chatId, ids)
                    } else {
                        actionMessage = error ?: "We could not delete the selected messages. Please try again."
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
                chatViewModel.retryPendingMessage(
                    message = failedMsg,
                    currentUserId = currentUserId,
                    senderNickname = currentNickname,
                    otherUserId = otherUserId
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

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun MessageRequestActionBar(
    otherUserNickname: String,
    onAccept: () -> Unit,
    onDecline: () -> Unit,
    onBlock: () -> Unit,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 14.dp, vertical = 10.dp),
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(
            width = 1.dp,
            color = MaterialTheme.colorScheme.outlineVariant,
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
        ) {
            Text(
                text = "Message request from $otherUserNickname",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "Accept to reply and unlock voice calls, or decline to hide this chat.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = onDecline,
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp),
                    shapes = ButtonDefaults.shapes(),
                ) {
                    Text(
                        text = "Decline",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }

                Button(
                    onClick = onAccept,
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp),
                    shapes = ButtonDefaults.shapes(),
                ) {
                    Text(
                        text = "Accept",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }
            TextButton(
                onClick = onBlock,
                modifier = Modifier.align(androidx.compose.ui.Alignment.CenterHorizontally),
                shapes = ButtonDefaults.shapes(),
                colors = ButtonDefaults.textButtonColors(
                    contentColor = MaterialTheme.colorScheme.error,
                ),
            ) {
                Text(
                    text = "Block $otherUserNickname",
                    fontSize = 13.sp,
                )
            }
        }
    }
}