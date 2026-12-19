package com.example.inchat.ui.settings

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.inchat.data.model.BlockedUser
import com.example.inchat.data.model.User
import com.example.inchat.data.repository.ModerationRepository
import com.example.inchat.data.repository.UserRepository
import com.example.inchat.ui.components.InChatActionDialog
import com.example.inchat.ui.components.InChatExpressiveBackButton
import com.example.inchat.ui.components.InChatSnackbarHost
import com.example.inchat.ui.components.showInChatFeedback
import com.example.inchat.ui.profile.InChatProfileAvatar
import com.example.inchat.ui.profile.ProfilePhotoCache
import com.example.inchat.ui.profile.PublicProfileSheetHost
import com.example.inchat.ui.profile.PublicProfileTarget
import com.example.inchat.ui.theme.GoogleSansFlex
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun BlockedUsersScreen(
    uid: String,
    currentNickname: String = "",
    onBackClick: () -> Unit,
    onOpenPrivateChat: (User) -> Unit = {},
) {
    val moderationRepository = remember { ModerationRepository() }
    val userRepository = remember { UserRepository() }
    val coroutineScope = rememberCoroutineScope()

    val blockedUsers by moderationRepository
        .getBlockedUsersFlow(uid)
        .collectAsState(initial = emptyList())

    LaunchedEffect(blockedUsers) {
        val targetIds = blockedUsers.map { it.uid }.filter { it.isNotBlank() }
        if (targetIds.isNotEmpty()) {
            ProfilePhotoCache.prewarmCacheForIds(targetIds)
        }
    }

    var pendingUnblockUser by remember { mutableStateOf<BlockedUser?>(null) }
    var unblockingUserId by remember { mutableStateOf<String?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var profileSheetTarget by remember { mutableStateOf<PublicProfileTarget?>(null) }
    val snackbarHostState = remember { SnackbarHostState() }

    PublicProfileSheetHost(
        target = profileSheetTarget,
        currentUserId = uid,
        currentNickname = currentNickname,
        onStartChatClick = { resolvedUser ->
            profileSheetTarget = null
            onOpenPrivateChat(resolvedUser)
        },
        onDismiss = { profileSheetTarget = null },
    )

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { InChatSnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "Blocked users",
                        fontFamily = GoogleSansFlex,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                },
                navigationIcon = {
                    InChatExpressiveBackButton(onClick = onBackClick)
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    scrolledContainerColor = MaterialTheme.colorScheme.background,
                ),
            )
        },
    ) { innerPadding ->
        if (blockedUsers.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(horizontal = 24.dp),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Surface(
                        modifier = Modifier.size(64.dp),
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceVariant,
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Outlined.Block,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(28.dp),
                            )
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    Text(
                        text = "No blocked users",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "People you block won't be able to message or call you.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            ) {
                item {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(24.dp)),
                        shape = RoundedCornerShape(24.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        tonalElevation = 0.dp,
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            blockedUsers.forEachIndexed { index, blockedUser ->
                                BlockedUserRow(
                                    blockedUser = blockedUser,
                                    userRepository = userRepository,
                                    unblockingUserId = unblockingUserId,
                                    onRowClick = { profile, cleanUsername ->
                                        profileSheetTarget = if (profile != null) {
                                            PublicProfileTarget.ByUser(profile)
                                        } else {
                                            PublicProfileTarget.ByUserId(
                                                userId = blockedUser.uid,
                                                fallbackName = cleanUsername,
                                            )
                                        }
                                    },
                                    onUnblockClick = { pendingUnblockUser = blockedUser },
                                )

                                if (index < blockedUsers.lastIndex) {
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

    pendingUnblockUser?.let { target ->
        val resolvedName = userRepository.getCachedUser(target.uid)
            ?.username
            ?.trim()
            ?.removePrefix("@")
            ?.ifBlank { null }
            ?: target.username.trim().removePrefix("@").ifBlank { "user" }
        InChatActionDialog(
            title = "Unblock @$resolvedName?",
            description = "This will allow messages and calls from this person again.",
            titleIcon = Icons.Outlined.Block,
            confirmLabel = "Unblock",
            confirmIcon = Icons.Outlined.Block,
            confirmDestructive = false,
            onConfirm = {
                pendingUnblockUser = null
                unblockingUserId = target.uid
                coroutineScope.launch {
                    moderationRepository
                        .unblockUser(
                            currentUserId = uid,
                            userIdToUnblock = target.uid,
                        )
                        .onSuccess {
                            snackbarHostState.showInChatFeedback("Unblocked @$resolvedName")
                        }
                        .onFailure { error ->
                            errorMessage = error.message ?: "Could not unblock user."
                        }
                    unblockingUserId = null
                }
            },
            onDismiss = { pendingUnblockUser = null },
        )
    }

    errorMessage?.let { message ->
        InChatActionDialog(
            title = "Blocked users",
            description = message,
            confirmLabel = "OK",
            confirmIcon = Icons.Outlined.Info,
            confirmDestructive = false,
            showCancel = false,
            onConfirm = { errorMessage = null },
            onDismiss = { errorMessage = null },
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun BlockedUserRow(
    blockedUser: BlockedUser,
    userRepository: UserRepository,
    unblockingUserId: String?,
    onRowClick: (profile: User?, cleanUsername: String) -> Unit,
    onUnblockClick: () -> Unit,
) {
    val profile by remember(blockedUser.uid, userRepository) {
        userRepository.observeUser(blockedUser.uid)
    }.collectAsState(initial = userRepository.getCachedUser(blockedUser.uid))

    var diskCachedPhoto by remember(blockedUser.uid) {
        mutableStateOf(userRepository.getCachedPhotoForUser(blockedUser.uid))
    }
    LaunchedEffect(blockedUser.uid) {
        if (blockedUser.uid.isNotBlank() && diskCachedPhoto.isBlank()) {
            diskCachedPhoto = ProfilePhotoCache.getCachedPhotoStringAsync(blockedUser.uid).orEmpty()
        }
    }

    val cleanUsername = (profile?.username ?: blockedUser.username)
        .trim()
        .removePrefix("@")
    val displayName = profile?.displayName?.trim()
        ?.ifBlank { cleanUsername }
        ?.ifBlank { "InChat user" }
        ?: cleanUsername.ifBlank { "InChat user" }
    val secondaryLabel = if (cleanUsername.isNotBlank()) "@$cleanUsername" else "InChat user"
    val photoUrl = profile?.profilePhotoData?.ifBlank { profile?.profilePhotoUrl.orEmpty() }
        ?.ifBlank { diskCachedPhoto }
        ?: diskCachedPhoto

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onRowClick(profile, cleanUsername) }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        InChatProfileAvatar(
            profilePhotoUrl = photoUrl,
            modifier = Modifier.size(46.dp),
            iconSize = 24.dp,
            contentDescription = "$displayName profile picture",
        )

        Spacer(Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = displayName,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = secondaryLabel,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        Spacer(Modifier.width(8.dp))

        OutlinedButton(
            enabled = unblockingUserId == null,
            shapes = ButtonDefaults.shapes(),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
            onClick = onUnblockClick,
        ) {
            Text(
                text = if (unblockingUserId == blockedUser.uid) {
                    "Unblocking…"
                } else {
                    "Unblock"
                },
                fontSize = 13.sp,
            )
        }
    }
}
