package com.example.inchat.ui.chat

import com.example.inchat.ui.components.CompactSearchField
import com.example.inchat.ui.theme.InChatMotion

import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.GroupAdd
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.inchat.ui.profile.ProfilePhotoScreen
import com.example.inchat.data.model.Conversation
import com.example.inchat.data.repository.ChatRepository
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.inchat.data.model.User
import com.example.inchat.data.repository.GroupChatRepository
import com.example.inchat.data.repository.ModerationRepository
import com.example.inchat.data.repository.UserRepository
import com.example.inchat.ui.components.InChatExpressiveBackButton
import com.example.inchat.ui.components.InChatLoadingIndicator
import com.example.inchat.ui.profile.InChatProfileAvatar
import com.example.inchat.ui.profile.ProfilePhotoCache
import com.example.inchat.ui.theme.GoogleSansFlex
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun CreateGroupScreen(
    currentUserId: String,
    onBackClick: () -> Unit,
    onGroupCreated: (String) -> Unit
) {
    val userRepository = remember { UserRepository() }
    val chatRepository = remember { ChatRepository() }
    val groupRepository = remember { GroupChatRepository() }
    val moderationRepository = remember { ModerationRepository() }
    val blockedUsers by remember(currentUserId) {
        moderationRepository.getBlockedUsersFlow(currentUserId)
    }.collectAsState(initial = emptyList())
    val blockedUserIds = remember(blockedUsers) {
        blockedUsers.mapTo(HashSet()) { it.uid }
    }

    var showDetailsStep by rememberSaveable { mutableStateOf(false) }
    var groupName by rememberSaveable { mutableStateOf("") }
    var query by rememberSaveable { mutableStateOf("") }
    var rawResults by remember { mutableStateOf<List<User>>(emptyList()) }
    var rawRecentUsers by remember { mutableStateOf<List<User>>(emptyList()) }
    val results = remember(rawResults, blockedUserIds) {
        rawResults.filterNot { it.uid in blockedUserIds }
    }
    val recentUsers = remember(rawRecentUsers, blockedUserIds) {
        rawRecentUsers.filterNot { it.uid in blockedUserIds }
    }
    var isLoadingRecentUsers by remember { mutableStateOf(true) }
    val selectedUsers = remember { mutableStateListOf<User>() }
    var isSearching by remember { mutableStateOf(false) }
    var isCreating by remember { mutableStateOf(false) }
    var searchError by remember { mutableStateOf<String?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var groupPhotoBytes by remember { mutableStateOf<ByteArray?>(null) }
    var showGroupPhotoEditor by remember { mutableStateOf(false) }

    BackHandler(enabled = showDetailsStep && !isCreating) {
        showDetailsStep = false
        errorMessage = null
    }

    LaunchedEffect(query, currentUserId, showDetailsStep) {
        if (showDetailsStep) {
            isSearching = false
            return@LaunchedEffect
        }

        val cleanQuery = query.trim().removePrefix("@")
        if (cleanQuery.isBlank()) {
            rawResults = emptyList()
            searchError = null
            isSearching = false
            return@LaunchedEffect
        }

        rawResults = emptyList()
        searchError = null
        isSearching = true
        delay(240)

        try {
            rawResults = withContext(Dispatchers.IO) {
                val found = userRepository.searchUsersByUsernamePrefix(
                    prefix = cleanQuery,
                    currentUserId = currentUserId,
                    limit = 20
                )
                ProfilePhotoCache.prewarmCacheForIds(found.map { it.uid })
                found
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            searchError = "Couldn't search right now. Please try again."
        }

        isSearching = false
    }

    // Keep the default participant list aligned with the user's recent direct chats.
    // The existing per-user inbox index supplies the ordering; group conversations
    // and unopened/empty chats are excluded.
    LaunchedEffect(currentUserId, showDetailsStep) {
        if (showDetailsStep || currentUserId.isBlank()) {
            isLoadingRecentUsers = false
            return@LaunchedEffect
        }

        isLoadingRecentUsers = true
        chatRepository.getConversationsFlow(currentUserId)
            .map { conversations ->
                conversations.asSequence()
                    .filter { conversation ->
                        conversation.chatType != "group" &&
                            conversation.lastTimestamp > 0L &&
                            conversation.otherUserId.isNotBlank() &&
                            conversation.otherUsername.isNotBlank()
                    }
                    .sortedByDescending(Conversation::lastTimestamp)
                    .distinctBy(Conversation::otherUserId)
                    .take(20)
                    .toList()
            }
            .distinctUntilChanged()
            .catch {
                rawRecentUsers = emptyList()
                isLoadingRecentUsers = false
            }
            .collectLatest { recentConversations ->
                val targetIds = recentConversations.map { it.otherUserId }
                val cachedList = targetIds.mapNotNull { uid -> userRepository.getCachedUser(uid) }
                if (cachedList.isNotEmpty() && rawRecentUsers.isEmpty()) {
                    rawRecentUsers = cachedList
                    isLoadingRecentUsers = false
                }
                val resolvedUsers = coroutineScope {
                    val photoJob = async(Dispatchers.IO) {
                        ProfilePhotoCache.prewarmCacheForIds(targetIds)
                    }
                    val fetched = recentConversations.map { conversation ->
                        async(Dispatchers.IO) {
                            userRepository.getUserByIdFast(conversation.otherUserId)
                                ?: User(
                                    uid = conversation.otherUserId,
                                    username = conversation.otherUsername
                                )
                        }
                    }.awaitAll()
                    photoJob.await()
                    fetched
                }
                rawRecentUsers = resolvedUsers
                isLoadingRecentUsers = false
            }
    }

    LaunchedEffect(isCreating) {
        if (!isCreating) return@LaunchedEffect

        groupRepository
            .createGroup(
                currentUserId = currentUserId,
                groupName = groupName.trim(),
                memberIds = selectedUsers.map { it.uid },
                groupPhotoBytes = groupPhotoBytes,
            )
            .onSuccess { groupId ->
                isCreating = false
                onGroupCreated(groupId)
            }
            .onFailure { error ->
                isCreating = false
                errorMessage = error.message ?: "Could not create group."
            }
    }

    fun toggleUser(user: User) {
        val index = selectedUsers.indexOfFirst { it.uid == user.uid }
        if (index >= 0) {
            selectedUsers.removeAt(index)
            errorMessage = null
        } else if (selectedUsers.size < 49) {
            selectedUsers.add(user)
            errorMessage = null
        } else {
            errorMessage = "A group can have at most 50 members, including you."
        }
    }

    fun handleBack() {
        if (isCreating) return
        if (showDetailsStep) {
            showDetailsStep = false
            errorMessage = null
        } else {
            onBackClick()
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = if (showDetailsStep) "Group details" else "New group",
                        fontFamily = GoogleSansFlex,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                },
                navigationIcon = {
                    InChatExpressiveBackButton(
                        onClick = { handleBack() },
                        enabled = !isCreating,
                    )
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        },
        bottomBar = {
            Surface(
                color = MaterialTheme.colorScheme.background
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 18.dp, vertical = 12.dp)
                ) {
                    Button(
                        onClick = {
                            if (showDetailsStep) {
                                if (groupName.trim().isBlank()) {
                                    errorMessage = "Enter a group name."
                                } else if (selectedUsers.isEmpty()) {
                                    errorMessage = "Select at least one person."
                                } else {
                                    errorMessage = null
                                    isCreating = true
                                }
                            } else if (selectedUsers.isNotEmpty()) {
                                showDetailsStep = true
                                errorMessage = null
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp),
                        shapes = ButtonDefaults.shapes(),
                        enabled = if (showDetailsStep) {
                            !isCreating &&
                                groupName.trim().isNotBlank() &&
                                selectedUsers.isNotEmpty()
                        } else {
                            selectedUsers.isNotEmpty() && !isCreating
                        }
                    ) {
                        if (isCreating) {
                            InChatLoadingIndicator(
                                size = 19.dp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                            Spacer(Modifier.width(10.dp))
                        }
                        Text(
                            text = if (showDetailsStep) {
                                if (isCreating) "Creating group…" else "Create group"
                            } else {
                                "Next · ${selectedUsers.size} selected"
                            }
                        )
                    }
                }
            }
        }
    ) { innerPadding ->
        if (!showDetailsStep) {
            ParticipantSelectionStep(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                query = query,
                onQueryChange = { query = it },
                results = results,
                recentUsers = recentUsers,
                isLoadingRecentUsers = isLoadingRecentUsers,
                selectedUsers = selectedUsers,
                isSearching = isSearching,
                searchError = searchError,
                errorMessage = errorMessage,
                onToggleUser = ::toggleUser
            )
        } else {
            GroupDetailsStep(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                groupName = groupName,
                onGroupNameChange = {
                    groupName = it.take(50)
                    errorMessage = null
                },
                groupPhotoBytes = groupPhotoBytes,
                onEditPhotoClick = { showGroupPhotoEditor = true },
                selectedUsers = selectedUsers,
                errorMessage = errorMessage,
                isCreating = isCreating
            )
        }
    }

    if (showGroupPhotoEditor) {
        val currentPreviewDataUri = remember(groupPhotoBytes) {
            groupPhotoBytes?.let { bytes ->
                "data:image/jpeg;base64," + android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP)
            }.orEmpty()
        }
        Dialog(
            onDismissRequest = { showGroupPhotoEditor = false },
            properties = DialogProperties(
                usePlatformDefaultWidth = false,
                decorFitsSystemWindows = false,
            ),
        ) {
            ProfilePhotoScreen(
                currentPhotoData = currentPreviewDataUri,
                onBackClick = { showGroupPhotoEditor = false },
                onSavePhoto = { imageBytes ->
                    groupPhotoBytes = imageBytes
                    showGroupPhotoEditor = false
                },
                onRemovePhoto = {
                    groupPhotoBytes = null
                    showGroupPhotoEditor = false
                },
                isSaving = false,
                screenTitle = "Group Photo",
                adjustmentTitle = "Adjust group photo",
                adjustmentDescription = "Use the 3×3 grid to frame the group photo. Pinch to zoom and drag to position.",
                removeButtonText = "Remove",
            )
        }
    }
}

@Composable
private fun ParticipantSelectionStep(
    modifier: Modifier = Modifier,
    query: String,
    onQueryChange: (String) -> Unit,
    results: List<User>,
    recentUsers: List<User>,
    isLoadingRecentUsers: Boolean,
    selectedUsers: List<User>,
    isSearching: Boolean,
    searchError: String?,
    errorMessage: String?,
    onToggleUser: (User) -> Unit
) {
    Column(
        modifier = modifier
    ) {
        Text(
            text = "Add participants",
            modifier = Modifier.padding(start = 20.dp, top = 12.dp, bottom = 4.dp),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onBackground
        )
        Text(
            text = "Choose the people you want in this group.",
            modifier = Modifier.padding(horizontal = 20.dp),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        CompactSearchField(
            value = query,
            onValueChange = onQueryChange,
            placeholder = "Search people",
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 14.dp),
            onClear = { onQueryChange("") }
        )

        if (selectedUsers.isNotEmpty()) {
            Text(
                text = "${selectedUsers.size} selected",
                modifier = Modifier.padding(start = 20.dp, bottom = 9.dp),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            LazyRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 12.dp),
                contentPadding = PaddingValues(horizontal = 18.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(
                    items = selectedUsers,
                    key = { it.uid }
                ) { user ->
                    SelectedParticipantChip(
                        user = user,
                        onRemove = { onToggleUser(user) },
                        itemModifier = Modifier.animateItem(
                            fadeInSpec = InChatMotion.effects(160),
                            placementSpec = InChatMotion.contentSpring(),
                            fadeOutSpec = InChatMotion.effects(130)
                        )
                    )
                }
            }
        }

        errorMessage?.let {
            Text(
                text = it,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall
            )
        }

        when {
            query.isBlank() && isLoadingRecentUsers -> {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    InChatLoadingIndicator(size = 24.dp)
                }
            }

            isSearching -> {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    InChatLoadingIndicator(size = 24.dp)
                }
            }

            searchError != null -> {
                Text(
                    text = searchError,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 18.dp),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall
                )
            }

            query.isBlank() && recentUsers.isEmpty() -> {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "No recent chats yet. Search for people to add.",
                        modifier = Modifier.padding(horizontal = 28.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            query.isBlank() -> {
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(top = 2.dp, bottom = 16.dp)
                ) {
                    item(key = "recent_participants_header") {
                        Text(
                            text = "Recently chatted",
                            modifier = Modifier.padding(
                                start = 20.dp,
                                top = 5.dp,
                                bottom = 8.dp
                            ),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    items(
                        items = recentUsers,
                        key = { it.uid }
                    ) { user ->
                        ParticipantUserRow(
                            user = user,
                            selected = selectedUsers.any { it.uid == user.uid },
                            onClick = { onToggleUser(user) },
                            itemModifier = Modifier.animateItem(
                                fadeInSpec = InChatMotion.effects(180),
                                placementSpec = InChatMotion.contentSpring(),
                                fadeOutSpec = InChatMotion.effects(140)
                            )
                        )
                    }
                }
            }

            results.isEmpty() -> {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "No people found",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            else -> {
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(top = 2.dp, bottom = 16.dp)
                ) {
                    items(
                        items = results,
                        key = { it.uid }
                    ) { user ->
                        ParticipantUserRow(
                            user = user,
                            selected = selectedUsers.any { it.uid == user.uid },
                            onClick = { onToggleUser(user) },
                            itemModifier = Modifier.animateItem(
                                fadeInSpec = InChatMotion.effects(180),
                                placementSpec = InChatMotion.contentSpring(),
                                fadeOutSpec = InChatMotion.effects(140)
                            )
                        )
                    }
                }
            }
        }
    }
}


@Composable
private fun ParticipantUserRow(
    user: User,
    selected: Boolean,
    onClick: () -> Unit,
    itemModifier: Modifier = Modifier
) {
    Row(
        modifier = itemModifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        InChatProfileAvatar(
            profilePhotoUrl = user.profilePhotoData.ifBlank {
                user.profilePhotoUrl
            },
            modifier = Modifier.size(46.dp),
            iconSize = 24.dp,
            contentDescription = null
        )

        Column(
            modifier = Modifier
                .weight(1f)
                .padding(start = 12.dp)
        ) {
            val cleanUsername = user.username.trim().removePrefix("@")
            Text(
                text = user.displayName.trim().ifBlank { cleanUsername }.ifBlank { "InChat user" },
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = if (cleanUsername.isNotBlank()) "@$cleanUsername" else "InChat user",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Surface(
            modifier = Modifier.size(28.dp),
            shape = CircleShape,
            color = if (selected) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.surface
            },
            border = if (selected) null else androidx.compose.foundation.BorderStroke(
                1.dp,
                MaterialTheme.colorScheme.outline
            )
        ) {
            Box(contentAlignment = Alignment.Center) {
                if (selected) {
                    Icon(
                        imageVector = Icons.Default.Check,
                        contentDescription = "Selected",
                        modifier = Modifier.size(17.dp),
                        tint = MaterialTheme.colorScheme.onPrimary
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SelectedParticipantChip(
    user: User,
    onRemove: () -> Unit,
    itemModifier: Modifier = Modifier
) {
    Surface(
        modifier = itemModifier,
        shape = RoundedCornerShape(50.dp),
        color = MaterialTheme.colorScheme.surfaceVariant
    ) {
        Row(
            modifier = Modifier.padding(start = 5.dp, end = 6.dp, top = 5.dp, bottom = 5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            InChatProfileAvatar(
                profilePhotoUrl = user.profilePhotoData.ifBlank { user.profilePhotoUrl },
                modifier = Modifier.size(30.dp),
                iconSize = 16.dp,
                contentDescription = null
            )
            val cleanUsername = user.username.trim().removePrefix("@")
            val chipLabel = user.displayName.trim().ifBlank { cleanUsername }.ifBlank { "InChat user" }
            Text(
                text = chipLabel,
                modifier = Modifier.padding(start = 7.dp, end = 2.dp),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            IconButton(
                onClick = onRemove,
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape),
                shapes = IconButtonDefaults.shapes(),
            ) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = "Remove $chipLabel",
                    modifier = Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun GroupDetailsStep(
    modifier: Modifier = Modifier,
    groupName: String,
    onGroupNameChange: (String) -> Unit,
    groupPhotoBytes: ByteArray?,
    onEditPhotoClick: () -> Unit,
    selectedUsers: List<User>,
    errorMessage: String?,
    isCreating: Boolean
) {
    val previewBitmap = remember(groupPhotoBytes) {
        groupPhotoBytes?.let { bytes ->
            runCatching {
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
            }.getOrNull()
        }
    }
    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier.size(88.dp),
            contentAlignment = Alignment.Center,
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(CircleShape)
                    .clickable(enabled = !isCreating, onClick = onEditPhotoClick),
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceVariant
            ) {
                Box(contentAlignment = Alignment.Center) {
                    if (previewBitmap != null) {
                        Image(
                            bitmap = previewBitmap,
                            contentDescription = "Group photo",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Default.GroupAdd,
                            contentDescription = "Add group photo",
                            modifier = Modifier.size(34.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
            FilledTonalIconButton(
                onClick = onEditPhotoClick,
                enabled = !isCreating,
                shapes = IconButtonDefaults.shapes(),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .size(30.dp)
                    .border(
                        width = 2.dp,
                        color = MaterialTheme.colorScheme.background,
                        shape = CircleShape,
                    ),
                colors = IconButtonDefaults.filledTonalIconButtonColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                ),
            ) {
                Icon(
                    imageVector = Icons.Rounded.PhotoCamera,
                    contentDescription = if (previewBitmap == null) "Add group photo" else "Change group photo",
                    modifier = Modifier.size(15.dp),
                )
            }
        }

        Spacer(Modifier.height(17.dp))

        Text(
            text = "Name your group",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onBackground
        )
        Text(
            text = "Give this conversation a name your members will recognize.",
            modifier = Modifier.padding(top = 5.dp, bottom = 22.dp),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        TextField(
            value = groupName,
            onValueChange = onGroupNameChange,
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text("Group name") },
            singleLine = true,
            enabled = !isCreating,
            shape = RoundedCornerShape(20.dp),
            colors = TextFieldDefaults.colors(
                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                disabledContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent,
                disabledIndicatorColor = Color.Transparent,
                cursorColor = MaterialTheme.colorScheme.primary
            ),
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.Sentences
            ),
            supportingText = {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    Text("${groupName.length}/50")
                }
            }
        )

        errorMessage?.let {
            Text(
                text = it,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 28.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Participants",
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = "${selectedUsers.size + 1} members",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        selectedUsers.forEach { user ->
            val cleanUsername = user.username.trim().removePrefix("@")
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                InChatProfileAvatar(
                    profilePhotoUrl = user.profilePhotoData.ifBlank { user.profilePhotoUrl },
                    modifier = Modifier.size(38.dp),
                    iconSize = 20.dp,
                    contentDescription = null
                )
                Text(
                    text = user.displayName.trim().ifBlank { cleanUsername }.ifBlank { "InChat user" },
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 11.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = if (cleanUsername.isNotBlank()) "@$cleanUsername" else "InChat user",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
            }
        }
    }
}
