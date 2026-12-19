package com.example.inchat.ui.navigation

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.graphics.RenderEffect as AndroidRenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.net.Uri
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBarsIgnoringVisibility
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import com.example.inchat.calls.InChatCallCoordinator
import com.example.inchat.calls.InChatCallOverlay
import com.example.inchat.notification.InAppNotificationBannerHost
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp as lerpDp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import androidx.navigation.navDeepLink
import com.example.inchat.data.model.User
import com.example.inchat.data.repository.UserRepository
import com.example.inchat.ui.auth.AuthViewModel
import com.example.inchat.ui.components.InChatLoadingIndicator
import com.example.inchat.ui.chat.AudioPlaybackSource
import com.example.inchat.ui.chat.ChatInfoScreen
import com.example.inchat.ui.chat.ChatScreen
import com.example.inchat.ui.chat.ChatSharedMediaScreen
import com.example.inchat.ui.chat.ChatViewModel
import com.example.inchat.ui.chat.CreateGroupScreen
import com.example.inchat.ui.chat.GlobalAudioPlaybackBar
import com.example.inchat.ui.chat.GlobalAudioPlaybackManager
import com.example.inchat.ui.chat.GroupChatScreen
import com.example.inchat.ui.chat.GroupInfoScreen
import com.example.inchat.ui.chat.GroupSharedMediaScreen
import com.example.inchat.ui.chat.LocalAudioPlaybackSource
import com.example.inchat.ui.chat.NewMessageScreen
import com.example.inchat.ui.chat.GroupChatViewModel
import com.example.inchat.ui.chat.SavedMessagesInfoScreen
import com.example.inchat.ui.chat.SavedMessagesScreen
import com.example.inchat.ui.home.HomeScreen
import com.example.inchat.ui.home.HomeViewModel
import com.example.inchat.ui.profile.CallHistoryScreen
import com.example.inchat.ui.profile.EditProfileScreen
import com.example.inchat.ui.profile.ProfilePhotoScreen
import com.example.inchat.ui.profile.ProfileScreen
import com.example.inchat.ui.profile.PublicProfileScreen
import com.example.inchat.ui.profile.PublicProfileSheetHost
import com.example.inchat.ui.profile.PublicProfileTarget
import com.example.inchat.ui.profile.PublicProfileViewModel
import com.example.inchat.ui.search.SearchScreen
import com.example.inchat.ui.search.SearchViewModel
import com.example.inchat.ui.settings.AboutScreen
import com.example.inchat.ui.settings.AccountSecurityScreen
import com.example.inchat.ui.settings.BlockedUsersScreen
import com.example.inchat.ui.settings.ChangePasswordScreen
import com.example.inchat.ui.settings.ChatBackupScreen
import com.example.inchat.ui.settings.ChatPreferencesScreen
import com.example.inchat.ui.settings.ColorPaletteScreen
import com.example.inchat.ui.settings.DeleteAccountScreen
import com.example.inchat.ui.settings.DevicesScreen
import com.example.inchat.ui.settings.NotificationSettingsScreen
import com.example.inchat.ui.settings.PasswordRecoveryScreen
import com.example.inchat.ui.settings.PrivacySettingsScreen
import com.example.inchat.ui.settings.RestoreBackupPromptSheet
import com.example.inchat.ui.settings.SettingsScreen
import com.example.inchat.ui.settings.StorageAndMediaScreen
import com.example.inchat.ui.settings.DeviceTransferScreen
import com.example.inchat.ui.settings.AppUpdateScreen
import com.example.inchat.ui.theme.GoogleSansFlex
import com.example.inchat.ui.theme.InChatMotion
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

private fun isConversationRoute(route: String?): Boolean =
    route?.startsWith("chat/") == true || route?.startsWith("group_chat/") == true

private fun isMediaViewerRoute(route: String?): Boolean =
    route == "profile_photo" ||
        route?.startsWith("chat_shared_media/") == true ||
        route?.startsWith("group_shared_media/") == true

data class NotificationChatTarget(
    val recipientUserId: String,
    val chatId: String,
    val otherUserId: String,
    val otherUserNickname: String,
    val isGroup: Boolean
)

private data class BottomNavItem(
    val route: String,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
)

private val M3HomeFilledIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "M3HomeFilled",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply {
        path(fill = SolidColor(Color.Black)) {
            moveTo(11.35f, 3.55f)
            quadTo(12f, 3.05f, 12.65f, 3.55f)
            lineTo(19.2f, 8.75f)
            quadTo(19.8f, 9.25f, 19.8f, 10.05f)
            lineTo(19.8f, 19.2f)
            quadTo(19.8f, 20.5f, 18.5f, 20.5f)
            lineTo(14.8f, 20.5f)
            quadTo(14.2f, 20.5f, 14.2f, 19.9f)
            lineTo(14.2f, 14.6f)
            quadTo(14.2f, 13.8f, 13.4f, 13.8f)
            lineTo(10.6f, 13.8f)
            quadTo(9.8f, 13.8f, 9.8f, 14.6f)
            lineTo(9.8f, 19.9f)
            quadTo(9.8f, 20.5f, 9.2f, 20.5f)
            lineTo(5.5f, 20.5f)
            quadTo(4.2f, 20.5f, 4.2f, 19.2f)
            lineTo(4.2f, 10.05f)
            quadTo(4.2f, 9.25f, 4.8f, 8.75f)
            close()
        }
    }.build()
}

private val M3HomeOutlinedIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "M3HomeOutlined",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply {
        path(
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 1.9f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        ) {
            moveTo(4.5f, 9.8f)
            lineTo(11.4f, 4.1f)
            quadTo(12f, 3.6f, 12.6f, 4.1f)
            lineTo(19.5f, 9.8f)
            lineTo(19.5f, 19.0f)
            quadTo(19.5f, 20.1f, 18.4f, 20.1f)
            lineTo(14.5f, 20.1f)
            lineTo(14.5f, 14.6f)
            quadTo(14.5f, 13.7f, 13.6f, 13.7f)
            lineTo(10.4f, 13.7f)
            quadTo(9.5f, 13.7f, 9.5f, 14.6f)
            lineTo(9.5f, 20.1f)
            lineTo(5.6f, 20.1f)
            quadTo(4.5f, 20.1f, 4.5f, 19.0f)
            close()
        }
    }.build()
}

private val M3SearchFilledIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "M3SearchFilled",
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
            moveTo(16.5f, 10.5f)
            arcTo(6.0f, 6.0f, 0f, isMoreThanHalf = true, isPositiveArc = true, 4.5f, 10.5f)
            arcTo(6.0f, 6.0f, 0f, isMoreThanHalf = true, isPositiveArc = true, 16.5f, 10.5f)
            moveTo(14.9f, 14.9f)
            lineTo(19.6f, 19.6f)
        }
    }.build()
}

private val M3SearchOutlinedIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "M3SearchOutlined",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply {
        path(
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 1.9f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        ) {
            moveTo(16.7f, 10.5f)
            arcTo(6.2f, 6.2f, 0f, isMoreThanHalf = true, isPositiveArc = true, 4.3f, 10.5f)
            arcTo(6.2f, 6.2f, 0f, isMoreThanHalf = true, isPositiveArc = true, 16.7f, 10.5f)
            moveTo(15.1f, 15.1f)
            lineTo(19.8f, 19.8f)
        }
    }.build()
}

private val M3PersonFilledIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "M3PersonFilled",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply {
        path(fill = SolidColor(Color.Black)) {
            moveTo(15.8f, 7.8f)
            arcTo(3.8f, 3.8f, 0f, isMoreThanHalf = true, isPositiveArc = true, 8.2f, 7.8f)
            arcTo(3.8f, 3.8f, 0f, isMoreThanHalf = true, isPositiveArc = true, 15.8f, 7.8f)
            close()
            moveTo(4.5f, 18.8f)
            curveTo(4.5f, 15.6f, 7.8f, 13.8f, 12f, 13.8f)
            curveTo(16.2f, 13.8f, 19.5f, 15.6f, 19.5f, 18.8f)
            quadTo(19.5f, 20.2f, 18.1f, 20.2f)
            lineTo(5.9f, 20.2f)
            quadTo(4.5f, 20.2f, 4.5f, 18.8f)
            close()
        }
    }.build()
}

private val M3PersonOutlinedIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "M3PersonOutlined",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply {
        path(
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 1.9f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        ) {
            moveTo(15.6f, 7.8f)
            arcTo(3.6f, 3.6f, 0f, isMoreThanHalf = true, isPositiveArc = true, 8.4f, 7.8f)
            arcTo(3.6f, 3.6f, 0f, isMoreThanHalf = true, isPositiveArc = true, 15.6f, 7.8f)
            moveTo(4.8f, 19.0f)
            curveTo(4.8f, 15.8f, 8.0f, 14.0f, 12f, 14.0f)
            curveTo(16.0f, 14.0f, 19.2f, 15.8f, 19.2f, 19.0f)
            quadTo(19.2f, 20.0f, 18.2f, 20.0f)
            lineTo(5.8f, 20.0f)
            quadTo(4.8f, 20.0f, 4.8f, 19.0f)
            close()
        }
    }.build()
}

private val bottomNavItems =
    listOf(

        BottomNavItem(
            route =
                "home",

            label =
                "Home",

            selectedIcon =
                M3HomeFilledIcon,

            unselectedIcon =
                M3HomeOutlinedIcon
        ),

        BottomNavItem(
            route =
                "search",

            label =
                "Search",

            selectedIcon =
                M3SearchFilledIcon,

            unselectedIcon =
                M3SearchOutlinedIcon
        ),

        BottomNavItem(
            route =
                "my_profile",

            label =
                "Profile",

            selectedIcon =
                M3PersonFilledIcon,

            unselectedIcon =
                M3PersonOutlinedIcon
        )
    )

@Composable
fun InChatApp(
    uid: String,
    username: String,
    authViewModel: AuthViewModel,
    homeViewModel: HomeViewModel,
    notificationTarget: NotificationChatTarget?,
    onNotificationHandled: () -> Unit,
    profileDeepLinkUsername: String? = null,
    onProfileDeepLinkHandled: () -> Unit = {},
    shortcutDestination: String? = null,
    onShortcutHandled: () -> Unit = {},
) {

    val navController =
        rememberNavController()

    val navigationScope =
        rememberCoroutineScope()

    val pagerState =
        rememberPagerState(
            initialPage =
                0,

            pageCount = {
                bottomNavItems.size
            }
        )

    var searchFocusRequest by
    remember {
        mutableStateOf(
            0
        )
    }

    // Selection mode is owned by the navigation host so it can coordinate
    // the Home inbox actions with the app-level bottom navigation dock.
    var isHomeSelectionMode by remember {
        mutableStateOf(false)
    }

    val backStackEntry by
    navController
        .currentBackStackEntryAsState()

    val currentRoute =
        backStackEntry
            ?.destination
            ?.route

    val audioPlaybackState by GlobalAudioPlaybackManager.state.collectAsState()
    val showGlobalAudioBar =
        audioPlaybackState.isActive &&
            !isConversationRoute(currentRoute) &&
            currentRoute != "saved_messages" &&
            !isMediaViewerRoute(currentRoute)

    val context = LocalContext.current

    var showRestoreBackupSheet by remember(uid) { mutableStateOf(false) }
    LaunchedEffect(uid) {
        val hasLocalKey = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            com.example.inchat.crypto.SimpleE2eeKeyManager.hasLocalKeyPair(uid)
        }
        if (!hasLocalKey && !com.example.inchat.data.backup.BackupPreferences.isRestorePromptDismissed(context, uid)) {
            showRestoreBackupSheet = true
        }
    }

    DisposableEffect(context, uid) {
        InChatCallCoordinator.startListening(context, uid)
        onDispose {
            val activity = context.findActivity()
            if (activity?.isChangingConfigurations != true) {
                InChatCallCoordinator.stopListening(endActiveCall = true)
            }
        }
    }

    InChatCallOverlay()

    val keyboardController = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current

    fun dismissKeyboardBeforeOpeningConversation() {
        // Search/new-message fields can remain focused while their destination
        // is kept on the back stack. Clear that focus before mounting a composer.
        focusManager.clearFocus(force = true)
        keyboardController?.hide()
    }

    var backNavigationInProgress by remember { mutableStateOf(false) }
    var rootBackPressDeadline by remember { mutableStateOf(0L) }

    fun releaseBackNavigationLockAfterTransition() {
        navigationScope.launch {
            delay(220)
            backNavigationInProgress = false
        }
    }

    /*
     * Keep the NavHost start destination alive and serialize Back navigation.
     * The guard remains active through the return transition, so a rapid
     * second press cannot immediately finish the Activity after a chat pop.
     */
    fun handleBack() {
        if (backNavigationInProgress) return

        val activeRoute = navController.currentDestination?.route
        if (activeRoute == "home") {
            if (
                pagerState.currentPage != 0 ||
                pagerState.currentPageOffsetFraction != 0f
            ) {
                rootBackPressDeadline = 0L
                backNavigationInProgress = true
                navigationScope.launch {
                    try {
                        pagerState.animateScrollToPage(
                            page = 0,
                            animationSpec = InChatMotion.navigationSpring()
                        )
                    } finally {
                        backNavigationInProgress = false
                    }
                }
            } else {
                val now = System.currentTimeMillis()
                if (now <= rootBackPressDeadline) {
                    rootBackPressDeadline = 0L
                    context.findActivity()?.finish()
                } else {
                    val deadline = now + 2_000L
                    rootBackPressDeadline = deadline
                    android.widget.Toast.makeText(
                        context,
                        "Press back again to exit",
                        android.widget.Toast.LENGTH_SHORT
                    ).show()
                    navigationScope.launch {
                        delay(2_000)
                        if (rootBackPressDeadline == deadline) {
                            rootBackPressDeadline = 0L
                        }
                    }
                }
            }
        } else {
            backNavigationInProgress = true
            if (!navController.popBackStack()) {
                backNavigationInProgress = false
                context.findActivity()?.finish()
            } else {
                releaseBackNavigationLockAfterTransition()
            }
        }
    }

    fun handleBackToHome() {
        if (backNavigationInProgress) return
        backNavigationInProgress = true
        if (!navController.popBackStack("home", false)) {
            backNavigationInProgress = false
        } else {
            releaseBackNavigationLockAfterTransition()
        }
    }

    /*
     * When returning from a nested destination, make sure the
     * persistent tab pager is fully settled before the Home
     * destination is displayed again. This prevents a partially
     * positioned pager from leaving the content area blank while
     * the bottom dock is already visible.
     */
    LaunchedEffect(
        currentRoute
    ) {
        if (currentRoute != null && currentRoute != "home") {
            isHomeSelectionMode = false
            rootBackPressDeadline = 0L
        }

        if (
            currentRoute ==
            "home" &&
            pagerState.currentPageOffsetFraction !=
            0f
        ) {
            pagerState.scrollToPage(
                pagerState.currentPage.coerceIn(
                    0,
                    bottomNavItems.lastIndex
                )
            )
        }
    }

    /*
     * =========================================================
     * NOTIFICATION CHAT
     * =========================================================
     */

    LaunchedEffect(shortcutDestination, uid) {
        val dest = shortcutDestination ?: return@LaunchedEffect
        when (dest) {
            "search" -> {
                navController.popBackStack("home", false)
                pagerState.scrollToPage(1)
                searchFocusRequest++
            }
            "new_message" -> {
                navController.navigate("new_message") {
                    launchSingleTop = true
                }
            }
        }
        onShortcutHandled()
    }

    LaunchedEffect(
        notificationTarget?.recipientUserId,
        notificationTarget?.chatId,
        notificationTarget?.otherUserId,
        notificationTarget?.isGroup,
        uid
    ) {

        val target =
            notificationTarget
                ?: return@LaunchedEffect

        if (target.recipientUserId != uid) {
            // A notification can outlive the session that received it.
            // Never route its conversation into a different signed-in account.
            onNotificationHandled()
            return@LaunchedEffect
        }

        dismissKeyboardBeforeOpeningConversation()
        if (target.isGroup) {
            navController.navigate(
                "group_chat/${target.chatId}"
            ) {
                launchSingleTop = true
            }
        } else {
            val encodedUsername =
                Uri.encode(target.otherUserNickname)

            navController.navigate(
                "chat/${target.otherUserId}" +
                        "?otherUserNickname=$encodedUsername"
            ) {
                launchSingleTop = true
            }
        }

        onNotificationHandled()
    }

    LaunchedEffect(profileDeepLinkUsername, uid) {
        val targetUsername = profileDeepLinkUsername
            ?.trim()
            ?.removePrefix("@")
            ?.takeIf { it.isNotBlank() }
            ?: return@LaunchedEffect

        dismissKeyboardBeforeOpeningConversation()
        if (targetUsername.equals(username, ignoreCase = true)) {
            navController.popBackStack("home", false)
            pagerState.animateScrollToPage(
                page = 2,
                animationSpec = InChatMotion.navigationSpring(),
            )
        } else {
            val encodedUsername = Uri.encode(targetUsername)
            navController.navigate("profile?username=$encodedUsername&uid=") {
                launchSingleTop = true
            }
        }
        onProfileDeepLinkHandled()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        Box(
            modifier = Modifier.fillMaxSize()
        ) {
            NavHost(

                navController =
                    navController,

                startDestination =
                    "home",

                // Material 3 Expressive screen transitions:
                // - Media viewers: expressive spring scale-reveal from center
                // - Conversations: fluid horizontal push with subtle depth scale
                // - Settings / Info / Utility screens: shared-axis slide + depth scale
                enterTransition = {
                    val target = targetState.destination.route
                    val initial = initialState.destination.route
                    when {
                        isMediaViewerRoute(target) -> {
                            fadeIn(animationSpec = InChatMotion.effects(160)) +
                                scaleIn(
                                    initialScale = 0.88f,
                                    animationSpec = InChatMotion.mediaViewerSpring(),
                                )
                        }
                        isConversationRoute(initial) || isConversationRoute(target) -> {
                            slideInHorizontally(
                                initialOffsetX = { width -> width },
                                animationSpec = InChatMotion.navigationOffsetSpring()
                            ) + scaleIn(
                                initialScale = 0.94f,
                                animationSpec = InChatMotion.navigationSpring()
                            ) + fadeIn(animationSpec = InChatMotion.effects(150))
                        }
                        else -> {
                            fadeIn(animationSpec = InChatMotion.effects(180)) +
                                slideInHorizontally(
                                    initialOffsetX = { width -> width / 6 },
                                    animationSpec = InChatMotion.navigationOffsetSpring()
                                ) +
                                scaleIn(
                                    initialScale = 0.92f,
                                    animationSpec = InChatMotion.navigationSpring()
                                )
                        }
                    }
                },
                exitTransition = {
                    val target = targetState.destination.route
                    val initial = initialState.destination.route
                    when {
                        isMediaViewerRoute(target) -> {
                            fadeOut(animationSpec = InChatMotion.effects(150)) +
                                scaleOut(
                                    targetScale = 0.94f,
                                    animationSpec = InChatMotion.mediaViewerSpring(),
                                )
                        }
                        isConversationRoute(initial) || isConversationRoute(target) -> {
                            slideOutHorizontally(
                                targetOffsetX = { width -> -width / 5 },
                                animationSpec = InChatMotion.navigationOffsetSpring()
                            ) + scaleOut(
                                targetScale = 0.94f,
                                animationSpec = InChatMotion.navigationSpring()
                            ) + fadeOut(animationSpec = InChatMotion.effects(160))
                        }
                        else -> {
                            fadeOut(animationSpec = InChatMotion.effects(150)) +
                                slideOutHorizontally(
                                    targetOffsetX = { width -> -width / 10 },
                                    animationSpec = InChatMotion.navigationOffsetSpring()
                                ) +
                                scaleOut(
                                    targetScale = 0.95f,
                                    animationSpec = InChatMotion.navigationSpring()
                                )
                        }
                    }
                },
                popEnterTransition = {
                    val target = targetState.destination.route
                    val initial = initialState.destination.route
                    when {
                        isMediaViewerRoute(initial) -> {
                            fadeIn(animationSpec = InChatMotion.effects(160)) +
                                scaleIn(
                                    initialScale = 0.94f,
                                    animationSpec = InChatMotion.mediaViewerSpring(),
                                )
                        }
                        isConversationRoute(initial) || isConversationRoute(target) -> {
                            slideInHorizontally(
                                initialOffsetX = { width -> -width / 5 },
                                animationSpec = InChatMotion.navigationOffsetSpring()
                            ) + scaleIn(
                                initialScale = 0.94f,
                                animationSpec = InChatMotion.navigationSpring()
                            ) + fadeIn(animationSpec = InChatMotion.effects(160))
                        }
                        else -> {
                            fadeIn(animationSpec = InChatMotion.effects(180)) +
                                slideInHorizontally(
                                    initialOffsetX = { width -> -width / 10 },
                                    animationSpec = InChatMotion.navigationOffsetSpring()
                                ) +
                                scaleIn(
                                    initialScale = 0.95f,
                                    animationSpec = InChatMotion.navigationSpring()
                                )
                        }
                    }
                },
                popExitTransition = {
                    val target = targetState.destination.route
                    val initial = initialState.destination.route
                    when {
                        isMediaViewerRoute(initial) -> {
                            fadeOut(animationSpec = InChatMotion.effects(140)) +
                                scaleOut(
                                    targetScale = 0.88f,
                                    animationSpec = InChatMotion.mediaViewerSpring(),
                                )
                        }
                        isConversationRoute(initial) || isConversationRoute(target) -> {
                            slideOutHorizontally(
                                targetOffsetX = { width -> width },
                                animationSpec = InChatMotion.navigationOffsetSpring()
                            ) + scaleOut(
                                targetScale = 0.95f,
                                animationSpec = InChatMotion.navigationSpring()
                            ) + fadeOut(animationSpec = InChatMotion.effects(150))
                        }
                        else -> {
                            fadeOut(animationSpec = InChatMotion.effects(160)) +
                                slideOutHorizontally(
                                    targetOffsetX = { width -> width / 6 },
                                    animationSpec = InChatMotion.navigationOffsetSpring()
                                ) +
                                scaleOut(
                                    targetScale = 0.92f,
                                    animationSpec = InChatMotion.navigationSpring()
                                )
                        }
                    }
                },
                predictivePopEnterTransition = { _ ->
                    val target = targetState.destination.route
                    val initial = initialState.destination.route
                    when {
                        isMediaViewerRoute(initial) -> {
                            fadeIn(animationSpec = InChatMotion.effects(160)) +
                                scaleIn(
                                    initialScale = 0.94f,
                                    animationSpec = InChatMotion.mediaViewerSpring(),
                                )
                        }
                        isConversationRoute(initial) || isConversationRoute(target) -> {
                            slideInHorizontally(
                                initialOffsetX = { width -> -width / 5 },
                                animationSpec = InChatMotion.navigationOffsetSpring()
                            ) + scaleIn(
                                initialScale = 0.94f,
                                animationSpec = InChatMotion.navigationSpring()
                            ) + fadeIn(animationSpec = InChatMotion.effects(160))
                        }
                        else -> {
                            fadeIn(animationSpec = InChatMotion.effects(180)) +
                                slideInHorizontally(
                                    initialOffsetX = { width -> -width / 10 },
                                    animationSpec = InChatMotion.navigationOffsetSpring()
                                ) +
                                scaleIn(
                                    initialScale = 0.95f,
                                    animationSpec = InChatMotion.navigationSpring()
                                )
                        }
                    }
                },
                predictivePopExitTransition = { _ ->
                    val target = targetState.destination.route
                    val initial = initialState.destination.route
                    if (isMediaViewerRoute(initial)) {
                        fadeOut(animationSpec = InChatMotion.effects(140)) +
                            scaleOut(
                                targetScale = 0.88f,
                                animationSpec = InChatMotion.mediaViewerSpring(),
                            )
                    } else if (
                        isConversationRoute(initial) ||
                        isConversationRoute(target)
                    ) {
                        slideOutHorizontally(
                            targetOffsetX = { width -> width },
                            animationSpec = InChatMotion.navigationOffsetSpring()
                        ) + scaleOut(
                            targetScale = 0.95f,
                            animationSpec = InChatMotion.navigationSpring()
                        ) + fadeOut(animationSpec = InChatMotion.effects(150))
                    } else {
                        fadeOut(animationSpec = InChatMotion.effects(160)) +
                            slideOutHorizontally(
                                targetOffsetX = { width -> width / 6 },
                                animationSpec = InChatMotion.navigationOffsetSpring()
                            ) +
                            scaleOut(
                                targetScale = 0.92f,
                                animationSpec = InChatMotion.navigationSpring()
                            )
                    }
                },

                modifier = Modifier.fillMaxSize()
            ) {

            /*
             * ==================================================
             * HOME
             * ==================================================
             */

            composable(
                "home"
            ) {

                // This destination-level handler is registered after NavHost's
                // own handler, so Back cannot pop the start destination.
                BackHandler {
                    handleBack()
                }

                Box(
                    modifier = Modifier.fillMaxSize()
                ) {
                    MainTabPager(

                        pagerState =
                            pagerState,

                        uid =
                            uid,

                        username =
                            username,

                        authViewModel =
                            authViewModel,

                        homeViewModel =
                            homeViewModel,

                        navController =
                            navController,

                        searchFocusRequest =
                            searchFocusRequest,

                        homeSelectionMode =
                            isHomeSelectionMode,

                        onHomeSelectionModeChange = { enabled ->
                            isHomeSelectionMode = enabled
                        },
                        onBeforeConversationOpen = {
                            dismissKeyboardBeforeOpeningConversation()
                        }
                    )

                    AnimatedVisibility(
                        visible = !isHomeSelectionMode,
                        modifier = Modifier.align(Alignment.BottomCenter),
                        enter = slideInVertically(
                            initialOffsetY = { it / 2 },
                            animationSpec = InChatMotion.navigationOffsetSpring()
                        ) + scaleIn(
                            initialScale = 0.92f,
                            animationSpec = InChatMotion.navigationSpring()
                        ) + fadeIn(animationSpec = InChatMotion.effects(160)),
                        exit = slideOutVertically(
                            targetOffsetY = { it },
                            animationSpec = InChatMotion.navigationOffsetSpring()
                        ) + scaleOut(
                            targetScale = 0.92f,
                            animationSpec = InChatMotion.navigationSpring()
                        ) + fadeOut(animationSpec = InChatMotion.effects(140))
                    ) {
                        InChatBottomBar(
                            pagerState = pagerState,
                            onPageSelected = { page ->
                                navigationScope.launch {
                                    pagerState.animateScrollToPage(
                                        page = page,
                                        animationSpec = InChatMotion.pagerSpring()
                                    )
                                }
                            }
                        )
                    }
                }
            }

            /*
             * ==================================================
             * PROFILE PHOTO EDITOR
             * ==================================================
             */

            composable(
                "profile_photo"
            ) {

                val repository =
                    remember {
                        UserRepository()
                    }

                val coroutineScope =
                    rememberCoroutineScope()

                var currentPhotoData by
                remember {
                    mutableStateOf("")
                }

                var isLoadingPhoto by
                remember {
                    mutableStateOf(true)
                }

                var isSavingPhoto by
                remember {
                    mutableStateOf(false)
                }

                LaunchedEffect(
                    uid
                ) {

                    isLoadingPhoto =
                        true

                    val user =
                        repository
                            .getUserByIdFast(
                                uid
                            )

                    if (
                        user != null
                    ) {

                        currentPhotoData =
                            user
                                .profilePhotoData
                                .ifBlank {
                                    user.profilePhotoUrl
                                }
                    }

                    isLoadingPhoto =
                        false
                }

                if (
                    isLoadingPhoto
                ) {

                    Box(

                        modifier =
                            Modifier.fillMaxSize(),

                        contentAlignment =
                            Alignment.Center
                    ) {

                        InChatLoadingIndicator(size = 40.dp)
                    }

                } else {

                    ProfilePhotoScreen(

                        currentPhotoData =
                            currentPhotoData,

                        onBackClick = {

                            if (
                                !isSavingPhoto
                            ) {

                                handleBack()
                            }
                        },

                        onSavePhoto = {
                                photoBytes ->

                            if (
                                !isSavingPhoto
                            ) {

                                isSavingPhoto =
                                    true

                                coroutineScope.launch {

                                    repository
                                        .uploadProfilePhoto(
                                            uid =
                                                uid,

                                            photoBytes =
                                                photoBytes
                                        )
                                        .onSuccess {

                                            isSavingPhoto =
                                                false

                                            handleBack()
                                        }
                                        .onFailure {

                                            isSavingPhoto =
                                                false
                                        }
                                }
                            }
                        },

                        onRemovePhoto = {

                            if (
                                !isSavingPhoto
                            ) {

                                isSavingPhoto =
                                    true

                                coroutineScope.launch {

                                    repository
                                        .removeProfilePhoto(
                                            uid =
                                                uid
                                        )
                                        .onSuccess {

                                            isSavingPhoto =
                                                false

                                            handleBack()
                                        }
                                        .onFailure {

                                            isSavingPhoto =
                                                false
                                        }
                                }
                            }
                        },

                        isSaving =
                            isSavingPhoto
                    )
                }
            }

            /*
             * ==================================================
             * EDIT PROFILE
             * ==================================================
             */

            composable(
                "edit_profile"
            ) {

                EditProfileScreen(

                    username =
                        username,

                    uid =
                        uid,

                    currentDisplayName =
                        authViewModel
                            .displayName
                            .value,

                    currentBio =
                        authViewModel
                            .bio
                            .value,

                    onBackClick = {

                        handleBack()
                    },

                    onProfileSaved = {
                            savedUsername,
                            savedDisplayName,
                            savedBio ->

                        authViewModel
                            .applySavedProfileState(
                                username =
                                    savedUsername,

                                displayName =
                                    savedDisplayName,

                                bio =
                                    savedBio
                            )

                        handleBack()
                    },

                    onProfilePhotoClick = {
                        navController.navigate("profile_photo") {
                            launchSingleTop = true
                        }
                    }
                )
            }

            composable(
                "saved_messages"
            ) { entry ->
                val openSearchTrigger by entry.savedStateHandle
                    .getStateFlow("open_saved_search", 0)
                    .collectAsState()
                SavedMessagesScreen(
                    currentUserId = uid,
                    currentNickname = username,
                    onBackClick = { handleBack() },
                    onChatInfoClick = {
                        navController.navigate("saved_messages_info") {
                            launchSingleTop = true
                        }
                    },
                    openSearchTrigger = openSearchTrigger,
                    onOpenPrivateChat = { targetUser ->
                        dismissKeyboardBeforeOpeningConversation()
                        val encodedName = Uri.encode(targetUser.username)
                        navController.navigate(
                            "chat/${targetUser.uid}?otherUserNickname=$encodedName"
                        ) {
                            launchSingleTop = true
                        }
                    },
                )
            }

            composable(
                "saved_messages_info"
            ) {
                SavedMessagesInfoScreen(
                    currentUserId = uid,
                    onBackClick = { handleBack() },
                    onSearchClick = {
                        val prevHandle = navController.previousBackStackEntry?.savedStateHandle
                        val nextCount = (prevHandle?.get<Int>("open_saved_search") ?: 0) + 1
                        prevHandle?.set("open_saved_search", nextCount)
                        handleBack()
                    },
                )
            }

            composable(
                "call_history"
            ) {
                CallHistoryScreen(
                    uid = uid,
                    username = username,
                    authViewModel = authViewModel,
                    onBackClick = { handleBack() },
                    onOpenChat = { peerUid, peerName ->
                        dismissKeyboardBeforeOpeningConversation()
                        val encodedName = Uri.encode(peerName)
                        navController.navigate(
                            "chat/$peerUid?otherUserNickname=$encodedName"
                        ) {
                            launchSingleTop = true
                        }
                    },
                )
            }

            /*
             * ==================================================
             * SETTINGS
             * ==================================================
             */

            composable(
                "settings"
            ) {

                SettingsScreen(
                    username = username,
                    uid = uid,
                    authViewModel = authViewModel,
                    onBackClick = { handleBack() },
                    onAccountSecurityClick = {
                        navController.navigate("account_security") {
                            launchSingleTop = true
                        }
                    },
                    onDevicesClick = {
                        navController.navigate("devices") {
                            launchSingleTop = true
                        }
                    },
                    onPrivacyClick = {
                        navController.navigate("privacy_settings") {
                            launchSingleTop = true
                        }
                    },
                    onNotificationsClick = {
                        navController.navigate("notification_settings") {
                            launchSingleTop = true
                        }
                    },
                    onStorageMediaClick = {
                        navController.navigate("storage_and_media") {
                            launchSingleTop = true
                        }
                    },
                    onChatBackupClick = {
                        navController.navigate("chat_backup") {
                            launchSingleTop = true
                        }
                    },
                    onColorPaletteClick = {
                        navController.navigate("chat_preferences") {
                            launchSingleTop = true
                        }
                    },
                    onAppUpdatesClick = {
                        navController.navigate("app_updates") {
                            launchSingleTop = true
                        }
                    },
                    onAboutClick = {
                        navController.navigate("about") {
                            launchSingleTop = true
                        }
                    }
                )
            }

            composable("account_security") {
                AccountSecurityScreen(
                    username = username,
                    uid = uid,
                    authViewModel = authViewModel,
                    onBackClick = { handleBack() },
                    onChangePasswordClick = {
                        navController.navigate("change_password") {
                            launchSingleTop = true
                        }
                    },
                    onPasswordRecoveryClick = {
                        navController.navigate("password_recovery") {
                            launchSingleTop = true
                        }
                    },
                    onDevicesClick = {
                        navController.navigate("devices") {
                            launchSingleTop = true
                        }
                    },
                    onDeviceTransferClick = {
                        navController.navigate("device_transfer") {
                            launchSingleTop = true
                        }
                    },
                    onDeleteAccountClick = {
                        navController.navigate("delete_account") {
                            launchSingleTop = true
                        }
                    }
                )
            }

            composable("delete_account") {
                DeleteAccountScreen(
                    username = username,
                    authViewModel = authViewModel,
                    onBackClick = { handleBack() }
                )
            }

            composable("change_password") {
                ChangePasswordScreen(
                    authViewModel = authViewModel,
                    onBackClick = { handleBack() },
                    onForgotPasswordClick = {
                        navController.navigate("password_recovery") {
                            launchSingleTop = true
                        }
                    }
                )
            }

            composable("password_recovery") {
                PasswordRecoveryScreen(
                    authViewModel = authViewModel,
                    onBackClick = { handleBack() }
                )
            }

            composable("chat_preferences") {
                ChatPreferencesScreen(
                    onBackClick = { handleBack() },
                    onThemeClick = {
                        navController.navigate("color_palette?openWallpaper=false") {
                            launchSingleTop = true
                        }
                    },
                    onWallpaperClick = {
                        navController.navigate("color_palette?openWallpaper=true") {
                            launchSingleTop = true
                        }
                    },
                )
            }

            composable(
                route = "color_palette?openWallpaper={openWallpaper}",
                arguments = listOf(
                    navArgument("openWallpaper") {
                        type = NavType.BoolType
                        defaultValue = false
                    }
                ),
            ) { entry ->
                val openWallpaper = entry.arguments?.getBoolean("openWallpaper") ?: false
                ColorPaletteScreen(
                    onBackClick = { handleBack() },
                    openWallpaperTab = openWallpaper,
                )
            }

            composable("notification_settings") {
                NotificationSettingsScreen(
                    onBackClick = { handleBack() }
                )
            }

            composable("storage_and_media") {
                StorageAndMediaScreen(
                    onBackClick = { handleBack() }
                )
            }

            composable("chat_backup") {
                ChatBackupScreen(
                    uid = uid,
                    onBackClick = { handleBack() }
                )
            }

            composable("app_updates") {
                AppUpdateScreen(
                    onBackClick = { handleBack() }
                )
            }

            composable("about") {
                AboutScreen(
                    onBackClick = { handleBack() }
                )
            }

            composable("device_transfer") {
                DeviceTransferScreen(
                    uid = uid,
                    onBackClick = { handleBack() }
                )
            }

            composable("devices") {
                DevicesScreen(
                    uid = uid,
                    onBackClick = { handleBack() },
                    onDeviceTransferClick = {
                        navController.navigate("device_transfer") {
                            launchSingleTop = true
                        }
                    },
                )
            }

            /*
             * ==================================================
             * PRIVACY SETTINGS
             * ==================================================
             */

            composable(
                "privacy_settings"
            ) {

                PrivacySettingsScreen(

                    uid =
                        uid,

                    onBackClick = {

                        handleBack()
                    },

                    onBlockedUsersClick = {
                        navController.navigate("blocked_users") {
                            launchSingleTop = true
                        }
                    },
                )
            }

            composable(
                "blocked_users"
            ) {
                BlockedUsersScreen(
                    uid = uid,
                    currentNickname = username,
                    onBackClick = { handleBack() },
                    onOpenPrivateChat = { targetUser ->
                        dismissKeyboardBeforeOpeningConversation()
                        val encodedName = Uri.encode(targetUser.username)
                        navController.navigate(
                            "chat/${targetUser.uid}?otherUserNickname=$encodedName"
                        ) {
                            launchSingleTop = true
                        }
                    },
                )
            }

            /*
             * ==================================================
             * PUBLIC PROFILE
             * ==================================================
             */

            composable(

                route =
                    "profile?username={username}&uid={uid}",

                deepLinks =
                    listOf(

                        navDeepLink {

                            uriPattern =
                                "https://inchat.app/user/{username}"
                        },

                        navDeepLink {

                            uriPattern =
                                "inchat://user/{username}"
                        }
                    ),

                arguments =
                    listOf(

                        navArgument(
                            "username"
                        ) {

                            type =
                                NavType.StringType

                            defaultValue =
                                ""
                        },

                        navArgument(
                            "uid"
                        ) {

                            type =
                                NavType.StringType

                            defaultValue =
                                ""
                        }
                    )

            ) { publicProfileBackStackEntry ->

                val otherUsername =
                    publicProfileBackStackEntry
                        .arguments
                        ?.getString(
                            "username"
                        )
                        .orEmpty()

                val otherUserId =
                    publicProfileBackStackEntry
                        .arguments
                        ?.getString(
                            "uid"
                        )
                        .orEmpty()

                val publicProfileViewModel:
                        PublicProfileViewModel =
                    viewModel(
                        publicProfileBackStackEntry
                    )

                PublicProfileScreen(

                    username =
                        otherUsername,

                    userId =
                        otherUserId,

                    viewModel =
                        publicProfileViewModel,

                    onStartChatClick = {
                            user ->

                        val encodedName =
                            Uri.encode(
                                user.username
                            )

                        navController.navigate(
                            "chat/${user.uid}" +
                                    "?otherUserNickname=$encodedName"
                        ) {

                            popUpTo(
                                "home"
                            )
                        }
                    },

                    onBackClick = {

                        handleBack()
                    }
                )
            }

            /*
             * ==================================================
             * NEW MESSAGE
             * ==================================================
             */

            composable(
                "new_message"
            ) {
                NewMessageScreen(
                    currentUserId = uid,
                    onBackClick = {
                        handleBack()
                    },
                    onUserClick = { user ->
                        dismissKeyboardBeforeOpeningConversation()
                        val encodedName = Uri.encode(user.username)
                        navController.navigate(
                            "chat/${user.uid}?otherUserNickname=$encodedName"
                        ) {
                            popUpTo("new_message") {
                                inclusive = true
                            }
                        }
                    },
                    onSavedMessagesClick = {
                        dismissKeyboardBeforeOpeningConversation()
                        navController.navigate("saved_messages") {
                            popUpTo("new_message") {
                                inclusive = true
                            }
                        }
                    }
                )
            }

            /*
             * ==================================================
             * CREATE GROUP
             * ==================================================
             */

            composable(
                "create_group"
            ) {

                CreateGroupScreen(
                    currentUserId =
                        uid,

                    onBackClick = {
                        handleBack()
                    },

                    onGroupCreated = { groupId ->
                        dismissKeyboardBeforeOpeningConversation()
                        navController.navigate(
                            "group_chat/" +
                                    groupId
                        ) {
                            popUpTo(
                                "create_group"
                            ) {
                                inclusive = true
                            }
                        }
                    }
                )
            }

            /*
             * ==================================================
             * GROUP CHAT
             * ==================================================
             */

            composable(
                route =
                    "group_chat/{chatId}?focusMessageId={focusMessageId}",
                arguments =
                    listOf(
                        navArgument("chatId") {
                            type =
                                NavType.StringType
                        },
                        navArgument("focusMessageId") {
                            type = NavType.StringType
                            defaultValue = ""
                        }
                    )
            ) { entry ->

                val groupId =
                    entry.arguments
                        ?.getString(
                            "chatId"
                        )
                        .orEmpty()

                val focusMessageId =
                    entry.arguments
                        ?.getString("focusMessageId")
                        .orEmpty()
                        .ifBlank { null }

                val groupChatViewModel:
                        GroupChatViewModel =
                    viewModel(
                        entry
                    )

                CompositionLocalProvider(
                    LocalAudioPlaybackSource provides AudioPlaybackSource(
                        title = "Group voice note",
                        chatRoute = "group_chat/$groupId",
                    )
                ) {
                GroupChatScreen(
                    currentUserId =
                        uid,

                    currentNickname =
                        username,

                    groupId =
                        groupId,

                    groupViewModel =
                        groupChatViewModel,

                    initialFocusMessageId = focusMessageId,

                    onBackClick = {
                        handleBack()
                    },

                    onGroupInfoClick = {
                        navController.navigate(
                            "group_info/" + groupId
                        )
                    },

                    onOpenPrivateChat = { targetUser ->
                        dismissKeyboardBeforeOpeningConversation()
                        val encodedName = Uri.encode(targetUser.username)
                        navController.navigate(
                            "chat/${targetUser.uid}?otherUserNickname=$encodedName"
                        ) {
                            launchSingleTop = true
                        }
                    }
                )
                }
            }

            /*
             * ==================================================
             * GROUP INFO
             * ==================================================
             */

            composable(
                route = "group_info/{chatId}",
                arguments = listOf(
                    navArgument("chatId") {
                        type = NavType.StringType
                    }
                )
            ) { entry ->
                val infoGroupId =
                    entry.arguments
                        ?.getString("chatId")
                        .orEmpty()

                GroupInfoScreen(
                    currentUserId = uid,
                    groupId = infoGroupId,
                    onBackClick = {
                        handleBack()
                    },
                    onGroupLeft = {
                        handleBackToHome()
                    },
                    onOpenPrivateChat = { targetUser ->
                        dismissKeyboardBeforeOpeningConversation()
                        val encodedName = Uri.encode(targetUser.username)
                        navController.navigate(
                            "chat/${targetUser.uid}?otherUserNickname=$encodedName"
                        ) {
                            launchSingleTop = true
                        }
                    },
                    onViewMoreMediaClick = { initialTab ->
                        navController.navigate(
                            "group_shared_media/$infoGroupId?initialTab=$initialTab"
                        ) {
                            launchSingleTop = true
                        }
                    },
                    onJumpToMessage = { messageId ->
                        val encodedMessageId = Uri.encode(messageId)
                        navController.navigate(
                            "group_chat/$infoGroupId?focusMessageId=$encodedMessageId"
                        ) {
                            popUpTo("home") { inclusive = false }
                            launchSingleTop = true
                        }
                    },
                )
            }

            composable(
                route = "group_shared_media/{chatId}?initialTab={initialTab}",
                arguments = listOf(
                    navArgument("chatId") {
                        type = NavType.StringType
                    },
                    navArgument("initialTab") {
                        type = NavType.IntType
                        defaultValue = 0
                    },
                ),
            ) { entry ->
                val mediaGroupId = entry.arguments?.getString("chatId").orEmpty()
                val initialTab = entry.arguments?.getInt("initialTab") ?: 0
                val mediaGroupViewModel: GroupChatViewModel = viewModel(entry)

                GroupSharedMediaScreen(
                    currentUserId = uid,
                    groupId = mediaGroupId,
                    initialTab = initialTab,
                    groupViewModel = mediaGroupViewModel,
                    onBackClick = { handleBack() },
                    onJumpToMessage = { messageId ->
                        val encodedMessageId = Uri.encode(messageId)
                        navController.navigate(
                            "group_chat/$mediaGroupId?focusMessageId=$encodedMessageId"
                        ) {
                            popUpTo("home") { inclusive = false }
                            launchSingleTop = true
                        }
                    },
                )
            }

            /*
             * ==================================================
             * CHAT INFO
             * ==================================================
             */

            composable(

                route =
                    "chat_info/{otherUserId}" +
                            "?otherUserNickname={otherUserNickname}",

                arguments =
                    listOf(
                        navArgument("otherUserId") {
                            type = NavType.StringType
                        },
                        navArgument("otherUserNickname") {
                            type = NavType.StringType
                            defaultValue = ""
                        }
                    )

            ) { entry ->

                val infoUserId = entry.arguments?.getString("otherUserId").orEmpty()
                val infoUsername = entry.arguments?.getString("otherUserNickname").orEmpty()
                val infoChatViewModel: ChatViewModel = viewModel(entry)

                ChatInfoScreen(
                    currentUserId = uid,
                    otherUserId = infoUserId,
                    otherUserNickname = infoUsername,
                    chatViewModel = infoChatViewModel,
                    onBackClick = { handleBack() },
                    currentNickname = username,
                    onViewMoreMediaClick = { initialTab ->
                        val encodedName = Uri.encode(infoUsername)
                        navController.navigate(
                            "chat_shared_media/$infoUserId?otherUserNickname=$encodedName&initialTab=$initialTab"
                        ) {
                            launchSingleTop = true
                        }
                    },
                    onJumpToMessage = { messageId ->
                        val encodedName = Uri.encode(infoUsername)
                        val encodedMessageId = Uri.encode(messageId)
                        navController.navigate(
                            "chat/$infoUserId?otherUserNickname=$encodedName&focusMessageId=$encodedMessageId"
                        ) {
                            popUpTo("home") { inclusive = false }
                            launchSingleTop = true
                        }
                    },
                )
            }

            composable(
                route =
                    "chat_shared_media/{otherUserId}" +
                            "?otherUserNickname={otherUserNickname}&initialTab={initialTab}",
                arguments = listOf(
                    navArgument("otherUserId") {
                        type = NavType.StringType
                    },
                    navArgument("otherUserNickname") {
                        type = NavType.StringType
                        defaultValue = ""
                    },
                    navArgument("initialTab") {
                        type = NavType.IntType
                        defaultValue = 0
                    },
                ),
            ) { entry ->
                val mediaUserId = entry.arguments?.getString("otherUserId").orEmpty()
                val mediaUsername = entry.arguments?.getString("otherUserNickname").orEmpty()
                val initialTab = entry.arguments?.getInt("initialTab") ?: 0
                val mediaChatViewModel: ChatViewModel = viewModel(entry)

                ChatSharedMediaScreen(
                    currentUserId = uid,
                    otherUserId = mediaUserId,
                    otherUserNickname = mediaUsername,
                    initialTab = initialTab,
                    chatViewModel = mediaChatViewModel,
                    onBackClick = { handleBack() },
                    onJumpToMessage = { messageId ->
                        val encodedName = Uri.encode(mediaUsername)
                        val encodedMessageId = Uri.encode(messageId)
                        navController.navigate(
                            "chat/$mediaUserId?otherUserNickname=$encodedName&focusMessageId=$encodedMessageId"
                        ) {
                            popUpTo("home") { inclusive = false }
                            launchSingleTop = true
                        }
                    },
                )
            }

            /*
             * ==================================================
             * CHAT
             * ==================================================
             */

            composable(

                route =
                    "chat/{otherUserId}" +
                            "?otherUserNickname={otherUserNickname}&focusMessageId={focusMessageId}",

                arguments =
                    listOf(

                        navArgument(
                            "otherUserId"
                        ) {

                            type =
                                NavType.StringType
                        },

                        navArgument(
                            "otherUserNickname"
                        ) {

                            type =
                                NavType.StringType

                            defaultValue =
                                ""
                        },

                        navArgument("focusMessageId") {
                            type = NavType.StringType
                            defaultValue = ""
                        }
                    )

            ) { chatBackStackEntry ->

                val otherUserId =
                    chatBackStackEntry
                        .arguments
                        ?.getString(
                            "otherUserId"
                        )
                        .orEmpty()

                val otherUserNickname =
                    chatBackStackEntry
                        .arguments
                        ?.getString(
                            "otherUserNickname"
                        )
                        .orEmpty()

                val focusMessageId =
                    chatBackStackEntry
                        .arguments
                        ?.getString("focusMessageId")
                        .orEmpty()
                        .ifBlank { null }

                val chatViewModel:
                        ChatViewModel =
                    viewModel(
                        chatBackStackEntry
                    )

                CompositionLocalProvider(
                    LocalAudioPlaybackSource provides AudioPlaybackSource(
                        title = otherUserNickname.ifBlank { "Voice message" },
                        chatRoute = "chat/$otherUserId?otherUserNickname=${Uri.encode(otherUserNickname)}",
                    )
                ) {
                ChatScreen(

                    currentUserId =
                        uid,

                    currentNickname =
                        username,

                    otherUserId =
                        otherUserId,

                    otherUserNickname =
                        otherUserNickname,

                    chatViewModel =
                        chatViewModel,

                    initialFocusMessageId = focusMessageId,

                    onBackClick = {
                        handleBack()
                    },

                    onChatInfoClick = {

                        val encodedUsername =
                            Uri.encode(
                                otherUserNickname
                            )

                        navController.navigate(
                            "chat_info/${otherUserId}" +
                                    "?otherUserNickname=$encodedUsername"
                        )
                    },

                    onOpenPrivateChat = { targetUser ->
                        dismissKeyboardBeforeOpeningConversation()
                        val encodedName = Uri.encode(targetUser.username)
                        navController.navigate(
                            "chat/${targetUser.uid}?otherUserNickname=$encodedName"
                        ) {
                            launchSingleTop = true
                        }
                    },
                )
                }
            }
        }
        }

        if (showRestoreBackupSheet) {
            RestoreBackupPromptSheet(
                uid = uid,
                onDismiss = { showRestoreBackupSheet = false },
                onRestoreComplete = {
                    showRestoreBackupSheet = false
                    android.widget.Toast.makeText(
                        context,
                        "Chat backup restored",
                        android.widget.Toast.LENGTH_SHORT,
                    ).show()
                },
            )
        }

        AnimatedVisibility(
            visible = showGlobalAudioBar,
            modifier = Modifier.align(Alignment.TopCenter),
            enter = slideInVertically(
                initialOffsetY = { -it },
                animationSpec = InChatMotion.navigationOffsetSpring(),
            ) + fadeIn(animationSpec = InChatMotion.effects(170)),
            exit = slideOutVertically(
                targetOffsetY = { -it },
                animationSpec = InChatMotion.navigationOffsetSpring(),
            ) + fadeOut(animationSpec = InChatMotion.effects(140)),
        ) {
            GlobalAudioPlaybackBar(
                audioState = audioPlaybackState,
                onOpenChat = { route ->
                    dismissKeyboardBeforeOpeningConversation()
                    navController.navigate(route) {
                        launchSingleTop = true
                    }
                },
            )
        }

        InAppNotificationBannerHost(
            currentUserId = uid,
            onBannerClick = { banner ->
                dismissKeyboardBeforeOpeningConversation()
                if (banner.isGroup) {
                    navController.navigate("group_chat/${banner.chatId}") {
                        launchSingleTop = true
                    }
                } else if (banner.otherUserId.isNotBlank()) {
                    val encodedNickname = Uri.encode(banner.senderName)
                    navController.navigate(
                        "chat/${banner.otherUserId}?otherUserNickname=$encodedNickname"
                    ) {
                        launchSingleTop = true
                    }
                }
            },
        )
    }
}

/*
 * ============================================================
 * MAIN TAB PAGER
 * ============================================================
 */
@OptIn(
    ExperimentalFoundationApi::class
)
@Composable
private fun MainTabPager(
    pagerState:
        PagerState,

    uid:
        String,

    username:
        String,

    authViewModel:
        AuthViewModel,

    homeViewModel:
        HomeViewModel,

    navController:
        NavHostController,

    searchFocusRequest:
        Int,

    homeSelectionMode:
        Boolean,

    onHomeSelectionModeChange:
        (Boolean) -> Unit,

    onBeforeConversationOpen:
        () -> Unit
) {

    val searchViewModel:
        SearchViewModel =
        viewModel()

    val userRepository = remember { UserRepository() }
    val currentDisplayName by authViewModel.displayName.collectAsState()
    var selectedSearchUser by remember { mutableStateOf<User?>(null) }

    val isKeyboardVisible =
        androidx.compose.foundation.layout.WindowInsets.ime
            .getBottom(LocalDensity.current) > 0

    HorizontalPager(

        state =
            pagerState,

        modifier =
            Modifier.fillMaxSize(),

        // Selection mode is a focused inbox task; prevent tab swipes while
        // its navigation dock is intentionally collapsed.
        userScrollEnabled =
            !homeSelectionMode && !(pagerState.currentPage == 1 && isKeyboardVisible),

        // Compose only the active tab at launch so opening a chat isn't
        // competing with idle neighbor-tab work.
        beyondViewportPageCount =
            0,

        pageSpacing =
            0.dp
    ) { page ->

        when (
            page
        ) {

            0 -> {

                HomeScreen(

                    authViewModel =
                        authViewModel,

                    homeViewModel =
                        homeViewModel,

                    onConversationClick = {
                            conversation ->
                        onBeforeConversationOpen()

                        if (
                            conversation.chatType ==
                            "group"
                        ) {

                            navController.navigate(
                                "group_chat/" +
                                        conversation.chatId
                            ) {
                                launchSingleTop = true
                            }

                        } else {
                            val displayTitle = userRepository
                                .getCachedUser(conversation.otherUserId)
                                ?.let { u -> u.displayName.trim().ifBlank { u.username.trim().removePrefix("@") } }
                                ?.takeIf(String::isNotBlank)
                                ?: conversation.otherUsername.trim().removePrefix("@").ifBlank { "InChat user" }
                            val encodedUsername =
                                Uri.encode(
                                    displayTitle
                                )

                            navController.navigate(
                                "chat/" +
                                        conversation.otherUserId +
                                        "?otherUserNickname=" +
                                        encodedUsername
                            ) {
                                launchSingleTop = true
                            }
                        }
                    },

                    onMessageSearchResultClick = { result ->
                        onBeforeConversationOpen()
                        val conversation = result.conversation
                        val encodedMessageId = Uri.encode(result.messageId)
                        if (conversation.chatType == "group") {
                            navController.navigate(
                                "group_chat/${conversation.chatId}?focusMessageId=$encodedMessageId"
                            ) {
                                launchSingleTop = true
                            }
                        } else {
                            val displayTitle = userRepository
                                .getCachedUser(conversation.otherUserId)
                                ?.let { u -> u.displayName.trim().ifBlank { u.username.trim().removePrefix("@") } }
                                ?.takeIf(String::isNotBlank)
                                ?: conversation.otherUsername.trim().removePrefix("@").ifBlank { "InChat user" }
                            val encodedUsername = Uri.encode(displayTitle)
                            navController.navigate(
                                "chat/${conversation.otherUserId}?otherUserNickname=$encodedUsername&focusMessageId=$encodedMessageId"
                            ) {
                                launchSingleTop = true
                            }
                        }
                    },

                    onNewMessageClick = {
                        navController.navigate("new_message") {
                            launchSingleTop = true
                        }
                    },

                    onCreateGroupClick = {
                        navController.navigate("create_group") {
                            launchSingleTop = true
                        }
                    },

                    homeSelectionMode = homeSelectionMode,
                    onSelectionModeChange = onHomeSelectionModeChange
                )
            }

            1 -> {

                SearchScreen(

                    currentUserId =
                        uid,

                    searchViewModel =
                        searchViewModel,

                    searchFocusRequest =
                        searchFocusRequest,

                    onUserClick = { user ->
                        selectedSearchUser = user
                    }
                )
            }

            2 -> {

                ProfileScreen(

                    username =
                        username,

                    uid =
                        uid,

                    authViewModel =
                        authViewModel,

                    onSettingsClick = {

                        navController.navigate(
                            "settings"
                        ) {

                            launchSingleTop =
                                true
                        }
                    },

                    onProfilePhotoClick = {

                        navController.navigate(
                            "profile_photo"
                        ) {

                            launchSingleTop =
                                true
                        }
                    },
                        
                        onEditProfileClick = {

                            navController.navigate(
                                "edit_profile"
                            ) {

                                launchSingleTop =
                                    true
                            }
                        },

                        onCallHistoryClick = {

                            navController.navigate(
                                "call_history"
                            ) {

                                launchSingleTop =
                                    true
                            }
                        },

                        onBlockedUsersClick = {

                            navController.navigate(
                                "blocked_users"
                            ) {

                                launchSingleTop =
                                    true
                            }
                        },

                        onSavedMessagesClick = {

                            navController.navigate(
                                "saved_messages"
                            ) {

                                launchSingleTop =
                                    true
                            }
                        },

                        onOpenScheduledChat = { entry ->
                            onBeforeConversationOpen()
                            if (entry.isGroup) {
                                navController.navigate(
                                    "group_chat/${entry.chatId}"
                                ) {
                                    launchSingleTop = true
                                }
                            } else if (entry.otherUserId.isNotBlank()) {
                                val encodedNickname = Uri.encode(entry.otherUserNickname)
                                navController.navigate(
                                    "chat/${entry.otherUserId}?otherUserNickname=$encodedNickname"
                                ) {
                                    launchSingleTop = true
                                }
                            }
                        }
                )
            }
        }
    }

    PublicProfileSheetHost(
        target = selectedSearchUser?.let { PublicProfileTarget.ByUser(it) },
        currentUserId = uid,
        currentNickname = currentDisplayName.trim().ifBlank { username },
        onStartChatClick = { resolvedUser ->
            selectedSearchUser = null
            onBeforeConversationOpen()
            val displayTitle = resolvedUser.displayName.trim().ifBlank { resolvedUser.username }
            val encodedUsername = Uri.encode(displayTitle)
            navController.navigate(
                "chat/${resolvedUser.uid}?otherUserNickname=$encodedUsername"
            ) {
                launchSingleTop = true
            }
        },
        onDismiss = { selectedSearchUser = null },
    )
}

/*
 * ============================================================
 * INCHAT BOTTOM NAVIGATION (EXPRESSIVE EXPANDING CAPSULE)
 * ============================================================
 */
@OptIn(
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
    ExperimentalLayoutApi::class,
)
@Composable
private fun InChatBottomBar(
    pagerState: PagerState,
    onPageSelected: (Int) -> Unit
) {
    val barContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh
    val activePillColor = MaterialTheme.colorScheme.primaryContainer
    val activeContentColor = MaterialTheme.colorScheme.onPrimaryContainer
    val inactiveCircleColor = MaterialTheme.colorScheme.surfaceContainerHighest
    val inactiveIconColor = MaterialTheme.colorScheme.onSurfaceVariant
    val spatialSpec = InChatMotion.tabSpring<Float>()

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.navigationBarsIgnoringVisibility)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            shape = CircleShape,
            color = barContainerColor,
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
            border = androidx.compose.foundation.BorderStroke(
                width = 1.dp,
                color = MaterialTheme.colorScheme.outlineVariant,
            ),
        ) {
            Row(
                modifier = Modifier.padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                bottomNavItems.forEachIndexed { index, item ->
                    val selected = pagerState.targetPage == index
                    val progress by animateFloatAsState(
                        targetValue = if (selected) 1f else 0f,
                        animationSpec = spatialSpec,
                        label = "bottomBarProgress_$index",
                    )
                    val interactionSource = remember { MutableInteractionSource() }
                    val isPressed by interactionSource.collectIsPressedAsState()
                    val pressScale by animateFloatAsState(
                        targetValue = if (isPressed) 0.94f else 1f,
                        animationSpec = spatialSpec,
                        label = "bottomBarPress_$index",
                    )
                    val expandedWidth = when (item.route) {
                        "home" -> 112.dp
                        "search" -> 120.dp
                        else -> 116.dp
                    }
                    val itemWidth = lerpDp(48.dp, expandedWidth, progress)
                    val itemBackground = lerp(inactiveCircleColor, activePillColor, progress)
                    val itemContentColor = lerp(inactiveIconColor, activeContentColor, progress)
                    val labelAlpha = ((progress - 0.25f) / 0.75f).coerceIn(0f, 1f)
                    val effectsSpec = InChatMotion.effectsSpring<Float>()

                    Box(
                        modifier = Modifier
                            .width(itemWidth)
                            .height(48.dp)
                            .graphicsLayer {
                                scaleX = pressScale
                                scaleY = pressScale
                            }
                            .clip(CircleShape)
                            .background(itemBackground)
                            .clickable(
                                interactionSource = interactionSource,
                                indication = null,
                                onClick = { onPageSelected(index) },
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                        ) {
                            AnimatedContent(
                                targetState = selected,
                                transitionSpec = {
                                    (fadeIn(animationSpec = effectsSpec) +
                                        scaleIn(
                                            initialScale = 0.74f,
                                            animationSpec = spatialSpec,
                                        ))
                                        .togetherWith(
                                            fadeOut(animationSpec = effectsSpec) +
                                                scaleOut(
                                                    targetScale = 0.82f,
                                                    animationSpec = effectsSpec,
                                                )
                                        )
                                        .using(SizeTransform(clip = false))
                                },
                                label = "bottomBarIcon_$index",
                            ) { isSelected ->
                                Icon(
                                    imageVector = if (isSelected) item.selectedIcon else item.unselectedIcon,
                                    contentDescription = item.label,
                                    tint = itemContentColor,
                                    modifier = Modifier.size(if (isSelected) 22.dp else 21.dp),
                                )
                            }

                            if (progress > 0.02f) {
                                Spacer(Modifier.width((7f * progress).dp))
                                Text(
                                    text = item.label,
                                    style = MaterialTheme.typography.labelLarge.copy(
                                        fontFamily = GoogleSansFlex,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        letterSpacing = 0.1.sp,
                                    ),
                                    color = itemContentColor,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Clip,
                                    modifier = Modifier.graphicsLayer {
                                        alpha = labelAlpha
                                        translationX = (1f - progress) * -6.dp.toPx()
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
