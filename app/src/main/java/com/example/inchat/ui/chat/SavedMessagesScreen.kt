package com.example.inchat.ui.chat

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.inchat.data.model.Message
import com.example.inchat.data.model.ReplyTo
import com.example.inchat.data.model.User
import com.example.inchat.data.repository.SavedMessagesRepository
import com.example.inchat.ui.components.InChatActionDialog
import com.example.inchat.ui.components.InChatExpressiveBackButton
import com.example.inchat.ui.components.InChatSnackbarHost
import com.example.inchat.ui.components.showInChatFeedback
import com.example.inchat.ui.profile.PublicProfileSheetHost
import com.example.inchat.ui.profile.PublicProfileTarget
import com.example.inchat.ui.theme.GoogleSansFlex
import com.example.inchat.ui.theme.InChatMotion
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SavedMessagesScreen(
    currentUserId: String,
    currentNickname: String,
    onBackClick: () -> Unit,
    onChatInfoClick: () -> Unit = {},
    openSearchTrigger: Int = 0,
    onOpenPrivateChat: (User) -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val keyboardController = LocalSoftwareKeyboardController.current
    val savedChatId = remember(currentUserId) { SavedMessagesRepository.savedChatId(currentUserId) }
    val chatTheme = ChatTheme.BITCHAT_GREEN

    val messages by remember(currentUserId) {
        SavedMessagesRepository.observeMessages(currentUserId)
    }.collectAsState(initial = emptyList())

    val starredByChatKey by StarredMessagesStore.starredByChatKey.collectAsState()
    val starredMessageIds = remember(starredByChatKey, currentUserId, savedChatId) {
        starredByChatKey[StarredMessagesStore.chatKey(currentUserId, savedChatId)]
            ?.map { it.messageId }
            ?.toSet()
            .orEmpty()
    }

    LaunchedEffect(currentUserId, savedChatId) {
        StarredMessagesStore.loadForChat(context, currentUserId, savedChatId)
    }

    var composerText by rememberSaveable { mutableStateOf("") }
    var replyingTo by remember { mutableStateOf<Message?>(null) }
    var editingMessage by remember { mutableStateOf<Message?>(null) }
    var selectedMessageIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var actionTargetMessage by remember { mutableStateOf<Pair<Message, IntRect?>?>(null) }
    var forwardingMessage by remember { mutableStateOf<Message?>(null) }
    var showSearchBar by rememberSaveable { mutableStateOf(false) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var activeSearchMatchIndex by remember(savedChatId) { mutableIntStateOf(0) }
    var showClearConfirmation by remember { mutableStateOf(false) }
    var showDeleteSelectedConfirmation by remember { mutableStateOf(false) }
    var overflowExpanded by remember { mutableStateOf(false) }
    var profileSheetTarget by remember { mutableStateOf<PublicProfileTarget?>(null) }
    val snackbarHostState = remember { SnackbarHostState() }

    fun showFeedback(message: String) {
        scope.launch {
            snackbarHostState.showInChatFeedback(message)
        }
    }

    LaunchedEffect(openSearchTrigger) {
        if (openSearchTrigger > 0) {
            showSearchBar = true
            activeSearchMatchIndex = 0
        }
    }

    val searchMatchIds = remember(messages, searchQuery, showSearchBar) {
        val needle = searchQuery.trim()
        if (!showSearchBar || needle.isBlank()) {
            emptyList()
        } else {
            messages
                .filter { it.text.contains(needle, ignoreCase = true) }
                .map { it.id }
                .asReversed()
        }
    }
    val safeSearchMatchIndex = if (searchMatchIds.isEmpty()) {
        0
    } else {
        activeSearchMatchIndex.coerceIn(0, searchMatchIds.lastIndex)
    }
    val activeSearchMatchMessageId = searchMatchIds.getOrNull(safeSearchMatchIndex)

    val mediaPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            val caption = composerText.trim()
            composerText = ""
            scope.launch {
                SavedMessagesRepository.saveLocalMediaMessage(
                    context = context,
                    uid = currentUserId,
                    uri = uri,
                    caption = caption,
                ).onFailure { err ->
                    showFeedback(err.localizedMessage ?: "Couldn't save media")
                }
            }
        }
    }

    BackHandler(enabled = selectedMessageIds.isNotEmpty() || showSearchBar || replyingTo != null || editingMessage != null) {
        when {
            selectedMessageIds.isNotEmpty() -> selectedMessageIds = emptySet()
            showSearchBar -> {
                showSearchBar = false
                searchQuery = ""
                activeSearchMatchIndex = 0
            }
            editingMessage != null -> {
                editingMessage = null
                composerText = ""
            }
            replyingTo != null -> replyingTo = null
        }
    }

    ChatWallpaper(
        theme = chatTheme,
        modifier = Modifier.fillMaxSize(),
    ) {
    androidx.compose.runtime.CompositionLocalProvider(LocalDrawChatWallpaper provides false) {
    Scaffold(
        snackbarHost = { InChatSnackbarHost(snackbarHostState) },
        modifier = Modifier
            .fillMaxSize()
            .imePadding(),
        containerColor = Color.Transparent,
        topBar = {
            if (selectedMessageIds.isNotEmpty()) {
                val canCopy = messages.any { it.id in selectedMessageIds && it.text.isNotBlank() }
                MessageSelectionTopBar(
                    selectedCount = selectedMessageIds.size,
                    canDeleteForEveryone = false,
                    canCopy = canCopy,
                    onClose = { selectedMessageIds = emptySet() },
                    onCopy = {
                        val copiedText = messages
                            .filter { it.id in selectedMessageIds && it.text.isNotBlank() }
                            .joinToString("\n") { it.text }
                        if (copiedText.isNotBlank()) {
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            clipboard.setPrimaryClip(ClipData.newPlainText("Saved messages", copiedText))
                            showFeedback("Copied")
                        }
                        selectedMessageIds = emptySet()
                    },
                    onDeleteForMe = {
                        showDeleteSelectedConfirmation = true
                    },
                    onDeleteForEveryone = {},
                    containerColor = chatTheme.backgroundColor,
                    contentColor = chatTheme.chromeOnContainerColor,
                )
            } else if (showSearchBar) {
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
                            activeSearchMatchIndex = (safeSearchMatchIndex + 1).coerceAtMost(searchMatchIds.lastIndex)
                        }
                    },
                    onNextMatch = {
                        if (searchMatchIds.isNotEmpty()) {
                            activeSearchMatchIndex = (safeSearchMatchIndex - 1).coerceAtLeast(0)
                        }
                    },
                    onClose = {
                        showSearchBar = false
                        searchQuery = ""
                        activeSearchMatchIndex = 0
                    },
                    containerColor = chatTheme.backgroundColor,
                    contentColor = chatTheme.chromeOnContainerColor,
                )
            } else {
                TopAppBar(
                    navigationIcon = {
                        InChatExpressiveBackButton(
                            onClick = onBackClick,
                            modifier = Modifier.padding(start = 8.dp),
                        )
                    },
                    title = {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 4.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Surface(
                                onClick = onChatInfoClick,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 42.dp),
                                shape = CircleShape,
                                color = chatTheme.chromeContainerColor,
                                border = null,
                                shadowElevation = 0.dp,
                            ) {
                                Row(
                                    modifier = Modifier.padding(
                                        start = 3.dp,
                                        top = 3.dp,
                                        end = 16.dp,
                                        bottom = 3.dp,
                                    ),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Surface(
                                        shape = CircleShape,
                                        color = chatTheme.statusAccentColor.copy(alpha = 0.16f),
                                        contentColor = chatTheme.statusAccentColor,
                                        modifier = Modifier.size(36.dp),
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(
                                                imageVector = Icons.Outlined.BookmarkBorder,
                                                contentDescription = null,
                                                modifier = Modifier.size(19.dp),
                                            )
                                        }
                                    }
                                    Column(modifier = Modifier.padding(start = 10.dp)) {
                                        Text(
                                            text = "Saved Messages",
                                            fontFamily = GoogleSansFlex,
                                            fontSize = 14.5.sp,
                                            lineHeight = 17.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = chatTheme.chromeOnContainerColor,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = "Private",
                                            fontFamily = GoogleSansFlex,
                                            fontSize = 11.5.sp,
                                            lineHeight = 14.sp,
                                            color = chatTheme.secondaryTextColor,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }
                    },
                    actions = {
                        if (messages.isNotEmpty()) {
                            Box(modifier = Modifier.padding(end = 6.dp)) {
                                FilledTonalIconButton(
                                    onClick = { overflowExpanded = true },
                                    modifier = Modifier.size(38.dp),
                                    colors = IconButtonDefaults.filledTonalIconButtonColors(
                                        containerColor = chatTheme.chromeContainerColor,
                                        contentColor = chatTheme.chromeOnContainerColor,
                                    ),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.MoreVert,
                                        contentDescription = "More options",
                                        modifier = Modifier.size(19.dp),
                                    )
                                }
                                ChatOverflowMenu(
                                    expanded = overflowExpanded,
                                    onDismissRequest = { overflowExpanded = false },
                                    onSearchClick = {
                                        showSearchBar = true
                                        activeSearchMatchIndex = 0
                                    },
                                    onClearChatClick = { showClearConfirmation = true },
                                )
                            }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = Color.Transparent,
                        scrolledContainerColor = Color.Transparent,
                        titleContentColor = chatTheme.chromeOnContainerColor,
                        navigationIconContentColor = chatTheme.chromeOnContainerColor,
                        actionIconContentColor = chatTheme.chromeOnContainerColor,
                    ),
                )
            }
        },
        bottomBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .windowInsetsPadding(
                        WindowInsets.navigationBars
                            .only(WindowInsetsSides.Bottom)
                            .exclude(WindowInsets.ime)
                    )
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            ) {
                AnimatedVisibility(
                    visible = editingMessage != null || replyingTo != null,
                    enter = fadeIn(InChatMotion.effects(160)) + expandVertically(InChatMotion.contentSpring()),
                    exit = fadeOut(InChatMotion.effects(130)) + shrinkVertically(InChatMotion.contentSpring()),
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
                        val currentEdit = editingMessage
                        val currentReply = replyingTo
                        if (currentEdit != null) {
                            EditComposerPreview(
                                message = currentEdit,
                                onCancel = {
                                    editingMessage = null
                                    composerText = ""
                                },
                            )
                        } else if (currentReply != null) {
                            ReplyComposerPreview(
                                message = currentReply,
                                currentUserId = currentUserId,
                                onCancel = { replyingTo = null },
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    val innerFieldColor = if (chatTheme.isDarkActive()) {
                        chatTheme.backgroundColor.copy(alpha = 0.85f)
                    } else {
                        Color.White.copy(alpha = 0.92f)
                    }

                    Surface(
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 52.dp),
                        shape = RoundedCornerShape(26.dp),
                        color = chatTheme.chromeContainerColor,
                        tonalElevation = 0.dp,
                        shadowElevation = 0.dp,
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(5.dp),
                        ) {
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 42.dp),
                                shape = RoundedCornerShape(21.dp),
                                color = innerFieldColor,
                                tonalElevation = 0.dp,
                                shadowElevation = 0.dp,
                            ) {
                                BasicTextField(
                                    value = composerText,
                                    onValueChange = { composerText = it },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 10.dp),
                                    textStyle = MaterialTheme.typography.bodyLarge.copy(
                                        color = chatTheme.incomingTextColor,
                                    ),
                                    cursorBrush = SolidColor(chatTheme.statusAccentColor),
                                    keyboardOptions = KeyboardOptions(
                                        capitalization = KeyboardCapitalization.Sentences,
                                        keyboardType = KeyboardType.Text,
                                        imeAction = ImeAction.Default,
                                    ),
                                    singleLine = false,
                                    maxLines = 5,
                                    decorationBox = { innerTextField ->
                                        if (composerText.isBlank()) {
                                            Text(
                                                text = if (editingMessage != null) {
                                                    "Edit note..."
                                                } else {
                                                    "Save a note, link, or reminder..."
                                                },
                                                style = MaterialTheme.typography.bodyLarge,
                                                color = chatTheme.secondaryTextColor.copy(alpha = 0.72f),
                                            )
                                        }
                                        innerTextField()
                                    },
                                )
                            }
                        }
                    }

                    Spacer(Modifier.width(8.dp))

                    if (editingMessage == null && composerText.isBlank()) {
                        FilledTonalIconButton(
                            onClick = {
                                mediaPicker.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                                )
                            },
                            modifier = Modifier.size(48.dp),
                            shape = CircleShape,
                            colors = IconButtonDefaults.filledTonalIconButtonColors(
                                containerColor = chatTheme.chromeContainerColor,
                                contentColor = chatTheme.chromeOnContainerColor,
                            ),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Image,
                                contentDescription = "Save photo or video",
                                modifier = Modifier.size(21.dp),
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                    }

                    ComposerSendButton(
                        enabled = composerText.isNotBlank(),
                        isEditing = editingMessage != null,
                        onClick = {
                            val clean = composerText.trim()
                            if (clean.isBlank()) return@ComposerSendButton
                            val editing = editingMessage
                            if (editing != null) {
                                scope.launch {
                                    SavedMessagesRepository.editMessage(
                                        uid = currentUserId,
                                        messageId = editing.id,
                                        newText = clean,
                                    ).onSuccess {
                                        editingMessage = null
                                        composerText = ""
                                        keyboardController?.hide()
                                    }
                                }
                            } else {
                                val replyTarget = replyingTo?.let { target ->
                                    ReplyTo(
                                        messageId = target.id,
                                        senderId = target.senderId,
                                        senderNickname = "You",
                                        text = target.text.trim().ifBlank { "Saved item" },
                                    )
                                }
                                composerText = ""
                                replyingTo = null
                                scope.launch {
                                    SavedMessagesRepository.saveTextMessage(
                                        uid = currentUserId,
                                        text = clean,
                                        replyTo = replyTarget,
                                    )
                                }
                            }
                        },
                    )
                }
            }
        },
    ) { innerPadding ->
            Box(modifier = Modifier.fillMaxSize()) {
                if (messages.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                            .padding(horizontal = 28.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Surface(
                            shape = RoundedCornerShape(24.dp),
                            color = chatTheme.chromeContainerColor.copy(alpha = 0.90f),
                            tonalElevation = 0.dp,
                            shadowElevation = 0.dp,
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 24.dp, vertical = 22.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(56.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.78f)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.BookmarkBorder,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                        modifier = Modifier.size(26.dp),
                                    )
                                }
                                Spacer(Modifier.size(14.dp))
                                Text(
                                    text = "Your private space",
                                    fontFamily = GoogleSansFlex,
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = chatTheme.chromeOnContainerColor,
                                )
                                Spacer(Modifier.size(6.dp))
                                Text(
                                    text = "Save notes, photos, videos, links, or forward messages from any chat here.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = chatTheme.secondaryTextColor,
                                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                )
                            }
                        }
                    }
                } else {
                    ChatMessageList(
                        messages = messages,
                        messagesLoaded = true,
                        currentUserId = currentUserId,
                        otherUserNickname = "Saved Messages",
                        blockState = BlockState.NONE,
                        messagingBlocked = false,
                        otherUserDeliveredTimestamp = Long.MAX_VALUE,
                        otherUserReadTimestamp = 0L,
                        pendingMessageIds = emptySet(),
                        isConnected = true,
                        readReceiptsEnabled = false,
                        chatTheme = chatTheme,
                        onReply = { message ->
                            editingMessage = null
                            replyingTo = message
                        },
                        onLongClick = { message ->
                            actionTargetMessage = message to null
                        },
                        onLongClickWithBounds = { message, bounds ->
                            actionTargetMessage = message to bounds
                        },
                        onReactionClick = { message, reaction ->
                            scope.launch {
                                SavedMessagesRepository.toggleReaction(
                                    uid = currentUserId,
                                    messageId = message.id,
                                    reaction = reaction,
                                )
                            }
                        },
                        innerPadding = PaddingValues(
                            top = innerPadding.calculateTopPadding(),
                            bottom = innerPadding.calculateBottomPadding(),
                        ),
                        selectedMessageIds = selectedMessageIds,
                        actionTargetMessageId = actionTargetMessage?.first?.id,
                        onToggleMessageSelection = { message ->
                            selectedMessageIds = if (message.id in selectedMessageIds) {
                                selectedMessageIds - message.id
                            } else {
                                selectedMessageIds + message.id
                            }
                        },
                        searchQuery = if (showSearchBar) searchQuery else "",
                        activeSearchMatchMessageId = activeSearchMatchMessageId,
                        starredMessageIds = starredMessageIds,
                        onMentionClick = { mentionedUsername ->
                            profileSheetTarget = PublicProfileTarget.ByUsername(mentionedUsername)
                        },
                    )
                }
            }
    }
    }
    }

    actionTargetMessage?.let { (targetMessage, bounds) ->
        ChatMessageActionsDialog(
            message = targetMessage,
            isOwnMessage = true,
            anchorBounds = bounds,
            currentReaction = targetMessage.reactions[currentUserId],
            onReact = if (targetMessage.systemEvent.isBlank() && targetMessage.attachment?.viewOnce != true) {
                { reaction ->
                    actionTargetMessage = null
                    scope.launch {
                        SavedMessagesRepository.toggleReaction(
                            uid = currentUserId,
                            messageId = targetMessage.id,
                            reaction = reaction,
                        )
                    }
                }
            } else {
                null
            },
            reactorNames = mapOf(currentUserId to "You"),
            onReply = {
                actionTargetMessage = null
                editingMessage = null
                replyingTo = targetMessage
            },
            onEdit = {
                actionTargetMessage = null
                replyingTo = null
                editingMessage = targetMessage
                composerText = targetMessage.text
            },
            onDeleteForMe = {
                actionTargetMessage = null
                scope.launch {
                    SavedMessagesRepository.deleteMessages(currentUserId, setOf(targetMessage.id)).onSuccess {
                        StarredMessagesStore.removeStar(context, currentUserId, savedChatId, targetMessage.id)
                        showFeedback("Message deleted")
                    }
                }
            },
            onDeleteForEveryone = {},
            onSelectMessages = {
                actionTargetMessage = null
                selectedMessageIds = setOf(targetMessage.id)
            },
            onDismiss = { actionTargetMessage = null },
            onCopied = {
                actionTargetMessage = null
                showFeedback("Copied")
            },
            onForward = {
                actionTargetMessage = null
                forwardingMessage = targetMessage
            },
            isStarred = targetMessage.id in starredMessageIds,
            onStarToggle = {
                val wasStarred = targetMessage.id in starredMessageIds
                actionTargetMessage = null
                StarredMessagesStore.toggleStar(
                    context = context,
                    uid = currentUserId,
                    chatId = savedChatId,
                    message = targetMessage,
                )
                showFeedback(if (wasStarred) "Removed from starred" else "Message starred")
            },
        )
    }

    forwardingMessage?.let { msgToForward ->
        ForwardMessageDialog(
            message = msgToForward,
            currentUserId = currentUserId,
            currentNickname = currentNickname,
            excludedChatId = savedChatId,
            onDismiss = { forwardingMessage = null },
            onForwarded = { targetName ->
                forwardingMessage = null
                showFeedback("Forwarded to $targetName")
            },
            onError = { err ->
                showFeedback(err)
            },
        )
    }

    if (showDeleteSelectedConfirmation && selectedMessageIds.isNotEmpty()) {
        val count = selectedMessageIds.size
        InChatActionDialog(
            title = if (count == 1) "Delete this message?" else "Delete $count messages?",
            description = "Selected items will be permanently removed from Saved Messages on this device.",
            titleIcon = Icons.Outlined.DeleteSweep,
            confirmLabel = "Delete",
            confirmIcon = Icons.Outlined.DeleteSweep,
            onConfirm = {
                showDeleteSelectedConfirmation = false
                val toDelete = selectedMessageIds
                selectedMessageIds = emptySet()
                scope.launch {
                    SavedMessagesRepository.deleteMessages(currentUserId, toDelete)
                        .onSuccess {
                            StarredMessagesStore.removeStars(context, currentUserId, savedChatId, toDelete)
                            showFeedback(if (toDelete.size == 1) "Message deleted" else "${toDelete.size} messages deleted")
                        }
                        .onFailure {
                            showFeedback("Could not delete selected messages")
                        }
                }
            },
            onDismiss = { showDeleteSelectedConfirmation = false },
        )
    }

    if (showClearConfirmation) {
        ClearChatConfirmationDialog(
            title = "Clear Saved Messages?",
            description = "This removes all notes and forwarded items from Saved Messages on this device.",
            onConfirm = {
                showClearConfirmation = false
                scope.launch {
                    SavedMessagesRepository.clearAll(currentUserId).onSuccess {
                        StarredMessagesStore.clearChat(context, currentUserId, savedChatId)
                        showFeedback("Saved Messages cleared")
                    }
                }
            },
            onDismiss = { showClearConfirmation = false },
        )
    }

    PublicProfileSheetHost(
        target = profileSheetTarget,
        currentUserId = currentUserId,
        currentNickname = currentNickname,
        onStartChatClick = { resolvedUser ->
            profileSheetTarget = null
            if (resolvedUser.uid != currentUserId) {
                onOpenPrivateChat(resolvedUser)
            }
        },
        onDismiss = { profileSheetTarget = null },
    )
}
