package com.example.inchat.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import com.example.inchat.ui.chat.ChatLockStore
import com.example.inchat.ui.components.InChatActionDialog
import com.example.inchat.ui.components.InChatExpressiveBackButton
import com.example.inchat.ui.components.InChatLoadingIndicator
import com.example.inchat.ui.theme.GoogleSansFlex
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.inchat.data.model.Presence
import com.example.inchat.data.repository.ModerationRepository
import com.example.inchat.data.repository.PresenceRepository
import com.example.inchat.data.repository.UserRepository
import com.example.inchat.ui.chat.LinkPreviewStore
import kotlinx.coroutines.launch

@OptIn(
    ExperimentalMaterial3Api::class
)
@Composable
fun PrivacySettingsScreen(
    uid: String,
    onBackClick: () -> Unit,
    onBlockedUsersClick: () -> Unit = {},
) {

    val repository =
        remember {
            PresenceRepository
        }

    val userRepository =
        remember {
            UserRepository()
        }

    val moderationRepository =
        remember {
            ModerationRepository()
        }

    val coroutineScope =
        rememberCoroutineScope()

    val context = LocalContext.current
    val linkPreviewsEnabled by LinkPreviewStore.enabled.collectAsState()
    val appLockEnabledByUid by AppLockStore.enabledByUid.collectAsState()
    val appLockTimeoutByUid by AppLockStore.timeoutByUid.collectAsState()
    val screenSecurityByUid by ScreenSecurityStore.enabledByUid.collectAsState()
    LaunchedEffect(uid) {
        AppLockStore.loadForUser(context, uid)
        ScreenSecurityStore.loadForUser(context, uid)
    }
    val appLockEnabled = appLockEnabledByUid[uid] ?: false
    val appLockTimeout = appLockTimeoutByUid[uid] ?: AppLockTimeout.IMMEDIATE
    val screenSecurityEnabled = screenSecurityByUid[uid] ?: false
    var showAppLockTimeoutDialog by remember { mutableStateOf(false) }

    val blockedUsers by
    moderationRepository
        .getBlockedUsersFlow(
            uid
        )
        .collectAsState(
            initial =
                emptyList()
        )

    val presence by
    repository
        .observePresence(
            uid
        )
        .collectAsState(
            initial =
                Presence()
        )

    val readReceiptsVisible by
    userRepository
        .observeReadReceiptsVisible(
            uid
        )
        .collectAsState(
            initial =
                true
        )

    val typingIndicatorVisible by
    userRepository
        .observeTypingIndicatorVisible(
            uid
        )
        .collectAsState(
            initial =
                true
        )

    val discoverableByUsername by
    userRepository
        .observeDiscoverableByUsername(
            uid
        )
        .collectAsState(
            initial =
                true
        )

    var savingVisibility by
    remember {
        mutableStateOf(false)
    }

    var savingReadReceipts by
    remember {
        mutableStateOf(false)
    }

    var savingTypingIndicator by
    remember {
        mutableStateOf(false)
    }

    var savingDiscoverability by
    remember {
        mutableStateOf(false)
    }

    val saving =
        savingVisibility ||
                savingReadReceipts ||
                savingTypingIndicator ||
                savingDiscoverability

    var errorMessage by
    remember {
        mutableStateOf<String?>(null)
    }

    fun updateReadReceiptsVisibility(
        visible: Boolean
    ) {

        if (
            savingReadReceipts
        ) {
            return
        }

        savingReadReceipts =
            true

        coroutineScope.launch {

            userRepository
                .updateReadReceiptsVisible(
                    uid =
                        uid,

                    visible =
                        visible
                )
                .onSuccess {

                    savingReadReceipts =
                        false
                }
                .onFailure { error ->

                    savingReadReceipts =
                        false

                    errorMessage =
                        error.message
                            ?: "Could not update read receipt settings."
                }
        }
    }

    fun updateTypingIndicatorVisibility(
        visible: Boolean
    ) {

        if (
            savingTypingIndicator
        ) {
            return
        }

        savingTypingIndicator =
            true

        coroutineScope.launch {

            userRepository
                .updateTypingIndicatorVisible(
                    uid =
                        uid,

                    visible =
                        visible
                )
                .onSuccess {

                    savingTypingIndicator =
                        false
                }
                .onFailure { error ->

                    savingTypingIndicator =
                        false

                    errorMessage =
                        error.message
                            ?: "Could not update typing indicator settings."
                }
        }
    }

    fun updateDiscoverability(
        discoverable: Boolean
    ) {

        if (
            savingDiscoverability
        ) {
            return
        }

        savingDiscoverability =
            true

        coroutineScope.launch {

            userRepository
                .updateDiscoverableByUsername(
                    uid =
                        uid,

                    discoverable =
                        discoverable
                )
                .onSuccess {

                    savingDiscoverability =
                        false
                }
                .onFailure { error ->

                    savingDiscoverability =
                        false

                    errorMessage =
                        error.message
                            ?: "Could not update discovery settings."
                }
        }
    }

    fun updateVisibility(
        onlineVisible: Boolean,
        lastSeenVisible: Boolean
    ) {

        if (
            savingVisibility
        ) {
            return
        }

        savingVisibility =
            true

        coroutineScope.launch {

            repository
                .updateVisibility(
                    uid =
                        uid,

                    onlineVisible =
                        onlineVisible,

                    lastSeenVisible =
                        lastSeenVisible
                )
                .onSuccess {

                    savingVisibility =
                        false
                }
                .onFailure { error ->

                    savingVisibility =
                        false

                    errorMessage =
                        error.message
                            ?: "Could not update privacy settings."
                }
        }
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
                        text = "Privacy",
                        fontFamily = GoogleSansFlex,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = (-0.3).sp
                    )
                },
                navigationIcon = {
                    InChatExpressiveBackButton(onClick = onBackClick)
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
                                    .background
                        )
            )
        }

    ) { innerPadding ->

        LazyColumn(

            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(
                        innerPadding
                    ),

            contentPadding =
                androidx.compose
                    .foundation
                    .layout
                    .PaddingValues(
                        start =
                            16.dp,

                        top =
                            10.dp,

                        end =
                            16.dp,

                        bottom =
                            28.dp
                    ),

            verticalArrangement =
                Arrangement.spacedBy(
                    20.dp
                )
        ) {

            item {
                PrivacySectionCard(title = "Activity status") {
                    PrivacyToggleRow(
                        title = "Last seen",
                        description = "Let others see when you were last active.",
                        checked = presence.lastSeenVisible,
                        enabled = !savingVisibility,
                        onCheckedChange = { checked ->
                            updateVisibility(
                                onlineVisible = presence.onlineVisible,
                                lastSeenVisible = checked
                            )
                        }
                    )

                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                    )

                    PrivacyToggleRow(
                        title = "Online status",
                        description = "Let others see when you're online.",
                        checked = presence.onlineVisible,
                        enabled = !savingVisibility,
                        onCheckedChange = { checked ->
                            updateVisibility(
                                onlineVisible = checked,
                                lastSeenVisible = presence.lastSeenVisible
                            )
                        }
                    )
                }
            }

            item {
                PrivacySectionCard(title = "Messages") {
                    PrivacyToggleRow(
                        title = "Read receipts",
                        description = "Show when you've read messages.",
                        checked = readReceiptsVisible,
                        enabled = !savingReadReceipts,
                        onCheckedChange = { checked ->
                            updateReadReceiptsVisibility(checked)
                        }
                    )

                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                    )

                    PrivacyToggleRow(
                        title = "Typing indicator",
                        description = "Show when you're typing.",
                        checked = typingIndicatorVisible,
                        enabled = !savingTypingIndicator,
                        onCheckedChange = { checked ->
                            updateTypingIndicatorVisibility(checked)
                        }
                    )
                }
            }

            item {
                PrivacySectionCard(title = "Discoverability") {
                    PrivacyToggleRow(
                        title = "Username search",
                        description = "Let others find you by username.",
                        checked = discoverableByUsername,
                        enabled = !savingDiscoverability,
                        onCheckedChange = { checked ->
                            updateDiscoverability(checked)
                        }
                    )
                }
            }

            item {
                PrivacySectionCard(title = "Link previews") {
                    PrivacyToggleRow(
                        title = "Show link previews",
                        description = "Fetch titles and summaries for HTTPS links in chats. Turning this on shares your IP address with linked websites.",
                        checked = linkPreviewsEnabled,
                        enabled = true,
                        onCheckedChange = { checked ->
                            LinkPreviewStore.setEnabled(context, checked)
                        }
                    )
                }
            }

            item {
                PrivacySectionCard(title = "App lock") {
                    PrivacyToggleRow(
                        title = "App lock",
                        description = "Require your fingerprint or device PIN to open InChat.",
                        checked = appLockEnabled,
                        enabled = true,
                        onCheckedChange = { checked ->
                            ChatLockStore.authenticateChatLock(
                                context = context,
                                title = if (checked) "Enable App Lock" else "Disable App Lock",
                                subtitle = "Confirm your fingerprint or device PIN",
                                onSuccess = {
                                    AppLockStore.setEnabled(context, uid, checked)
                                },
                                onError = { err ->
                                    errorMessage = err
                                },
                            )
                        }
                    )
                    if (appLockEnabled) {
                        HorizontalDivider(
                            modifier = Modifier.padding(horizontal = 16.dp),
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { showAppLockTimeoutDialog = true }
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Automatically lock",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Medium,
                                )
                                Spacer(modifier = Modifier.height(3.dp))
                                Text(
                                    text = appLockTimeout.label,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Icon(
                                imageVector = Icons.Outlined.ChevronRight,
                                contentDescription = "Choose auto-lock timeout",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            item {
                PrivacySectionCard(title = "Screen security") {
                    PrivacyToggleRow(
                        title = "Block screenshots",
                        description = "Prevent screenshots and hide InChat from the recent apps switcher.",
                        checked = screenSecurityEnabled,
                        enabled = true,
                        onCheckedChange = { checked ->
                            ScreenSecurityStore.setEnabled(context, uid, checked)
                        }
                    )
                }
            }

            item {
                PrivacySectionCard(title = "Blocked users") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(onClick = onBlockedUsersClick)
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Blocked users",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Medium,
                            )
                            Spacer(modifier = Modifier.height(3.dp))
                            Text(
                                text = if (blockedUsers.isEmpty()) {
                                    "No blocked users"
                                } else {
                                    "${blockedUsers.size} blocked ${if (blockedUsers.size == 1) "user" else "users"}"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Icon(
                            imageVector = Icons.Outlined.ChevronRight,
                            contentDescription = "Open blocked users",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            if (saving) {

                item {

                    Row(

                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .padding(
                                    horizontal =
                                        4.dp
                                ),

                        verticalAlignment =
                            Alignment.CenterVertically
                    ) {

                        InChatLoadingIndicator(size = 18.dp)

                        Spacer(
                            modifier =
                                Modifier.width(
                                    10.dp
                                )
                        )

                        Text(

                            text =
                                "Saving privacy settings…",

                            style =
                                MaterialTheme
                                    .typography
                                    .bodySmall,

                            color =
                                MaterialTheme
                                    .colorScheme
                                    .onSurfaceVariant
                        )
                    }
                }
            }
        }
    }

    if (showAppLockTimeoutDialog) {
        InChatActionDialog(
            title = "Automatically lock",
            titleIcon = Icons.Outlined.Lock,
            confirmLabel = "Cancel",
            confirmIcon = Icons.Rounded.Close,
            confirmDestructive = true,
            showCancel = false,
            onConfirm = { showAppLockTimeoutDialog = false },
            onDismiss = { showAppLockTimeoutDialog = false },
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                AppLockTimeout.entries.forEach { option ->
                    val selected = option == appLockTimeout
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        color = if (selected) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerLow
                        },
                        onClick = {
                            AppLockStore.setTimeout(context, uid, option)
                            showAppLockTimeoutDialog = false
                        },
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = option.label,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (selected) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                            )
                            if (selected) {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = "Selected",
                                    modifier = Modifier.size(18.dp),
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    errorMessage?.let { message ->
        InChatActionDialog(
            title = "Privacy",
            description = message,
            confirmLabel = "OK",
            confirmIcon = Icons.Outlined.Info,
            confirmDestructive = false,
            showCancel = false,
            onConfirm = { errorMessage = null },
            onDismiss = { errorMessage = null }
        )
    }}

@Composable
private fun PrivacySectionCard(
    title: String,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = title,
            modifier = Modifier.padding(horizontal = 6.dp),
            style = MaterialTheme.typography.labelLarge,
            fontFamily = GoogleSansFlex,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(24.dp)),
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow
        ) {
            Column(content = content)
        }
    }
}

@Composable
private fun PrivacyToggleRow(
    title: String,
    description: String,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {

    Row(

        modifier =
            Modifier
                .fillMaxWidth()
                .clickable(
                    enabled =
                        enabled,

                    onClick = {

                        onCheckedChange(
                            !checked
                        )
                    }
                )
                .padding(
                    horizontal = 16.dp,
                    vertical = 13.dp
                ),

        verticalAlignment =
            Alignment.CenterVertically
    ) {

        Column(

            modifier =
                Modifier.weight(
                    1f
                )
        ) {

            Text(

                text =
                    title,

                style =
                    MaterialTheme
                        .typography
                        .titleSmall,

                fontWeight = FontWeight.Medium
            )

            Spacer(
                modifier =
                    Modifier.height(
                        3.dp
                    )
            )

            Text(

                text =
                    description,

                style =
                    MaterialTheme
                        .typography
                        .bodySmall,

                color =
                    MaterialTheme
                        .colorScheme
                        .onSurfaceVariant
            )
        }

        Spacer(
            modifier =
                Modifier.width(
                    12.dp
                )
        )

        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            enabled = enabled,
            thumbContent = {
                Icon(
                    imageVector = if (checked) Icons.Rounded.Check else Icons.Rounded.Close,
                    contentDescription = null,
                    modifier = Modifier.size(SwitchDefaults.IconSize),
                )
            },
        )
    }
}
