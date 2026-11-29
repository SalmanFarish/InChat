package com.example.inchat.ui.home

import com.example.inchat.ui.components.CompactSearchField

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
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
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.GroupAdd
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Info
import com.example.inchat.ui.components.InChatActionDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.example.inchat.data.model.Conversation
import com.example.inchat.data.repository.UserRepository
import com.example.inchat.ui.chat.GroupAvatar
import com.example.inchat.ui.profile.InChatProfileAvatar
import com.example.inchat.ui.theme.GoogleSansFlex
import com.example.inchat.ui.theme.InChatMotion
import com.example.inchat.ui.auth.AuthViewModel
import kotlinx.coroutines.launch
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
    onNewMessageClick: () -> Unit,
    onCreateGroupClick: () -> Unit,
    homeSelectionMode: Boolean,
    onSelectionModeChange: (Boolean) -> Unit
) {

    val currentUserId by
    authViewModel
        .currentUserId
        .collectAsState()

    val conversations by
    homeViewModel
        .conversations
        .collectAsState()

    val conversationsLoaded by
    homeViewModel
        .conversationsLoaded
        .collectAsState()

    /*
     * Keep one repository for the whole Home screen so all visible
     * conversation rows share the same in-memory profile cache.
     */
    val userRepository =
        remember {
            UserRepository()
        }

    /*
     * Start profile reads as soon as the inbox arrives, before LazyColumn
     * composes each individual row. Keep the key limited to user IDs so
     * message previews and unread-count changes do not restart profile loads.
     */
    val profileUserIds = remember(conversations) {
        conversations
            .asSequence()
            .filter { it.chatType != "group" }
            .map { it.otherUserId }
            .filter { it.isNotBlank() }
            .distinct()
            .toList()
    }

    LaunchedEffect(profileUserIds) {
        // Avoid opening a burst of Firebase reads for every inbox contact.
        // Loads run six at a time while still warming the whole conversation list.
        for (userIdBatch in profileUserIds.chunked(6)) {
            kotlinx.coroutines.coroutineScope {
                userIdBatch.forEach { otherUserId ->
                    launch {
                        userRepository.getUserByIdFast(otherUserId)
                    }
                }
            }
        }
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

    // Shared across inbox rows so one pressed conversation can focus while
    // every surrounding row animates into the softened background state.
    var pressedConversationId by remember {
        mutableStateOf<String?>(null)
    }

    var pendingDeleteConversation by remember {
        mutableStateOf<Conversation?>(null)
    }
    var showHiddenChats by rememberSaveable {
        mutableStateOf(false)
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
            searchQuery
        ) {

            val query =
                searchQuery
                    .trim()
                    .lowercase(
                        Locale.getDefault()
                    )

            if (
                query.isBlank()
            ) {

                conversations

            } else {

                conversations.filter { conversation ->

                    conversation
                        .otherUsername
                        .lowercase(
                            Locale.getDefault()
                        )
                        .contains(
                            query
                        ) ||

                            conversation
                                .safeInboxPreview()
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

    val conversationsMatchingInboxFilter = remember(
        filteredConversations,
        selectedInboxFilter
    ) {
        when (selectedInboxFilter) {
            "Unread" -> filteredConversations.filter { it.unreadCount > 0L }
            "Favorites" -> filteredConversations.filter { it.isFavorite }
            "Groups" -> filteredConversations.filter { it.chatType == "group" }
            "Pinned" -> filteredConversations.filter { it.isPinned }
            else -> filteredConversations
        }
    }

    val visibleFilteredConversations =
        remember(conversationsMatchingInboxFilter) {
            conversationsMatchingInboxFilter.filterNot { it.isHidden }
        }

    val hiddenFilteredConversations =
        remember(conversationsMatchingInboxFilter) {
            conversationsMatchingInboxFilter.filter { it.isHidden }
        }

    // Select All applies to this search/filter result. Hidden chats are
    // included only when their section is expanded and therefore visible.
    val selectableChatIds = remember(
        visibleFilteredConversations,
        hiddenFilteredConversations,
        showHiddenChats
    ) {
        (visibleFilteredConversations +
            if (showHiddenChats) hiddenFilteredConversations else emptyList())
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
    val toggleChatSelection: (String) -> Unit = { chatId ->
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
                allSelected = allSelectableChatsSelected,
                onCancelSelection = exitSelection,
                onSelectAll = {
                    selectedChatIds = if (allSelectableChatsSelected) {
                        emptySet()
                    } else {
                        selectableChatIds
                    }
                },
                onNewChatClick = { showNewChatOptions = true }
            )

            HomeSearchBar(

                query =
                    searchQuery,

                onQueryChange = {
                        newQuery ->

                    searchQuery =
                        newQuery
                },

                onClear = {

                    searchQuery =
                        ""
                }
            )

            HomeInboxFilterChips(
                selectedFilter = selectedInboxFilter,
                onFilterSelected = { selectedInboxFilter = it }
            )

            /*
             * =================================================
             * CONTENT
             * =================================================
             */
            Box(modifier = Modifier.weight(1f)) {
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
                filteredConversations.isEmpty()
            ) {

                NoSearchResults(

                    query =
                        searchQuery
                )

            } else {

                LazyColumn(

                    modifier = Modifier.fillMaxSize(),

                    contentPadding =
                        PaddingValues(
                            top = 2.dp,
                            bottom = if (homeSelectionMode) 100.dp else 24.dp
                        ),

                    verticalArrangement =
                        Arrangement.spacedBy(2.dp)
                ) {

                    if (visibleFilteredConversations.isEmpty()) {
                        item(
                            key = "inbox_filter_empty_state",
                            contentType = "inbox_filter_empty_state"
                        ) {
                            HomeInboxFilterEmptyState(
                                selectedFilter = selectedInboxFilter,
                                onShowAll = { selectedInboxFilter = "All" }
                            )
                        }
                    } else {
                    items(
                        items = visibleFilteredConversations,
                        key = { it.chatId },
                        contentType = {
                            if (it.chatType == "group") {
                                "group_conversation"
                            } else {
                                "direct_conversation"
                            }
                        }
                    ) { conversation ->
                        ConversationItem(
                            itemModifier = Modifier.animateItem(
                                fadeInSpec = InChatMotion.effects(180),
                                placementSpec = InChatMotion.contentSpring(),
                                fadeOutSpec = InChatMotion.effects(140)
                            ),
                            conversation = conversation,
                            homeViewModel = homeViewModel,
                            userRepository = userRepository,
                            currentUserId = currentUserId,
                            isSelectionMode = homeSelectionMode,
                            isSelected = conversation.chatId in selectedChatIds,
                            isContextMenuOpen = selectedConversation != null && !homeSelectionMode,
                            pressedConversationId = pressedConversationId,
                            onPressedChange = { chatId, isPressed ->
                                if (isPressed) {
                                    if (!homeSelectionMode) pressedConversationId = chatId
                                } else if (pressedConversationId == chatId) {
                                    pressedConversationId = null
                                }
                            },
                            onSelectChat = {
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
                                homeViewModel.setConversationFavorite(
                                    currentUserId = currentUserId,
                                    chatId = conversation.chatId,
                                    favorite = !conversation.isFavorite
                                ) { success, error ->
                                    selectedConversation = null
                                    if (!success) {
                                        actionMessage = error ?: "We could not update favorites. Please try again."
                                    }
                                }
                            },
                            onTogglePin = {
                                homeViewModel.setConversationPinned(
                                    currentUserId = currentUserId,
                                    chatId = conversation.chatId,
                                    pinned = !conversation.isPinned
                                ) { success, error ->
                                    selectedConversation = null
                                    if (!success) {
                                        actionMessage = error ?: "We could not update the pinned chat. Please try again."
                                    }
                                }
                            },
                            onToggleHidden = {
                                homeViewModel.setConversationHidden(
                                    currentUserId = currentUserId,
                                    chatId = conversation.chatId,
                                    hidden = !conversation.isHidden
                                ) { success, error ->
                                    selectedConversation = null
                                    if (!success) {
                                        actionMessage = error ?: "We could not update hidden chats. Please try again."
                                    }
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

                    if (hiddenFilteredConversations.isNotEmpty()) {
                        item(
                            key = "hidden_chats_toggle",
                            contentType = "hidden_chats_toggle"
                        ) {
                            HiddenChatsToggle(
                                hiddenCount = hiddenFilteredConversations.size,
                                expanded = showHiddenChats,
                                onClick = {
                                    showHiddenChats = !showHiddenChats
                                }
                            )
                        }

                        if (showHiddenChats) {
                            items(
                                items = hiddenFilteredConversations,
                                key = { "hidden_${it.chatId}" },
                                contentType = {
                            if (it.chatType == "group") {
                                "group_conversation"
                            } else {
                                "direct_conversation"
                            }
                        }
                            ) { conversation ->
                                ConversationItem(
                                    itemModifier = Modifier.animateItem(
                                        fadeInSpec = InChatMotion.effects(180),
                                        placementSpec = InChatMotion.contentSpring(),
                                        fadeOutSpec = InChatMotion.effects(140)
                                    ),
                                    conversation = conversation,
                                    homeViewModel = homeViewModel,
                                    userRepository = userRepository,
                                    currentUserId = currentUserId,
                                    isSelectionMode = homeSelectionMode,
                                    isSelected = conversation.chatId in selectedChatIds,
                                    isContextMenuOpen = selectedConversation != null && !homeSelectionMode,
                                    pressedConversationId = pressedConversationId,
                                    onPressedChange = { chatId, isPressed ->
                                        if (isPressed) {
                                            if (!homeSelectionMode) pressedConversationId = chatId
                                        } else if (pressedConversationId == chatId) {
                                            pressedConversationId = null
                                        }
                                    },
                                    onSelectChat = {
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
                                homeViewModel.setConversationFavorite(
                                    currentUserId = currentUserId,
                                    chatId = conversation.chatId,
                                    favorite = !conversation.isFavorite
                                ) { success, error ->
                                    selectedConversation = null
                                    if (!success) {
                                        actionMessage = error ?: "We could not update favorites. Please try again."
                                    }
                                }
                            },
                            onTogglePin = {
                                        homeViewModel.setConversationPinned(
                                            currentUserId = currentUserId,
                                            chatId = conversation.chatId,
                                            pinned = !conversation.isPinned
                                        ) { success, error ->
                                            selectedConversation = null
                                            if (!success) {
                                                actionMessage = error ?: "We could not update the pinned chat. Please try again."
                                            }
                                        }
                                    },
                                    onToggleHidden = {
                                        homeViewModel.setConversationHidden(
                                            currentUserId = currentUserId,
                                            chatId = conversation.chatId,
                                            hidden = !conversation.isHidden
                                        ) { success, error ->
                                            selectedConversation = null
                                            if (!success) {
                                                actionMessage = error ?: "We could not update hidden chats. Please try again."
                                            }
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
                }
            }

            this@Column.AnimatedVisibility(
                visible = homeSelectionMode,
                modifier = Modifier.align(Alignment.BottomCenter),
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

                BulkSelectionBar(
                    enabled = selectedConversations.isNotEmpty(),
                    hideLabel = if (allSelectedAreHidden) "Show" else "Hide",
                    favoriteLabel = if (allSelectedAreFavorite) "Unfavorite" else "Favorite",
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
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.48f),
        border = BorderStroke(
            width = 0.75.dp,
            color = MaterialTheme.colorScheme.outlineVariant
        )
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                modifier = Modifier.size(42.dp),
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 13.dp)
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

/*
 * ============================================================
 * HOME HEADER
 * ============================================================
 */
@Composable
private fun HomeHeader(
    selectionMode: Boolean,
    selectedCount: Int,
    allSelected: Boolean,
    onCancelSelection: () -> Unit,
    onSelectAll: () -> Unit,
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
                .padding(start = 22.dp, top = 22.dp, end = 20.dp, bottom = 18.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (showSelectionActions) {
                TextButton(
                    onClick = onCancelSelection,
                    modifier = Modifier.width(76.dp),
                    contentPadding = PaddingValues(horizontal = 2.dp, vertical = 8.dp)
                ) {
                    Text(
                        text = "Cancel",
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.primary
                    )
                }

                Box(
                    modifier = Modifier.weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "$selectedCount Selected",
                        style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp),
                        color = MaterialTheme.colorScheme.onBackground
                    )
                }

                TextButton(
                    onClick = onSelectAll,
                    modifier = Modifier.width(96.dp),
                    contentPadding = PaddingValues(horizontal = 2.dp, vertical = 8.dp)
                ) {
                    Text(
                        text = if (allSelected) "Deselect All" else "Select All",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1
                    )
                }
            } else {
                Text(
                    text = "Messages",
                    style = MaterialTheme.typography.headlineMedium.copy(
                        fontSize = 27.sp,
                        lineHeight = 32.sp
                    ),
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.weight(1f)
                )

                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                ) {
                    IconButton(
                        onClick = onNewChatClick,
                        modifier = Modifier.size(42.dp)
                    ) {
                        val plusColor = MaterialTheme.colorScheme.onPrimary
                        Canvas(modifier = Modifier.size(18.dp)) {
                            val arm = 6.5.dp.toPx()
                            val centerX = size.width / 2f
                            val centerY = size.height / 2f
                            val stroke = 2.dp.toPx()
                            drawLine(
                                color = plusColor,
                                start = Offset(centerX - arm, centerY),
                                end = Offset(centerX + arm, centerY),
                                strokeWidth = stroke,
                                cap = StrokeCap.Round
                            )
                            drawLine(
                                color = plusColor,
                                start = Offset(centerX, centerY - arm),
                                end = Offset(centerX, centerY + arm),
                                strokeWidth = stroke,
                                cap = StrokeCap.Round
                            )
                        }
                    }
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
    onToggleHidden: () -> Unit,
    onToggleFavorite: () -> Unit,
    onDelete: () -> Unit
) {
    // Match the navigation dock's footprint: 86% width inside the same
    // 18dp side gutters, with the same fixed 60dp height and pill silhouette.
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.86f)
                .height(60.dp),
            shape = RoundedCornerShape(50.dp),
            color = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.onSurface,
            tonalElevation = 2.dp,
            shadowElevation = 12.dp,
            border = BorderStroke(
                width = 0.8.dp,
                color = MaterialTheme.colorScheme.outlineVariant
            )
        ) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(1.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
            TextButton(
                onClick = onToggleHidden,
                enabled = enabled,
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(horizontal = 2.dp, vertical = 4.dp)
            ) {
                Icon(
                    imageVector = if (hideLabel == "Show") {
                        Icons.Outlined.Visibility
                    } else {
                        Icons.Outlined.VisibilityOff
                    },
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(4.dp))
                Text(hideLabel, fontSize = 11.sp, maxLines = 1)
            }

            TextButton(
                onClick = onToggleFavorite,
                enabled = enabled,
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(horizontal = 2.dp, vertical = 4.dp)
            ) {
                Icon(
                    imageVector = if (favoriteLabel == "Unfavorite") {
                        Icons.Filled.Star
                    } else {
                        Icons.Outlined.Star
                    },
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(4.dp))
                Text(favoriteLabel, fontSize = 11.sp, maxLines = 1)
            }

            TextButton(
                onClick = onDelete,
                enabled = enabled,
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(horizontal = 2.dp, vertical = 4.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.DeleteOutline,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.error
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    text = "Delete",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.error,
                    maxLines = 1
                )
            }
        }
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
            .padding(start = 18.dp, end = 18.dp, bottom = 16.dp),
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


@Composable
private fun HomeInboxFilterChips(
    selectedFilter: String,
    onFilterSelected: (String) -> Unit
) {
    val filters = listOf("All", "Unread", "Favorites", "Groups", "Pinned")

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        filters.forEach { filter ->
            val selected = selectedFilter == filter
            val chipBackground by animateColorAsState(
                targetValue = if (selected) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.38f)
                },
                label = "inboxFilterBackground"
            )
            val chipContent by animateColorAsState(
                targetValue = if (selected) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                label = "inboxFilterContent"
            )

            Surface(
                modifier = Modifier
                    .height(32.dp)
                    .clip(CircleShape)
                    .clickable { onFilterSelected(filter) },
                shape = CircleShape,
                color = chipBackground
            ) {
                Box(
                    modifier = Modifier.padding(horizontal = 13.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = filter,
                        color = chipContent,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Normal
                    )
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

    LazyColumn(

        modifier =
            Modifier.fillMaxSize(),

        contentPadding =
            PaddingValues(
                bottom =
                    24.dp
            )
    ) {

        items(
            count = 6,
            contentType = { "conversation_skeleton" }
        ) {

            Row(

                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(
                            start =
                                18.dp,

                            top =
                                14.dp,

                            end =
                                18.dp,

                            bottom =
                                14.dp
                        ),

                verticalAlignment =
                    Alignment.CenterVertically
            ) {

                Surface(

                    modifier =
                        Modifier.size(
                            48.dp
                        ),

                    shape =
                        CircleShape,

                    color =
                        MaterialTheme
                            .colorScheme
                            .surfaceVariant
                ) {}

                Spacer(
                    modifier =
                        Modifier.width(
                            13.dp
                        )
                )

                Column(
                    modifier =
                        Modifier.weight(
                            1f
                        )
                ) {

                    Surface(
                        modifier =
                            Modifier
                                .fillMaxWidth(
                                    0.60f
                                )
                                .height(
                                    15.dp
                                ),
                        shape =
                            RoundedCornerShape(
                                8.dp
                            ),
                        color =
                            MaterialTheme
                                .colorScheme
                                .surfaceVariant
                    ) {}

                    Spacer(
                        modifier =
                            Modifier.height(
                                7.dp
                            )
                    )

                    Surface(
                        modifier =
                            Modifier
                                .fillMaxWidth(
                                    0.86f
                                )
                                .height(
                                    13.dp
                                ),
                        shape =
                            RoundedCornerShape(
                                7.dp
                            ),
                        color =
                            MaterialTheme
                                .colorScheme
                                .surfaceVariant
                    ) {}
                }
            }
        }
    }
}

/*
 * ============================================================
 * EMPTY STATE
 * ============================================================
 */
@Composable
private fun EmptyConversationState(
    onNewChatClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                start = 30.dp,
                top = 48.dp,
                end = 30.dp,
                bottom = 40.dp
            ),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Surface(
            modifier = Modifier.size(76.dp),
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
            border = BorderStroke(
                width = 1.dp,
                color = MaterialTheme.colorScheme.outline.copy(alpha = 0.65f)
            )
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Default.Person,
                    contentDescription = null,
                    modifier = Modifier.size(31.dp),
                    tint = MaterialTheme.colorScheme.primary
                )
            }
        }

        Spacer(Modifier.height(20.dp))

        Text(
            text = "No conversations yet",
            style = MaterialTheme.typography.headlineSmall.copy(
                fontSize = 19.sp
            ),
            color = MaterialTheme.colorScheme.onBackground
        )

        Spacer(Modifier.height(8.dp))

        Text(
            text = "Your chats will appear here. Search for someone to start a private conversation, or create a group.",
            style = MaterialTheme.typography.bodySmall.copy(
                fontSize = 12.sp,
                lineHeight = 19.sp
            ),
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Spacer(Modifier.height(20.dp))

        OutlinedButton(
            onClick = onNewChatClick,
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(
                width = 1.dp,
                color = MaterialTheme.colorScheme.outline
            ),
            contentPadding = PaddingValues(
                horizontal = 18.dp,
                vertical = 11.dp
            )
        ) {
            Icon(
                imageVector = Icons.Default.Add,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )

            Spacer(Modifier.width(8.dp))

            Text(
                text = "Start a conversation",
                color = MaterialTheme.colorScheme.primary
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
    onDismiss: () -> Unit,
    onSelectChat: () -> Unit,
    onToggleFavorite: () -> Unit,
    onTogglePin: () -> Unit,
    onToggleHidden: () -> Unit,
    confirmingDelete: Boolean,
    onCancelDelete: () -> Unit,
    onConfirmDelete: () -> Unit,
    onDelete: () -> Unit
) {
    val density = LocalDensity.current
    val positionProvider = remember(density) {
        ConversationActionsPopupPositionProvider(
            edgeMarginPx = with(density) { 14.dp.roundToPx() },
            anchorGapPx = with(density) { 8.dp.roundToPx() }
        )
    }

    Popup(
        popupPositionProvider = positionProvider,
        onDismissRequest = onDismiss,
        properties = PopupProperties(
            focusable = true,
            dismissOnBackPress = true,
            dismissOnClickOutside = true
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
                .widthIn(min = 190.dp, max = 228.dp)
                .heightIn(min = 260.dp),
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.onSurface,
            tonalElevation = 4.dp,
            shadowElevation = 18.dp,
            border = BorderStroke(
                width = 0.8.dp,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.85f)
            )
        ) {
            Column(
                modifier = Modifier.padding(7.dp),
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
        val maxY = (windowSize.height - popupContentSize.height - edgeMarginPx)
            .coerceAtLeast(edgeMarginPx)

        val preferredX = if (layoutDirection == LayoutDirection.Ltr) {
            anchorBounds.left + edgeMarginPx
        } else {
            anchorBounds.right - popupContentSize.width - edgeMarginPx
        }
        val x = preferredX.coerceIn(edgeMarginPx, maxX)

        val spaceBelow = windowSize.height - anchorBounds.bottom - edgeMarginPx
        val spaceAbove = anchorBounds.top - edgeMarginPx
        val belowY = anchorBounds.bottom + anchorGapPx
        val aboveY = anchorBounds.top - popupContentSize.height - anchorGapPx

        val preferredY = when {
            spaceBelow >= popupContentSize.height + anchorGapPx -> belowY
            spaceAbove >= popupContentSize.height + anchorGapPx -> aboveY
            spaceBelow >= spaceAbove -> belowY
            else -> aboveY
        }
        val y = preferredY.coerceIn(edgeMarginPx, maxY)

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
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(12.dp),
        color = if (destructive) {
            MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.34f)
        } else {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.52f)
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
private fun HiddenChatsToggle(
    hiddenCount: Int,
    expanded: Boolean,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 7.dp)
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        border = BorderStroke(
            width = 0.7.dp,
            color = MaterialTheme.colorScheme.outlineVariant
        )
    ) {
        Row(
            modifier = Modifier.padding(
                horizontal = 14.dp,
                vertical = 12.dp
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
                modifier = Modifier.size(17.dp),
                tint = MaterialTheme.colorScheme.primary
            )

            Spacer(Modifier.width(10.dp))

            Text(
                text = "HIDDEN CHATS  /  $hiddenCount",
                style = MaterialTheme.typography.labelSmall.copy(
                    fontFamily = GoogleSansFlex,
                    fontSize = 9.sp,
                    letterSpacing = 0.55.sp
                ),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(Modifier.weight(1f))

            Text(
                text = if (expanded) "HIDE" else "SHOW",
                style = MaterialTheme.typography.labelSmall.copy(
                    fontFamily = GoogleSansFlex,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Medium
                ),
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
}

/*
 * ============================================================
 * CONVERSATION ITEM
 * ============================================================
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ConversationItem(
    itemModifier: Modifier = Modifier,
    conversation: Conversation,
    homeViewModel: HomeViewModel,
    userRepository: UserRepository,
    currentUserId: String,
    isSelectionMode: Boolean,
    isSelected: Boolean,
    onSelectChat: () -> Unit,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    showActions: Boolean,
    isContextMenuOpen: Boolean,
    pressedConversationId: String?,
    onPressedChange: (String, Boolean) -> Unit,
    onDismissActions: () -> Unit,
    onToggleFavorite: () -> Unit,
    onTogglePin: () -> Unit,
    onToggleHidden: () -> Unit,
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
    val localPreview by localPreviewFlow.collectAsState(initial = null)

    var otherUserProfilePhoto by remember(conversation.otherUserId) {
        mutableStateOf(
            userRepository.getCachedUser(conversation.otherUserId)?.let { cachedUser ->
                cachedUser.profilePhotoData
                    .ifBlank { cachedUser.profilePhotoUrl }
            }.orEmpty()
        )
    }

    if (conversation.chatType != "group") {
        LaunchedEffect(conversation.otherUserId) {
            val user = userRepository.getUserByIdFast(conversation.otherUserId)
            otherUserProfilePhoto = user
                ?.profilePhotoData
                ?.ifBlank { user.profilePhotoUrl }
                .orEmpty()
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

    val hasUnread = conversation.unreadCount > 0L
    val avatarBorderColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.48f)

    // Worker metadata timestamps match the authenticated sentAtMillis value.
    // Use local plaintext only for the latest item (or a newer queued send).
    val visibleLocalPreview = localPreview?.takeIf {
        it.timestamp >= conversation.lastTimestamp
    }
    val previewSenderId = visibleLocalPreview?.senderUserId ?: conversation.lastSenderId
    val previewTimestamp = maxOf(
        conversation.lastTimestamp,
        visibleLocalPreview?.timestamp ?: 0L
    )
    val messagePrefix =
        if (conversation.chatType == "group") {
            when {
                previewSenderId == currentUserId -> "You: "
                visibleLocalPreview == null ||
                    visibleLocalPreview.timestamp == conversation.lastTimestamp ->
                    conversation.lastSenderNickname
                        .takeIf { it.isNotBlank() }
                        ?.plus(": ")
                        .orEmpty()
                else -> ""
            }
        } else if (previewSenderId == currentUserId) {
            "You: "
        } else {
            ""
        }

    // Decrypted text is read only from this account's encrypted local store.
    // Firebase inbox metadata remains a non-sensitive fallback for uncached messages.
    val previewText = visibleLocalPreview?.text ?: conversation.safeInboxPreview()

    val isContextMenuFocused = showActions && !isSelectionMode
    val isPressedFocused = pressedConversationId == conversation.chatId && !isSelectionMode
    val isContextMenuBackground =
        (isContextMenuOpen || pressedConversationId != null) &&
            !isContextMenuFocused &&
            !isPressedFocused &&
            !isSelectionMode

    val interactionSource = remember(conversation.chatId) {
        MutableInteractionSource()
    }
    val isRowPressed by interactionSource.collectIsPressedAsState()

    LaunchedEffect(conversation.chatId, isRowPressed, isSelectionMode) {
        onPressedChange(conversation.chatId, isRowPressed && !isSelectionMode)
    }

    val contextDimAlpha by animateFloatAsState(
        targetValue = if (isContextMenuBackground) 0.64f else 1f,
        animationSpec = tween(durationMillis = 150),
        label = "conversationContextDim"
    )
    val contextBlurRadius by animateFloatAsState(
        targetValue = if (isContextMenuBackground) 2.8f else 0f,
        animationSpec = tween(durationMillis = 160),
        label = "conversationContextBlur"
    )
    val contextFocusScale by animateFloatAsState(
        targetValue = when {
            isContextMenuFocused -> 1.04f
            isPressedFocused -> 1.026f
            else -> 1f
        },
        animationSpec = spring(dampingRatio = 0.78f, stiffness = 520f),
        label = "conversationContextScale"
    )

    // Multi-selection uses a quiet neutral row treatment. The checkmark remains
    // the explicit selected-state cue; avoid a green row halo or border.
    val rowSurfaceColor by animateColorAsState(
        targetValue = if (isSelected) {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.34f)
        } else {
            MaterialTheme.colorScheme.surface
        },
        animationSpec = InChatMotion.effects(210),
        label = "conversationSelectionSurface"
    )
    val rowBorderColor by animateColorAsState(
        targetValue = MaterialTheme.colorScheme.outlineVariant.copy(
            alpha = if (isSelected) 0.82f else 0.68f
        ),
        animationSpec = InChatMotion.effects(210),
        label = "conversationSelectionBorder"
    )
    val rowBorderWidth by animateDpAsState(
        targetValue = if (isSelected) 1.25.dp else 0.75.dp,
        animationSpec = InChatMotion.effects(210),
        label = "conversationSelectionBorderWidth"
    )

    val isFocusedRow = isContextMenuFocused || isPressedFocused

    Box(
        modifier = itemModifier.zIndex(if (isFocusedRow) 1f else 0f)
    ) {
        Surface(
            modifier = Modifier
                .blur(
                    radius = contextBlurRadius.dp,
                    edgeTreatment = BlurredEdgeTreatment.Unbounded
                )
                .graphicsLayer {
                    alpha = contextDimAlpha
                    scaleX = contextFocusScale
                    scaleY = contextFocusScale
                }
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 3.dp)
                .combinedClickable(
                    interactionSource = interactionSource,
                    indication = null,
                    onClick = onClick,
                    onLongClick = onLongClick
                ),
            shape = RoundedCornerShape(18.dp),
            color = rowSurfaceColor,
            border = BorderStroke(
                width = rowBorderWidth,
                color = rowBorderColor
            ),
            shadowElevation = 0.dp
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                AnimatedVisibility(
                    visible = isSelectionMode,
                    enter = fadeIn(animationSpec = tween(130)) +
                        scaleIn(initialScale = 0.72f, animationSpec = tween(160)),
                    exit = fadeOut(animationSpec = InChatMotion.effects(155)) +
                        scaleOut(
                            targetScale = 0.78f,
                            animationSpec = InChatMotion.contentSpring()
                        )
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val selectorFill by animateColorAsState(
                            targetValue = if (isSelected) {
                                MaterialTheme.colorScheme.surfaceVariant
                            } else {
                                MaterialTheme.colorScheme.surface
                            },
                            animationSpec = tween(150),
                            label = "conversationSelectorFill"
                        )
                        val selectorBorder by animateColorAsState(
                            targetValue = MaterialTheme.colorScheme.outline.copy(
                                alpha = if (isSelected) 0.9f else 0.82f
                            ),
                            animationSpec = tween(150),
                            label = "conversationSelectorBorder"
                        )
                        Surface(
                            modifier = Modifier.size(25.dp),
                            shape = CircleShape,
                            color = selectorFill,
                            border = BorderStroke(
                                width = 1.25.dp,
                                color = selectorBorder
                            )
                        ) {
                            AnimatedVisibility(
                                visible = isSelected,
                                enter = fadeIn(animationSpec = tween(100)) +
                                    scaleIn(
                                        initialScale = 0.58f,
                                        animationSpec = spring(dampingRatio = 0.72f, stiffness = 520f)
                                    ),
                                exit = fadeOut(animationSpec = InChatMotion.effects(135)) +
                                    scaleOut(
                                        targetScale = 0.68f,
                                        animationSpec = InChatMotion.contentSpring()
                                    )
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Default.Check,
                                        contentDescription = "Selected",
                                        modifier = Modifier.size(15.dp),
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.width(9.dp))
                    }
                }

                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .border(
                            width = 1.dp,
                            color = avatarBorderColor,
                            shape = CircleShape
                        )
                        .padding(2.dp)
                ) {
                    if (conversation.chatType == "group") {
                        GroupAvatar(
                            groupName = conversation.groupName,
                            modifier = Modifier.fillMaxSize(),
                            fontSize = 24.sp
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

                Spacer(Modifier.width(12.dp))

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
                                conversation.otherUsername
                            },
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.titleSmall.copy(
                                fontSize = 14.sp,
                                lineHeight = 19.sp
                            ),
                            fontWeight = if (hasUnread) {
                                FontWeight.Medium
                            } else {
                                FontWeight.Medium
                            },
                            color = MaterialTheme.colorScheme.onBackground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )

                        if (conversation.isPinned) {
                            Icon(
                                imageVector = Icons.Outlined.PushPin,
                                contentDescription = "Pinned",
                                modifier = Modifier
                                    .padding(start = 6.dp)
                                    .size(13.dp),
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }

                    Spacer(Modifier.height(5.dp))

                    Text(
                        text = if (otherUserTyping) "typing…" else "$messagePrefix$previewText",
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontSize = 12.sp,
                            lineHeight = 17.sp
                        ),
                        fontWeight = if (otherUserTyping || hasUnread) {
                            FontWeight.Medium
                        } else {
                            FontWeight.Normal
                        },
                        color = if (otherUserTyping) {
                            MaterialTheme.colorScheme.primary
                        } else if (hasUnread) {
                            MaterialTheme.colorScheme.onSurface
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Spacer(Modifier.width(10.dp))

                Column(
                    horizontalAlignment = Alignment.End,
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(
                        text = formatConversationTime(previewTimestamp),
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFamily = GoogleSansFlex,
                            fontSize = 10.sp,
                            letterSpacing = 0.1.sp
                        ),
                        fontWeight = if (hasUnread) {
                            FontWeight.Medium
                        } else {
                            FontWeight.Normal
                        },
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )

                    if (hasUnread) {
                        Text(
                            text = if (conversation.unreadCount > 99L) {
                                "99+"
                            } else {
                                conversation.unreadCount.toString()
                            },
                            modifier = Modifier.padding(top = 7.dp),
                            fontFamily = GoogleSansFlex,
                            fontSize = 11.sp,
                            lineHeight = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }
        if (showActions) {
            ConversationActionsPopup(
                conversation = conversation,
                onDismiss = onDismissActions,
                onSelectChat = onSelectChat,
                onToggleFavorite = onToggleFavorite,
                onTogglePin = onTogglePin,
                onToggleHidden = onToggleHidden,
                confirmingDelete = confirmingDelete,
                onCancelDelete = onCancelDelete,
                onConfirmDelete = onConfirmDelete,
                onDelete = onDelete
            )
        }
    }
}

/*
 * Firebase may still contain plaintext previews written before the
 * encrypted-preview rules were deployed. Treat only fixed, non-sensitive
 * labels as displayable; mask every legacy or unexpected value.
 */
private fun Conversation.safeInboxPreview(): String =
    when (lastMessage) {
        "Encrypted message" -> "Encrypted message"
        "No messages yet" -> "No messages yet"
        "Group updated" -> if (chatType == "group") "Group updated" else "Encrypted message"
        "" -> if (chatType == "group") "No messages yet" else ""
        else -> "Encrypted message"
    }

/*
 * ============================================================
 * CONVERSATION TIME
 * ============================================================
 */
private fun formatConversationTime(
    timestamp: Long
): String {

    if (
        timestamp <= 0L
    ) {

        return ""
    }

    val difference =
        System.currentTimeMillis() -
                timestamp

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
            SimpleDateFormat(
                "dd/MM",
                Locale.getDefault()
            ).format(
                Date(
                    timestamp
                )
            )
    }
}