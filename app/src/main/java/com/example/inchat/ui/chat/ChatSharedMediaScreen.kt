package com.example.inchat.ui.chat

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.inchat.crypto.EncryptedMediaEnvelope
import com.example.inchat.crypto.EncryptedMessageContentCodec
import com.example.inchat.data.media.toAttachment
import com.example.inchat.data.model.Message
import com.example.inchat.data.model.User
import com.example.inchat.data.repository.ChatRepository
import com.example.inchat.data.repository.GroupChatRepository
import com.example.inchat.data.repository.UserRepository
import com.example.inchat.ui.components.CompactSearchField
import com.example.inchat.ui.components.InChatExpressiveBackButton
import com.example.inchat.ui.theme.GoogleSansFlex
import com.example.inchat.ui.theme.InChatMotion
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatSharedMediaScreen(
    currentUserId: String,
    otherUserId: String,
    otherUserNickname: String,
    initialTab: Int = 0,
    chatViewModel: ChatViewModel,
    onBackClick: () -> Unit,
    onJumpToMessage: (String) -> Unit = {},
) {
    val context = LocalContext.current
    val chatId = remember(currentUserId, otherUserId) {
        ChatRepository().getChatRoomId(currentUserId, otherUserId)
    }

    LaunchedEffect(currentUserId, otherUserId) {
        chatViewModel.startListening(
            currentUserId = currentUserId,
            otherUserId = otherUserId,
        )
    }

    LaunchedEffect(currentUserId, chatId) {
        withContext(Dispatchers.IO) {
            DisappearingMessagesStore.getTimer(context, currentUserId, chatId)
        }
    }

    val messages by chatViewModel.messages.collectAsState()
    val disappearingTimers by DisappearingMessagesStore.timersByChatKey.collectAsState()
    val disappearingEnabledAtMap by DisappearingMessagesStore.enabledAtByChatKey.collectAsState()
    val disappearingKey = DisappearingMessagesStore.chatKey(currentUserId, chatId)
    val currentDisappearingTimer = disappearingTimers[disappearingKey] ?: DisappearingTimer.OFF
    val currentDisappearingEnabledAt = disappearingEnabledAtMap[disappearingKey] ?: 0L

    val activeMessages = remember(messages, currentDisappearingTimer, currentDisappearingEnabledAt) {
        DisappearingMessagesStore.filterMessages(
            messages = messages,
            timer = currentDisappearingTimer,
            enabledAtMs = currentDisappearingEnabledAt,
        )
    }

    val sharedMediaItems = remember(activeMessages) { extractSharedMediaItems(activeMessages) }
    val sharedLinkItems = remember(activeMessages) { extractSharedLinkItems(activeMessages) }
    val sharedFileItems = remember(activeMessages) { extractSharedFileItems(activeMessages) }
    val sharedVoiceItems = remember(activeMessages) { extractSharedVoiceItems(activeMessages) }
    var selectedTab by remember(initialTab) { mutableIntStateOf(initialTab.coerceIn(0, 3)) }
    var isSearchOpen by remember { mutableStateOf(false) }
    var filterQuery by remember { mutableStateOf("") }
    var mediaViewerItem by remember { mutableStateOf<Pair<EncryptedMediaEnvelope, File>?>(null) }

    LaunchedEffect(selectedTab) {
        if (selectedTab !in 1..3) {
            isSearchOpen = false
            filterQuery = ""
        }
    }

    mediaViewerItem?.let { (envelope, file) ->
        SharedMediaViewerDialog(
            envelope = envelope,
            file = file,
            allItems = sharedMediaItems,
            onDismiss = { mediaViewerItem = null },
        )
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = "Shared media",
                            fontFamily = GoogleSansFlex,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = (-0.3).sp,
                        )
                        if (otherUserNickname.isNotBlank()) {
                            Text(
                                text = otherUserNickname,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                },
                navigationIcon = {
                    InChatExpressiveBackButton(onClick = onBackClick)
                },
                actions = {
                    if (selectedTab in 1..3) {
                        IconButton(
                            onClick = {
                                if (isSearchOpen) {
                                    isSearchOpen = false
                                    filterQuery = ""
                                } else {
                                    isSearchOpen = true
                                }
                            },
                        ) {
                            Icon(
                                imageVector = if (isSearchOpen) Icons.Rounded.Close else Icons.Rounded.Search,
                                contentDescription = if (isSearchOpen) "Close search" else "Search",
                            )
                        }
                    }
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
        SharedMediaTabsBody(
            sharedMediaItems = sharedMediaItems,
            sharedLinkItems = sharedLinkItems,
            sharedFileItems = sharedFileItems,
            sharedVoiceItems = sharedVoiceItems,
            selectedTab = selectedTab,
            onSelectTab = { selectedTab = it },
            onOpenMediaItem = { envelope, file ->
                mediaViewerItem = envelope to file
            },
            onJumpToMessage = onJumpToMessage,
            isGroup = false,
            isSearchOpen = isSearchOpen,
            filterQuery = filterQuery,
            onFilterQueryChange = { filterQuery = it },
            onCloseSearch = {
                isSearchOpen = false
                filterQuery = ""
            },
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp),
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GroupSharedMediaScreen(
    currentUserId: String,
    groupId: String,
    initialTab: Int = 0,
    groupViewModel: GroupChatViewModel = viewModel(),
    onBackClick: () -> Unit,
    onJumpToMessage: (String) -> Unit = {},
) {
    val context = LocalContext.current
    val groupRepository = remember { GroupChatRepository() }
    val userRepository = remember { UserRepository() }

    LaunchedEffect(groupId, currentUserId) {
        groupViewModel.startListening(
            groupId = groupId,
            currentUserId = currentUserId,
        )
    }

    LaunchedEffect(currentUserId, groupId) {
        withContext(Dispatchers.IO) {
            DisappearingMessagesStore.getTimer(context, currentUserId, groupId)
        }
    }

    val viewModelGroup by groupViewModel.group.collectAsState()
    val observedGroup by groupRepository
        .observeGroup(groupId)
        .collectAsState(initial = viewModelGroup ?: groupRepository.getCachedGroup(groupId))
    val group = observedGroup ?: viewModelGroup ?: groupRepository.getCachedGroup(groupId)

    var memberUsers by remember(groupId) {
        mutableStateOf(
            group?.members?.keys
                .orEmpty()
                .mapNotNull { uid -> userRepository.getCachedUser(uid)?.let { uid to it } }
                .toMap()
        )
    }

    LaunchedEffect(group?.members) {
        val memberIds = group?.members?.keys?.toList().orEmpty()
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
        if (missingIds.isNotEmpty()) {
            val fetched = coroutineScope {
                missingIds.map { uid ->
                    async { uid to (userRepository.getUserByIdFast(uid) ?: User(uid = uid)) }
                }.awaitAll().toMap()
            }
            memberUsers = cached + fetched
        }
    }

    val legacyMessages by groupViewModel.messages.collectAsState()
    val encryptedMessages by groupViewModel.encryptedMessages.collectAsState()
    val disappearingTimers by DisappearingMessagesStore.timersByChatKey.collectAsState()
    val disappearingEnabledAtMap by DisappearingMessagesStore.enabledAtByChatKey.collectAsState()
    val disappearingKey = DisappearingMessagesStore.chatKey(currentUserId, groupId)
    val currentDisappearingTimer = disappearingTimers[disappearingKey] ?: DisappearingTimer.OFF
    val currentDisappearingEnabledAt = disappearingEnabledAtMap[disappearingKey] ?: 0L

    val activeMessages = remember(
        legacyMessages,
        encryptedMessages,
        memberUsers,
        currentDisappearingTimer,
        currentDisappearingEnabledAt,
    ) {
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
        DisappearingMessagesStore.filterMessages(
            messages = combined,
            timer = currentDisappearingTimer,
            enabledAtMs = currentDisappearingEnabledAt,
        )
    }

    val sharedMediaItems = remember(activeMessages) { extractSharedMediaItems(activeMessages) }
    val sharedLinkItems = remember(activeMessages) { extractSharedLinkItems(activeMessages) }
    val sharedFileItems = remember(activeMessages) { extractSharedFileItems(activeMessages) }
    val sharedVoiceItems = remember(activeMessages) { extractSharedVoiceItems(activeMessages) }
    var selectedTab by remember(initialTab) { mutableIntStateOf(initialTab.coerceIn(0, 3)) }
    var isSearchOpen by remember { mutableStateOf(false) }
    var filterQuery by remember { mutableStateOf("") }
    var mediaViewerItem by remember { mutableStateOf<Pair<EncryptedMediaEnvelope, File>?>(null) }

    LaunchedEffect(selectedTab) {
        if (selectedTab !in 1..3) {
            isSearchOpen = false
            filterQuery = ""
        }
    }

    mediaViewerItem?.let { (envelope, file) ->
        SharedMediaViewerDialog(
            envelope = envelope,
            file = file,
            allItems = sharedMediaItems,
            onDismiss = { mediaViewerItem = null },
        )
    }

    val groupName = group?.name?.trim().orEmpty()

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = "Shared media",
                            fontFamily = GoogleSansFlex,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = (-0.3).sp,
                        )
                        if (groupName.isNotBlank()) {
                            Text(
                                text = groupName,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                },
                navigationIcon = {
                    InChatExpressiveBackButton(onClick = onBackClick)
                },
                actions = {
                    if (selectedTab in 1..3) {
                        IconButton(
                            onClick = {
                                if (isSearchOpen) {
                                    isSearchOpen = false
                                    filterQuery = ""
                                } else {
                                    isSearchOpen = true
                                }
                            },
                        ) {
                            Icon(
                                imageVector = if (isSearchOpen) Icons.Rounded.Close else Icons.Rounded.Search,
                                contentDescription = if (isSearchOpen) "Close search" else "Search",
                            )
                        }
                    }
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
        SharedMediaTabsBody(
            sharedMediaItems = sharedMediaItems,
            sharedLinkItems = sharedLinkItems,
            sharedFileItems = sharedFileItems,
            sharedVoiceItems = sharedVoiceItems,
            selectedTab = selectedTab,
            onSelectTab = { selectedTab = it },
            onOpenMediaItem = { envelope, file ->
                mediaViewerItem = envelope to file
            },
            onJumpToMessage = onJumpToMessage,
            isGroup = true,
            isSearchOpen = isSearchOpen,
            filterQuery = filterQuery,
            onFilterQueryChange = { filterQuery = it },
            onCloseSearch = {
                isSearchOpen = false
                filterQuery = ""
            },
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp),
        )
    }
}

@Composable
private fun SharedMediaTabsBody(
    sharedMediaItems: List<SharedMediaItem>,
    sharedLinkItems: List<SharedLinkItem>,
    sharedFileItems: List<SharedFileItem>,
    sharedVoiceItems: List<SharedVoiceItem>,
    selectedTab: Int,
    onSelectTab: (Int) -> Unit,
    onOpenMediaItem: (EncryptedMediaEnvelope, File) -> Unit,
    onJumpToMessage: (String) -> Unit,
    isGroup: Boolean,
    isSearchOpen: Boolean,
    filterQuery: String,
    onFilterQueryChange: (String) -> Unit,
    onCloseSearch: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier) {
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
                    "Media (${sharedMediaItems.size})" to 0,
                    "Links (${sharedLinkItems.size})" to 1,
                    "Files (${sharedFileItems.size})" to 2,
                    "Voice (${sharedVoiceItems.size})" to 3,
                ).forEach { (label, index) ->
                    val selected = selectedTab == index
                    val pillColor by animateColorAsState(
                        targetValue = if (selected) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            Color.Transparent
                        },
                        animationSpec = InChatMotion.effects(),
                        label = "shared_media_tab_bg_$index",
                    )
                    val textColor by animateColorAsState(
                        targetValue = if (selected) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        animationSpec = InChatMotion.effects(),
                        label = "shared_media_tab_fg_$index",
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
                            modifier = Modifier.padding(vertical = 8.dp, horizontal = 2.dp),
                            textAlign = TextAlign.Center,
                            fontFamily = GoogleSansFlex,
                            fontSize = 11.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            color = textColor,
                        )
                    }
                }
            }
        }

        if (isSearchOpen && selectedTab in 1..3) {
            Spacer(Modifier.height(10.dp))
            CompactSearchField(
                value = filterQuery,
                onValueChange = onFilterQueryChange,
                placeholder = when {
                    selectedTab == 1 && isGroup -> "Search links or sender…"
                    selectedTab == 1 -> "Search links…"
                    selectedTab == 2 && isGroup -> "Search files or sender…"
                    selectedTab == 2 -> "Search files…"
                    else -> "Search voice notes by sender…"
                },
                modifier = Modifier.fillMaxWidth(),
                onClear = {
                    if (filterQuery.isNotEmpty()) {
                        onFilterQueryChange("")
                    } else {
                        onCloseSearch()
                    }
                },
            )
        }

        when (selectedTab) {
            0 -> {
                if (sharedMediaItems.isEmpty()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 16.dp),
                    ) {
                        ChatInfoEmptySharedCard(
                            icon = Icons.Outlined.PhotoLibrary,
                            text = "No photos or videos shared yet",
                        )
                    }
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(3),
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(top = 14.dp, bottom = 32.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        items(
                            items = sharedMediaItems,
                            key = { item -> "full_media_${item.messageId}" },
                        ) { mediaItem ->
                            SharedMediaThumbnailTile(
                                item = mediaItem,
                                onOpenItem = onOpenMediaItem,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            }

            1 -> {
                val filteredLinks = remember(sharedLinkItems, filterQuery) {
                    val q = filterQuery.trim()
                    if (q.isBlank()) sharedLinkItems
                    else sharedLinkItems.filter {
                        it.url.contains(q, ignoreCase = true) ||
                            it.senderNickname.contains(q, ignoreCase = true)
                    }
                }
                if (filteredLinks.isEmpty()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 16.dp),
                    ) {
                        ChatInfoEmptySharedCard(
                            icon = Icons.Outlined.Link,
                            text = if (filterQuery.isBlank()) "No links shared yet" else "No matching links",
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(top = 12.dp, bottom = 32.dp),
                    ) {
                        item {
                            ChatInfoCard {
                                filteredLinks.forEachIndexed { index, linkItem ->
                                    SharedLinkRow(
                                        item = linkItem,
                                        onJumpToMessage = onJumpToMessage,
                                    )
                                    if (index < filteredLinks.lastIndex) {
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
            }

            2 -> {
                val filteredFiles = remember(sharedFileItems, filterQuery) {
                    val q = filterQuery.trim()
                    if (q.isBlank()) sharedFileItems
                    else sharedFileItems.filter {
                        it.envelope.fileName.contains(q, ignoreCase = true) ||
                            it.senderNickname.contains(q, ignoreCase = true)
                    }
                }
                if (filteredFiles.isEmpty()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 16.dp),
                    ) {
                        ChatInfoEmptySharedCard(
                            icon = Icons.Outlined.Description,
                            text = if (filterQuery.isBlank()) "No documents shared yet" else "No matching documents",
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(top = 12.dp, bottom = 32.dp),
                    ) {
                        item {
                            ChatInfoCard {
                                filteredFiles.forEachIndexed { index, fileItem ->
                                    SharedFileRow(
                                        item = fileItem,
                                        onJumpToMessage = onJumpToMessage,
                                    )
                                    if (index < filteredFiles.lastIndex) {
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
            }

            else -> {
                val filteredVoice = remember(sharedVoiceItems, filterQuery) {
                    val q = filterQuery.trim()
                    if (q.isBlank()) sharedVoiceItems
                    else sharedVoiceItems.filter {
                        it.senderNickname.contains(q, ignoreCase = true)
                    }
                }
                if (filteredVoice.isEmpty()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 16.dp),
                    ) {
                        ChatInfoEmptySharedCard(
                            icon = Icons.Outlined.Mic,
                            text = if (filterQuery.isBlank()) "No voice notes shared yet" else "No matching voice notes",
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(top = 14.dp, bottom = 32.dp),
                    ) {
                        item {
                            ChatInfoCard {
                                filteredVoice.forEachIndexed { index, voiceItem ->
                                    SharedVoiceRow(
                                        item = voiceItem,
                                        onJumpToMessage = onJumpToMessage,
                                    )
                                    if (index < filteredVoice.lastIndex) {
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
            }
        }
    }
}
