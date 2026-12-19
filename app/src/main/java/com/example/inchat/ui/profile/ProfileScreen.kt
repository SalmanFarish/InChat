package com.example.inchat.ui.profile

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.CallMade
import androidx.compose.material.icons.automirrored.filled.CallMissed
import androidx.compose.material.icons.automirrored.filled.CallReceived
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.inchat.calls.CallHistoryStore
import com.example.inchat.calls.CallLogEntry
import com.example.inchat.calls.CallOutcome
import com.example.inchat.data.model.Message
import com.example.inchat.data.repository.ModerationRepository
import com.example.inchat.data.repository.UserRepository
import com.example.inchat.ui.auth.AuthViewModel
import com.example.inchat.ui.chat.ForwardMessageDialog
import com.example.inchat.ui.chat.ScheduleMessageBottomSheet
import com.example.inchat.ui.chat.ScheduledMessageEntry
import com.example.inchat.ui.chat.ScheduledMessagesListBottomSheet
import com.example.inchat.ui.chat.ScheduledMessagesStore
import com.example.inchat.ui.chat.encodeSharedProfileMessage
import com.example.inchat.ui.components.InChatSnackbarHost
import com.example.inchat.ui.components.M3ContentCopyIcon
import com.example.inchat.ui.components.showInChatFeedback
import com.example.inchat.ui.theme.GoogleSansFlex
import com.example.inchat.ui.theme.InChatMotion
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ProfileScreen(
    username: String,
    uid: String,
    authViewModel: AuthViewModel,
    onSettingsClick: () -> Unit,
    onProfilePhotoClick: () -> Unit,
    onEditProfileClick: () -> Unit,
    onCallHistoryClick: () -> Unit = {},
    onBlockedUsersClick: () -> Unit = {},
    onSavedMessagesClick: () -> Unit = {},
    onOpenScheduledChat: (ScheduledMessageEntry) -> Unit = {},
) {
    val context = LocalContext.current
    val clipboardManager = LocalClipboardManager.current
    val haptics = LocalHapticFeedback.current

    val currentUsername by authViewModel.username.collectAsState()
    val currentDisplayName by authViewModel.displayName.collectAsState()
    val currentBio by authViewModel.bio.collectAsState()

    val repository = remember { UserRepository() }
    val moderationRepository = remember { ModerationRepository() }
    val liveUser by remember(uid, repository) {
        if (uid.isBlank()) flowOf(null) else repository.observeUser(uid)
    }.collectAsState(initial = repository.getCachedUser(uid))

    var diskCachedPhoto by remember(uid) {
        mutableStateOf(repository.getCachedPhotoForUser(uid))
    }

    LaunchedEffect(uid) {
        if (uid.isNotBlank() && diskCachedPhoto.isBlank()) {
            diskCachedPhoto = ProfilePhotoCache.getCachedPhotoStringAsync(uid).orEmpty()
        }
    }

    val profilePhotoData = remember(liveUser, diskCachedPhoto) {
        liveUser?.let { user ->
            user.profilePhotoData.ifBlank { user.profilePhotoUrl }
        }?.ifBlank { diskCachedPhoto } ?: diskCachedPhoto
    }

    val callHistoryMap by CallHistoryStore.historyByChatKey.collectAsState()
    LaunchedEffect(uid) {
        if (uid.isNotBlank()) {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                CallHistoryStore.loadAllForOwner(context, uid)
            }
        }
    }
    val allCallLogs = remember(uid, callHistoryMap) {
        val prefix = "$uid:"
        callHistoryMap.entries
            .filter { it.key.startsWith(prefix) }
            .flatMap { it.value }
            .sortedByDescending { it.timestampMs }
    }
    val missedCallCount = remember(allCallLogs) {
        allCallLogs.count {
            !it.isOutgoing && (it.outcome == CallOutcome.MISSED || it.outcome == CallOutcome.NO_ANSWER)
        }
    }

    val blockedUsers by remember(uid) {
        moderationRepository.getBlockedUsersFlow(uid)
    }.collectAsState(initial = emptyList())

    val allScheduled by ScheduledMessagesStore.items.collectAsState()
    val myScheduled = remember(uid, allScheduled) {
        allScheduled.filter { it.ownerUid == uid }
    }
    val scheduledTimeFormatter = remember {
        SimpleDateFormat("EEE, MMM d · h:mm a", Locale.getDefault())
    }

    val effectiveUsername = remember(liveUser, currentUsername, username) {
        (liveUser?.username ?: currentUsername)
            .trim()
            .removePrefix("@")
            .ifBlank { username.trim().removePrefix("@") }
    }
    val displayName = remember(liveUser, currentDisplayName, effectiveUsername) {
        (liveUser?.displayName ?: currentDisplayName)
            .trim()
            .ifBlank { effectiveUsername }
    }
    val bio = remember(liveUser, currentBio) {
        (liveUser?.bio ?: currentBio).trim()
    }
    val isDiscoverable = liveUser?.discoverableByUsername ?: true
    var showForwardProfileDialog by remember { mutableStateOf(false) }
    var showPhotoViewer by remember { mutableStateOf(false) }
    var showScheduledSheet by remember { mutableStateOf(false) }
    var reschedulingEntry by remember { mutableStateOf<ScheduledMessageEntry?>(null) }
    val backdropBlur by animateDpAsState(
        targetValue = if (showPhotoViewer) 22.dp else 0.dp,
        animationSpec = InChatMotion.effects(200),
        label = "profile_photo_backdrop_blur",
    )
    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()

    fun copyValue(label: String, value: String) {
        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        clipboardManager.setText(AnnotatedString(value))
        coroutineScope.launch {
            snackbarHostState.showInChatFeedback("$label copied")
        }
    }

    Scaffold(
        modifier = if (backdropBlur > 0.dp) Modifier.blur(backdropBlur) else Modifier,
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = {
            InChatSnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier.padding(bottom = 84.dp),
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(top = 14.dp, bottom = 104.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Profile",
                    modifier = Modifier.weight(1f),
                    fontFamily = GoogleSansFlex,
                    fontWeight = FontWeight.Bold,
                    fontSize = 28.sp,
                    lineHeight = 34.sp,
                    letterSpacing = (-0.5).sp,
                    color = MaterialTheme.colorScheme.onBackground
                )

                FilledTonalIconButton(
                    onClick = onSettingsClick,
                    shapes = IconButtonDefaults.shapes(),
                    modifier = Modifier.size(44.dp),
                    colors = IconButtonDefaults.filledTonalIconButtonColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                    ),
                ) {
                    Icon(
                        imageVector = Icons.Default.Settings,
                        contentDescription = "Settings",
                    )
                }
            }

            Spacer(Modifier.height(20.dp))

            // Hero identity card (M3 Expressive 28dp outer radius, side-by-side layout)
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(28.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                tonalElevation = 0.dp,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 18.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier.size(90.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .border(
                                        width = 2.dp,
                                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.72f),
                                        shape = CircleShape
                                    )
                                    .padding(4.dp)
                            ) {
                                InChatProfileAvatar(
                                    profilePhotoUrl = profilePhotoData,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f))
                                        .clickable {
                                            if (profilePhotoData.isNotBlank()) {
                                                showPhotoViewer = true
                                            } else {
                                                onProfilePhotoClick()
                                            }
                                        },
                                    iconSize = 40.dp,
                                    contentDescription = if (profilePhotoData.isNotBlank()) "View profile picture" else "Add profile picture"
                                )
                            }

                            FilledTonalIconButton(
                                onClick = onProfilePhotoClick,
                                shapes = IconButtonDefaults.shapes(),
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .size(32.dp),
                                colors = IconButtonDefaults.filledTonalIconButtonColors(
                                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                ),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.PhotoCamera,
                                    contentDescription = if (profilePhotoData.isBlank()) "Add profile photo" else "Change photo",
                                    modifier = Modifier.size(15.dp),
                                )
                            }
                        }

                        Spacer(Modifier.width(16.dp))

                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Text(
                                text = displayName,
                                style = MaterialTheme.typography.headlineSmall.copy(
                                    fontFamily = GoogleSansFlex,
                                    fontSize = 22.sp,
                                    lineHeight = 27.sp,
                                    fontWeight = FontWeight.SemiBold,
                                ),
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )

                            Spacer(Modifier.height(6.dp))

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Surface(
                                    onClick = { copyValue("Username", "@$effectiveUsername") },
                                    color = MaterialTheme.colorScheme.secondaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                    shape = RoundedCornerShape(50),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                                    ) {
                                        Text(
                                            text = "@$effectiveUsername",
                                            style = MaterialTheme.typography.labelLarge.copy(
                                                fontFamily = GoogleSansFlex,
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.SemiBold,
                                            ),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Icon(
                                            imageVector = M3ContentCopyIcon,
                                            contentDescription = "Copy username",
                                            modifier = Modifier.size(12.dp),
                                            tint = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.78f),
                                        )
                                    }
                                }

                                if (!isDiscoverable) {
                                    Surface(
                                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                        shape = RoundedCornerShape(50),
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Outlined.VisibilityOff,
                                                contentDescription = "Hidden from search",
                                                modifier = Modifier.size(12.dp),
                                            )
                                            Text(
                                                text = "Hidden",
                                                style = MaterialTheme.typography.labelSmall.copy(
                                                    fontFamily = GoogleSansFlex,
                                                    fontWeight = FontWeight.Medium,
                                                ),
                                                maxLines = 1,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(12.dp))

                    if (bio.isNotBlank()) {
                        Text(
                            text = bio,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable(onClick = onEditProfileClick)
                                .padding(horizontal = 4.dp, vertical = 4.dp),
                            style = MaterialTheme.typography.bodyMedium.copy(
                                lineHeight = 20.sp,
                            ),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        FilledTonalButton(
                            onClick = onEditProfileClick,
                            shapes = ButtonDefaults.shapes(),
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                                contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            ),
                        ) {
                            Text(
                                text = "Add a short bio",
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontFamily = GoogleSansFlex,
                                ),
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(16.dp))

            // Expressive action pair (shape-morphing primary + tonal secondary)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Button(
                    onClick = onEditProfileClick,
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier
                        .weight(1f)
                        .height(52.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.Edit,
                        contentDescription = null,
                        modifier = Modifier.size(17.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "Edit profile",
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontFamily = GoogleSansFlex,
                            fontWeight = FontWeight.SemiBold,
                        ),
                    )
                }

                FilledTonalButton(
                    onClick = { showForwardProfileDialog = true },
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier
                        .weight(1f)
                        .height(52.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.Share,
                        contentDescription = null,
                        modifier = Modifier.size(17.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "Share",
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontFamily = GoogleSansFlex,
                            fontWeight = FontWeight.SemiBold,
                        ),
                    )
                }
            }

            Spacer(Modifier.height(24.dp))

            ProfileSectionLabel("Activity & privacy")

            val callHistorySubtitle = when {
                allCallLogs.isEmpty() -> "No recent calls"
                missedCallCount > 0 -> "${allCallLogs.size} recent · $missedCallCount missed"
                else -> "${allCallLogs.size} recent"
            }
            val blockedSubtitle = when {
                blockedUsers.isEmpty() -> "No blocked users"
                blockedUsers.size == 1 -> "1 blocked account"
                else -> "${blockedUsers.size} blocked accounts"
            }

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                ProfileShortcutRow(
                    icon = Icons.Outlined.BookmarkBorder,
                    iconTint = MaterialTheme.colorScheme.primary,
                    title = "Saved Messages",
                    subtitle = "Notes, links & forwarded messages",
                    shape = profileSegmentedShape(index = 0, count = 4),
                    onClick = onSavedMessagesClick,
                )

                val scheduledSubtitle = when {
                    myScheduled.isEmpty() -> "No scheduled messages"
                    myScheduled.size == 1 -> "1 pending · ${scheduledTimeFormatter.format(Date(myScheduled.first().scheduledAtMs))}"
                    else -> "${myScheduled.size} pending · Next ${scheduledTimeFormatter.format(Date(myScheduled.first().scheduledAtMs))}"
                }

                ProfileShortcutRow(
                    icon = Icons.Outlined.Schedule,
                    iconTint = MaterialTheme.colorScheme.primary,
                    title = "Scheduled Messages",
                    subtitle = scheduledSubtitle,
                    shape = profileSegmentedShape(index = 1, count = 4),
                    onClick = { showScheduledSheet = true },
                )

                ProfileShortcutRow(
                    icon = Icons.Outlined.Call,
                    iconTint = if (missedCallCount > 0) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.primary
                    },
                    title = "Call history",
                    subtitle = callHistorySubtitle,
                    subtitleColor = if (missedCallCount > 0) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    shape = profileSegmentedShape(index = 2, count = 4),
                    onClick = onCallHistoryClick,
                )

                ProfileShortcutRow(
                    icon = Icons.Outlined.Block,
                    iconTint = MaterialTheme.colorScheme.onSurfaceVariant,
                    title = "Blocked users",
                    subtitle = blockedSubtitle,
                    shape = profileSegmentedShape(index = 3, count = 4),
                    onClick = onBlockedUsersClick,
                )
            }
        }
    }

    if (showPhotoViewer && profilePhotoData.isNotBlank()) {
        ProfilePhotoViewerDialog(
            profilePhotoUrl = profilePhotoData,
            displayName = displayName,
            onEditPhoto = {
                showPhotoViewer = false
                onProfilePhotoClick()
            },
            onDismiss = { showPhotoViewer = false },
        )
    }

    if (showScheduledSheet) {
        ScheduledMessagesListBottomSheet(
            entries = myScheduled,
            onDismiss = { showScheduledSheet = false },
            onCancelEntry = { id ->
                ScheduledMessagesStore.cancel(context, id)
                coroutineScope.launch {
                    snackbarHostState.showInChatFeedback("Scheduled message cancelled")
                }
            },
            showRecipient = true,
            onReschedule = { entry -> reschedulingEntry = entry },
            onOpenEntry = { entry ->
                showScheduledSheet = false
                onOpenScheduledChat(entry)
            },
        )
    }

    reschedulingEntry?.let { target ->
        ScheduleMessageBottomSheet(
            messagePreview = target.text,
            initialTimeMs = target.scheduledAtMs,
            onDismiss = { reschedulingEntry = null },
            onSchedule = { _, newTimeMs ->
                ScheduledMessagesStore.reschedule(context, target.id, newTimeMs)
                reschedulingEntry = null
                coroutineScope.launch {
                    snackbarHostState.showInChatFeedback(
                        "Rescheduled for ${scheduledTimeFormatter.format(Date(newTimeMs))}"
                    )
                }
            },
        )
    }

    if (showForwardProfileDialog) {
        val profileMessage = remember(uid, effectiveUsername, displayName) {
            Message(
                id = "profile_share_$uid",
                senderId = uid,
                senderNickname = effectiveUsername,
                text = encodeSharedProfileMessage(
                    uid = uid,
                    username = effectiveUsername,
                    displayName = displayName,
                ),
                timestamp = System.currentTimeMillis(),
            )
        }
        ForwardMessageDialog(
            message = profileMessage,
            currentUserId = uid,
            currentNickname = effectiveUsername,
            excludedChatId = "",
            onDismiss = { showForwardProfileDialog = false },
            onForwarded = { targetName ->
                showForwardProfileDialog = false
                coroutineScope.launch {
                    snackbarHostState.showInChatFeedback("Shared to $targetName")
                }
            },
            onError = { err ->
                coroutineScope.launch {
                    snackbarHostState.showInChatFeedback(err)
                }
            },
        )
    }
}

private fun profileSegmentedShape(index: Int, count: Int): RoundedCornerShape {
    val outer = 24.dp
    val inner = 6.dp
    return when {
        count <= 1 -> RoundedCornerShape(outer)
        index == 0 -> RoundedCornerShape(
            topStart = outer,
            topEnd = outer,
            bottomStart = inner,
            bottomEnd = inner,
        )
        index == count - 1 -> RoundedCornerShape(
            topStart = inner,
            topEnd = inner,
            bottomStart = outer,
            bottomEnd = outer,
        )
        else -> RoundedCornerShape(inner)
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ProfileShortcutRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    iconTint: androidx.compose.ui.graphics.Color,
    title: String,
    subtitle: String,
    subtitleColor: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.onSurfaceVariant,
    shape: RoundedCornerShape = RoundedCornerShape(4.dp),
    onClick: () -> Unit,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .clickable(onClick = onClick),
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                modifier = Modifier.size(40.dp),
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = iconTint,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }

            Spacer(Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontFamily = GoogleSansFlex,
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontFamily = GoogleSansFlex,
                        fontSize = 12.sp,
                    ),
                    color = subtitleColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Icon(
                imageVector = Icons.Outlined.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun ProfileCallHistoryRow(
    entry: CallLogEntry,
    repository: UserRepository,
    onCallBack: (resolvedName: String, resolvedPhoto: String) -> Unit,
    onCardClick: ((resolvedName: String, resolvedPhoto: String) -> Unit)? = null,
) {
    val livePeer by remember(entry.peerUid, repository) {
        if (entry.peerUid.isBlank()) flowOf(null) else repository.observeUser(entry.peerUid)
    }.collectAsState(initial = repository.getCachedUser(entry.peerUid))

    var diskCachedPhoto by remember(entry.peerUid) {
        mutableStateOf(repository.getCachedPhotoForUser(entry.peerUid))
    }
    LaunchedEffect(entry.peerUid) {
        if (entry.peerUid.isNotBlank() && diskCachedPhoto.isBlank()) {
            diskCachedPhoto = ProfilePhotoCache.getCachedPhotoStringAsync(entry.peerUid).orEmpty()
        }
    }

    val resolvedName = remember(livePeer, entry.peerName) {
        livePeer?.let { user ->
            user.displayName.trim().ifBlank { user.username.trim().removePrefix("@") }
        }?.ifBlank {
            entry.peerName.trim().ifBlank { "InChat user" }
        } ?: entry.peerName.trim().ifBlank { "InChat user" }
    }
    val resolvedPhoto = remember(livePeer, entry.peerPhotoUrl, diskCachedPhoto) {
        livePeer?.let { user ->
            user.profilePhotoData.ifBlank { user.profilePhotoUrl }
        }?.ifBlank {
            entry.peerPhotoUrl.ifBlank { diskCachedPhoto }
        } ?: entry.peerPhotoUrl.ifBlank { diskCachedPhoto }
    }

    val isMissed = !entry.isOutgoing &&
        (entry.outcome == CallOutcome.MISSED || entry.outcome == CallOutcome.NO_ANSWER)
    val icon = when {
        isMissed -> Icons.AutoMirrored.Filled.CallMissed
        entry.isOutgoing -> Icons.AutoMirrored.Filled.CallMade
        else -> Icons.AutoMirrored.Filled.CallReceived
    }
    val iconTint = if (isMissed) {
        MaterialTheme.colorScheme.error
    } else {
        MaterialTheme.colorScheme.primary
    }
    val statusLabel = when {
        isMissed -> "Missed"
        entry.outcome == CallOutcome.DECLINED -> "Declined"
        entry.outcome == CallOutcome.NO_ANSWER -> "No answer"
        entry.outcome == CallOutcome.CANCELLED -> "Cancelled"
        entry.isOutgoing -> "Outgoing"
        else -> "Incoming"
    }
    val durationLabel = if (entry.outcome == CallOutcome.COMPLETED && entry.durationSeconds > 0L) {
        val m = entry.durationSeconds / 60L
        val s = entry.durationSeconds % 60L
        String.format(Locale.US, "%d:%02d", m, s)
    } else {
        null
    }
    val dateLabel = remember(entry.timestampMs) {
        val timeText = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(entry.timestampMs))
        val targetCal = Calendar.getInstance().apply { timeInMillis = entry.timestampMs }
        val todayCal = Calendar.getInstance()
        val yesterdayCal = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -1) }
        when {
            targetCal.get(Calendar.YEAR) == todayCal.get(Calendar.YEAR) &&
                targetCal.get(Calendar.DAY_OF_YEAR) == todayCal.get(Calendar.DAY_OF_YEAR) -> "Today · $timeText"
            targetCal.get(Calendar.YEAR) == yesterdayCal.get(Calendar.YEAR) &&
                targetCal.get(Calendar.DAY_OF_YEAR) == yesterdayCal.get(Calendar.DAY_OF_YEAR) -> "Yesterday · $timeText"
            else -> SimpleDateFormat("dd/MM · HH:mm", Locale.getDefault()).format(Date(entry.timestampMs))
        }
    }
    val subtitle = listOfNotNull(statusLabel, durationLabel, dateLabel).joinToString(" · ")

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .then(
                if (onCardClick != null) {
                    Modifier.clickable { onCardClick(resolvedName, resolvedPhoto) }
                } else {
                    Modifier
                }
            ),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 10.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            InChatProfileAvatar(
                profilePhotoUrl = resolvedPhoto,
                modifier = Modifier.size(40.dp),
                iconSize = 20.dp,
                contentDescription = resolvedName,
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = resolvedName.ifBlank { "InChat user" },
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = statusLabel,
                        tint = iconTint,
                        modifier = Modifier.size(13.dp),
                    )
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isMissed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            FilledTonalIconButton(
                onClick = { onCallBack(resolvedName, resolvedPhoto) },
                shapes = IconButtonDefaults.shapes(),
                modifier = Modifier.size(38.dp),
                colors = IconButtonDefaults.filledTonalIconButtonColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    contentColor = MaterialTheme.colorScheme.primary,
                ),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Call,
                    contentDescription = "Call back",
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

@Composable
private fun ProfileSectionLabel(
    text: String
) {
    Text(
        text = text,
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 4.dp, bottom = 8.dp),
        style = MaterialTheme.typography.labelLarge.copy(
            fontFamily = GoogleSansFlex,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
        ),
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}
