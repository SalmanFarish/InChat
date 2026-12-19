package com.example.inchat.ui.profile

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.inchat.calls.InChatCallCoordinator
import com.example.inchat.data.model.Message
import com.example.inchat.data.model.Presence
import com.example.inchat.data.model.User
import com.example.inchat.data.repository.FirebaseServerClock
import com.example.inchat.data.repository.UserRepository
import com.example.inchat.ui.chat.ForwardMessageDialog
import com.example.inchat.ui.chat.encodeSharedProfileMessage
import com.example.inchat.ui.chat.formatLastSeen
import com.example.inchat.ui.components.InChatExpressiveBackButton
import com.example.inchat.ui.components.InChatLoadingIndicator
import com.example.inchat.ui.components.M3ContentCopyIcon
import com.example.inchat.ui.theme.GoogleSansFlex
import com.example.inchat.ui.theme.InChatMotion
import kotlinx.coroutines.delay

sealed interface PublicProfileTarget {
    data class ByUser(val user: User) : PublicProfileTarget
    data class ByUserId(val userId: String, val fallbackName: String = "") : PublicProfileTarget
    data class ByUsername(val username: String) : PublicProfileTarget
}

@Composable
fun PublicProfileSheetHost(
    target: PublicProfileTarget?,
    currentUserId: String,
    currentNickname: String,
    onStartChatClick: (User) -> Unit,
    onDismiss: () -> Unit,
) {
    val activeTarget = target ?: return
    val context = LocalContext.current
    val viewModel: PublicProfileViewModel = viewModel(key = "public_profile_sheet")
    val userRepository = remember { UserRepository() }
    var pendingCallUser by remember(activeTarget) { mutableStateOf<User?>(null) }
    var sharingUser by remember(activeTarget) { mutableStateOf<User?>(null) }

    DisposableEffect(activeTarget) {
        onDispose {
            viewModel.reset()
        }
    }

    fun launchVoiceCall(callee: User) {
        InChatCallCoordinator.startOutgoingCall(
            context = context,
            callerUid = currentUserId,
            callerName = currentNickname,
            callerPhotoUrl = userRepository.getCachedPhotoForUser(currentUserId),
            calleeUid = callee.uid,
            calleeName = callee.displayName.trim().ifBlank { callee.username },
            calleePhotoUrl = callee.profilePhotoData.ifBlank { callee.profilePhotoUrl },
        )
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            pendingCallUser?.let(::launchVoiceCall)
        }
        pendingCallUser = null
        onDismiss()
    }

    val initialUser = remember(activeTarget) {
        when (activeTarget) {
            is PublicProfileTarget.ByUser -> activeTarget.user
            is PublicProfileTarget.ByUserId -> User(
                uid = activeTarget.userId,
                username = activeTarget.fallbackName,
                displayName = activeTarget.fallbackName,
            )
            is PublicProfileTarget.ByUsername -> User(
                username = activeTarget.username.trim().removePrefix("@"),
            )
        }
    }

    PublicProfileBottomSheet(
        user = initialUser,
        viewModel = viewModel,
        currentUserId = currentUserId,
        onStartChatClick = onStartChatClick,
        onCallClick = { resolvedUser ->
            val hasMic = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO,
            ) == PackageManager.PERMISSION_GRANTED
            if (hasMic) {
                onDismiss()
                launchVoiceCall(resolvedUser)
            } else {
                pendingCallUser = resolvedUser
                micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            }
        },
        onShareClick = { resolvedUser ->
            sharingUser = resolvedUser
        },
        onDismiss = onDismiss,
    )

    sharingUser?.let { targetUser ->
        val shareUsername = targetUser.username.trim().removePrefix("@")
        val shareDisplayName = targetUser.displayName.trim().ifBlank { shareUsername }
        val profileMessage = remember(targetUser.uid, shareUsername, shareDisplayName, currentUserId, currentNickname) {
            Message(
                id = "profile_share_${targetUser.uid.ifBlank { shareUsername }}",
                senderId = currentUserId,
                senderNickname = currentNickname.ifBlank { shareUsername },
                text = encodeSharedProfileMessage(
                    uid = targetUser.uid,
                    username = shareUsername,
                    displayName = shareDisplayName,
                ),
                timestamp = System.currentTimeMillis(),
            )
        }
        ForwardMessageDialog(
            message = profileMessage,
            currentUserId = currentUserId,
            currentNickname = currentNickname,
            excludedChatId = "",
            onDismiss = { sharingUser = null },
            onForwarded = { targetName ->
                sharingUser = null
                onDismiss()
                android.widget.Toast.makeText(
                    context,
                    "Shared to $targetName",
                    android.widget.Toast.LENGTH_SHORT,
                ).show()
            },
            onError = {},
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun PublicProfileBottomSheet(
    user: User,
    viewModel: PublicProfileViewModel,
    currentUserId: String = "",
    onStartChatClick: (User) -> Unit,
    onCallClick: (User) -> Unit,
    onShareClick: ((User) -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val uiState by viewModel.uiState.collectAsState()
    val presence by viewModel.presence.collectAsState()
    val canCall by viewModel.canCall.collectAsState()

    LaunchedEffect(user.uid, user.username) {
        viewModel.loadProfile(
            username = user.username,
            userId = user.uid,
        )
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurface,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    ) {
        val loadedUser = (uiState as? PublicProfileUiState.Success)?.user
        val matchesTarget = loadedUser != null && (
            (user.uid.isNotBlank() && loadedUser.uid == user.uid) ||
                (user.username.isNotBlank() && loadedUser.username.equals(user.username.removePrefix("@"), ignoreCase = true))
            )
        val resolvedUser = if (matchesTarget) loadedUser!! else user
        val effectivePresence = if (matchesTarget) presence else Presence()
        val effectiveCanCall = if (matchesTarget) canCall else null
        val photoUrl = resolvedUser.profilePhotoData.ifBlank { resolvedUser.profilePhotoUrl }
        var showPhotoViewer by remember(photoUrl) { mutableStateOf(false) }
        val displayName = resolvedUser.displayName.trim().ifBlank {
            resolvedUser.username.ifBlank { "InChat User" }
        }
        val bio = resolvedUser.bio.trim()
        val isSelf = currentUserId.isNotBlank() && resolvedUser.uid == currentUserId
        val isResolvingWithoutUid = resolvedUser.uid.isBlank() && uiState is PublicProfileUiState.Loading
        val isNotFound = resolvedUser.uid.isBlank() &&
            (uiState is PublicProfileUiState.NotFound || uiState is PublicProfileUiState.Error)
        val clipboardManager = LocalClipboardManager.current
        val haptics = LocalHapticFeedback.current
        var handleCopied by remember(resolvedUser.username) { mutableStateOf(false) }
        LaunchedEffect(handleCopied) {
            if (handleCopied) {
                delay(1500L)
                handleCopied = false
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .animateContentSize(animationSpec = InChatMotion.sheetContentSpring())
                .navigationBarsPadding()
                .padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 26.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier.size(80.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .border(
                                width = 2.dp,
                                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.72f),
                                shape = CircleShape,
                            )
                            .padding(3.dp),
                    ) {
                        InChatProfileAvatar(
                            profilePhotoUrl = photoUrl,
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(CircleShape)
                                .then(
                                    if (photoUrl.isNotBlank()) {
                                        Modifier.clickable { showPhotoViewer = true }
                                    } else {
                                        Modifier
                                    }
                                ),
                            iconSize = 36.dp,
                            contentDescription = "Profile picture",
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
                        fontFamily = GoogleSansFlex,
                        fontSize = 21.sp,
                        lineHeight = 26.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        color = MaterialTheme.colorScheme.onSurface,
                    )

                    Spacer(Modifier.height(4.dp))

                    Surface(
                        shape = RoundedCornerShape(50),
                        color = MaterialTheme.colorScheme.surfaceContainerHighest,
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .clickable(enabled = resolvedUser.username.isNotBlank()) {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                clipboardManager.setText(AnnotatedString("@${resolvedUser.username}"))
                                handleCopied = true
                            },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Text(
                                text = if (handleCopied) "Copied @${resolvedUser.username}" else "@${resolvedUser.username}",
                                fontFamily = GoogleSansFlex,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Medium,
                                color = if (handleCopied) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (!handleCopied && resolvedUser.username.isNotBlank()) {
                                Icon(
                                    imageVector = M3ContentCopyIcon,
                                    contentDescription = "Copy username",
                                    modifier = Modifier.size(12.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f),
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(6.dp))

                    Surface(
                        shape = RoundedCornerShape(50),
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    ) {
                        Box(modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)) {
                            PresenceText(presence = effectivePresence, compact = true)
                        }
                    }
                }
            }

            AnimatedVisibility(
                visible = bio.isNotBlank(),
                enter = fadeIn(animationSpec = InChatMotion.effects(160)) +
                    expandVertically(animationSpec = InChatMotion.sheetContentSpring()),
                exit = fadeOut(animationSpec = InChatMotion.effects(120)) +
                    shrinkVertically(animationSpec = InChatMotion.sheetContentSpring()),
            ) {
                Column {
                    Spacer(Modifier.height(14.dp))
                    Text(
                        text = bio,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 2.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Spacer(Modifier.height(20.dp))

            val sheetFooterState = when {
                isResolvingWithoutUid -> 0
                isNotFound -> 1
                !isSelf && resolvedUser.uid.isNotBlank() -> 2
                isSelf && resolvedUser.uid.isNotBlank() && onShareClick != null -> 3
                else -> 4
            }

            AnimatedContent(
                targetState = sheetFooterState,
                transitionSpec = {
                    (fadeIn(animationSpec = InChatMotion.effects(160)) +
                        scaleIn(initialScale = 0.96f, animationSpec = InChatMotion.sheetContentSpring()))
                        .togetherWith(
                            fadeOut(animationSpec = InChatMotion.effects(120)) +
                                scaleOut(targetScale = 0.96f, animationSpec = InChatMotion.effects(120))
                        )
                },
                label = "publicProfileSheetActions",
            ) { footerState ->
                when (footerState) {
                    0 -> {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            InChatLoadingIndicator(size = 28.dp)
                        }
                    }
                    1 -> {
                        Text(
                            text = (uiState as? PublicProfileUiState.Error)?.message
                                ?: "No InChat user found for @${resolvedUser.username}",
                            modifier = Modifier.fillMaxWidth(),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                    }
                    2 -> {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Button(
                                onClick = { onStartChatClick(resolvedUser) },
                                shapes = ButtonDefaults.shapes(),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(50.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.ChatBubbleOutline,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = "Message",
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Medium,
                                )
                            }

                            if (effectiveCanCall == true) {
                                FilledTonalButton(
                                    onClick = { onCallClick(resolvedUser) },
                                    shapes = ButtonDefaults.shapes(),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(50.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Call,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = "Call",
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.Medium,
                                    )
                                }
                            }

                            if (onShareClick != null) {
                                FilledTonalIconButton(
                                    onClick = { onShareClick(resolvedUser) },
                                    shapes = IconButtonDefaults.shapes(),
                                    modifier = Modifier.size(50.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Share,
                                        contentDescription = "Share profile",
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                            }
                        }
                    }
                    3 -> {
                        FilledTonalButton(
                            onClick = { onShareClick?.invoke(resolvedUser) },
                            shapes = ButtonDefaults.shapes(),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Share,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "Share profile",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                    }
                }
            }
        }

        if (showPhotoViewer && photoUrl.isNotBlank()) {
            ProfilePhotoViewerDialog(
                profilePhotoUrl = photoUrl,
                displayName = displayName,
                onDismiss = { showPhotoViewer = false },
            )
        }
    }
}

@OptIn(
    ExperimentalMaterial3Api::class
)
@Composable
fun PublicProfileScreen(
    username: String,
    userId: String = "",
    viewModel: PublicProfileViewModel,
    onStartChatClick: (User) -> Unit,
    onBackClick: () -> Unit
) {

    val uiState by
    viewModel
        .uiState
        .collectAsState()

    val presence by
    viewModel
        .presence
        .collectAsState()

    LaunchedEffect(
        username,
        userId
    ) {

        viewModel.loadProfile(
            username = username,
            userId = userId
        )
    }

    Scaffold(

        containerColor =
            MaterialTheme
                .colorScheme
                .background,

        topBar = {

            TopAppBar(

                title = {

                    Text(

                        text = "Profile",
                        fontFamily = GoogleSansFlex,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                },

                navigationIcon = {

                    InChatExpressiveBackButton(
                        onClick = onBackClick,
                    )
                },

                colors =
                    TopAppBarDefaults
                        .topAppBarColors(

                            containerColor =
                                MaterialTheme
                                    .colorScheme
                                    .background,

                            scrolledContainerColor =
                                MaterialTheme
                                    .colorScheme
                                    .background,

                            titleContentColor =
                                MaterialTheme
                                    .colorScheme
                                    .onBackground,

                            navigationIconContentColor =
                                MaterialTheme
                                    .colorScheme
                                    .onBackground
                        )
            )
        }

    ) { innerPadding ->

        Box(

            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(
                        innerPadding
                    )
                    .padding(
                        start =
                            20.dp,

                        top =
                            12.dp,

                        end =
                            20.dp,

                        bottom =
                            20.dp
                    ),

            contentAlignment =
                Alignment.TopCenter
        ) {

            when (
                val state =
                    uiState
            ) {

                PublicProfileUiState.Loading -> {

                    InChatLoadingIndicator(size = 36.dp)
                }

                is PublicProfileUiState.Success -> {

                    ProfileContent(

                        user =
                            state.user,

                        presence =
                            presence,

                        onStartChatClick = {

                            onStartChatClick(
                                state.user
                            )
                        }
                    )
                }

                PublicProfileUiState.NotFound -> {

                    ProfileError(

                        title =
                            "User not found",

                        message =
                            "This InChat username does not exist."
                    )
                }

                is PublicProfileUiState.Error -> {

                    ProfileError(

                        title =
                            "Unable to load profile",

                        message =
                            state.message
                    )
                }
            }
        }
    }
}

@Composable
private fun ProfileContent(
    user: User,
    presence: Presence,
    onStartChatClick: () -> Unit
) {

    val scrollState =
        rememberScrollState()

    val displayName =
        user.displayName
            .trim()
            .ifBlank {
                user.username
            }

    val bio =
        user.bio
            .trim()

    Column(

        modifier =
            Modifier
                .fillMaxSize()
                .verticalScroll(
                    scrollState
                )
                .padding(
                    top =
                        8.dp
                ),

        verticalArrangement =
            Arrangement.Top
    ) {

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
                        modifier = Modifier.size(84.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .border(
                                    width = 2.dp,
                                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.72f),
                                    shape = CircleShape,
                                )
                                .padding(3.dp),
                        ) {
                            InChatProfileAvatar(
                                profilePhotoUrl = user.profilePhotoData.ifBlank {
                                    user.profilePhotoUrl
                                },
                                modifier = Modifier.fillMaxSize(),
                                iconSize = 38.dp,
                                contentDescription = "Profile picture",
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
                            fontFamily = GoogleSansFlex,
                            fontSize = 22.sp,
                            lineHeight = 27.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            color = MaterialTheme.colorScheme.onSurface,
                        )

                        Spacer(Modifier.height(2.dp))

                        Text(
                            text = "@${user.username}",
                            fontFamily = GoogleSansFlex,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )

                        Spacer(Modifier.height(6.dp))

                        Surface(
                            shape = RoundedCornerShape(50),
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        ) {
                            Box(modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)) {
                                PresenceText(presence = presence, compact = true)
                            }
                        }
                    }
                }

                if (bio.isNotBlank()) {
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = bio,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 2.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        Spacer(
            modifier =
                Modifier.height(
                    20.dp
                )
        )

        Button(

            onClick =
                onStartChatClick,

            modifier =
                Modifier
                    .fillMaxWidth()
                    .height(
                        52.dp
                    ),

            shape =
                CircleShape
        ) {

            Text(

                text =
                    "Start Private Chat",

                fontFamily = GoogleSansFlex,

                fontSize =
                    15.5.sp,

                fontWeight =
                    FontWeight.SemiBold
            )
        }

        Spacer(
            modifier =
                Modifier.height(
                    8.dp
                )
        )

        Text(

            text =
                "Private messaging on InChat",

            modifier = Modifier.fillMaxWidth(),

            style =
                MaterialTheme
                    .typography
                    .bodySmall,

            color =
                MaterialTheme
                    .colorScheme
                    .onSurfaceVariant,

            textAlign =
                TextAlign.Center
        )

        Spacer(
            modifier =
                Modifier.height(
                    20.dp
                )
        )
    }
}

@Composable
private fun PresenceText(
    presence: Presence,
    compact: Boolean = false,
) {
    var clock by remember {
        mutableLongStateOf(
            FirebaseServerClock.now()
        )
    }

    LaunchedEffect(
        presence.online,
        presence.lastSeen
    ) {
        while (
            !presence.online &&
            presence.lastSeen > 0L
        ) {
            clock =
                FirebaseServerClock.now()

            delay(
                15_000L
            )
        }
    }

    val textStyle = if (compact) {
        MaterialTheme.typography.labelSmall.copy(
            fontFamily = GoogleSansFlex,
            fontWeight = FontWeight.Medium,
        )
    } else {
        MaterialTheme.typography.bodyMedium
    }

    if (
        presence.online
    ) {

        Text(

            text =
                "Online",

            style =
                textStyle,

            color =
                if (compact) {
                    MaterialTheme.colorScheme.onSecondaryContainer
                } else {
                    MaterialTheme.colorScheme.primary
                },

            fontWeight =
                FontWeight.SemiBold
        )

    } else {

        Text(

            text =
                formatLastSeen(
                    presence.lastSeen,
                    clock
                ),

            style =
                textStyle,

            color =
                if (compact) {
                    MaterialTheme.colorScheme.onSecondaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                }
        )
    }
}

@Composable
private fun ProfileError(
    title: String,
    message: String
) {

    Column(

        modifier =
            Modifier
                .fillMaxWidth()
                .padding(
                    top =
                        96.dp
                ),

        horizontalAlignment =
            Alignment.CenterHorizontally,

        verticalArrangement =
            Arrangement.Center
    ) {

        Text(

            text =
                title,

            style =
                MaterialTheme
                    .typography
                    .titleLarge,

            fontWeight =
                FontWeight.Medium,

            textAlign =
                TextAlign.Center
        )

        Spacer(
            modifier =
                Modifier.height(
                    8.dp
                )
        )

        Text(

            text =
                message,

            style =
                MaterialTheme
                    .typography
                    .bodyMedium,

            color =
                MaterialTheme
                    .colorScheme
                    .onSurfaceVariant,

            textAlign =
                TextAlign.Center
        )
    }
}
