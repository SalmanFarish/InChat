package com.example.inchat.ui.home

import com.example.inchat.ui.components.CompactSearchField

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.activity.compose.BackHandler
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Done
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.GroupAdd
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material.icons.rounded.Close
import com.example.inchat.ui.components.InChatActionDialog
import com.example.inchat.ui.components.InChatLoadingIndicator
import com.example.inchat.ui.components.InChatSnackbarHost
import com.example.inchat.ui.components.showInChatFeedback
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.example.inchat.data.model.Conversation
import com.example.inchat.data.repository.ChatRequestStatus
import com.example.inchat.data.repository.FirebaseServerClock
import com.example.inchat.data.repository.GroupChatRepository
import com.example.inchat.data.repository.UserRepository
import com.example.inchat.ui.chat.ChatLockStore
import com.example.inchat.ui.chat.ChatMuteStore
import com.example.inchat.ui.chat.GroupAvatar
import com.example.inchat.ui.chat.MuteDurationDialog
import com.example.inchat.ui.chat.formatSharedLocationPreview
import com.example.inchat.ui.chat.formatSharedProfilePreview
import com.example.inchat.ui.profile.InChatProfileAvatar
import com.example.inchat.ui.theme.GoogleSansFlex
import com.example.inchat.ui.theme.InChatMotion
import com.example.inchat.ui.theme.inChatHorizontalPadding
import com.example.inchat.ui.auth.AuthViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ValueEventListener

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    authViewModel: AuthViewModel,
    homeViewModel: HomeViewModel,
    onConversationClick: (Conversation) -> Unit,
    onMessageSearchResultClick: (HomeMessageSearchResult) -> Unit = { onConversationClick(it.conversation) },
    onNewMessageClick: () -> Unit,
    onCreateGroupClick: () -> Unit,
    homeSelectionMode: Boolean,
    onSelectionModeChange: (Boolean) -> Unit
) {

    val context = LocalContext.current
    val currentUserId by
    authViewModel
        .currentUserId
        .collectAsState()

    LaunchedEffect(currentUserId) {
        if (currentUserId.isNotBlank()) {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                ChatLockStore.loadForUser(context, currentUserId)
                ChatMuteStore.loadForUser(context, currentUserId)
                com.example.inchat.ui.chat.ChatDraftStore.preloadForUser(currentUserId)
            }
        }
    }
    val mutedUntilByChatKey by ChatMuteStore.mutedUntilByChatKey.collectAsState()
    val lockedChatIdsByUid by ChatLockStore.lockedChatIdsByUid.collectAsState()
    val lockedChatIds = lockedChatIdsByUid[currentUserId] ?: emptySet()
    val unlockedInSessionByUid by ChatLockStore.unlockedInSessionByUid.collectAsState()
    val sessionUnlockedIds = unlockedInSessionByUid[currentUserId] ?: emptySet()

    val conversations by
    homeViewModel
        .conversations
        .collectAsState()

    val conversationsLoaded by
    homeViewModel
        .conversationsLoaded
        .collectAsState()

    val localPreviewCache by homeViewModel.localPreviewCache.collectAsState()
    val receiptCache by homeViewModel.receiptCache.collectAsState()
    val chatRequestStates by homeViewModel.chatRequestStates.collectAsState()
    val rawMessageSearchResults by homeViewModel.messageSearchResults.collectAsState()
    val isSearchingMessages by homeViewModel.isSearchingMessages.collectAsState()

    /*
     * Keep one repository for the whole Home screen so all visible
     * conversation rows share the same in-memory profile cache.
     */
    val userRepository =
        remember {
            UserRepository()
        }
    val groupChatRepository =
        remember {
            GroupChatRepository()
        }

    var searchQuery by
    rememberSaveable {
        mutableStateOf("")
    }

    var selectedInboxFilter by rememberSaveable {
        mutableStateOf("All")
    }

    var showNewChatOptions by rememberSaveable {
        mutableStateOf(false)
    }

    var selectedConversation by remember {
        mutableStateOf<Conversation?>(null)
    }

    var pendingDeleteConversation by remember {
        mutableStateOf<Conversation?>(null)
    }
    var pendingMuteConversation by remember {
        mutableStateOf<Conversation?>(null)
    }
    var showHiddenChatsSheet by rememberSaveable {
        mutableStateOf(false)
    }
    var showLockedChats by rememberSaveable(currentUserId) {
        mutableStateOf(false)
    }

    LaunchedEffect(sessionUnlockedIds, lockedChatIds) {
        if (showLockedChats && lockedChatIds.isNotEmpty() && sessionUnlockedIds.none { it in lockedChatIds }) {
            showLockedChats = false
        }
    }

    val isSearchActive = searchQuery.isNotBlank()

    val messageSearchResults = remember(
        rawMessageSearchResults,
        isSearchActive,
        showLockedChats,
        lockedChatIds,
        selectedInboxFilter,
        chatRequestStates,
        localPreviewCache,
        currentUserId,
    ) {
        rawMessageSearchResults.filter { result ->
            val conversation = result.conversation
            (showLockedChats || conversation.chatId !in lockedChatIds) &&
                (isSearchActive || !conversation.isHidden) &&
                matchesInboxFilter(
                    conversation = conversation,
                    selectedInboxFilter = selectedInboxFilter,
                    chatRequestStates = chatRequestStates,
                    localPreviewSenderId = localPreviewCache[
                        homeViewModel.localPreviewCacheKey(currentUserId, conversation.chatId)
                    ]?.senderUserId,
                    currentUserId = currentUserId,
                )
        }
    }


    var selectedChatIds by remember {
        mutableStateOf<Set<String>>(emptySet())
    }

    var showBulkDeleteConfirmation by remember {
        mutableStateOf(false)
    }

    var actionMessage by
    remember {
        mutableStateOf<String?>(
            null
        )
    }

    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()

    fun showFeedback(message: String) {
        coroutineScope.launch {
            snackbarHostState.showInChatFeedback(message)
        }
    }

    LaunchedEffect(
        currentUserId
    ) {

        if (
            currentUserId.isNotBlank()
        ) {

            homeViewModel
                .startConversationListener(
                    currentUserId
                )
        }
    }

    LaunchedEffect(currentUserId, searchQuery) {
        homeViewModel.searchLocalMessages(
            currentUserId = currentUserId,
            rawQuery = searchQuery
        )
    }

    /*
     * =========================================================
     * FILTERED CONVERSATIONS
     * =========================================================
     *
     * This search is intentionally kept inside HomeScreen.
     *
     * It searches only the user's existing conversations.
     *
     * The separate Search screen will search for InChat users.
     */
    val filteredConversations =
        remember(
            conversations,
            localPreviewCache,
            currentUserId,
            searchQuery,
            lockedChatIds,
            showLockedChats,
        ) {

                val query =
                    searchQuery
                        .trim()
                        .lowercase(
                            Locale.getDefault()
                        )
                val usernameQuery =
                    query.removePrefix("@")

                if (
                    query.isBlank()
                ) {

                    conversations

                } else {

                    conversations.filter { conversation ->
                        val allowPreviewMatch =
                            showLockedChats || conversation.chatId !in lockedChatIds
                        val cachedPreview = if (allowPreviewMatch) {
                            localPreviewCache[
                                homeViewModel.localPreviewCacheKey(currentUserId, conversation.chatId)
                            ]?.text.orEmpty()
                        } else {
                            ""
                        }

                        val cachedUser = if (conversation.chatType != "group") {
                            userRepository.getCachedUser(conversation.otherUserId)
                        } else {
                            null
                        }
                        val cachedDisplayName = cachedUser?.displayName.orEmpty()
                        val cachedUsername = cachedUser?.username.orEmpty()

                        (usernameQuery.isNotEmpty() &&
                            (conversation
                                .otherUsername
                                .lowercase(
                                    Locale.getDefault()
                                )
                                .contains(
                                    usernameQuery
                                ) ||
                                cachedUsername
                                    .lowercase(
                                        Locale.getDefault()
                                    )
                                    .contains(
                                        usernameQuery
                                    ))) ||

                            cachedDisplayName
                                .lowercase(
                                    Locale.getDefault()
                                )
                                .contains(
                                    query
                                ) ||

                                cachedPreview
                                    .lowercase(
                                        Locale.getDefault()
                                    )
                                    .contains(
                                        query
                                    ) ||

                                (
                                    conversation.chatType ==
                                            "group" &&
                                    conversation.groupName
                                        .lowercase(
                                            Locale.getDefault()
                                        )
                                        .contains(
                                            query
                                        )
                                )
                    }
                }
        }

    var nowMillis by remember { mutableLongStateOf(FirebaseServerClock.now()) }
    LaunchedEffect(Unit) {
        while (true) {
            kotlinx.coroutines.delay(30_000L)
            nowMillis = FirebaseServerClock.now()
        }
    }

    val incomingRequestCount = remember(conversations, chatRequestStates, lockedChatIds) {
        conversations.count {
            !it.isHidden &&
                it.chatId !in lockedChatIds &&
                it.chatType != "group" &&
                chatRequestStates[it.chatId]?.status == ChatRequestStatus.PENDING_INCOMING
        }
    }

    val unreadChatCount = remember(conversations, localPreviewCache, currentUserId, lockedChatIds) {
        conversations.count { conversation ->
            val localSenderId = localPreviewCache[
                homeViewModel.localPreviewCacheKey(currentUserId, conversation.chatId)
            ]?.senderUserId
            !conversation.isHidden &&
                conversation.chatId !in lockedChatIds &&
                conversation.unreadCount > 0L &&
                conversation.lastSenderId != currentUserId &&
                localSenderId != currentUserId
        }
    }

    val conversationsMatchingInboxFilter = remember(
        filteredConversations,
        selectedInboxFilter,
        chatRequestStates,
        localPreviewCache,
        currentUserId,
    ) {
        filteredConversations.filter { conversation ->
            matchesInboxFilter(
                conversation = conversation,
                selectedInboxFilter = selectedInboxFilter,
                chatRequestStates = chatRequestStates,
                localPreviewSenderId = localPreviewCache[
                    homeViewModel.localPreviewCacheKey(currentUserId, conversation.chatId)
                ]?.senderUserId,
                currentUserId = currentUserId,
            )
        }
    }

    val lockedConversations =
        remember(conversationsMatchingInboxFilter, lockedChatIds) {
            conversationsMatchingInboxFilter.filter { it.chatId in lockedChatIds }
        }

    val visibleFilteredConversations =
        remember(conversationsMatchingInboxFilter, lockedChatIds) {
            conversationsMatchingInboxFilter.filter { !it.isHidden && it.chatId !in lockedChatIds }
        }

    val hiddenFilteredConversations =
        remember(conversationsMatchingInboxFilter, lockedChatIds) {
            conversationsMatchingInboxFilter.filter { it.isHidden && it.chatId !in lockedChatIds }
        }

    val allHiddenConversations =
        remember(conversations, lockedChatIds) {
            conversations.filter { it.isHidden && it.chatId !in lockedChatIds }
        }

    // Select All applies to this search/filter result. Locked and hidden chats are
    // included only when their section is visible on screen.
    val selectableChatIds = remember(
        visibleFilteredConversations,
        lockedConversations,
        hiddenFilteredConversations,
        showLockedChats,
        isSearchActive
    ) {
        (visibleFilteredConversations +
            (if (showLockedChats) lockedConversations else emptyList()) +
            if (isSearchActive) hiddenFilteredConversations else emptyList())
            .mapTo(linkedSetOf()) { it.chatId }
    }
    val selectedConversations = remember(conversations, selectedChatIds) {
        conversations.filter { it.chatId in selectedChatIds }
    }
    val allSelectableChatsSelected = selectableChatIds.isNotEmpty() &&
        selectableChatIds.all { it in selectedChatIds }

    LaunchedEffect(selectableChatIds) {
        val validSelection = selectedChatIds.intersect(selectableChatIds)
        if (validSelection != selectedChatIds) {
            selectedChatIds = validSelection
        }
    }

    val exitSelection: () -> Unit = {
        selectedChatIds = emptySet()
        onSelectionModeChange(false)
    }

    // If the navigation host ends selection mode (for example, when a
    // notification opens another destination), clear the local selection too.
    LaunchedEffect(homeSelectionMode) {
        if (homeSelectionMode) {
            // A context popup and multi-select are mutually exclusive states.
            selectedConversation = null
            pendingDeleteConversation = null
        }
        if (!homeSelectionMode && selectedChatIds.isNotEmpty()) {
            selectedChatIds = emptySet()
        }
    }
    val haptic = LocalHapticFeedback.current
    val toggleChatSelection: (String) -> Unit = { chatId ->
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        selectedChatIds = if (chatId in selectedChatIds) {
            selectedChatIds - chatId
        } else {
            selectedChatIds + chatId
        }
    }

    BackHandler(enabled = homeSelectionMode && !showBulkDeleteConfirmation) {
        exitSelection()
    }

    /*
     * =========================================================
     * ACTION MESSAGE
     * =========================================================
     */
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

    pendingMuteConversation?.let { muteTarget ->
        MuteDurationDialog(
            onSelectDuration = { duration ->
                ChatMuteStore.mute(context, currentUserId, muteTarget.chatId, duration)
                pendingMuteConversation = null
                showFeedback("Muted (${duration.label})")
            },
            onDismiss = { pendingMuteConversation = null }
        )
    }

    if (showBulkDeleteConfirmation) {
        val selectedCount = selectedConversations.size
        InChatActionDialog(
            title = if (selectedCount == 1) "Delete this chat?" else "Delete $selectedCount chats?",
            description = "The selected chats will be removed from your inbox. You will also leave any selected groups.",
            confirmLabel = "Delete",
            confirmIcon = Icons.Outlined.DeleteOutline,
            confirmDestructive = true,
            onConfirm = {
                val conversationsToDelete = selectedConversations.toList()
                showBulkDeleteConfirmation = false
                exitSelection()
                conversationsToDelete.forEach { conversation ->
                    homeViewModel.deleteConversation(
                        currentUserId = currentUserId,
                        chatId = conversation.chatId,
                        chatType = conversation.chatType
                    ) { success, error ->
                        if (!success) {
                            actionMessage = error ?: "We could not delete one of the selected chats. Please try again."
                        }
                    }
                }
            },
            onDismiss = { showBulkDeleteConfirmation = false }
        )
    }

    /*
     * =========================================================
     * HOME
     * =========================================================
     */
    Scaffold(

        containerColor =
            MaterialTheme
                .colorScheme
                .background,
        snackbarHost = {
            InChatSnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier.padding(bottom = 84.dp),
            )
        },

    ) { innerPadding ->

        Column(

            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(
                        innerPadding
                    )
        ) {

            HomeHeader(
                selectionMode = homeSelectionMode,
                selectedCount = selectedChatIds.size,
                totalSelectableCount = selectableChatIds.size,
                allSelected = allSelectableChatsSelected,
                onCancelSelection = exitSelection,
                onSelectAll = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    selectedChatIds = if (allSelectableChatsSelected) {
                        emptySet()
                    } else {
                        selectableChatIds
                    }
                },
                onOpenHiddenChats = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    if (allHiddenConversations.isEmpty()) {
                        showFeedback("No hidden chats")
                    } else {
                        showHiddenChatsSheet = true
                    }
                },
                onNewChatClick = { showNewChatOptions = true }
            )

            AnimatedVisibility(
                visible = !homeSelectionMode,
                enter = expandVertically(
                    expandFrom = Alignment.Top,
                    animationSpec = InChatMotion.navigationSpring()
                ) + fadeIn(animationSpec = InChatMotion.effects(175)),
                exit = shrinkVertically(
                    shrinkTowards = Alignment.Top,
                    animationSpec = InChatMotion.navigationSpring()
                ) + fadeOut(animationSpec = InChatMotion.effects(135))
            ) {
                HomeSearchBar(
                    query = searchQuery,
                    onQueryChange = { newQuery ->
                        searchQuery = newQuery
                    },
                    onClear = {
                        searchQuery = ""
                    }
                )
            }

            AnimatedVisibility(
                visible = !homeSelectionMode && (!conversationsLoaded || conversations.isNotEmpty()),
                enter = expandVertically(
                    expandFrom = Alignment.Top,
                    animationSpec = InChatMotion.navigationSpring()
                ) + fadeIn(animationSpec = InChatMotion.effects(175)),
                exit = shrinkVertically(
                    shrinkTowards = Alignment.Top,
                    animationSpec = InChatMotion.navigationSpring()
                ) + fadeOut(animationSpec = InChatMotion.effects(135))
            ) {
                HomeInboxFilterBar(
                    selectedFilter = selectedInboxFilter,
                    unreadCount = unreadChatCount,
                    incomingRequestCount = incomingRequestCount,
                    onFilterSelected = { selectedInboxFilter = it }
                )
            }

            /*
             * =================================================
             * CONTENT
             * =================================================
             */
            Box(
                modifier = Modifier
                    .weight(1f)
                    .imePadding()
            ) {
                if (
                    !conversationsLoaded
                ) {

                HomeConversationLoadingState()

            } else if (
                conversations.isEmpty()
            ) {

                EmptyConversationState(
                    onNewChatClick = { showNewChatOptions = true }
                )

            } else if (
                filteredConversations.isEmpty() && messageSearchResults.isEmpty() && !isSearchingMessages
            ) {

                NoSearchResults(

                    query =
                        searchQuery
                )

            } else {

                val listState = rememberLazyListState()
                val topVisibleChatId = visibleFilteredConversations.firstOrNull()?.chatId
                var previousTopVisibleChatId by remember { mutableStateOf<String?>(null) }
                LaunchedEffect(topVisibleChatId) {
                    val previous = previousTopVisibleChatId
                    previousTopVisibleChatId = topVisibleChatId
                    if (previous != null && topVisibleChatId != null && topVisibleChatId != previous) {
                        if (listState.firstVisibleItemIndex <= 1 && listState.firstVisibleItemScrollOffset == 0) {
                            listState.scrollToItem(0)
                        }
                    }
                }

                LazyColumn(

                    state = listState,

                    modifier = Modifier.fillMaxSize(),

                    contentPadding =
                        PaddingValues(
                            top = 2.dp,
                            bottom = if (homeSelectionMode) 100.dp else 96.dp
                        ),

                    verticalArrangement =
                        Arrangement.spacedBy(2.dp)
                ) {

                    if (lockedConversations.isNotEmpty()) {
                        item(
                            key = "locked_chats_toggle",
                            contentType = "locked_chats_toggle"
                        ) {
                            LockedChatsToggle(
                                lockedCount = lockedConversations.size,
                                expanded = showLockedChats,
                                onClick = {
                                    if (showLockedChats) {
                                        showLockedChats = false
                                        ChatLockStore.clearSessionUnlocks(currentUserId)
                                    } else {
                                        ChatLockStore.authenticateChatLock(
                                            context = context,
                                            title = "Locked chats",
                                            subtitle = "Confirm your fingerprint or device PIN to view locked chats",
                                            onSuccess = {
                                                ChatLockStore.markAllSessionUnlocked(
                                                    currentUserId,
                                                    lockedConversations.map { it.chatId }
                                                )
                                                showLockedChats = true
                                            },
                                            onError = { err -> actionMessage = err },
                                        )
                                    }
                                }
                            )
                        }

                        if (showLockedChats) {
                            itemsIndexed(
                                items = lockedConversations,
                                key = { _, it -> "locked_${it.chatId}" },
                                contentType = { _, it ->
                                    if (it.chatType == "group") {
                                        "group_conversation"
                                    } else {
                                        "direct_conversation"
                                    }
                                }
                            ) { index, conversation ->
                                ConversationItem(
                                    itemModifier = Modifier.animateItem(
                                        fadeInSpec = InChatMotion.effects(180),
                                        placementSpec = InChatMotion.contentSpring(),
                                        fadeOutSpec = InChatMotion.effects(140)
                                    ),
                                    conversation = conversation,
                                    homeViewModel = homeViewModel,
                                    cachedLocalPreview = localPreviewCache[
                                        homeViewModel.localPreviewCacheKey(currentUserId, conversation.chatId)
                                    ],
                                    cachedReceipts = receiptCache[
                                        homeViewModel.localPreviewCacheKey(currentUserId, conversation.chatId)
                                    ],
                                    userRepository = userRepository,
                                    groupChatRepository = groupChatRepository,
                                    currentUserId = currentUserId,
                                    nowMillis = nowMillis,
                                    itemShape = segmentedRowShape(index, lockedConversations.size),
                                    isMuted = ChatMuteStore.isMutedValue(
                                        mutedUntilByChatKey[ChatMuteStore.chatKey(currentUserId, conversation.chatId)],
                                        nowMillis
                                    ),
                                    isIncomingRequest = conversation.chatType != "group" &&
                                        chatRequestStates[conversation.chatId]?.status == ChatRequestStatus.PENDING_INCOMING,
                                    isSelectionMode = homeSelectionMode,
                                    isSelected = conversation.chatId in selectedChatIds,
                                    isContextMenuOpen = selectedConversation != null && !homeSelectionMode,
                                    onSelectChat = {
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        selectedConversation = null
                                        pendingDeleteConversation = null
                                        selectedChatIds = setOf(conversation.chatId)
                                        onSelectionModeChange(true)
                                    },
                                    onClick = {
                                        if (homeSelectionMode) {
                                            toggleChatSelection(conversation.chatId)
                                        } else {
                                            pendingDeleteConversation = null
                                            selectedConversation = null
                                            homeViewModel.markConversationReadLocally(
                                                currentUserId = currentUserId,
                                                chatId = conversation.chatId
                                            )
                                            onConversationClick(conversation)
                                        }
                                    },
                                    onLongClick = {
                                        if (homeSelectionMode) {
                                            toggleChatSelection(conversation.chatId)
                                        } else {
                                            pendingDeleteConversation = null
                                            selectedConversation = conversation
                                        }
                                    },
                                    showActions = !homeSelectionMode && selectedConversation?.chatId == conversation.chatId,
                                    onDismissActions = {
                                        pendingDeleteConversation = null
                                        selectedConversation = null
                                    },
                                    onToggleFavorite = {
                                        val nextFavorite = !conversation.isFavorite
                                        homeViewModel.setConversationFavorite(
                                            currentUserId = currentUserId,
                                            chatId = conversation.chatId,
                                            favorite = nextFavorite
                                        ) { success, error ->
                                            selectedConversation = null
                                            if (success) {
                                                showFeedback(if (nextFavorite) "Added to favorites" else "Removed from favorites")
                                            } else {
                                                actionMessage = error ?: "We could not update favorites. Please try again."
                                            }
                                        }
                                    },
                                    onTogglePin = {
                                        val nextPinned = !conversation.isPinned
                                        homeViewModel.setConversationPinned(
                                            currentUserId = currentUserId,
                                            chatId = conversation.chatId,
                                            pinned = nextPinned
                                        ) { success, error ->
                                            selectedConversation = null
                                            if (success) {
                                                showFeedback(if (nextPinned) "Chat pinned" else "Chat unpinned")
                                            } else {
                                                actionMessage = error ?: "We could not update the pinned chat. Please try again."
                                            }
                                        }
                                    },
                                    onToggleHidden = {
                                        val nextHidden = !conversation.isHidden
                                        homeViewModel.setConversationHidden(
                                            currentUserId = currentUserId,
                                            chatId = conversation.chatId,
                                            hidden = nextHidden
                                        ) { success, error ->
                                            selectedConversation = null
                                            if (success) {
                                                showFeedback(
                                                    if (nextHidden) {
                                                        "Chat hidden · Long-press Messages or search to view"
                                                    } else {
                                                        "Chat unhidden"
                                                    }
                                                )
                                            } else {
                                                actionMessage = error ?: "We could not update hidden chats. Please try again."
                                            }
                                        }
                                    },
                                    onToggleMute = {
                                        val isCurrentlyMuted = ChatMuteStore.isMutedValue(
                                            mutedUntilByChatKey[ChatMuteStore.chatKey(currentUserId, conversation.chatId)],
                                            nowMillis
                                        )
                                        selectedConversation = null
                                        if (isCurrentlyMuted) {
                                            ChatMuteStore.unmute(context, currentUserId, conversation.chatId)
                                            showFeedback("Notifications unmuted")
                                        } else {
                                            pendingMuteConversation = conversation
                                        }
                                    },
                                    confirmingDelete = pendingDeleteConversation?.chatId == conversation.chatId,
                                    onCancelDelete = { pendingDeleteConversation = null },
                                    onConfirmDelete = {
                                        pendingDeleteConversation = null
                                        selectedConversation = null
                                        homeViewModel.deleteConversation(
                                            currentUserId = currentUserId,
                                            chatId = conversation.chatId,
                                            chatType = conversation.chatType
                                        ) { success, error ->
                                            if (!success) actionMessage = error ?: "We could not delete this chat. Please try again."
                                        }
                                    },
                                    onDelete = { pendingDeleteConversation = conversation }
                                )
                            }
                        }
                    }

                    if (isSearchActive && hiddenFilteredConversations.isNotEmpty()) {
                        item(
                            key = "hidden_search_header",
                            contentType = "hidden_search_header"
                        ) {
                            Text(
                                text = "Hidden",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
                            )
                        }

                        itemsIndexed(
                            items = hiddenFilteredConversations,
                            key = { _, it -> "hidden_${it.chatId}" },
                            contentType = { _, it ->
                                if (it.chatType == "group") {
                                    "group_conversation"
                                } else {
                                    "direct_conversation"
                                }
                            }
                        ) { index, conversation ->
                            ConversationItem(
                                itemModifier = Modifier.animateItem(
                                    fadeInSpec = InChatMotion.effects(180),
                                    placementSpec = InChatMotion.contentSpring(),
                                    fadeOutSpec = InChatMotion.effects(140)
                                ),
                                conversation = conversation,
                                homeViewModel = homeViewModel,
                                cachedLocalPreview = localPreviewCache[
                                    homeViewModel.localPreviewCacheKey(currentUserId, conversation.chatId)
                                ],
                                cachedReceipts = receiptCache[
                                    homeViewModel.localPreviewCacheKey(currentUserId, conversation.chatId)
                                ],
                                userRepository = userRepository,
                                groupChatRepository = groupChatRepository,
                                currentUserId = currentUserId,
                                nowMillis = nowMillis,
                                itemShape = segmentedRowShape(index, hiddenFilteredConversations.size),
                                isMuted = ChatMuteStore.isMutedValue(
                                    mutedUntilByChatKey[ChatMuteStore.chatKey(currentUserId, conversation.chatId)],
                                    nowMillis
                                ),
                                isIncomingRequest = conversation.chatType != "group" &&
                                    chatRequestStates[conversation.chatId]?.status == ChatRequestStatus.PENDING_INCOMING,
                                isSelectionMode = homeSelectionMode,
                                isSelected = conversation.chatId in selectedChatIds,
                                isContextMenuOpen = selectedConversation != null && !homeSelectionMode,
                                onSelectChat = {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    selectedConversation = null
                                    pendingDeleteConversation = null
                                    selectedChatIds = setOf(conversation.chatId)
                                    onSelectionModeChange(true)
                                },
                                onClick = {
                                    if (homeSelectionMode) {
                                        toggleChatSelection(conversation.chatId)
                                    } else {
                                        pendingDeleteConversation = null
                                        selectedConversation = null
                                        homeViewModel.markConversationReadLocally(
                                            currentUserId = currentUserId,
                                            chatId = conversation.chatId
                                        )
                                        onConversationClick(conversation)
                                    }
                                },
                                onLongClick = {
                                    if (homeSelectionMode) {
                                        toggleChatSelection(conversation.chatId)
                                    } else {
                                        pendingDeleteConversation = null
                                        selectedConversation = conversation
                                    }
                                },
                                showActions = !homeSelectionMode && selectedConversation?.chatId == conversation.chatId,
                                onDismissActions = {
                                    pendingDeleteConversation = null
                                    selectedConversation = null
                                },
                                onToggleFavorite = {
                                    val nextFavorite = !conversation.isFavorite
                                    homeViewModel.setConversationFavorite(
                                        currentUserId = currentUserId,
                                        chatId = conversation.chatId,
                                        favorite = nextFavorite
                                    ) { success, error ->
                                        selectedConversation = null
                                        if (success) {
                                            showFeedback(if (nextFavorite) "Added to favorites" else "Removed from favorites")
                                        } else {
                                            actionMessage = error ?: "We could not update favorites. Please try again."
                                        }
                                    }
                                },
                                onTogglePin = {
                                    val nextPinned = !conversation.isPinned
                                    homeViewModel.setConversationPinned(
                                        currentUserId = currentUserId,
                                        chatId = conversation.chatId,
                                        pinned = nextPinned
                                    ) { success, error ->
                                        selectedConversation = null
                                        if (success) {
                                            showFeedback(if (nextPinned) "Chat pinned" else "Chat unpinned")
                                        } else {
                                            actionMessage = error ?: "We could not update the pinned chat. Please try again."
                                        }
                                    }
                                },
                                onToggleHidden = {
                                    val nextHidden = !conversation.isHidden
                                    homeViewModel.setConversationHidden(
                                        currentUserId = currentUserId,
                                        chatId = conversation.chatId,
                                        hidden = nextHidden
                                    ) { success, error ->
                                        selectedConversation = null
                                        if (success) {
                                            showFeedback(
                                                if (nextHidden) {
                                                    "Chat hidden · Long-press Messages or search to view"
                                                } else {
                                                    "Chat unhidden"
                                                }
                                            )
                                        } else {
                                            actionMessage = error ?: "We could not update hidden chats. Please try again."
                                        }
                                    }
                                },
                                onToggleMute = {
                                    val isCurrentlyMuted = ChatMuteStore.isMutedValue(
                                        mutedUntilByChatKey[ChatMuteStore.chatKey(currentUserId, conversation.chatId)],
                                        nowMillis
                                    )
                                    selectedConversation = null
                                    if (isCurrentlyMuted) {
                                        ChatMuteStore.unmute(context, currentUserId, conversation.chatId)
                                        showFeedback("Notifications unmuted")
                                    } else {
                                        pendingMuteConversation = conversation
                                    }
                                },
                                confirmingDelete = pendingDeleteConversation?.chatId == conversation.chatId,
                                onCancelDelete = { pendingDeleteConversation = null },
                                onConfirmDelete = {
                                    pendingDeleteConversation = null
                                    selectedConversation = null
                                    homeViewModel.deleteConversation(
                                        currentUserId = currentUserId,
                                        chatId = conversation.chatId,
                                        chatType = conversation.chatType
                                    ) { success, error ->
                                        if (!success) actionMessage = error ?: "We could not delete this chat. Please try again."
                                    }
                                },
                                onDelete = { pendingDeleteConversation = conversation }
                            )
                        }
                    }

                    if (visibleFilteredConversations.isEmpty() && lockedConversations.isEmpty() && (!isSearchActive || hiddenFilteredConversations.isEmpty()) && messageSearchResults.isEmpty()) {
                        item(
                            key = "inbox_filter_empty_state",
                            contentType = "inbox_filter_empty_state"
                        ) {
                            HomeInboxFilterEmptyState(
                                selectedFilter = selectedInboxFilter,
                                onShowAll = { selectedInboxFilter = "All" }
                            )
                        }
                    } else if (visibleFilteredConversations.isNotEmpty()) {
                    itemsIndexed(
                        items = visibleFilteredConversations,
                        key = { _, it -> it.chatId },
                        contentType = { _, it ->
                            if (it.chatType == "group") {
                                "group_conversation"
                            } else {
                                "direct_conversation"
                            }
                        }
                    ) { index, conversation ->
                        ConversationItem(
                            itemModifier = Modifier.animateItem(
                                fadeInSpec = InChatMotion.effects(180),
                                placementSpec = InChatMotion.contentSpring(),
                                fadeOutSpec = InChatMotion.effects(140)
                            ),
                            conversation = conversation,
                            homeViewModel = homeViewModel,
                            cachedLocalPreview = localPreviewCache[
                                homeViewModel.localPreviewCacheKey(currentUserId, conversation.chatId)
                            ],
                            cachedReceipts = receiptCache[
                                homeViewModel.localPreviewCacheKey(currentUserId, conversation.chatId)
                            ],
                            userRepository = userRepository,
                            groupChatRepository = groupChatRepository,
                            currentUserId = currentUserId,
                            nowMillis = nowMillis,
                            itemShape = segmentedRowShape(index, visibleFilteredConversations.size),
                            isMuted = ChatMuteStore.isMutedValue(
                                mutedUntilByChatKey[ChatMuteStore.chatKey(currentUserId, conversation.chatId)],
                                nowMillis
                            ),
                            isIncomingRequest = conversation.chatType != "group" &&
                                chatRequestStates[conversation.chatId]?.status == ChatRequestStatus.PENDING_INCOMING,
                            isSelectionMode = homeSelectionMode,
                            isSelected = conversation.chatId in selectedChatIds,
                            isContextMenuOpen = selectedConversation != null && !homeSelectionMode,
                            onSelectChat = {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                selectedConversation = null
                                pendingDeleteConversation = null
                                selectedChatIds = setOf(conversation.chatId)
                                onSelectionModeChange(true)
                            },
                            onClick = {
                                if (homeSelectionMode) {
                                    toggleChatSelection(conversation.chatId)
                                } else {
                                    pendingDeleteConversation = null
                                    selectedConversation = null
                                    homeViewModel.markConversationReadLocally(
                                        currentUserId = currentUserId,
                                        chatId = conversation.chatId
                                    )
                                    onConversationClick(conversation)
                                }
                            },
                            onLongClick = {
                                if (homeSelectionMode) {
                                    toggleChatSelection(conversation.chatId)
                                } else {
                                    pendingDeleteConversation = null
                                    selectedConversation = conversation
                                }
                            },
                            showActions = !homeSelectionMode && selectedConversation?.chatId == conversation.chatId,
                            onDismissActions = {
                                pendingDeleteConversation = null
                                selectedConversation = null
                            },
                            onToggleFavorite = {
                                val nextFavorite = !conversation.isFavorite
                                homeViewModel.setConversationFavorite(
                                    currentUserId = currentUserId,
                                    chatId = conversation.chatId,
                                    favorite = nextFavorite
                                ) { success, error ->
                                    selectedConversation = null
                                    if (success) {
                                        showFeedback(if (nextFavorite) "Added to favorites" else "Removed from favorites")
                                    } else {
                                        actionMessage = error ?: "We could not update favorites. Please try again."
                                    }
                                }
                            },
                            onTogglePin = {
                                val nextPinned = !conversation.isPinned
                                homeViewModel.setConversationPinned(
                                    currentUserId = currentUserId,
                                    chatId = conversation.chatId,
                                    pinned = nextPinned
                                ) { success, error ->
                                    selectedConversation = null
                                    if (success) {
                                        showFeedback(if (nextPinned) "Chat pinned" else "Chat unpinned")
                                    } else {
                                        actionMessage = error ?: "We could not update the pinned chat. Please try again."
                                    }
                                }
                            },
                            onToggleHidden = {
                                val hiding = !conversation.isHidden
                                homeViewModel.setConversationHidden(
                                    currentUserId = currentUserId,
                                    chatId = conversation.chatId,
                                    hidden = hiding
                                ) { success, error ->
                                    selectedConversation = null
                                    if (success) {
                                        showFeedback(
                                            if (hiding) {
                                                "Chat hidden · Long-press Messages or search to view"
                                            } else {
                                                "Chat unhidden"
                                            }
                                        )
                                    } else {
                                        actionMessage = error ?: "We could not update hidden chats. Please try again."
                                    }
                                }
                            },
                            onToggleMute = {
                                val isCurrentlyMuted = ChatMuteStore.isMutedValue(
                                    mutedUntilByChatKey[ChatMuteStore.chatKey(currentUserId, conversation.chatId)],
                                    nowMillis
                                )
                                selectedConversation = null
                                if (isCurrentlyMuted) {
                                    ChatMuteStore.unmute(context, currentUserId, conversation.chatId)
                                    showFeedback("Notifications unmuted")
                                } else {
                                    pendingMuteConversation = conversation
                                }
                            },
                            confirmingDelete = pendingDeleteConversation?.chatId == conversation.chatId,
                            onCancelDelete = { pendingDeleteConversation = null },
                            onConfirmDelete = {
                                pendingDeleteConversation = null
                                selectedConversation = null
                                homeViewModel.deleteConversation(
                                    currentUserId = currentUserId,
                                    chatId = conversation.chatId,
                                    chatType = conversation.chatType
                                ) { success, error ->
                                    if (!success) actionMessage = error ?: "We could not delete this chat. Please try again."
                                }
                            },
                            onDelete = { pendingDeleteConversation = conversation }
                        )
                    }

                    }

                    if (!homeSelectionMode && searchQuery.trim().length >= 2 && messageSearchResults.isNotEmpty()) {
                        item(
                            key = "message_search_header",
                            contentType = "message_search_header"
                        ) {
                            Text(
                                text = "Messages",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
                            )
                        }
                        itemsIndexed(
                            items = messageSearchResults,
                            key = { _, it -> "msg_search_${it.chatId}_${it.messageId}" },
                            contentType = { _, _ -> "message_search_result" }
                        ) { index, result ->
                            HomeMessageSearchResultRow(
                                result = result,
                                query = searchQuery.trim(),
                                userRepository = userRepository,
                                groupChatRepository = groupChatRepository,
                                nowMillis = nowMillis,
                                itemShape = segmentedRowShape(index, messageSearchResults.size),
                                onClick = {
                                    homeViewModel.markConversationReadLocally(
                                        currentUserId = currentUserId,
                                        chatId = result.chatId
                                    )
                                    onMessageSearchResultClick(result)
                                }
                            )
                        }
                    }
                }

                val showTopEdgeOverlay by remember(listState) {
                    derivedStateOf { listState.canScrollBackward }
                }
                val showBottomEdgeOverlay by remember(listState) {
                    derivedStateOf { listState.canScrollForward }
                }
                val topEdgeOverlayAlpha by animateFloatAsState(
                    targetValue = if (selectedConversation == null && showTopEdgeOverlay) 1f else 0f,
                    animationSpec = InChatMotion.effects(140),
                    label = "homeListTopEdgeOverlayAlpha"
                )
                val bottomEdgeOverlayAlpha by animateFloatAsState(
                    targetValue = if (selectedConversation == null && showBottomEdgeOverlay) 1f else 0f,
                    animationSpec = InChatMotion.effects(140),
                    label = "homeListBottomEdgeOverlayAlpha"
                )
                val listBgColor = MaterialTheme.colorScheme.background
                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .zIndex(1f)
                        .graphicsLayer { alpha = topEdgeOverlayAlpha }
                        .fillMaxWidth()
                        .height(22.dp)
                        .background(
                            Brush.verticalGradient(
                                0.0f to listBgColor,
                                0.38f to listBgColor.copy(alpha = 0.78f),
                                0.72f to listBgColor.copy(alpha = 0.35f),
                                1.0f to Color.Transparent,
                            )
                        )
                )
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .zIndex(1f)
                        .graphicsLayer { alpha = bottomEdgeOverlayAlpha }
                        .fillMaxWidth()
                        .height(if (homeSelectionMode) 56.dp else 84.dp)
                        .background(
                            Brush.verticalGradient(
                                0.0f to Color.Transparent,
                                0.35f to listBgColor.copy(alpha = 0.55f),
                                0.68f to listBgColor.copy(alpha = 0.88f),
                                1.0f to listBgColor,
                            )
                        )
                )
            }

            this@Column.AnimatedVisibility(
                visible = homeSelectionMode,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .zIndex(2f),
                // Overlay the replacement dock so selection does not resize
                // the inbox viewport or move the selected conversation.
                enter = expandVertically(
                    expandFrom = Alignment.Bottom,
                    animationSpec = InChatMotion.navigationSpring()
                ) + fadeIn(animationSpec = InChatMotion.effects(175)),
                exit = shrinkVertically(
                    shrinkTowards = Alignment.Bottom,
                    animationSpec = InChatMotion.navigationSpring()
                ) + fadeOut(animationSpec = InChatMotion.effects(145))
            ) {
                val allSelectedAreHidden = selectedConversations.isNotEmpty() &&
                    selectedConversations.all { it.isHidden }
                val allSelectedAreFavorite = selectedConversations.isNotEmpty() &&
                    selectedConversations.all { it.isFavorite }
                val allSelectedArePinned = selectedConversations.isNotEmpty() &&
                    selectedConversations.all { it.isPinned }

                BulkSelectionBar(
                    enabled = selectedConversations.isNotEmpty(),
                    hideLabel = if (allSelectedAreHidden) "Show" else "Hide",
                    favoriteLabel = if (allSelectedAreFavorite) "Unfavorite" else "Favorite",
                    pinLabel = if (allSelectedArePinned) "Unpin" else "Pin",
                    onToggleHidden = {
                        val selectedForAction = selectedConversations.toList()
                        val shouldHide = selectedForAction.any { !it.isHidden }
                        exitSelection()
                        selectedForAction.forEach { conversation ->
                            if (conversation.isHidden != shouldHide) {
                                homeViewModel.setConversationHidden(
                                    currentUserId = currentUserId,
                                    chatId = conversation.chatId,
                                    hidden = shouldHide
                                ) { success, error ->
                                    if (!success) {
                                        actionMessage = error ?: "We could not update hidden chats. Please try again."
                                    }
                                }
                            }
                        }
                    },
                    onToggleFavorite = {
                        val selectedForAction = selectedConversations.toList()
                        val shouldFavorite = selectedForAction.any { !it.isFavorite }
                        exitSelection()
                        selectedForAction.forEach { conversation ->
                            if (conversation.isFavorite != shouldFavorite) {
                                homeViewModel.setConversationFavorite(
                                    currentUserId = currentUserId,
                                    chatId = conversation.chatId,
                                    favorite = shouldFavorite
                                ) { success, error ->
                                    if (!success) {
                                        actionMessage = error ?: "We could not update favorites. Please try again."
                                    }
                                }
                            }
                        }
                    },
                    onTogglePin = {
                        val selectedForAction = selectedConversations.toList()
                        val shouldPin = selectedForAction.any { !it.isPinned }
                        exitSelection()
                        selectedForAction.forEach { conversation ->
                            if (conversation.isPinned != shouldPin) {
                                homeViewModel.setConversationPinned(
                                    currentUserId = currentUserId,
                                    chatId = conversation.chatId,
                                    pinned = shouldPin
                                ) { success, error ->
                                    if (!success) {
                                        actionMessage = error ?: "We could not update pinned chats. Please try again."
                                    }
                                }
                            }
                        }
                    },
                    onDelete = {
                        showBulkDeleteConfirmation = true
                    }
                )
            }
            }
        }
    }

    if (showNewChatOptions) {
        NewChatOptionsSheet(
            onDismiss = { showNewChatOptions = false },
            onNewMessage = {
                showNewChatOptions = false
                onNewMessageClick()
            },
            onNewGroup = {
                showNewChatOptions = false
                onCreateGroupClick()
            }
        )
    }

    if (showHiddenChatsSheet) {
        HiddenChatsSheet(
            hiddenConversations = allHiddenConversations,
            currentUserId = currentUserId,
            homeViewModel = homeViewModel,
            localPreviewCache = localPreviewCache,
            userRepository = userRepository,
            nowMillis = nowMillis,
            onDismiss = { showHiddenChatsSheet = false },
            onOpenConversation = { conversation ->
                showHiddenChatsSheet = false
                homeViewModel.markConversationReadLocally(
                    currentUserId = currentUserId,
                    chatId = conversation.chatId
                )
                onConversationClick(conversation)
            },
            onUnhideConversation = { conversation ->
                homeViewModel.setConversationHidden(
                    currentUserId = currentUserId,
                    chatId = conversation.chatId,
                    hidden = false
                ) { success, error ->
                    if (!success) {
                        actionMessage = error ?: "We could not unhide this chat. Please try again."
                    } else if (allHiddenConversations.size <= 1) {
                        showHiddenChatsSheet = false
                    }
                }
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HiddenChatsSheet(
    hiddenConversations: List<Conversation>,
    currentUserId: String,
    homeViewModel: HomeViewModel,
    localPreviewCache: Map<String, LocalConversationPreview>,
    userRepository: UserRepository,
    nowMillis: Long,
    onDismiss: () -> Unit,
    onOpenConversation: (Conversation) -> Unit,
    onUnhideConversation: (Conversation) -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Outlined.VisibilityOff,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = "Hidden chats (${hiddenConversations.size})",
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontFamily = GoogleSansFlex,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
            Text(
                text = "These chats are hidden from your main inbox. Tap to open or unhide.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(4.dp))

            if (hiddenConversations.isEmpty()) {
                Text(
                    text = "No hidden chats",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 16.dp),
                )
            } else {
                hiddenConversations.forEach { conversation ->
                    val cached = localPreviewCache[
                        homeViewModel.localPreviewCacheKey(currentUserId, conversation.chatId)
                    ]
                    var resolvedOtherName by remember(conversation.otherUserId, conversation.otherUsername, conversation.chatType) {
                        mutableStateOf(
                            if (conversation.chatType == "group") {
                                conversation.otherUsername
                            } else {
                                userRepository.getCachedUser(conversation.otherUserId)
                                    ?.displayName
                                    ?.trim()
                                    ?.takeIf(String::isNotBlank)
                                    ?: conversation.otherUsername
                            }
                        )
                    }
                    if (conversation.chatType != "group") {
                        LaunchedEffect(conversation.otherUserId) {
                            val fetched = userRepository.getUserByIdFast(conversation.otherUserId)
                            val resolved = fetched?.displayName?.trim()?.takeIf(String::isNotBlank)
                            if (resolved != null) {
                                resolvedOtherName = resolved
                            }
                        }
                    }
                    val title = if (conversation.chatType == "group") {
                        conversation.groupName.ifBlank { "Group" }
                    } else {
                        resolvedOtherName.ifBlank { "InChat user" }
                    }
                    val hasUnread = conversation.unreadCount > 0L &&
                        conversation.lastSenderId != currentUserId &&
                        cached?.senderUserId != currentUserId
                    val rawPreview = cached?.text?.takeIf { it.isNotBlank() }
                        ?: conversation.safeInboxPreview(hasUnread = hasUnread)
                    val timeTimestamp = cached?.timestamp?.takeIf { it > 0L } ?: conversation.lastTimestamp
                    val timeLabel = formatConversationTime(timeTimestamp, nowMillis)
                    val preview = listOf(rawPreview, timeLabel)
                        .filter { it.isNotBlank() }
                        .joinToString(" · ")
                    val photo = remember(conversation.otherUserId, conversation.chatType, conversation.groupPhotoUrl) {
                        if (conversation.chatType == "group") {
                            conversation.groupPhotoUrl
                        } else {
                            userRepository.getCachedPhotoForUser(conversation.otherUserId)
                        }
                    }

                    Surface(
                        onClick = { onOpenConversation(conversation) },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(42.dp)
                                    .clip(if (conversation.chatType == "group") RoundedCornerShape(13.dp) else CircleShape),
                            ) {
                                if (conversation.chatType == "group") {
                                    GroupAvatar(
                                        groupName = title,
                                        modifier = Modifier.fillMaxSize(),
                                        fontSize = 18.sp,
                                        groupPhotoUrl = photo,
                                    )
                                } else {
                                    InChatProfileAvatar(
                                        profilePhotoUrl = photo,
                                        modifier = Modifier.fillMaxSize(),
                                        iconSize = 20.dp,
                                        contentDescription = title,
                                    )
                                }
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = title,
                                    style = MaterialTheme.typography.titleSmall.copy(
                                        fontFamily = GoogleSansFlex,
                                        fontWeight = if (hasUnread) FontWeight.SemiBold else FontWeight.Medium,
                                    ),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (preview.isNotBlank()) {
                                    Text(
                                        text = preview,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (hasUnread) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            if (hasUnread) {
                                Surface(
                                    modifier = Modifier
                                        .padding(end = 8.dp)
                                        .defaultMinSize(minWidth = 22.dp, minHeight = 20.dp),
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.primary,
                                ) {
                                    Box(
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            text = if (conversation.unreadCount > 99L) "99+" else conversation.unreadCount.toString(),
                                            fontFamily = GoogleSansFlex,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onPrimary,
                                        )
                                    }
                                }
                            }
                            TextButton(onClick = { onUnhideConversation(conversation) }) {
                                Text(
                                    text = "Unhide",
                                    fontFamily = GoogleSansFlex,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/*
 * ============================================================
 * NEW CHAT OPTIONS
 * ============================================================*/
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NewChatOptionsSheet(
    onDismiss: () -> Unit,
    onNewMessage: () -> Unit,
    onNewGroup: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "New chat",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = "Choose how you want to start a conversation.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(Modifier.height(4.dp))

            NewChatOptionRow(
                icon = Icons.Default.Person,
                title = "New message",
                subtitle = "Start a private conversation",
                onClick = onNewMessage
            )
            NewChatOptionRow(
                icon = Icons.Default.GroupAdd,
                title = "New group",
                subtitle = "Create a chat with multiple people",
                onClick = onNewGroup
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun NewChatOptionRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                modifier = Modifier.size(44.dp),
                shape = MaterialShapes.Cookie9Sided.toShape(),
                color = MaterialTheme.colorScheme.primaryContainer,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                        tint = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 12.dp)
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

private val M3ExpressiveAddIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "M3ExpressiveAdd",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply {
        path(
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 2.6f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        ) {
            moveTo(12f, 5.2f)
            lineTo(12f, 18.8f)
            moveTo(5.2f, 12f)
            lineTo(18.8f, 12f)
        }
    }.build()
}

/*
 * ============================================================
 * HOME HEADER
 * ============================================================
 */
@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun HomeHeader(
    selectionMode: Boolean,
    selectedCount: Int,
    totalSelectableCount: Int,
    allSelected: Boolean,
    onCancelSelection: () -> Unit,
    onSelectAll: () -> Unit,
    onOpenHiddenChats: () -> Unit,
    onNewChatClick: () -> Unit
) {
    AnimatedContent(
        targetState = selectionMode,
        modifier = Modifier.fillMaxWidth(),
        transitionSpec = {
            (fadeIn(animationSpec = InChatMotion.effects(185)) +
                slideInVertically(
                    initialOffsetY = { height -> height / 8 },
                    animationSpec = InChatMotion.navigationSpring()
                )) togetherWith
                (fadeOut(animationSpec = InChatMotion.effects(125)) +
                    slideOutVertically(
                        targetOffsetY = { height -> -height / 10 },
                        animationSpec = InChatMotion.navigationSpring()
                    ))
        },
        label = "homeHeaderSelectionTransition"
    ) { showSelectionActions ->
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (showSelectionActions) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    tonalElevation = 0.dp,
                    shadowElevation = 0.dp
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FilledTonalIconButton(
                            onClick = onCancelSelection,
                            modifier = Modifier.size(38.dp),
                            colors = IconButtonDefaults.filledTonalIconButtonColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                                contentColor = MaterialTheme.colorScheme.onSurface
                            )
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Cancel selection",
                                modifier = Modifier.size(18.dp)
                            )
                        }

                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .padding(horizontal = 10.dp),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            Text(
                                text = when {
                                    selectedCount == 0 -> "Tap chats to select"
                                    totalSelectableCount > 0 -> "$selectedCount of $totalSelectableCount selected"
                                    else -> "$selectedCount selected"
                                },
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontFamily = GoogleSansFlex,
                                    fontSize = 15.5.sp,
                                    fontWeight = if (selectedCount > 0) FontWeight.SemiBold else FontWeight.Medium
                                ),
                                color = if (selectedCount > 0) {
                                    MaterialTheme.colorScheme.onSurface
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        Surface(
                            modifier = Modifier
                                .clip(CircleShape)
                                .clickable(enabled = totalSelectableCount > 0, onClick = onSelectAll),
                            shape = CircleShape,
                            color = if (allSelected) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHighest
                            }
                        ) {
                            Text(
                                text = if (allSelected) "Clear" else "Select all",
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontFamily = GoogleSansFlex,
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.SemiBold
                                ),
                                color = if (totalSelectableCount > 0) {
                                    if (allSelected) {
                                        MaterialTheme.colorScheme.onPrimaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.primary
                                    }
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                                },
                                maxLines = 1
                            )
                        }
                    }
                }
            } else {
                Text(
                    text = "Messages",
                    fontFamily = GoogleSansFlex,
                    fontWeight = FontWeight.Bold,
                    fontSize = 28.sp,
                    lineHeight = 34.sp,
                    letterSpacing = (-0.5).sp,
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier
                        .weight(1f)
                        .combinedClickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {},
                            onLongClick = onOpenHiddenChats,
                        )
                )

                FilledIconButton(
                    onClick = onNewChatClick,
                    modifier = Modifier.size(44.dp),
                    shapes = IconButtonDefaults.shapes(),
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                    ),
                ) {
                    Icon(
                        imageVector = M3ExpressiveAddIcon,
                        contentDescription = "New chat",
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
        }
    }
}
@Composable
private fun BulkSelectionBar(
    enabled: Boolean,
    hideLabel: String,
    favoriteLabel: String,
    pinLabel: String,
    onToggleHidden: () -> Unit,
    onToggleFavorite: () -> Unit,
    onTogglePin: () -> Unit,
    onDelete: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        shape = RoundedCornerShape(26.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        border = BorderStroke(
            width = 0.75.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            BulkSelectionDockAction(
                icon = Icons.Outlined.PushPin,
                label = pinLabel,
                enabled = enabled,
                onClick = onTogglePin,
                modifier = Modifier.weight(1f)
            )
            BulkSelectionDockAction(
                icon = if (hideLabel == "Show") {
                    Icons.Outlined.Visibility
                } else {
                    Icons.Outlined.VisibilityOff
                },
                label = hideLabel,
                enabled = enabled,
                onClick = onToggleHidden,
                modifier = Modifier.weight(1f)
            )
            BulkSelectionDockAction(
                icon = if (favoriteLabel == "Unfavorite") {
                    Icons.Filled.Star
                } else {
                    Icons.Outlined.Star
                },
                label = favoriteLabel,
                enabled = enabled,
                onClick = onToggleFavorite,
                modifier = Modifier.weight(1f)
            )
            BulkSelectionDockAction(
                icon = Icons.Outlined.DeleteOutline,
                label = "Delete",
                enabled = enabled,
                destructive = true,
                onClick = onDelete,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun BulkSelectionDockAction(
    icon: ImageVector,
    label: String,
    enabled: Boolean,
    destructive: Boolean = false,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val containerColor = when {
        !enabled -> androidx.compose.ui.graphics.Color.Transparent
        destructive -> MaterialTheme.colorScheme.errorContainer
        else -> androidx.compose.ui.graphics.Color.Transparent
    }
    val contentColor = when {
        !enabled -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.42f)
        destructive -> MaterialTheme.colorScheme.onErrorContainer
        else -> MaterialTheme.colorScheme.onSurface
    }

    Surface(
        modifier = modifier
            .height(56.dp)
            .clip(RoundedCornerShape(20.dp))
            .clickable(enabled = enabled, onClick = onClick),
        shape = RoundedCornerShape(20.dp),
        color = containerColor,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                modifier = Modifier.size(20.dp),
                tint = contentColor
            )
            Spacer(Modifier.height(3.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontFamily = GoogleSansFlex,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium
                ),
                color = contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun HomeSearchBar(
    query: String,
    onQueryChange: (String) -> Unit,
    onClear: () -> Unit
) {
    CompactSearchField(
        value = query,
        onValueChange = onQueryChange,
        placeholder = "Search conversations",
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = inChatHorizontalPadding())
            .padding(bottom = 10.dp),
        onClear = onClear
    )
}

/*
 * ============================================================
 * NO SEARCH RESULTS
 * ============================================================
 */
@Composable
private fun NoSearchResults(
    query: String
) {

    Column(

        modifier =
            Modifier
                .fillMaxWidth()
                .padding(
                    start =
                        28.dp,

                    top =
                        70.dp,

                    end =
                        28.dp,

                    bottom =
                        40.dp
                ),

        horizontalAlignment =
            Alignment.CenterHorizontally
    ) {

        Surface(

            modifier =
                Modifier.size(
                    56.dp
                ),

            shape =
                CircleShape,

            color =
                MaterialTheme
                    .colorScheme
                    .surfaceVariant
        ) {

            Box(

                contentAlignment =
                    Alignment.Center
            ) {

                Icon(

                    imageVector =
                        Icons.Default.Search,

                    contentDescription =
                        null,

                    modifier =
                        Modifier.size(
                            26.dp
                        ),

                    tint =
                        MaterialTheme
                            .colorScheme
                            .onSurfaceVariant
                )
            }
        }

        Spacer(
            modifier =
                Modifier.height(
                    15.dp
                )
        )

        Text(

            text =
                "No chats found",

            fontSize =
                19.sp,

            fontWeight =
                FontWeight.Medium
        )

        Spacer(
            modifier =
                Modifier.height(
                    6.dp
                )
        )

        Text(

            text =
                "No conversation matches \"$query\".",

            style =
                MaterialTheme
                    .typography
                    .bodyMedium,

            color =
                MaterialTheme
                    .colorScheme
                    .onSurfaceVariant
        )
    }
}


private fun matchesInboxFilter(
    conversation: Conversation,
    selectedInboxFilter: String,
    chatRequestStates: Map<String, com.example.inchat.data.repository.ChatRequestState>,
    localPreviewSenderId: String?,
    currentUserId: String,
): Boolean {
    return when (selectedInboxFilter) {
        "Unread" ->
            conversation.unreadCount > 0L &&
                conversation.lastSenderId != currentUserId &&
                localPreviewSenderId != currentUserId
        "Requests" ->
            conversation.chatType != "group" &&
                chatRequestStates[conversation.chatId]?.status == ChatRequestStatus.PENDING_INCOMING
        "Favorites" -> conversation.isFavorite
        "Groups" -> conversation.chatType == "group"
        "Pinned" -> conversation.isPinned
        else -> true
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun HomeInboxFilterBar(
    selectedFilter: String,
    unreadCount: Int = 0,
    incomingRequestCount: Int = 0,
    onFilterSelected: (String) -> Unit
) {
    val filters = remember(incomingRequestCount, selectedFilter) {
        buildList {
            add("All")
            add("Unread")
            if (incomingRequestCount > 0 || selectedFilter == "Requests") {
                add("Requests")
            }
            add("Favorites")
            add("Groups")
            add("Pinned")
        }
    }

    val spatialSpec = MaterialTheme.motionScheme.fastSpatialSpec<Dp>()
    val effectsSpec = MaterialTheme.motionScheme.fastEffectsSpec<androidx.compose.ui.graphics.Color>()

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 2.dp, bottom = 10.dp)
    ) {
        val density = LocalDensity.current
        val viewportWidthPx = with(density) { maxWidth.roundToPx() }
        val horizontalPadPx = with(density) { inChatHorizontalPadding().roundToPx() }
        val gapPx = with(density) { 2.dp.roundToPx() }
        val segmentHeightPx = with(density) { 38.dp.roundToPx() }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
        ) {
            Layout(
                content = {
                    filters.forEachIndexed { index, filter ->
                        val selected = selectedFilter == filter
                        val isFirst = index == 0
                        val isLast = index == filters.lastIndex

                        val topStart by animateDpAsState(
                            targetValue = if (selected || isFirst) 19.dp else 6.dp,
                            animationSpec = spatialSpec,
                            label = "filterTopStart"
                        )
                        val bottomStart by animateDpAsState(
                            targetValue = if (selected || isFirst) 19.dp else 6.dp,
                            animationSpec = spatialSpec,
                            label = "filterBottomStart"
                        )
                        val topEnd by animateDpAsState(
                            targetValue = if (selected || isLast) 19.dp else 6.dp,
                            animationSpec = spatialSpec,
                            label = "filterTopEnd"
                        )
                        val bottomEnd by animateDpAsState(
                            targetValue = if (selected || isLast) 19.dp else 6.dp,
                            animationSpec = spatialSpec,
                            label = "filterBottomEnd"
                        )

                        val segmentShape = RoundedCornerShape(
                            topStart = topStart,
                            bottomStart = bottomStart,
                            topEnd = topEnd,
                            bottomEnd = bottomEnd,
                        )

                        val segmentBackground by animateColorAsState(
                            targetValue = if (selected) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHigh
                            },
                            animationSpec = effectsSpec,
                            label = "inboxFilterBackground"
                        )
                        val segmentContent by animateColorAsState(
                            targetValue = if (selected) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            animationSpec = effectsSpec,
                            label = "inboxFilterContent"
                        )

                        val badgeCount = when (filter) {
                            "Unread" -> unreadCount
                            "Requests" -> incomingRequestCount
                            else -> 0
                        }

                        Surface(
                            modifier = Modifier
                                .height(38.dp)
                                .clip(segmentShape)
                                .clickable { onFilterSelected(filter) },
                            shape = segmentShape,
                            color = segmentBackground,
                            tonalElevation = 0.dp,
                            shadowElevation = 0.dp,
                        ) {
                            Row(
                                modifier = Modifier.padding(
                                    horizontal = if (badgeCount > 0) 12.dp else 14.dp
                                ),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(
                                    6.dp,
                                    Alignment.CenterHorizontally
                                ),
                            ) {
                                Text(
                                    text = filter,
                                    color = segmentContent,
                                    fontFamily = GoogleSansFlex,
                                    fontSize = 12.5.sp,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                    maxLines = 1,
                                )
                                if (badgeCount > 0) {
                                    Surface(
                                        shape = CircleShape,
                                        color = if (selected) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.surfaceContainerHighest
                                        },
                                        tonalElevation = 0.dp,
                                        shadowElevation = 0.dp,
                                    ) {
                                        Text(
                                            text = if (badgeCount > 99) "99+" else badgeCount.toString(),
                                            modifier = Modifier.padding(
                                                horizontal = 6.dp,
                                                vertical = 1.dp
                                            ),
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontFamily = GoogleSansFlex,
                                                fontSize = 11.sp,
                                                lineHeight = 14.sp,
                                                fontWeight = FontWeight.SemiBold,
                                            ),
                                            color = if (selected) {
                                                MaterialTheme.colorScheme.onPrimary
                                            } else {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            },
                                            maxLines = 1,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            ) { measurables, _ ->
                if (measurables.isEmpty()) {
                    return@Layout layout(0, 0) {}
                }
                val naturalWidths = measurables.map { it.maxIntrinsicWidth(segmentHeightPx) }
                val totalGapPx = gapPx * (measurables.size - 1)
                val totalNaturalWidth = naturalWidths.sum() + totalGapPx
                val availableWidthPx = (viewportWidthPx - horizontalPadPx * 2).coerceAtLeast(0)

                val targetWidths = if (totalNaturalWidth < availableWidthPx) {
                    val extra = availableWidthPx - totalNaturalWidth
                    val extraEach = extra / measurables.size
                    val remainder = extra % measurables.size
                    naturalWidths.mapIndexed { i, w ->
                        w + extraEach + if (i < remainder) 1 else 0
                    }
                } else {
                    naturalWidths
                }

                val placeables = measurables.mapIndexed { i, measurable ->
                    measurable.measure(
                        Constraints.fixed(
                            width = targetWidths[i],
                            height = segmentHeightPx,
                        )
                    )
                }

                val layoutWidth = horizontalPadPx * 2 + targetWidths.sum() + totalGapPx
                layout(layoutWidth, segmentHeightPx) {
                    var x = horizontalPadPx
                    placeables.forEach { placeable ->
                        placeable.placeRelative(x, 0)
                        x += placeable.width + gapPx
                    }
                }
            }
        }
    }
}

@Composable
private fun HomeInboxFilterEmptyState(
    selectedFilter: String,
    onShowAll: () -> Unit
) {
    val message = when (selectedFilter) {
        "Unread" -> "No unread conversations"
        "Requests" -> "No pending message requests"
        "Favorites" -> "No favorite conversations yet"
        "Groups" -> "No group conversations yet"
        "Pinned" -> "No pinned conversations yet"
        else -> "No conversations"
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 42.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = message,
            color = MaterialTheme.colorScheme.onSurface,
            fontSize = 15.sp
        )
        TextButton(onClick = onShowAll) {
            Text("Show all chats")
        }
    }
}

/*
 * ============================================================
 * INITIAL LOAD STATE
 * ============================================================
 *
 * Keep the Home layout stable while Firebase delivers the first
 * conversation snapshot. This avoids briefly showing the empty
 * state before the real chat list appears.
 */
@Composable
private fun HomeConversationLoadingState() {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(bottom = 80.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            InChatLoadingIndicator(size = 38.dp)
            Text(
                text = "Loading conversations…",
                style = MaterialTheme.typography.bodySmall.copy(
                    fontFamily = GoogleSansFlex,
                    fontSize = 13.sp
                ),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/*
 * ============================================================
 * EMPTY STATE
 * ============================================================
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun EmptyConversationState(
    onNewChatClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                start = 32.dp,
                top = 64.dp,
                end = 32.dp,
                bottom = 40.dp
            ),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Surface(
            modifier = Modifier.size(72.dp),
            shape = MaterialShapes.Cookie9Sided.toShape(),
            color = MaterialTheme.colorScheme.primaryContainer
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Default.Person,
                    contentDescription = null,
                    modifier = Modifier.size(30.dp),
                    tint = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
        }

        Spacer(Modifier.height(20.dp))

        Text(
            text = "No conversations yet",
            style = MaterialTheme.typography.headlineSmall.copy(
                fontFamily = GoogleSansFlex,
                fontSize = 20.sp,
                fontWeight = FontWeight.SemiBold
            ),
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center
        )

        Spacer(Modifier.height(8.dp))

        Text(
            text = "Start a private chat or create a group to message with end-to-end encryption.",
            style = MaterialTheme.typography.bodyMedium.copy(
                fontFamily = GoogleSansFlex,
                fontSize = 13.sp,
                lineHeight = 19.sp
            ),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )

        Spacer(Modifier.height(22.dp))

        Button(
            onClick = onNewChatClick,
            shapes = ButtonDefaults.shapes(),
            contentPadding = PaddingValues(
                horizontal = 20.dp,
                vertical = 12.dp
            )
        ) {
            Icon(
                imageVector = M3ExpressiveAddIcon,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = "Start a conversation",
                fontFamily = GoogleSansFlex,
                fontWeight = FontWeight.Medium
            )
        }
    }
}

/*
 * ============================================================
 * CONVERSATION ACTION POPUP
 * ============================================================
 */
@Composable
private fun ConversationActionsPopup(
    conversation: Conversation,
    isMuted: Boolean,
    onDismiss: () -> Unit,
    onSelectChat: () -> Unit,
    onToggleFavorite: () -> Unit,
    onTogglePin: () -> Unit,
    onToggleMute: () -> Unit,
    onToggleHidden: () -> Unit,
    confirmingDelete: Boolean,
    onCancelDelete: () -> Unit,
    onConfirmDelete: () -> Unit,
    onDelete: () -> Unit
) {
    val density = LocalDensity.current
    val configuration = LocalConfiguration.current
    val rootViewHeightPx = LocalView.current.rootView.height
    val safeDrawingInsets = WindowInsets.safeDrawing
    val edgeMarginPx = with(density) { 14.dp.roundToPx() }
    val topMarginPx = edgeMarginPx + safeDrawingInsets.getTop(density)
    val bottomMarginPx = edgeMarginPx + safeDrawingInsets.getBottom(density) + with(density) { 80.dp.roundToPx() }
    val maxPopupHeightDp = remember(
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
        with(density) {
            (windowHeightPx - topMarginPx - bottomMarginPx).coerceAtLeast(0).toDp()
        }.coerceAtLeast(160.dp)
    }
    val positionProvider = remember(density, edgeMarginPx, topMarginPx, bottomMarginPx) {
        ConversationActionsPopupPositionProvider(
            edgeMarginPx = edgeMarginPx,
            topMarginPx = topMarginPx,
            bottomMarginPx = bottomMarginPx,
            anchorGapPx = with(density) { 8.dp.roundToPx() }
        )
    }

    Popup(
        popupPositionProvider = positionProvider,
        onDismissRequest = onDismiss,
        properties = PopupProperties(
            focusable = true,
            dismissOnBackPress = true,
            dismissOnClickOutside = true,
            clippingEnabled = false
        )
    ) {
        AnimatedVisibility(
            visible = true,
            // Keep the popup at a constant measured size while its alpha settles.
            enter = fadeIn(animationSpec = InChatMotion.effects(155)) +
                scaleIn(
                    initialScale = 0.94f,
                    animationSpec = spring(dampingRatio = 0.82f, stiffness = 500f)
                )
        ) {
        Surface(
            modifier = Modifier
                .widthIn(min = 200.dp, max = 236.dp)
                .heightIn(max = maxPopupHeightDp),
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
                if (confirmingDelete) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 8.dp)
                    ) {
                        Text(
                            text = "Delete this chat?",
                            style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.sp),
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(Modifier.height(5.dp))
                        Text(
                            text = "This chat will be removed from your inbox. You can't undo this.",
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontSize = 11.sp,
                                lineHeight = 15.sp
                            ),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    ConversationActionRow(
                        icon = Icons.Default.Clear,
                        title = "Cancel",
                        destructive = true,
                        onClick = onCancelDelete
                    )
                    ConversationActionRow(
                        icon = Icons.Outlined.DeleteOutline,
                        title = "Delete chat",
                        destructive = true,
                        onClick = onConfirmDelete
                    )
                } else {
                    ConversationActionRow(
                        icon = Icons.Default.Check,
                        title = "Select chat",
                        onClick = onSelectChat
                    )
                    ConversationActionRow(
                        icon = if (conversation.isFavorite) Icons.Filled.Star else Icons.Outlined.Star,
                        title = if (conversation.isFavorite) "Remove from favorites" else "Add to favorites",
                        onClick = onToggleFavorite
                    )
                    ConversationActionRow(
                        icon = Icons.Outlined.PushPin,
                        title = if (conversation.isPinned) "Unpin" else "Pin",
                        onClick = onTogglePin
                    )
                    ConversationActionRow(
                        icon = if (isMuted) Icons.Outlined.Notifications else Icons.Outlined.NotificationsOff,
                        title = if (isMuted) "Unmute" else "Mute",
                        onClick = onToggleMute
                    )
                    ConversationActionRow(
                        icon = if (conversation.isHidden) Icons.Outlined.Visibility else Icons.Outlined.VisibilityOff,
                        title = if (conversation.isHidden) "Show on Home" else "Hide",
                        onClick = onToggleHidden
                    )
                    ConversationActionRow(
                        icon = Icons.Outlined.DeleteOutline,
                        title = "Delete chat",
                        destructive = true,
                        onClick = onDelete
                    )
                }
            }
        }
        }
    }
}

/**
 * Places the conversation menu beside its anchor row instead of centering it
 * over the entire screen. Prefer below the row, flip above near the bottom,
 * and clamp both axes so the popup remains inside the app window.
 */
private class ConversationActionsPopupPositionProvider(
    private val edgeMarginPx: Int,
    private val topMarginPx: Int = edgeMarginPx,
    private val bottomMarginPx: Int = edgeMarginPx,
    private val anchorGapPx: Int
) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize
    ): IntOffset {
        val maxX = (windowSize.width - popupContentSize.width - edgeMarginPx)
            .coerceAtLeast(edgeMarginPx)
        val maxY = (windowSize.height - popupContentSize.height - bottomMarginPx)
            .coerceAtLeast(topMarginPx)

        val preferredX = if (layoutDirection == LayoutDirection.Ltr) {
            anchorBounds.left + edgeMarginPx
        } else {
            anchorBounds.right - popupContentSize.width - edgeMarginPx
        }
        val x = preferredX.coerceIn(edgeMarginPx, maxX)

        val spaceBelow = windowSize.height - anchorBounds.bottom - bottomMarginPx
        val spaceAbove = anchorBounds.top - topMarginPx
        val belowY = anchorBounds.bottom + anchorGapPx
        val aboveY = anchorBounds.top - popupContentSize.height - anchorGapPx

        val preferredY = when {
            spaceBelow >= popupContentSize.height + anchorGapPx -> belowY
            spaceAbove >= popupContentSize.height + anchorGapPx -> aboveY
            spaceBelow >= spaceAbove -> belowY
            else -> aboveY
        }
        val y = preferredY.coerceIn(topMarginPx, maxY)

        return IntOffset(x, y)
    }
}

@Composable
private fun ConversationActionRow(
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
            .height(46.dp)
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
                style = MaterialTheme.typography.titleSmall.copy(
                    fontSize = 13.sp
                ),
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
private fun LockedChatsToggle(
    lockedCount: Int,
    expanded: Boolean,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(20.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(20.dp),
        color = if (expanded) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh
        },
        tonalElevation = 0.dp
    ) {
        Row(
            modifier = Modifier.padding(
                horizontal = 16.dp,
                vertical = 13.dp
            ),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Outlined.Lock,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = MaterialTheme.colorScheme.primary
            )

            Spacer(Modifier.width(12.dp))

            Text(
                text = "Locked chats ($lockedCount)",
                style = MaterialTheme.typography.titleSmall.copy(
                    fontFamily = GoogleSansFlex,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium
                ),
                color = MaterialTheme.colorScheme.onSurface
            )

            Spacer(Modifier.weight(1f))

            Text(
                text = if (expanded) "Lock" else "Unlock",
                style = MaterialTheme.typography.labelLarge.copy(
                    fontFamily = GoogleSansFlex,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold
                ),
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
}

@Composable
private fun HiddenChatsToggle(
    hiddenCount: Int,
    unreadCount: Int = 0,
    expanded: Boolean,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(20.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(20.dp),
        color = if (expanded) {
            MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        tonalElevation = 0.dp
    ) {
        Row(
            modifier = Modifier.padding(
                horizontal = 16.dp,
                vertical = 13.dp
            ),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = if (expanded) {
                    Icons.Outlined.Visibility
                } else {
                    Icons.Outlined.VisibilityOff
                },
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = MaterialTheme.colorScheme.primary
            )

            Spacer(Modifier.width(12.dp))

            Text(
                text = "Hidden chats ($hiddenCount)",
                style = MaterialTheme.typography.titleSmall.copy(
                    fontFamily = GoogleSansFlex,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium
                ),
                color = MaterialTheme.colorScheme.onSurface
            )

            Spacer(Modifier.weight(1f))

            if (unreadCount > 0) {
                Surface(
                    modifier = Modifier
                        .padding(end = 10.dp)
                        .defaultMinSize(minWidth = 22.dp, minHeight = 20.dp),
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primary
                ) {
                    Box(
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (unreadCount > 99) "99+" else unreadCount.toString(),
                            fontFamily = GoogleSansFlex,
                            fontSize = 11.sp,
                            lineHeight = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                    }
                }
            }

            Text(
                text = if (expanded) "Hide" else "Show",
                style = MaterialTheme.typography.labelLarge.copy(
                    fontFamily = GoogleSansFlex,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold
                ),
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
}

private fun segmentedRowShape(index: Int, count: Int): RoundedCornerShape {
    val outer = 24.dp
    val inner = 6.dp
    return when {
        count <= 1 -> RoundedCornerShape(outer)
        index == 0 -> RoundedCornerShape(
            topStart = outer,
            topEnd = outer,
            bottomStart = inner,
            bottomEnd = inner
        )
        index == count - 1 -> RoundedCornerShape(
            topStart = inner,
            topEnd = inner,
            bottomStart = outer,
            bottomEnd = outer
        )
        else -> RoundedCornerShape(inner)
    }
}

/*
 * ============================================================
 * CONVERSATION ITEM
 * ============================================================
 */
@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ConversationItem(
    itemModifier: Modifier = Modifier,
    conversation: Conversation,
    homeViewModel: HomeViewModel,
    cachedLocalPreview: LocalConversationPreview?,
    cachedReceipts: ConversationReceiptSnapshots? = null,
    userRepository: UserRepository,
    groupChatRepository: GroupChatRepository = remember { GroupChatRepository() },
    currentUserId: String,
    nowMillis: Long,
    itemShape: RoundedCornerShape = RoundedCornerShape(20.dp),
    isMuted: Boolean = false,
    isIncomingRequest: Boolean = false,
    isSelectionMode: Boolean,
    isSelected: Boolean,
    onSelectChat: () -> Unit,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    showActions: Boolean,
    isContextMenuOpen: Boolean,
    onDismissActions: () -> Unit,
    onToggleFavorite: () -> Unit,
    onTogglePin: () -> Unit,
    onToggleHidden: () -> Unit,
    onToggleMute: () -> Unit = {},
    confirmingDelete: Boolean,
    onCancelDelete: () -> Unit,
    onConfirmDelete: () -> Unit,
    onDelete: () -> Unit
) {
    val localPreviewFlow = remember(
        currentUserId,
        conversation.chatId,
        conversation.chatType,
        conversation.otherUserId
    ) {
        homeViewModel.observeLocalPreview(currentUserId, conversation)
    }
    val localPreview by localPreviewFlow.collectAsState(initial = cachedLocalPreview)

    val receiptSnapshotsFlow = remember(
        currentUserId,
        conversation.chatId,
        conversation.chatType,
        conversation.otherUserId
    ) {
        homeViewModel.observeConversationReceipts(currentUserId, conversation)
    }
    val receiptSnapshots by receiptSnapshotsFlow.collectAsState(
        initial = cachedReceipts ?: ConversationReceiptSnapshots()
    )

    LaunchedEffect(currentUserId, conversation.chatId, conversation.chatType, localPreview) {
        homeViewModel.syncLocalPreview(
            ownerUserId = currentUserId,
            conversationId = conversation.chatId,
            preview = localPreview
        )
    }

    val effectiveLocalPreview = localPreview

    var otherUserProfilePhoto by remember(conversation.otherUserId) {
        mutableStateOf(userRepository.getCachedPhotoForUser(conversation.otherUserId))
    }
    var otherDisplayName by remember(conversation.otherUserId, conversation.otherUsername) {
        mutableStateOf(
            if (conversation.chatType == "group") {
                conversation.otherUsername
            } else {
                userRepository.getCachedUser(conversation.otherUserId)
                    ?.let { u ->
                        u.displayName.trim().ifBlank { u.username.trim().removePrefix("@") }
                    }
                    ?.takeIf(String::isNotBlank)
                    ?: conversation.otherUsername.trim().removePrefix("@").ifBlank { "InChat user" }
            }
        )
    }

    if (conversation.chatType != "group") {
        LaunchedEffect(conversation.otherUserId, conversation.otherUsername) {
            if (otherUserProfilePhoto.isBlank()) {
                val diskPhoto = com.example.inchat.ui.profile.ProfilePhotoCache
                    .getCachedPhotoStringAsync(conversation.otherUserId)
                    .orEmpty()
                if (diskPhoto.isNotBlank()) {
                    otherUserProfilePhoto = diskPhoto
                }
            }
            userRepository.observeUser(conversation.otherUserId).collect { user ->
                if (user != null) {
                    val resolvedName = user.displayName
                        .trim()
                        .ifBlank { user.username.trim().removePrefix("@") }
                        .ifBlank { "InChat user" }
                    otherDisplayName = resolvedName
                    otherUserProfilePhoto = user.profilePhotoData
                        .ifBlank { user.profilePhotoUrl }
                        .trim()
                }
            }
        }
    }

    var groupPhotoUrl by remember(conversation.chatId, conversation.groupPhotoUrl) {
        mutableStateOf(
            if (conversation.chatType == "group") {
                conversation.groupPhotoUrl.ifBlank {
                    groupChatRepository.getCachedGroupPhoto(conversation.chatId)
                }
            } else {
                ""
            }
        )
    }

    if (conversation.chatType == "group") {
        LaunchedEffect(conversation.chatId) {
            groupChatRepository.observeGroupPhoto(conversation.chatId).collect { photo ->
                groupPhotoUrl = photo.ifBlank { conversation.groupPhotoUrl }
            }
        }
    }

    var otherUserTyping by remember(conversation.chatId, conversation.otherUserId) {
        mutableStateOf(false)
    }

    // Observe the same per-chat typing node used by ChatViewModel. The listener
    // exists only while this inbox row is composed and is removed when it leaves.
    DisposableEffect(conversation.chatId, conversation.otherUserId, conversation.chatType) {
        if (conversation.chatType != "group" &&
            conversation.chatId.isNotBlank() &&
            conversation.otherUserId.isNotBlank()
        ) {
            val typingRef = FirebaseDatabase.getInstance()
                .getReference("typing")
                .child(conversation.chatId)
                .child(conversation.otherUserId)
            val listener = object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    otherUserTyping = snapshot.getValue(Boolean::class.java) == true
                }

                override fun onCancelled(error: DatabaseError) {
                    otherUserTyping = false
                }
            }
            typingRef.addValueEventListener(listener)
            onDispose {
                typingRef.removeEventListener(listener)
            }
        } else {
            otherUserTyping = false
            onDispose { }
        }
    }

    val isHistoryCleared = conversation.lastMessage == "No messages yet"
    val hasUnread = conversation.unreadCount > 0L &&
        conversation.lastSenderId != currentUserId &&
        effectiveLocalPreview?.senderUserId != currentUserId
    val draftsByKey by com.example.inchat.ui.chat.ChatDraftStore.drafts.collectAsState()
    val draftText = draftsByKey["$currentUserId:${conversation.chatId}"].orEmpty().trim()
    val hasDraft = draftText.isNotEmpty()

    // Show the decrypted local message whenever available, unless history was
    // cleared or the cached preview is still our own message while a newer
    // unread message from someone else hasn't synced locally yet.
    val hasUnsyncedNewerUnread = hasUnread &&
        effectiveLocalPreview != null &&
        conversation.lastSenderId != currentUserId &&
        effectiveLocalPreview.senderUserId == currentUserId &&
        conversation.lastTimestamp >= effectiveLocalPreview.timestamp

    val visibleLocalPreview = if (isHistoryCleared || hasUnsyncedNewerUnread) {
        null
    } else {
        effectiveLocalPreview
    }
    val previewSenderId = visibleLocalPreview?.senderUserId ?: conversation.lastSenderId
    val previewTimestamp = when {
        isHistoryCleared -> conversation.lastTimestamp
        hasUnsyncedNewerUnread -> conversation.lastTimestamp
        visibleLocalPreview != null && visibleLocalPreview.timestamp > 0L -> visibleLocalPreview.timestamp
        else -> conversation.lastTimestamp
    }

    val safeFallbackPreview = conversation.safeInboxPreview(hasUnread = hasUnread)
    val isEncryptedFallback = visibleLocalPreview == null &&
        safeFallbackPreview.isNotBlank() &&
        safeFallbackPreview != "No messages yet" &&
        safeFallbackPreview != "Group updated"
    val previewText = visibleLocalPreview?.text
        ?.takeIf { it.isNotBlank() }
        ?: safeFallbackPreview

    val showSenderPrefix = previewText.isNotBlank() &&
        previewText != "No messages yet" &&
        previewText != "Group updated" &&
        !previewText.endsWith("new messages")

    val isOutgoingLastMessage = previewSenderId == currentUserId &&
        currentUserId.isNotBlank() &&
        showSenderPrefix &&
        !hasDraft &&
        !otherUserTyping

    val readByCount = if (isOutgoingLastMessage && previewTimestamp > 0L) {
        receiptSnapshots.readTimestamps.values.count { ts ->
            ts > 0L && ts >= previewTimestamp - 5_000L
        }
    } else {
        0
    }
    val isDelivered = isOutgoingLastMessage && previewTimestamp > 0L &&
        receiptSnapshots.deliveredTimestamps.values.any { ts ->
            ts > 0L && ts >= previewTimestamp - 5_000L
        }
    val outgoingStatus = when {
        visibleLocalPreview?.isPending == true -> HomeOutgoingStatus.SENDING
        readByCount > 0 -> HomeOutgoingStatus.SEEN
        isDelivered -> HomeOutgoingStatus.DELIVERED
        else -> HomeOutgoingStatus.SENT
    }

    val messagePrefix =
        if (!showSenderPrefix || conversation.chatType != "group") {
            ""
        } else {
            when {
                previewSenderId == currentUserId -> "You: "
                else -> {
                    val cachedSenderName = userRepository.getCachedUser(previewSenderId)
                        ?.let { u -> u.displayName.trim().ifBlank { u.username.trim().removePrefix("@") } }
                        ?.takeIf(String::isNotBlank)
                    val fallbackLastSender = if (visibleLocalPreview == null || previewSenderId == conversation.lastSenderId) {
                        conversation.lastSenderNickname.takeIf { it.isNotBlank() }
                    } else {
                        null
                    }
                    val senderNick = visibleLocalPreview?.senderNickname
                        ?.takeIf { it.isNotBlank() && it != "You" }
                        ?: cachedSenderName
                        ?: fallbackLastSender
                    senderNick?.plus(": ").orEmpty()
                }
            }
        }

    val interactionSource = remember(conversation.chatId) {
        MutableInteractionSource()
    }
    val isRowPressed by interactionSource.collectIsPressedAsState()

    val isContextMenuFocused = showActions && !isSelectionMode
    val isPressedFocused = isRowPressed
    val isContextMenuBackground =
        isContextMenuOpen &&
            !isContextMenuFocused &&
            !isSelectionMode

    val contextDimAlpha by animateFloatAsState(
        targetValue = if (isContextMenuBackground) 0.55f else 1f,
        animationSpec = MaterialTheme.motionScheme.fastEffectsSpec(),
        label = "conversationContextDim"
    )
    val contextFocusScale by animateFloatAsState(
        targetValue = when {
            isContextMenuFocused -> 1.03f
            isPressedFocused -> 0.975f
            else -> 1f
        },
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "conversationContextScale"
    )

    val isFocusedRow = isContextMenuFocused || isPressedFocused

    val rowSurfaceColor by animateColorAsState(
        targetValue = when {
            isSelected -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
            isFocusedRow -> MaterialTheme.colorScheme.surfaceContainerHighest
            else -> MaterialTheme.colorScheme.surfaceContainerLow
        },
        animationSpec = MaterialTheme.motionScheme.fastEffectsSpec(),
        label = "conversationSelectionSurface"
    )

    Box(
        modifier = itemModifier.zIndex(if (isFocusedRow) 1f else 0f)
    ) {
        Surface(
            modifier = Modifier
                .graphicsLayer {
                    alpha = contextDimAlpha
                    scaleX = contextFocusScale
                    scaleY = contextFocusScale
                }
                .fillMaxWidth()
                .padding(horizontal = inChatHorizontalPadding())
                .clip(itemShape)
                .combinedClickable(
                    interactionSource = interactionSource,
                    indication = null,
                    onClick = onClick,
                    onLongClick = onLongClick
                ),
            shape = itemShape,
            color = rowSurfaceColor,
            border = if (isSelectionMode && isSelected) {
                BorderStroke(
                    width = 1.5.dp,
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)
                )
            } else {
                null
            },
            shadowElevation = 0.dp
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier.size(48.dp)
                ) {
                    val avatarShape = if (conversation.chatType == "group") {
                        RoundedCornerShape(16.dp)
                    } else {
                        CircleShape
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(avatarShape)
                    ) {
                        if (conversation.chatType == "group") {
                            GroupAvatar(
                                groupName = conversation.groupName,
                                modifier = Modifier.fillMaxSize(),
                                fontSize = 22.sp,
                                groupPhotoUrl = groupPhotoUrl
                            )
                        } else {
                            InChatProfileAvatar(
                                profilePhotoUrl = otherUserProfilePhoto,
                                modifier = Modifier.fillMaxSize(),
                                iconSize = 24.dp,
                                contentDescription = "Profile picture"
                            )
                        }
                    }

                    androidx.compose.animation.AnimatedVisibility(
                        visible = isSelectionMode,
                        modifier = Modifier.align(Alignment.BottomEnd),
                        enter = fadeIn(animationSpec = MaterialTheme.motionScheme.fastEffectsSpec()) +
                            scaleIn(
                                initialScale = 0.6f,
                                animationSpec = MaterialTheme.motionScheme.fastSpatialSpec()
                            ),
                        exit = fadeOut(animationSpec = MaterialTheme.motionScheme.fastEffectsSpec()) +
                            scaleOut(
                                targetScale = 0.6f,
                                animationSpec = MaterialTheme.motionScheme.fastSpatialSpec()
                            )
                    ) {
                        val badgeFill by animateColorAsState(
                            targetValue = if (isSelected) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHighest
                            },
                            animationSpec = MaterialTheme.motionScheme.fastEffectsSpec(),
                            label = "selectionBadgeFill"
                        )
                        Surface(
                            modifier = Modifier.size(21.dp),
                            shape = CircleShape,
                            color = badgeFill,
                            border = BorderStroke(
                                width = 1.5.dp,
                                color = if (isSelected) {
                                    MaterialTheme.colorScheme.surfaceContainerLow
                                } else {
                                    MaterialTheme.colorScheme.outline
                                }
                            )
                        ) {
                            if (isSelected) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Default.Check,
                                        contentDescription = "Selected",
                                        modifier = Modifier.size(13.dp),
                                        tint = MaterialTheme.colorScheme.onPrimary
                                    )
                                }
                            }
                        }
                    }
                }

                Spacer(Modifier.width(14.dp))

                Column(
                    modifier = Modifier.weight(1f)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (conversation.chatType == "group") {
                                conversation.groupName
                            } else {
                                otherDisplayName
                            },
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.titleSmall.copy(
                                fontFamily = GoogleSansFlex,
                                fontSize = 14.5.sp,
                                lineHeight = 19.sp
                            ),
                            fontWeight = if (hasUnread) {
                                FontWeight.SemiBold
                            } else {
                                FontWeight.Medium
                            },
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )

                        if (isIncomingRequest) {
                            Surface(
                                modifier = Modifier.padding(start = 6.dp),
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.secondaryContainer,
                            ) {
                                Text(
                                    text = "Request",
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontFamily = GoogleSansFlex,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Medium,
                                    ),
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                )
                            }
                        }

                        if (isMuted) {
                            Icon(
                                imageVector = Icons.Outlined.NotificationsOff,
                                contentDescription = "Muted",
                                modifier = Modifier
                                    .padding(start = 6.dp)
                                    .size(14.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f)
                            )
                        }

                        if (conversation.isFavorite) {
                            Icon(
                                imageVector = Icons.Filled.Star,
                                contentDescription = "Favorite",
                                modifier = Modifier
                                    .padding(start = 6.dp)
                                    .size(14.dp),
                                tint = MaterialTheme.colorScheme.tertiary
                            )
                        }

                        if (conversation.isPinned) {
                            Icon(
                                imageVector = Icons.Outlined.PushPin,
                                contentDescription = "Pinned",
                                modifier = Modifier
                                    .padding(start = 6.dp)
                                    .size(14.dp),
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }

                    Spacer(Modifier.height(3.dp))

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        if (isOutgoingLastMessage) {
                            HomeOutgoingStatusMark(
                                status = outgoingStatus,
                                groupReadCount = if (conversation.chatType == "group") readByCount else 0
                            )
                        } else if (!otherUserTyping && !hasDraft && isEncryptedFallback && previewText.isNotBlank()) {
                            Icon(
                                imageVector = Icons.Outlined.Lock,
                                contentDescription = null,
                                modifier = Modifier.size(13.dp),
                                tint = if (hasUnread) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                        }
                        Text(
                            text = when {
                                otherUserTyping -> "typing…"
                                hasDraft -> "Draft: $draftText"
                                else -> "$messagePrefix$previewText"
                            },
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontFamily = GoogleSansFlex,
                                fontSize = 13.sp,
                                lineHeight = 18.sp
                            ),
                            fontWeight = if (otherUserTyping || hasUnread || hasDraft) {
                                FontWeight.Medium
                            } else {
                                FontWeight.Normal
                            },
                            color = when {
                                otherUserTyping || hasDraft -> MaterialTheme.colorScheme.primary
                                hasUnread -> MaterialTheme.colorScheme.onSurface
                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Spacer(Modifier.width(10.dp))

                Column(
                    horizontalAlignment = Alignment.End,
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(
                        text = formatConversationTime(previewTimestamp, nowMillis),
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFamily = GoogleSansFlex,
                            fontSize = 11.5.sp,
                            lineHeight = 14.sp,
                            letterSpacing = 0.2.sp
                        ),
                        fontWeight = if (hasUnread) {
                            FontWeight.SemiBold
                        } else {
                            FontWeight.Normal
                        },
                        color = if (hasUnread) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 1
                    )

                    if (hasUnread) {
                        Surface(
                            modifier = Modifier
                                .padding(top = 5.dp)
                                .defaultMinSize(minWidth = 22.dp, minHeight = 22.dp),
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primary
                        ) {
                            Box(
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = if (conversation.unreadCount > 99L) {
                                        "99+"
                                    } else {
                                        conversation.unreadCount.toString()
                                    },
                                    fontFamily = GoogleSansFlex,
                                    fontSize = 11.sp,
                                    lineHeight = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                            }
                        }
                    }
                }
            }
        }
        if (showActions) {
            ConversationActionsPopup(
                conversation = conversation,
                isMuted = isMuted,
                onDismiss = onDismissActions,
                onSelectChat = onSelectChat,
                onToggleFavorite = onToggleFavorite,
                onTogglePin = onTogglePin,
                onToggleMute = onToggleMute,
                onToggleHidden = onToggleHidden,
                confirmingDelete = confirmingDelete,
                onCancelDelete = onCancelDelete,
                onConfirmDelete = onConfirmDelete,
                onDelete = onDelete
            )
        }
    }
}

private enum class HomeOutgoingStatus {
    SENDING,
    SENT,
    DELIVERED,
    SEEN
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun HomeOutgoingStatusMark(
    status: HomeOutgoingStatus,
    groupReadCount: Int = 0
) {
    val effectsSpec = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
    val spatialSpec = MaterialTheme.motionScheme.fastSpatialSpec<Float>()
    val colorSpec = MaterialTheme.motionScheme.fastEffectsSpec<androidx.compose.ui.graphics.Color>()

    val glyphState = when (status) {
        HomeOutgoingStatus.SENDING -> 0
        HomeOutgoingStatus.SENT -> 1
        HomeOutgoingStatus.DELIVERED, HomeOutgoingStatus.SEEN -> 2
    }
    val seenOrDeliveredTint by animateColorAsState(
        targetValue = if (status == HomeOutgoingStatus.SEEN) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f)
        },
        animationSpec = colorSpec,
        label = "homeOutgoingSeenTint"
    )

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        AnimatedContent(
            targetState = glyphState,
            transitionSpec = {
                (fadeIn(animationSpec = effectsSpec) +
                    scaleIn(
                        initialScale = 0.78f,
                        animationSpec = spatialSpec
                    )) togetherWith
                    fadeOut(animationSpec = effectsSpec)
            },
            label = "homeOutgoingStatusMark"
        ) { glyph ->
            when (glyph) {
                0 -> Icon(
                    imageVector = Icons.Outlined.Schedule,
                    contentDescription = "Sending",
                    modifier = Modifier.size(13.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f)
                )
                1 -> Icon(
                    imageVector = Icons.Filled.Done,
                    contentDescription = "Sent",
                    modifier = Modifier.size(15.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f)
                )
                else -> Icon(
                    imageVector = Icons.Filled.DoneAll,
                    contentDescription = if (status == HomeOutgoingStatus.SEEN) "Seen" else "Delivered",
                    modifier = Modifier.size(15.dp),
                    tint = seenOrDeliveredTint
                )
            }
        }
        if (status == HomeOutgoingStatus.SEEN && groupReadCount > 0) {
            Text(
                text = groupReadCount.toString(),
                style = MaterialTheme.typography.labelSmall.copy(
                    fontFamily = GoogleSansFlex,
                    fontSize = 11.sp,
                    lineHeight = 13.sp,
                    fontWeight = FontWeight.SemiBold
                ),
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
}

/*
 * Firebase may still contain plaintext previews written before the
 * encrypted-preview rules were deployed. Treat only fixed, non-sensitive
 * labels as displayable; mask every legacy or unexpected value.
 */
private fun Conversation.safeInboxPreview(hasUnread: Boolean = false): String =
    when {
        lastMessage == "No messages yet" -> "No messages yet"
        lastMessage == "Group updated" && chatType == "group" -> "Group updated"
        lastMessage.isBlank() && chatType == "group" -> "No messages yet"
        lastMessage.isBlank() -> ""
        hasUnread && unreadCount == 1L -> "New message"
        hasUnread && unreadCount > 1L -> {
            val countLabel = if (unreadCount > 99L) "99+" else unreadCount.toString()
            "$countLabel new messages"
        }
        else -> ""
    }

/*
 * ============================================================
 * CONVERSATION TIME
 * ============================================================
 */
@Composable
private fun HomeMessageSearchResultRow(
    result: HomeMessageSearchResult,
    query: String,
    userRepository: UserRepository,
    groupChatRepository: GroupChatRepository = remember { GroupChatRepository() },
    nowMillis: Long,
    itemShape: RoundedCornerShape = RoundedCornerShape(20.dp),
    onClick: () -> Unit,
) {
    val conversation = result.conversation
    var resolvedOtherName by remember(conversation.otherUserId, conversation.otherUsername, conversation.chatType) {
        mutableStateOf(
            if (conversation.chatType == "group") {
                conversation.otherUsername
            } else {
                userRepository.getCachedUser(conversation.otherUserId)
                    ?.let { u ->
                        u.displayName.trim().ifBlank { u.username.trim().removePrefix("@") }
                    }
                    ?.takeIf(String::isNotBlank)
                    ?: conversation.otherUsername.trim().removePrefix("@").ifBlank { "InChat user" }
            }
        )
    }
    val title = if (conversation.chatType == "group") {
        conversation.groupName.ifBlank { "Group" }
    } else {
        resolvedOtherName.ifBlank { "InChat user" }
    }
    var groupPhotoUrl by remember(conversation.chatId, conversation.chatType, conversation.groupPhotoUrl) {
        mutableStateOf(
            if (conversation.chatType == "group") {
                conversation.groupPhotoUrl.ifBlank {
                    groupChatRepository.getCachedGroupPhoto(conversation.chatId)
                }
            } else {
                ""
            }
        )
    }
    var photoUrl by remember(conversation.otherUserId, conversation.chatType) {
        mutableStateOf(
            if (conversation.chatType == "group") {
                ""
            } else {
                userRepository.getCachedPhotoForUser(conversation.otherUserId)
            }
        )
    }
    if (conversation.chatType == "group") {
        LaunchedEffect(conversation.chatId) {
            groupChatRepository.observeGroupPhoto(conversation.chatId).collect { photo ->
                groupPhotoUrl = photo.ifBlank { conversation.groupPhotoUrl }
            }
        }
    } else {
        LaunchedEffect(conversation.otherUserId) {
            if (photoUrl.isBlank()) {
                val diskPhoto = com.example.inchat.ui.profile.ProfilePhotoCache
                    .getCachedPhotoStringAsync(conversation.otherUserId)
                    .orEmpty()
                if (diskPhoto.isNotBlank()) {
                    photoUrl = diskPhoto
                }
            }
            userRepository.observeUser(conversation.otherUserId).collect { user ->
                if (user != null) {
                    resolvedOtherName = user.displayName
                        .trim()
                        .ifBlank { user.username.trim().removePrefix("@") }
                        .ifBlank { "InChat user" }
                    photoUrl = user.profilePhotoData
                        .ifBlank { user.profilePhotoUrl }
                        .trim()
                }
            }
        }
    }
    val primaryColor = MaterialTheme.colorScheme.primary
    val highlightedSnippet = remember(result.text, query, primaryColor) {
        buildAnnotatedString {
            val raw = formatSharedLocationPreview(formatSharedProfilePreview(result.text))
                .replace('\n', ' ')
                .trim()
            val matchIdx = raw.indexOf(query, ignoreCase = true)
            if (matchIdx < 0 || query.isBlank()) {
                append(raw)
            } else {
                val startOffset = (matchIdx - 24).coerceAtLeast(0)
                if (startOffset > 0) append("…")
                val visible = raw.substring(startOffset)
                val localMatch = visible.indexOf(query, ignoreCase = true)
                if (localMatch >= 0) {
                    append(visible.substring(0, localMatch))
                    withStyle(
                        SpanStyle(
                            color = primaryColor,
                            fontWeight = FontWeight.SemiBold,
                        )
                    ) {
                        append(visible.substring(localMatch, localMatch + query.length))
                    }
                    append(visible.substring(localMatch + query.length))
                } else {
                    append(visible)
                }
            }
        }
    }

    val searchRowInteractionSource = remember(result.conversation.chatId, result.messageId) {
        MutableInteractionSource()
    }
    val isSearchRowPressed by searchRowInteractionSource.collectIsPressedAsState()
    val searchRowScale by animateFloatAsState(
        targetValue = if (isSearchRowPressed) 0.975f else 1f,
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "searchResultRowScale",
    )
    val searchRowColor by animateColorAsState(
        targetValue = if (isSearchRowPressed) {
            MaterialTheme.colorScheme.surfaceContainerHighest
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        animationSpec = MaterialTheme.motionScheme.fastEffectsSpec(),
        label = "searchResultRowColor",
    )

    Surface(
        modifier = Modifier
            .graphicsLayer {
                scaleX = searchRowScale
                scaleY = searchRowScale
            }
            .fillMaxWidth()
            .padding(horizontal = inChatHorizontalPadding())
            .clip(itemShape)
            .clickable(
                interactionSource = searchRowInteractionSource,
                indication = null,
                onClick = onClick,
            ),
        shape = itemShape,
        color = searchRowColor,
        shadowElevation = 0.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val avatarShape = if (conversation.chatType == "group") {
                RoundedCornerShape(14.dp)
            } else {
                CircleShape
            }
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(avatarShape)
            ) {
                if (conversation.chatType == "group") {
                    GroupAvatar(
                        groupName = title,
                        modifier = Modifier.fillMaxSize(),
                        fontSize = 20.sp,
                        groupPhotoUrl = groupPhotoUrl,
                    )
                } else {
                    InChatProfileAvatar(
                        profilePhotoUrl = photoUrl,
                        modifier = Modifier.fillMaxSize(),
                        iconSize = 20.dp,
                        contentDescription = title,
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = title,
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontFamily = GoogleSansFlex,
                            fontSize = 13.5.sp
                        ),
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = formatConversationTime(result.timestamp, nowMillis),
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFamily = GoogleSansFlex,
                            fontSize = 11.5.sp,
                            lineHeight = 14.sp,
                            letterSpacing = 0.2.sp,
                        ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.height(3.dp))
                Text(
                    text = highlightedSnippet,
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

private val CONVERSATION_DATE_FORMAT = object : ThreadLocal<SimpleDateFormat>() {
    override fun initialValue(): SimpleDateFormat = SimpleDateFormat("dd/MM", Locale.getDefault())
}

private fun formatConversationTime(
    timestamp: Long,
    currentTimeMillis: Long = System.currentTimeMillis()
): String {

    if (
        timestamp <= 0L
    ) {

        return ""
    }

    val difference =
        (currentTimeMillis -
                timestamp).coerceAtLeast(0L)

    val minute =
        60_000L

    val hour =
        60 *
                minute

    val day =
        24 *
                hour

    return when {

        difference < minute ->
            "now"

        difference < hour ->
            "${difference / minute}m"

        difference < day ->
            "${difference / hour}h"

        difference < 7 * day ->
            "${difference / day}d"

        else ->
            CONVERSATION_DATE_FORMAT.get()!!.format(Date(timestamp))
    }
}