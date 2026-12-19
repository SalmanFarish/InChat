package com.example.inchat.ui.chat

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.border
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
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
import com.example.inchat.ui.theme.InChatMotion
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.inchat.crypto.EncryptedMediaEnvelope
import com.example.inchat.data.repository.SavedMessagesRepository
import com.example.inchat.ui.components.InChatExpressiveBackButton
import com.example.inchat.ui.components.InChatSnackbarHost
import com.example.inchat.ui.components.showInChatFeedback
import com.example.inchat.ui.theme.GoogleSansFlex
import kotlinx.coroutines.launch
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SavedMessagesInfoScreen(
    currentUserId: String,
    onBackClick: () -> Unit,
    onSearchClick: () -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val savedChatId = remember(currentUserId) { SavedMessagesRepository.savedChatId(currentUserId) }

    val messages by remember(currentUserId) {
        SavedMessagesRepository.observeMessages(currentUserId)
    }.collectAsState(initial = emptyList())

    LaunchedEffect(currentUserId, savedChatId) {
        StarredMessagesStore.loadForChat(context, currentUserId, savedChatId)
    }

    val starredByChatKey by StarredMessagesStore.starredByChatKey.collectAsState()
    val starredEntries =
        starredByChatKey[StarredMessagesStore.chatKey(currentUserId, savedChatId)].orEmpty()

    val sharedMediaItems = remember(messages) { extractSharedMediaItems(messages) }
    val sharedLinkItems = remember(messages) { extractSharedLinkItems(messages) }
    val sharedMediaRows = remember(sharedMediaItems) { sharedMediaItems.chunked(3) }

    var selectedSharedTab by remember { mutableIntStateOf(0) }
    var mediaViewerItem by remember { mutableStateOf<Pair<EncryptedMediaEnvelope, File>?>(null) }
    var showStarredDialog by remember { mutableStateOf(false) }
    var showClearConfirmation by remember { mutableStateOf(false) }

    val snackbarHostState = remember { SnackbarHostState() }

    fun showActionSnackbar(message: String) {
        scope.launch {
            snackbarHostState.showInChatFeedback(message)
        }
    }

    if (showStarredDialog) {
        StarredMessagesDialog(
            entries = starredEntries,
            currentUserId = currentUserId,
            fallbackOtherName = "Saved Messages",
            onUnstar = { messageId ->
                StarredMessagesStore.removeStar(context, currentUserId, savedChatId, messageId)
            },
            onDismiss = { showStarredDialog = false },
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
                        showActionSnackbar("Saved Messages cleared")
                    }.onFailure { err ->
                        showActionSnackbar(err.localizedMessage ?: "Could not clear Saved Messages.")
                    }
                }
            },
            onDismiss = { showClearConfirmation = false },
        )
    }

    mediaViewerItem?.let { (envelope, file) ->
        SharedMediaViewerDialog(
            envelope = envelope,
            file = file,
            onDismiss = { mediaViewerItem = null },
        )
    }

    Scaffold(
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
                SavedMessagesInfoHeaderCard(totalCount = messages.size)
            }

            item {
                ChatInfoCard {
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

                    if (messages.isNotEmpty()) {
                        HorizontalDivider(
                            modifier = Modifier.padding(horizontal = 16.dp),
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                        )

                        ChatInfoActionRow(
                            icon = Icons.Outlined.Search,
                            title = "Search messages",
                            subtitle = "Find notes, links, and captions",
                            onClick = onSearchClick,
                        )

                        HorizontalDivider(
                            modifier = Modifier.padding(horizontal = 16.dp),
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                        )

                        ChatInfoActionRow(
                            icon = Icons.Outlined.DeleteSweep,
                            title = "Clear all",
                            subtitle = "Remove all ${messages.size} saved items",
                            destructive = true,
                            onClick = { showClearConfirmation = true },
                        )
                    }
                }
            }

            item {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ChatInfoSectionLabel("Media & links")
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
                    label = "savedMessagesSharedTabContent",
                ) { activeTab ->
                    if (activeTab == 0) {
                        if (sharedMediaRows.isEmpty()) {
                            ChatInfoEmptySharedCard(
                                icon = Icons.Outlined.PhotoLibrary,
                                text = "No photos or videos saved yet",
                            )
                        } else {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                sharedMediaRows.forEach { rowItems ->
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
                        }
                    } else {
                        if (sharedLinkItems.isEmpty()) {
                            ChatInfoEmptySharedCard(
                                icon = Icons.Outlined.Link,
                                text = "No links saved yet",
                            )
                        } else {
                            ChatInfoCard {
                                sharedLinkItems.forEachIndexed { index, linkItem ->
                                    SharedLinkRow(item = linkItem)
                                    if (index < sharedLinkItems.lastIndex) {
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

@Composable
private fun SavedMessagesInfoHeaderCard(
    totalCount: Int,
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
                modifier = Modifier
                    .size(64.dp)
                    .border(
                        width = 2.dp,
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.72f),
                        shape = CircleShape,
                    )
                    .padding(4.dp),
                contentAlignment = Alignment.Center,
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.fillMaxSize(),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Outlined.BookmarkBorder,
                            contentDescription = null,
                            modifier = Modifier.size(28.dp),
                        )
                    }
                }
            }

            Spacer(Modifier.width(16.dp))

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    text = "Saved Messages",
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
                    text = if (totalCount == 0) "Empty" else "$totalCount saved",
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontFamily = GoogleSansFlex,
                        fontSize = 13.sp,
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
