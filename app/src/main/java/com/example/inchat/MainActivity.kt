package com.example.inchat

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.Log
import androidx.fragment.app.FragmentActivity
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.core.content.ContextCompat
import com.example.inchat.data.repository.FirebaseServerClock
import com.example.inchat.crypto.DeviceIdentityRepository
import com.example.inchat.crypto.DeviceKeyDirectoryRepository
import com.example.inchat.crypto.SimpleE2eeKeyManager
import com.example.inchat.data.worker.EncryptedOlmDeviceWorkScheduler
import com.example.inchat.data.worker.EncryptedOlmForegroundInboxMonitor
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.example.inchat.calls.CallHistoryStore
import com.example.inchat.calls.CallNotificationHelper
import com.example.inchat.calls.InChatCallCoordinator
import com.example.inchat.ui.chat.ChatMuteStore
import com.example.inchat.ui.profile.ProfilePhotoCache
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import com.example.inchat.data.repository.PresenceRepository
import com.example.inchat.notification.InChatFirebaseMessagingService
import com.example.inchat.notification.ActiveConversationTracker
import com.example.inchat.ui.auth.AuthUiState
import com.example.inchat.ui.auth.AuthViewModel
import com.example.inchat.ui.auth.LoginScreen
import com.example.inchat.ui.auth.ResetPasswordScreen
import com.example.inchat.ui.auth.EmailVerificationScreen
import com.example.inchat.ui.auth.GoogleUsernameSetupScreen
import com.example.inchat.ui.components.InChatLoadingIndicator
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.inchat.ui.chat.ChatLockStore
import com.example.inchat.ui.home.HomeViewModel
import com.example.inchat.ui.navigation.InChatApp
import com.example.inchat.ui.navigation.NotificationChatTarget
import com.example.inchat.ui.settings.AppLockGateScreen
import com.example.inchat.ui.settings.AppLockStore
import com.example.inchat.ui.settings.ScreenSecurityStore
import com.example.inchat.ui.theme.InChatTheme
import kotlinx.coroutines.flow.MutableStateFlow

class MainActivity :
    FragmentActivity() {

    private val authViewModel:
            AuthViewModel by viewModels()

    private val homeViewModel:
            HomeViewModel by viewModels()

    private val notificationTarget =
        MutableStateFlow<NotificationChatTarget?>(
            null
        )

    private val profileDeepLinkUsername =
        MutableStateFlow<String?>(null)

    private val shortcutDestination =
        MutableStateFlow<String?>(null)

    private val pendingNotificationAcceptCallId =
        MutableStateFlow<String?>(null)

    private var isActivityStarted = false
    private var presenceUid: String? = null
    private val encryptedInboxAuthListener = FirebaseAuth.AuthStateListener { auth ->
        EncryptedOlmForegroundInboxMonitor.setAccount(
            context = applicationContext,
            accountUserId = auth.currentUser?.uid,
        )
    }

    override fun onStart() {
        super.onStart()
        isActivityStarted = true
        ActiveConversationTracker.setAppInForeground(true)
        InChatCallCoordinator.onAppForegroundChanged(this, true)
        val callStatus = InChatCallCoordinator.callState.value.status
        updateLockScreenCallFlags(
            callStatus == com.example.inchat.calls.CallStatus.INCOMING_RINGING ||
                callStatus == com.example.inchat.calls.CallStatus.CONNECTING ||
                callStatus == com.example.inchat.calls.CallStatus.ACTIVE
        )
        EncryptedOlmForegroundInboxMonitor.setForeground(this, true)
        FirebaseAuth.getInstance().addAuthStateListener(encryptedInboxAuthListener)
        presenceUid?.let(PresenceRepository::startPresence)
        AppLockStore.onAppForegrounded(
            applicationContext,
            presenceUid ?: FirebaseAuth.getInstance().currentUser?.uid,
        )
    }

    override fun onStop() {
        isActivityStarted = false
        FirebaseAuth.getInstance().removeAuthStateListener(encryptedInboxAuthListener)
        EncryptedOlmForegroundInboxMonitor.setForeground(this, false)
        if (!isChangingConfigurations) {
            PresenceRepository.stopPresence()
            ChatLockStore.clearSessionUnlocks()
            AppLockStore.onAppBackgrounded(
                applicationContext,
                presenceUid ?: FirebaseAuth.getInstance().currentUser?.uid,
            )
            com.example.inchat.notification.InAppNotificationCenter.dismiss()
        }
        ActiveConversationTracker.setAppInForeground(false)
        InChatCallCoordinator.onAppForegroundChanged(this, false)
        super.onStop()
    }

    override fun onCreate(
        savedInstanceState: Bundle?
    ) {

        super.onCreate(
            savedInstanceState
        )

        enableEdgeToEdge()

        handleNotificationIntent(
            intent
        )

        FirebaseAuth.getInstance().currentUser?.uid
            ?.takeIf { it.isNotBlank() }
            ?.let { uid ->
                homeViewModel.startConversationListener(uid)
                val appCtx = applicationContext
                CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                    ChatLockStore.loadForUser(appCtx, uid)
                    ChatMuteStore.loadForUser(appCtx, uid)
                    val logs = CallHistoryStore.loadAllForOwner(appCtx, uid)
                    val peerIds = logs.asSequence().map { it.peerUid }.filter { it.isNotBlank() }.distinct().take(20).toList()
                    if (peerIds.isNotEmpty()) {
                        ProfilePhotoCache.prewarmCacheForIds(peerIds)
                    }
                }
            }

        setContent {

            /*
             * Apply the actual InChat theme here.
             *
             * This makes the new monochrome Color.kt
             * and Typography.kt apply to the entire app.
             */
            InChatTheme {

                InChatRoot()
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun updateLockScreenCallFlags(showOverLockScreen: Boolean) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(showOverLockScreen)
            setTurnScreenOn(showOverLockScreen)
        } else {
            val flags = android.view.WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                android.view.WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON or
                android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
            if (showOverLockScreen) {
                window.addFlags(flags)
            } else {
                window.clearFlags(flags)
            }
        }
    }

    override fun onNewIntent(
        intent: Intent
    ) {

        super.onNewIntent(
            intent
        )

        setIntent(
            intent
        )

        handleNotificationIntent(
            intent
        )

    }

    private fun handleNotificationIntent(
        intent: Intent?
    ) {

        if (
            intent == null
        ) {

            return
        }

        if (intent.action == Intent.ACTION_VIEW) {
            val uri = intent.data
            if (uri?.scheme?.equals("inchat", ignoreCase = true) == true &&
                uri.host?.equals("shortcut", ignoreCase = true) == true
            ) {
                val path = uri.pathSegments.firstOrNull().orEmpty()
                when (path) {
                    "search" -> {
                        shortcutDestination.value = "search"
                        return
                    }
                    "new_message" -> {
                        shortcutDestination.value = "new_message"
                        return
                    }
                    "chat" -> {
                        val targetUid = uri.getQueryParameter("uid").orEmpty().trim()
                        val otherUserId = uri.getQueryParameter("otherUserId").orEmpty().trim()
                        val nickname = uri.getQueryParameter("nickname").orEmpty().trim()
                        val signedInUid = FirebaseAuth.getInstance().currentUser?.uid.orEmpty()
                        if (signedInUid.isNotBlank() &&
                            targetUid == signedInUid &&
                            otherUserId.isNotBlank() &&
                            otherUserId.matches(Regex("^[A-Za-z0-9_-]{1,128}$"))
                        ) {
                            notificationTarget.value = NotificationChatTarget(
                                recipientUserId = signedInUid,
                                chatId = "",
                                otherUserId = otherUserId,
                                otherUserNickname = nickname.take(40).ifBlank { "InChat user" },
                                isGroup = false,
                            )
                            return
                        }
                    }
                }
            }
            extractProfileUsername(uri)?.let { targetUsername ->
                profileDeepLinkUsername.value = targetUsername
                return
            }
        }

        val callAction = intent.getStringExtra(CallNotificationHelper.EXTRA_CALL_ACTION)
        if (callAction == CallNotificationHelper.ACTION_ACCEPT) {
            updateLockScreenCallFlags(true)
            val callId = intent.getStringExtra(CallNotificationHelper.EXTRA_CALL_ID).orEmpty()
            intent.removeExtra(CallNotificationHelper.EXTRA_CALL_ACTION)
            intent.removeExtra(CallNotificationHelper.EXTRA_CALL_ID)
            CallNotificationHelper.cancelIncomingCallNotification(this)
            val hasMic = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.RECORD_AUDIO,
            ) == PackageManager.PERMISSION_GRANTED
            if (hasMic) {
                InChatCallCoordinator.handleNotificationAction(this, callId, accept = true)
            } else {
                pendingNotificationAcceptCallId.value = callId
            }
            return
        }

        if (intent.data?.scheme?.equals("inchat", ignoreCase = true) == true &&
            intent.data?.host?.equals("call", ignoreCase = true) == true
        ) {
            updateLockScreenCallFlags(true)
        }

        val notificationType =
            intent.getStringExtra(
                InChatFirebaseMessagingService
                    .EXTRA_NOTIFICATION_TYPE
            )

        val recipientUserId =
            intent
                .getStringExtra(
                    InChatFirebaseMessagingService
                        .EXTRA_RECIPIENT_USER_ID
                )
                ?.trim()
                .orEmpty()

        val chatId =
            intent
                .getStringExtra(
                    InChatFirebaseMessagingService
                        .EXTRA_CHAT_ID
                )
                ?.trim()
                .orEmpty()

        val otherUserId =
            intent
                .getStringExtra(
                    InChatFirebaseMessagingService
                        .EXTRA_OTHER_USER_ID
                )
                ?.trim()
                .orEmpty()

        val otherUserNickname =
            intent
                .getStringExtra(
                    InChatFirebaseMessagingService
                        .EXTRA_OTHER_USER_NICKNAME
                )
                ?.trim()
                ?.removePrefix("@")
                .orEmpty()

        val isGroupNotification =
            notificationType ==
                    InChatFirebaseMessagingService
                        .NOTIFICATION_TYPE_GROUP

        val isChatNotification =
            notificationType ==
                    InChatFirebaseMessagingService
                        .NOTIFICATION_TYPE_CHAT

        if (!isGroupNotification && !isChatNotification) {
            return
        }

        if (
            recipientUserId.isBlank() ||
            chatId.isBlank() ||
            (isChatNotification && otherUserId.isBlank())
        ) {
            return
        }

        notificationTarget.value =
            NotificationChatTarget(
                recipientUserId = recipientUserId,
                chatId = chatId,
                otherUserId = otherUserId,
                otherUserNickname =
                    if (otherUserNickname.isNotBlank()) {
                        otherUserNickname
                    } else {
                        "InChat user"
                    },
                isGroup = isGroupNotification
            )
    }

    private fun extractProfileUsername(uri: Uri?): String? {
        if (uri == null) return null
        val scheme = uri.scheme?.lowercase().orEmpty()
        val host = uri.host?.lowercase().orEmpty()
        val segments = uri.pathSegments.orEmpty()

        val rawUsername = when {
            scheme == "inchat" && host == "user" -> segments.firstOrNull()
            (scheme == "https" || scheme == "http") &&
                (host == "inchat.app" || host == "www.inchat.app") &&
                segments.firstOrNull()?.equals("user", ignoreCase = true) == true -> {
                segments.getOrNull(1)
            }
            else -> null
        } ?: return null

        val cleaned = Uri.decode(rawUsername).trim().removePrefix("@")
        return cleaned.takeIf { it.isNotBlank() }
    }

@Composable
    private fun InChatRoot() {

        val uiState by
        authViewModel
            .uiState
            .collectAsState()

        val currentNotificationTarget by
        notificationTarget
            .collectAsState()

        val currentProfileDeepLinkUsername by
        profileDeepLinkUsername
            .collectAsState()

        val currentShortcutDestination by
        shortcutDestination
            .collectAsState()

        val appContext = LocalContext.current.applicationContext
        val loggedInUid = (uiState as? AuthUiState.LoggedIn)?.uid
        val isAppLocked by AppLockStore.isLocked.collectAsState()
        val screenSecurityByUid by ScreenSecurityStore.enabledByUid.collectAsState()
        val screenSecurityEnabled = loggedInUid?.let { screenSecurityByUid[it] } ?: false

        LaunchedEffect(loggedInUid) {
            if (loggedInUid != null) {
                ScreenSecurityStore.loadForUser(appContext, loggedInUid)
            } else {
                ScreenSecurityStore.applyToWindow(window, false)
            }
        }

        LaunchedEffect(loggedInUid, screenSecurityEnabled) {
            ScreenSecurityStore.applyToWindow(
                window = window,
                enabled = loggedInUid != null && screenSecurityEnabled,
            )
        }
        var appLockError by androidx.compose.runtime.remember(loggedInUid) {
            androidx.compose.runtime.mutableStateOf<String?>(null)
        }
        val callState by InChatCallCoordinator.callState.collectAsState()
        val pendingAcceptCallId by pendingNotificationAcceptCallId.collectAsState()

        val callMicPermissionLauncher = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.RequestPermission(),
        ) { granted ->
            val callId = pendingNotificationAcceptCallId.value
            pendingNotificationAcceptCallId.value = null
            if (callId != null) {
                InChatCallCoordinator.handleNotificationAction(
                    context = this@MainActivity,
                    callId = callId,
                    accept = granted,
                )
            }
        }

        LaunchedEffect(pendingAcceptCallId) {
            if (pendingAcceptCallId != null) {
                callMicPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            }
        }

        LaunchedEffect(callState.status) {
            val showOnLockScreen = callState.status != com.example.inchat.calls.CallStatus.IDLE
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                setShowWhenLocked(showOnLockScreen)
                setTurnScreenOn(showOnLockScreen)
            } else {
                @Suppress("DEPRECATION")
                if (showOnLockScreen) {
                    window.addFlags(
                        android.view.WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                            android.view.WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
                    )
                } else {
                    window.clearFlags(
                        android.view.WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                            android.view.WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
                    )
                }
            }
        }

        // Device identity publication and encrypted inbox work are app-managed.
        // They must not depend on opening a security settings screen.
        LaunchedEffect(loggedInUid) {
            val uid = loggedInUid ?: return@LaunchedEffect
            try {
                withContext(Dispatchers.IO) {
                    val auth = FirebaseAuth.getInstance()
                    check(auth.currentUser?.uid == uid) {
                        "Signed-in account changed before automatic device setup"
                    }
                    runCatching {
                        SimpleE2eeKeyManager.ensureMyPublicKeyPublished(uid)
                    }
                    val identity = DeviceIdentityRepository(appContext)
                    // Do not create a brand-new identity here: a clean install
                    // may still choose the optional encrypted identity transfer.
                    val existingDeviceId = identity.existingDeviceIdForDelivery()
                        ?: return@withContext
                    val directory = DeviceKeyDirectoryRepository(auth = auth)
                    val bundle = directory.ensureMyDevicePublished(identity)
                    check(bundle.deviceId == existingDeviceId) {
                        "The restored device identity changed during automatic setup"
                    }
                    check(auth.currentUser?.uid == uid) {
                        "Signed-in account changed during automatic device setup"
                    }
                    EncryptedOlmDeviceWorkScheduler.schedule(
                        context = appContext,
                        ownerUserId = uid,
                        deviceId = bundle.deviceId,
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                // The direct/group send coordinators retry provisioning before
                // sending; the next app start retries this background setup.
                Log.w(
                    "InChatDeviceSetup",
                    "Automatic encrypted-device setup could not finish; messaging will retry provisioning.",
                    failure,
                )
            }
        }

        var notificationPermissionRequested by
        androidx.compose.runtime.remember {
            androidx.compose.runtime.mutableStateOf(
                false
            )
        }

        LaunchedEffect(
            uiState
        ) {

            when (
                val state =
                    uiState
            ) {

                AuthUiState.Loading -> {
                    /*
                     * Nothing.
                     */
                }

                AuthUiState.LoggedOut,
                is AuthUiState.NeedsUsernameSetup,
                is AuthUiState.NeedsEmailVerification -> {

                    homeViewModel.startConversationListener("")

                    AppLockStore.resetForLogout()

                    presenceUid = null

                    FirebaseServerClock
                        .stop()

                    PresenceRepository
                        .stopPresence()
                }

                is AuthUiState.LoggedIn -> {

                    homeViewModel.startConversationListener(state.uid)

                    presenceUid = state.uid

                    FirebaseServerClock
                        .start()

                    if (isActivityStarted) {
                        PresenceRepository.startPresence(state.uid)
                    }
                }
            }
        }

        Surface(

            modifier =
                Modifier.fillMaxSize(),

            color =
                MaterialTheme
                    .colorScheme
                    .background
        ) {

            when (
                val state =
                    uiState
            ) {

                AuthUiState.Loading -> {

                    LoadingScreen()
                }

                AuthUiState.LoggedOut -> {
                    val authNavController = rememberNavController()
                    NavHost(
                        navController = authNavController,
                        startDestination = "login",
                    ) {
                        composable("login") {
                            LoginScreen(
                                authViewModel = authViewModel,
                                onForgotPasswordClick = { rawInput ->
                                    val encoded = Uri.encode(rawInput)
                                    authNavController.navigate("reset_password?email=$encoded") {
                                        launchSingleTop = true
                                    }
                                },
                            )
                        }
                        composable(
                            route = "reset_password?email={email}",
                            arguments = listOf(
                                navArgument("email") {
                                    type = NavType.StringType
                                    defaultValue = ""
                                },
                            ),
                        ) { backStackEntry ->
                            val initialEmail = backStackEntry.arguments?.getString("email").orEmpty()
                            ResetPasswordScreen(
                                authViewModel = authViewModel,
                                initialEmail = initialEmail,
                                onBackToLogin = { authNavController.popBackStack() },
                            )
                        }
                    }
                }

                is AuthUiState.NeedsUsernameSetup -> {

                    GoogleUsernameSetupScreen(
                        state =
                            state,

                        authViewModel =
                            authViewModel
                    )
                }

                is AuthUiState.NeedsEmailVerification -> {

                    EmailVerificationScreen(
                        state = state,
                        authViewModel = authViewModel
                    )
                }

                is AuthUiState.LoggedIn -> {

                    if (
                        !notificationPermissionRequested
                    ) {
                        notificationPermissionRequested =
                            true

                        NotificationPermissionRequest()
                    }

                    Box(modifier = Modifier.fillMaxSize()) {
                        InChatApp(

                            uid =
                                state.uid,

                            username =
                                state.username,

                            authViewModel =
                                authViewModel,

                            homeViewModel =
                                homeViewModel,

                            notificationTarget =
                                currentNotificationTarget,

                            onNotificationHandled = {

                                notificationTarget.value =
                                    null
                            },

                            profileDeepLinkUsername =
                                currentProfileDeepLinkUsername,

                            onProfileDeepLinkHandled = {
                                profileDeepLinkUsername.value = null
                            },

                            shortcutDestination = currentShortcutDestination,

                            onShortcutHandled = {
                                shortcutDestination.value = null
                            },
                        )

                        if (isAppLocked && callState.status == com.example.inchat.calls.CallStatus.IDLE) {
                            val focusManager = LocalFocusManager.current
                            val keyboardController = LocalSoftwareKeyboardController.current
                            LaunchedEffect(state.uid, isAppLocked) {
                                focusManager.clearFocus(force = true)
                                keyboardController?.hide()
                                appLockError = null
                                ChatLockStore.authenticateChatLock(
                                    context = this@MainActivity,
                                    title = "Unlock InChat",
                                    subtitle = "Confirm your fingerprint or device PIN",
                                    onSuccess = {
                                        appLockError = null
                                        AppLockStore.unlock(state.uid)
                                    },
                                    onError = { err -> appLockError = err },
                                )
                            }
                            AppLockGateScreen(
                                errorMessage = appLockError,
                                onUnlockClick = {
                                    appLockError = null
                                    ChatLockStore.authenticateChatLock(
                                        context = this@MainActivity,
                                        title = "Unlock InChat",
                                        subtitle = "Confirm your fingerprint or device PIN",
                                        onSuccess = {
                                            appLockError = null
                                            AppLockStore.unlock(state.uid)
                                        },
                                        onError = { err -> appLockError = err },
                                    )
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LoadingScreen() {

    Box(

        modifier =
            Modifier.fillMaxSize(),

        contentAlignment =
            Alignment.Center
    ) {

        InChatLoadingIndicator()
    }
}

@Composable
private fun NotificationPermissionRequest() {

    if (
        Build.VERSION.SDK_INT <
        Build.VERSION_CODES.TIRAMISU
    ) {

        return
    }

    val context =
        LocalContext.current

    val launcher =
        rememberLauncherForActivityResult(

            contract =
                ActivityResultContracts
                    .RequestPermission()

        ) {
            /*
             * Nothing.
             */
        }

    LaunchedEffect(
        context
    ) {

        val permission =
            Manifest.permission.POST_NOTIFICATIONS

        val alreadyGranted =
            ContextCompat
                .checkSelfPermission(
                    context,
                    permission
                ) ==
                    PackageManager.PERMISSION_GRANTED

        if (
            !alreadyGranted
        ) {

            launcher.launch(
                permission
            )
        }
    }
}