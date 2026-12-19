package com.example.inchat.ui.settings

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Logout
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.SystemUpdateAlt
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.inchat.BuildConfig
import com.example.inchat.data.backup.BackupPreferences
import com.example.inchat.data.media.CachedMediaBreakdown
import com.example.inchat.data.media.EncryptedMediaCache
import com.example.inchat.notification.NotificationPreferences
import com.example.inchat.ui.auth.AuthViewModel
import com.example.inchat.ui.components.InChatActionDialog
import com.example.inchat.ui.components.InChatExpressiveBackButton
import com.example.inchat.ui.components.InChatSnackbarHost
import com.example.inchat.ui.components.showInChatFeedback
import com.example.inchat.ui.theme.GoogleSansFlex
import com.example.inchat.ui.theme.ThemeMode
import com.example.inchat.ui.theme.ThemePreferences
import com.example.inchat.ui.theme.colorSchemeForPalette
import kotlin.math.roundToInt
import com.example.inchat.update.InstalledApkShare
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SettingsScreen(
    username: String,
    uid: String,
    authViewModel: AuthViewModel,
    onBackClick: () -> Unit,
    onAccountSecurityClick: () -> Unit,
    onDevicesClick: () -> Unit,
    onPrivacyClick: () -> Unit,
    onNotificationsClick: () -> Unit,
    onStorageMediaClick: () -> Unit,
    onChatBackupClick: () -> Unit,
    onColorPaletteClick: () -> Unit,
    onAppUpdatesClick: () -> Unit,
    onAboutClick: () -> Unit,
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val themeMode by ThemePreferences.themeMode.collectAsState()
    val appPalette by ThemePreferences.appPalette.collectAsState()
    val chatFontSizeSp by ThemePreferences.chatFontSizeSp.collectAsState()
    val isDarkPreview = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val activeScheme = remember(appPalette, isDarkPreview) {
        colorSchemeForPalette(appPalette, isDarkPreview)
    }

    var hasPasswordSignIn by remember { mutableStateOf(authViewModel.hasPasswordSignIn()) }
    var showLogoutDialog by remember { mutableStateOf(false) }
    var isSearching by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    val searchFocusRequester = remember { FocusRequester() }
    val snackbarHostState = remember { SnackbarHostState() }

    BackHandler(enabled = isSearching) {
        isSearching = false
        searchQuery = ""
    }

    LaunchedEffect(isSearching) {
        if (isSearching) {
            searchFocusRequester.requestFocus()
        }
    }

    val notificationPrefs by NotificationPreferences.state.collectAsState()
    val backupState by BackupPreferences.state.collectAsState()
    var systemNotificationsEnabled by remember {
        mutableStateOf(areAppNotificationsAllowed(context))
    }
    var mediaBreakdown by remember { mutableStateOf<CachedMediaBreakdown?>(null) }
    var dataUsage by remember { mutableStateOf<DataUsageSnapshot?>(null) }
    LaunchedEffect(uid) {
        withContext(Dispatchers.IO) {
            BackupPreferences.load(context, uid)
            NotificationPreferences.ensureLoaded(context)
        }
        mediaBreakdown = withContext(Dispatchers.IO) {
            EncryptedMediaCache.getStorageBreakdown(context)
        }
        dataUsage = withContext(Dispatchers.IO) {
            DataUsageTracker.getSnapshot(context)
        }
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasPasswordSignIn = authViewModel.hasPasswordSignIn()
                systemNotificationsEnabled = areAppNotificationsAllowed(context)
                coroutineScope.launch {
                    withContext(Dispatchers.IO) {
                        NotificationPreferences.ensureLoaded(context)
                    }
                    mediaBreakdown = withContext(Dispatchers.IO) {
                        EncryptedMediaCache.getStorageBreakdown(context)
                    }
                    dataUsage = withContext(Dispatchers.IO) {
                        DataUsageTracker.getSnapshot(context)
                    }
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { InChatSnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    if (isSearching) {
                        TextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            modifier = Modifier
                                .fillMaxWidth()
                                .focusRequester(searchFocusRequester),
                            placeholder = {
                                Text(
                                    text = "Search settings…",
                                    fontFamily = GoogleSansFlex,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyLarge.copy(
                                fontFamily = GoogleSansFlex,
                                color = MaterialTheme.colorScheme.onBackground,
                            ),
                            colors = TextFieldDefaults.colors(
                                focusedContainerColor = Color.Transparent,
                                unfocusedContainerColor = Color.Transparent,
                                disabledContainerColor = Color.Transparent,
                                focusedIndicatorColor = Color.Transparent,
                                unfocusedIndicatorColor = Color.Transparent,
                                disabledIndicatorColor = Color.Transparent,
                            ),
                        )
                    } else {
                        Text(
                            text = "Settings",
                            fontFamily = GoogleSansFlex,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                },
                navigationIcon = {
                    InChatExpressiveBackButton(
                        onClick = {
                            if (isSearching) {
                                isSearching = false
                                searchQuery = ""
                            } else {
                                onBackClick()
                            }
                        },
                    )
                },
                actions = {
                    if (isSearching) {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(
                                onClick = { searchQuery = "" },
                                shapes = IconButtonDefaults.shapes(),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Close,
                                    contentDescription = "Clear search",
                                )
                            }
                        }
                    } else {
                        IconButton(
                            onClick = { isSearching = true },
                            shapes = IconButtonDefaults.shapes(),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Search,
                                contentDescription = "Search settings",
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
        if (isSearching) {
            val searchEntries = remember(username, hasPasswordSignIn, themeMode, appPalette) {
                listOf(
                    SettingsSearchEntry(
                        title = "Account & security",
                        subtitle = "@${username.trim().ifBlank { "unknown" }} · Profile, email, password & passkeys",
                        keywords = listOf("account", "security", "username", "email", "profile"),
                        icon = Icons.Outlined.AccountCircle,
                        onClick = onAccountSecurityClick,
                    ),
                    SettingsSearchEntry(
                        title = "Password & passkeys",
                        subtitle = if (hasPasswordSignIn) "Password linked · Sign-in & passkeys" else "Set password, passkeys & sign-in",
                        keywords = listOf("password", "passkey", "login", "sign in", "biometric", "2fa", "auth"),
                        icon = Icons.Outlined.Key,
                        onClick = onAccountSecurityClick,
                    ),
                    SettingsSearchEntry(
                        title = "Logged-in devices",
                        subtitle = "See active devices, locations & move to a new phone",
                        keywords = listOf("devices", "location", "logged in", "sessions", "linked", "phone", "transfer"),
                        icon = Icons.Outlined.Devices,
                        onClick = onDevicesClick,
                    ),
                    SettingsSearchEntry(
                        title = "Privacy & visibility",
                        subtitle = "Last seen, online status, read receipts & typing",
                        keywords = listOf("privacy", "visibility", "last seen", "online", "read receipts", "typing"),
                        icon = Icons.Outlined.Visibility,
                        onClick = onPrivacyClick,
                    ),
                    SettingsSearchEntry(
                        title = "Blocked users",
                        subtitle = "View and manage blocked contacts",
                        keywords = listOf("block", "blocked", "unblock", "contacts"),
                        icon = Icons.Outlined.Block,
                        onClick = onPrivacyClick,
                    ),
                    SettingsSearchEntry(
                        title = "Notifications",
                        subtitle = "Message alerts, previews, calls & sounds",
                        keywords = listOf("notifications", "alerts", "sound", "vibrate", "previews", "calls", "mute"),
                        icon = Icons.Outlined.Notifications,
                        onClick = onNotificationsClick,
                    ),
                    SettingsSearchEntry(
                        title = "Storage, media & data",
                        subtitle = "Cached media, auto-download & data usage",
                        keywords = listOf("storage", "media", "cache", "data", "clear", "files", "network"),
                        icon = Icons.Outlined.Storage,
                        onClick = onStorageMediaClick,
                    ),
                    SettingsSearchEntry(
                        title = "Google Drive backup",
                        subtitle = "Back up encryption keys & messages to Google Drive",
                        keywords = listOf("backup", "drive", "google drive", "restore", "keys", "messages"),
                        icon = Icons.Outlined.CloudUpload,
                        onClick = onChatBackupClick,
                    ),
                    SettingsSearchEntry(
                        title = "Chat preferences",
                        subtitle = "${themeMode.label} · ${appPalette.label} · ${chatFontSizeSp.roundToInt()} sp · Enter, timestamps & emoji",
                        keywords = listOf("chat", "preferences", "enter", "send with enter", "timestamp", "emoji", "link preview"),
                        icon = Icons.Outlined.Palette,
                        onClick = onColorPaletteClick,
                    ),
                    SettingsSearchEntry(
                        title = "Theme & palette",
                        subtitle = "${themeMode.label} · ${appPalette.label}",
                        keywords = listOf("theme", "palette", "color", "dark mode", "light mode", "appearance"),
                        icon = Icons.Outlined.Palette,
                        onClick = onColorPaletteClick,
                    ),
                    SettingsSearchEntry(
                        title = "Message text size",
                        subtitle = "Adjust chat bubble font size (12–22 sp)",
                        keywords = listOf("font", "text size", "font size", "bigger", "smaller", "zoom", "accessibility"),
                        icon = Icons.Outlined.Palette,
                        onClick = onColorPaletteClick,
                    ),
                    SettingsSearchEntry(
                        title = "Chat wallpaper",
                        subtitle = "Telegram-style 4-corner mesh gradients & doodles",
                        keywords = listOf(
                            "wallpaper", "background", "pattern", "doodle", "daylight", "sage",
                            "pets", "cats", "dogs", "aurora", "twilight", "chill", "games", "mesh", "gradient", "intensity",
                        ),
                        icon = Icons.Outlined.Palette,
                        onClick = onColorPaletteClick,
                    ),
                    SettingsSearchEntry(
                        title = "App updates",
                        subtitle = "Check for new versions of InChat",
                        keywords = listOf("updates", "version", "upgrade", "release", "download"),
                        icon = Icons.Outlined.SystemUpdateAlt,
                        onClick = onAppUpdatesClick,
                    ),
                    SettingsSearchEntry(
                        title = "Share InChat",
                        subtitle = "Send the app APK to another device",
                        keywords = listOf("share", "apk", "invite", "send app"),
                        icon = Icons.Outlined.Share,
                        onClick = {
                            coroutineScope.launch {
                                try {
                                    val shareIntent = InstalledApkShare.createShareIntent(context)
                                    context.startActivity(
                                        Intent.createChooser(shareIntent, "Share InChat")
                                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                    )
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (failure: Exception) {
                                    snackbarHostState.showInChatFeedback(
                                        failure.message ?: "Could not prepare InChat for sharing.",
                                    )
                                }
                            }
                        },
                    ),
                    SettingsSearchEntry(
                        title = "About InChat",
                        subtitle = "Version ${BuildConfig.VERSION_NAME} · @SalmanFarish",
                        keywords = listOf("about", "version", "info", "credits", "developer"),
                        icon = Icons.Outlined.Info,
                        onClick = onAboutClick,
                    ),
                    SettingsSearchEntry(
                        title = "Log out",
                        subtitle = "Sign out on this device",
                        keywords = listOf("log out", "logout", "sign out", "exit"),
                        icon = Icons.Outlined.Logout,
                        onClick = { showLogoutDialog = true },
                    ),
                )
            }

            val trimmedQuery = searchQuery.trim()
            val filteredEntries = remember(searchEntries, trimmedQuery) {
                if (trimmedQuery.isBlank()) {
                    searchEntries
                } else {
                    val needle = trimmedQuery.lowercase(Locale.ROOT)
                    searchEntries.filter { entry ->
                        entry.title.lowercase(Locale.ROOT).contains(needle) ||
                            entry.subtitle.lowercase(Locale.ROOT).contains(needle) ||
                            entry.keywords.any { it.contains(needle) }
                    }
                }
            }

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
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (filteredEntries.isEmpty()) {
                    item {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 48.dp, start = 16.dp, end = 16.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "No settings match \"$trimmedQuery\"",
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontFamily = GoogleSansFlex,
                                ),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                } else {
                    items(filteredEntries, key = { it.title }) { entry ->
                        SettingsNavigationRow(
                            icon = entry.icon,
                            iconTint = MaterialTheme.colorScheme.onPrimaryContainer,
                            iconContainerColor = MaterialTheme.colorScheme.primaryContainer,
                            title = entry.title,
                            description = entry.subtitle,
                            onClick = {
                                isSearching = false
                                searchQuery = ""
                                entry.onClick()
                            },
                        )
                    }
                }
            }
        } else {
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
                // 1. Account & Security (Highest Priority)
                item {
                    SettingsSectionLabel("Account & security")
                    SettingsNavigationRow(
                        icon = Icons.Outlined.AccountCircle,
                        iconTint = MaterialTheme.colorScheme.onPrimaryContainer,
                        iconContainerColor = MaterialTheme.colorScheme.primaryContainer,
                        title = "Account & security",
                        description = buildString {
                            append("@${username.trim().ifBlank { "unknown" }}")
                            append(" · ")
                            append(if (hasPasswordSignIn) "Password linked" else "Device & sign-in")
                        },
                        onClick = onAccountSecurityClick,
                    )
                }

                // 2. Privacy
            item {
                SettingsSectionLabel("Privacy")
                SettingsNavigationRow(
                    icon = Icons.Outlined.Visibility,
                    iconTint = MaterialTheme.colorScheme.onPrimaryContainer,
                    iconContainerColor = MaterialTheme.colorScheme.primaryContainer,
                    title = "Privacy & visibility",
                    description = "Last seen, online status, read receipts, and blocked users.",
                    onClick = onPrivacyClick,
                )
            }

            // 3. Notifications
            item {
                SettingsSectionLabel("Notifications")
                val notifSummary = when {
                    !systemNotificationsEnabled -> "Turned off in Android settings."
                    !notificationPrefs.directMessagesEnabled && !notificationPrefs.groupMessagesEnabled ->
                        "Message alerts muted."
                    !notificationPrefs.showPreviews -> "Alerts on · previews hidden."
                    else -> "Messages, previews, and calls."
                }
                SettingsNavigationRow(
                    icon = Icons.Outlined.Notifications,
                    iconTint = MaterialTheme.colorScheme.onPrimaryContainer,
                    iconContainerColor = MaterialTheme.colorScheme.primaryContainer,
                    title = "Notifications",
                    description = notifSummary,
                    onClick = onNotificationsClick,
                )
            }

            // 4. Storage & Media
            item {
                SettingsSectionLabel("Storage & media")
                val cacheText = when (val breakdown = mediaBreakdown) {
                    null -> "Checking cached media…"
                    else -> if (breakdown.totalCount == 0) {
                        "No cached media"
                    } else {
                        "${formatMediaBytes(breakdown.totalBytes)} cached (${breakdown.totalCount} files)"
                    }
                }
                val dataText = dataUsage
                    ?.takeIf { it.supported }
                    ?.let { "${formatMediaBytes(it.totalBytes)} data used" }
                SettingsNavigationRow(
                    icon = Icons.Outlined.Storage,
                    iconTint = MaterialTheme.colorScheme.onPrimaryContainer,
                    iconContainerColor = MaterialTheme.colorScheme.primaryContainer,
                    title = "Storage, media & data",
                    description = listOfNotNull(cacheText, dataText).joinToString(" · "),
                    onClick = onStorageMediaClick,
                )
            }

            // 5. Chat backup
            item {
                SettingsSectionLabel("Chat backup")
                val backupDateFormat = remember {
                    java.text.SimpleDateFormat("MMM d · h:mm a", Locale.getDefault())
                }
                val backupSummary = when {
                    !backupState.lastBackupError.isNullOrBlank() ->
                        backupState.lastBackupError.orEmpty()
                    backupState.lastBackupAtMillis > 0L -> {
                        val dateStr = backupDateFormat.format(java.util.Date(backupState.lastBackupAtMillis))
                        "Last backup: $dateStr · ${backupState.lastBackupMessageCount} messages."
                    }
                    else -> "Back up encryption keys & messages to Google Drive."
                }
                SettingsNavigationRow(
                    icon = Icons.Outlined.CloudUpload,
                    iconTint = MaterialTheme.colorScheme.onPrimaryContainer,
                    iconContainerColor = MaterialTheme.colorScheme.primaryContainer,
                    title = "Google Drive backup",
                    description = backupSummary,
                    onClick = onChatBackupClick,
                )
            }

            // 4. Chat preferences & appearance
            item {
                SettingsSectionLabel("Chat & appearance")
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .clickable(onClick = onColorPaletteClick),
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    tonalElevation = 0.dp,
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        SettingsIconTile(
                            icon = Icons.Outlined.Palette,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Chat preferences",
                                style = MaterialTheme.typography.titleSmall.copy(
                                    fontFamily = GoogleSansFlex,
                                    fontSize = 14.sp,
                                ),
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Spacer(Modifier.height(3.dp))
                            Text(
                                text = "${themeMode.label} · ${appPalette.label} · ${chatFontSizeSp.roundToInt()} sp",
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontFamily = GoogleSansFlex,
                                    fontSize = 12.sp,
                                ),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Row(
                            horizontalArrangement = Arrangement.spacedBy((-6).dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(18.dp)
                                    .background(activeScheme.primary, CircleShape)
                                    .border(1.dp, MaterialTheme.colorScheme.surface, CircleShape),
                            )
                            Box(
                                modifier = Modifier
                                    .size(18.dp)
                                    .background(activeScheme.tertiaryContainer, CircleShape)
                                    .border(1.dp, MaterialTheme.colorScheme.surface, CircleShape),
                            )
                            Box(
                                modifier = Modifier
                                    .size(18.dp)
                                    .background(activeScheme.secondaryContainer, CircleShape)
                                    .border(1.dp, MaterialTheme.colorScheme.surface, CircleShape),
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Icon(
                            imageVector = Icons.Outlined.ChevronRight,
                            contentDescription = "Open appearance",
                            modifier = Modifier.size(19.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            // 5. App
            item {
                SettingsSectionLabel("App")
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    val updatesShape = RoundedCornerShape(
                        topStart = 20.dp,
                        topEnd = 20.dp,
                        bottomStart = 6.dp,
                        bottomEnd = 6.dp,
                    )
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(updatesShape)
                            .clickable(onClick = onAppUpdatesClick),
                        shape = updatesShape,
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        tonalElevation = 0.dp,
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 15.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            SettingsIconTile(
                                icon = Icons.Outlined.SystemUpdateAlt,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "App updates",
                                    style = MaterialTheme.typography.titleSmall.copy(
                                        fontFamily = GoogleSansFlex,
                                        fontSize = 14.sp,
                                    ),
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = "Check for new versions.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Icon(
                                imageVector = Icons.Outlined.ChevronRight,
                                contentDescription = "Open app updates",
                                modifier = Modifier.size(19.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    val shareShape = RoundedCornerShape(6.dp)
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(shareShape)
                            .clickable {
                                coroutineScope.launch {
                                    try {
                                        val shareIntent = InstalledApkShare.createShareIntent(context)
                                        context.startActivity(
                                            Intent.createChooser(shareIntent, "Share InChat")
                                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        )
                                    } catch (cancelled: CancellationException) {
                                        throw cancelled
                                    } catch (failure: Exception) {
                                        snackbarHostState.showInChatFeedback(
                                            failure.message ?: "Could not prepare InChat for sharing.",
                                        )
                                    }
                                }
                            },
                        shape = shareShape,
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        tonalElevation = 0.dp,
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 15.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            SettingsIconTile(
                                icon = Icons.Outlined.Share,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Share InChat",
                                    style = MaterialTheme.typography.titleSmall.copy(
                                        fontFamily = GoogleSansFlex,
                                        fontSize = 14.sp,
                                    ),
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = "Send the app APK to another device.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Icon(
                                imageVector = Icons.Outlined.ChevronRight,
                                contentDescription = "Share InChat",
                                modifier = Modifier.size(19.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    val aboutShape = RoundedCornerShape(
                        topStart = 6.dp,
                        topEnd = 6.dp,
                        bottomStart = 20.dp,
                        bottomEnd = 20.dp,
                    )
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(aboutShape)
                            .clickable(onClick = onAboutClick),
                        shape = aboutShape,
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        tonalElevation = 0.dp,
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 15.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            SettingsIconTile(
                                icon = Icons.Outlined.Info,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "About InChat",
                                    style = MaterialTheme.typography.titleSmall.copy(
                                        fontFamily = GoogleSansFlex,
                                        fontSize = 14.sp,
                                    ),
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = "Version ${BuildConfig.VERSION_NAME} · @SalmanFarish",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Icon(
                                imageVector = Icons.Outlined.ChevronRight,
                                contentDescription = "Open about InChat",
                                modifier = Modifier.size(19.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            // 6. Session
            item {
                val isLoggingOut by authViewModel.isLoggingOut.collectAsState()
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .clickable(enabled = !isLoggingOut) { showLogoutDialog = true },
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    tonalElevation = 0.dp,
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 15.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        SettingsIconTile(
                            icon = Icons.Outlined.Logout,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (isLoggingOut) "Logging out…" else "Log out",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = if (isLoggingOut) "Signing out on this device…" else "Sign out on this device.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Icon(
                            imageVector = Icons.Outlined.ChevronRight,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
        }
    }

    if (showLogoutDialog) {
        val isLoggingOut by authViewModel.isLoggingOut.collectAsState()
        InChatActionDialog(
            title = if (isLoggingOut) "Logging out…" else "Log out?",
            description = if (isLoggingOut) {
                "Signing out of this InChat account on this device."
            } else {
                "You will be signed out of this InChat account on this device."
            },
            titleIcon = Icons.Outlined.Logout,
            confirmLabel = if (isLoggingOut) "Logging out…" else "Log out",
            confirmIcon = Icons.Outlined.Logout,
            confirmEnabled = !isLoggingOut,
            dismissEnabled = !isLoggingOut,
            isLoading = isLoggingOut,
            onConfirm = {
                authViewModel.logout()
            },
            onDismiss = {
                if (!isLoggingOut) {
                    showLogoutDialog = false
                }
            },
        )
    }
}

private data class SettingsSearchEntry(
    val title: String,
    val subtitle: String,
    val keywords: List<String>,
    val icon: ImageVector,
    val onClick: () -> Unit,
)

private fun areAppNotificationsAllowed(context: android.content.Context): Boolean {
    if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return false
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED
    } else {
        true
    }
}

private fun formatMediaBytes(bytes: Long): String {
    if (bytes < 1024L) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format(Locale.US, "%.0f KB", kb)
    return String.format(Locale.US, "%.1f MB", kb / 1024.0)
}

@Composable
private fun SettingsIconTile(
    icon: ImageVector,
    tint: Color,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
) {
    Box(
        modifier = Modifier
            .size(36.dp)
            .background(containerColor, RoundedCornerShape(12.dp)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            modifier = Modifier.size(19.dp),
            tint = tint,
        )
    }
}

@Composable
private fun SettingsSectionLabel(title: String) {
    Text(
        text = title,
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 6.dp, bottom = 8.dp),
        style = MaterialTheme.typography.labelLarge.copy(
            fontFamily = GoogleSansFlex,
            fontWeight = FontWeight.SemiBold,
        ),
        color = MaterialTheme.colorScheme.primary,
    )
}

@Composable
private fun SettingsNavigationRow(
    icon: ImageVector,
    iconTint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    iconContainerColor: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
    title: String,
    description: String,
    onClick: () -> Unit,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        tonalElevation = 0.dp,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SettingsIconTile(
                icon = icon,
                tint = iconTint,
                containerColor = iconContainerColor,
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontFamily = GoogleSansFlex,
                        fontSize = 14.sp,
                    ),
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontFamily = GoogleSansFlex,
                        fontSize = 12.sp,
                        lineHeight = 17.sp,
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(10.dp))
            Icon(
                imageVector = Icons.Outlined.ChevronRight,
                contentDescription = "Open $title",
                modifier = Modifier.size(19.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
