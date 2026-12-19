package com.example.inchat.ui.auth

import android.app.Application
import android.content.Context
import android.util.Log
import android.util.Patterns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.inchat.InChatApplication
import com.example.inchat.crypto.DeviceIdentityRepository
import com.example.inchat.data.repository.CloudflareWorkerConfig
import com.example.inchat.data.repository.UserRepository
import com.example.inchat.data.repository.UsernameAlreadyTakenException
import com.example.inchat.data.worker.FcmTokenRegistrationWorker
import com.google.firebase.auth.EmailAuthProvider
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import java.net.URL
import java.net.HttpURLConnection
import org.json.JSONObject
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.FirebaseTooManyRequestsException
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseAuthRecentLoginRequiredException
import com.google.firebase.auth.FirebaseAuthUserCollisionException
import com.google.firebase.auth.FirebaseAuthWeakPasswordException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import java.util.Locale

sealed interface AuthUiState {

    data object Loading : AuthUiState

    data object LoggedOut : AuthUiState

    data class LoggedIn(
        val uid: String,
        val username: String
    ) : AuthUiState

    data class NeedsUsernameSetup(
        val uid: String,
        val email: String,
        val suggestedUsername: String
    ) : AuthUiState

    data class NeedsEmailVerification(
        val uid: String,
        val email: String
    ) : AuthUiState
}

class AuthViewModel(
    application: Application
) : AndroidViewModel(application) {

    private data class CachedAuthProfile(
        val username: String,
        val displayName: String,
        val bio: String
    )

    private companion object {
        const val AUTH_SESSION_CACHE_PREFS = "inchat_auth_session_cache"
        const val KEY_CACHED_PROFILE_UID = "profile_uid"
        const val KEY_CACHED_PROFILE_USERNAME = "profile_username"
        const val KEY_CACHED_PROFILE_DISPLAY_NAME = "profile_display_name"
        const val KEY_CACHED_PROFILE_BIO = "profile_bio"
    }

    private val auth =
        FirebaseAuth.getInstance()

    private val userRepository =
        UserRepository()

    private val _uiState =
        MutableStateFlow<AuthUiState>(
            AuthUiState.Loading
        )

    val uiState:
            StateFlow<AuthUiState> =
        _uiState.asStateFlow()

    private val _username =
        MutableStateFlow("")

    val username:
            StateFlow<String> =
        _username.asStateFlow()

    private val _displayName =
        MutableStateFlow("")

    val displayName:
            StateFlow<String> =
        _displayName.asStateFlow()

    private val _bio =
        MutableStateFlow("")

    val bio:
            StateFlow<String> =
        _bio.asStateFlow()

    private val _email =
        MutableStateFlow("")

    val email:
            StateFlow<String> =
        _email.asStateFlow()

    private val _currentUserId =
        MutableStateFlow("")

    val currentUserId:
            StateFlow<String> =
        _currentUserId.asStateFlow()

    private val _isLoggingOut =
        MutableStateFlow(false)

    val isLoggingOut:
            StateFlow<Boolean> =
        _isLoggingOut.asStateFlow()

    init {
        bootstrap()
    }

    /*
     * =========================================================
     * PROFILE STATE
     * =========================================================
     */
    private fun applyUserProfile(
        uid: String,
        username: String,
        displayName: String,
        bio: String
    ) {

        _currentUserId.value =
            uid

        _email.value =
            auth.currentUser?.email.orEmpty()

        _username.value =
            username

        _displayName.value =
            displayName.ifBlank {
                username
            }

        _bio.value =
            bio

        if (auth.currentUser?.uid == uid) {
            getApplication<Application>()
                .getSharedPreferences(
                    AUTH_SESSION_CACHE_PREFS,
                    Context.MODE_PRIVATE
                )
                .edit()
                .putString(KEY_CACHED_PROFILE_UID, uid)
                .putString(KEY_CACHED_PROFILE_USERNAME, username)
                .putString(KEY_CACHED_PROFILE_DISPLAY_NAME, displayName.ifBlank { username })
                .putString(KEY_CACHED_PROFILE_BIO, bio)
                .apply()
        }
    }

    private fun readCachedAuthProfile(uid: String): CachedAuthProfile? {
        if (uid.isBlank()) return null

        val preferences = getApplication<Application>()
            .getSharedPreferences(
                AUTH_SESSION_CACHE_PREFS,
                Context.MODE_PRIVATE
            )

        if (preferences.getString(KEY_CACHED_PROFILE_UID, null) != uid) {
            return null
        }

        val cachedUsername = preferences
            .getString(KEY_CACHED_PROFILE_USERNAME, null)
            .orEmpty()

        if (cachedUsername.isBlank()) return null

        return CachedAuthProfile(
            username = cachedUsername,
            displayName = preferences
                .getString(KEY_CACHED_PROFILE_DISPLAY_NAME, null)
                .orEmpty()
                .ifBlank { cachedUsername },
            bio = preferences
                .getString(KEY_CACHED_PROFILE_BIO, null)
                .orEmpty()
        )
    }

    private fun applyUserProfile(
        uid: String,
        username: String
    ) {

        applyUserProfile(
            uid =
                uid,

            username =
                username,

            displayName =
                username,

            bio =
                ""
        )
    }

    /*
     * =========================================================
     * AUTHENTICATION BOOTSTRAP
     * =========================================================
     */
    private fun bootstrap() {
        /*
         * Restore a returning account before the first Compose frame whenever
         * Firebase has already restored its session and a matching local
         * profile is available. This avoids briefly rendering the startup
         * loading screen on normal repeat launches.
         */
        val immediatelyRestoredUser = auth.currentUser
        if (immediatelyRestoredUser != null) {
            val googleUser = isGoogleUser(immediatelyRestoredUser)
            val isAllowedAccount = googleUser ||
                !immediatelyRestoredUser.email.orEmpty()
                    .endsWith("@inchat.app", ignoreCase = true)
            val hasValidCachedSession = googleUser ||
                immediatelyRestoredUser.isEmailVerified

            if (
                isAllowedAccount &&
                hasValidCachedSession &&
                readCachedAuthProfile(immediatelyRestoredUser.uid) != null
            ) {
                initializeAuthenticatedSession(immediatelyRestoredUser)
                return
            }
        }

        viewModelScope.launch {
            try {
                var restoredUser = auth.currentUser

                if (restoredUser == null) {
                    kotlinx.coroutines.yield()
                    restoredUser = auth.currentUser
                }

                if (restoredUser == null) {
                    _uiState.value = AuthUiState.LoggedOut
                    return@launch
                }

                val googleUser = isGoogleUser(restoredUser)
                val email = restoredUser.email.orEmpty()

                if (
                    !googleUser &&
                    email.endsWith("@inchat.app", ignoreCase = true)
                ) {
                    auth.signOut()
                    clearLocalAuthState()
                    _uiState.value = AuthUiState.LoggedOut
                    return@launch
                }

                /*
                 * A restored Google session, or an email account that was
                 * already verified on the last successful session, can enter
                 * the app immediately. Do not hold the startup UI for a
                 * network-only reload in these common cases.
                 */
                if (googleUser || restoredUser.isEmailVerified) {
                    initializeAuthenticatedSession(restoredUser)
                    return@launch
                }

                /*
                 * A cached false verification flag may be stale if the user
                 * clicked the verification link outside the app. Show the
                 * verification screen immediately, then refresh in the
                 * background and advance into the app if verification changed.
                 */
                _currentUserId.value = restoredUser.uid
                _uiState.value = AuthUiState.NeedsEmailVerification(
                    uid = restoredUser.uid,
                    email = email
                )

                try {
                    restoredUser.reload().await()
                    val refreshedUser = auth.currentUser ?: restoredUser

                    if (refreshedUser.isEmailVerified) {
                        initializeAuthenticatedSession(refreshedUser)
                    } else {
                        _currentUserId.value = refreshedUser.uid
                        _uiState.value = AuthUiState.NeedsEmailVerification(
                            uid = refreshedUser.uid,
                            email = refreshedUser.email.orEmpty()
                        )
                    }
                } catch (refreshError: Exception) {
                    Log.w(
                        "AuthViewModel",
                        "Could not refresh email verification during startup",
                        refreshError
                    )
                    // Stay on the verification screen; never grant an
                    // unverified email account access after a failed refresh.
                }
            } catch (e: Exception) {
                Log.e(
                    "AuthViewModel",
                    "Authentication bootstrap failed",
                    e
                )
                _uiState.value = AuthUiState.LoggedOut
            }
        }
    }

    private fun initializeAuthenticatedSession(
        firebaseUser: FirebaseUser
    ) {
        val uid =
            firebaseUser.uid

        val email =
            firebaseUser.email

        if (
            uid.isBlank()
        ) {

            _uiState.value =
                AuthUiState.LoggedOut

            return
        }

        _email.value =
            email.orEmpty()

        if (
            !isGoogleUser(firebaseUser) &&
            firebaseUser.email?.endsWith("@inchat.app", ignoreCase = true) == true
        ) {
            auth.signOut()
            clearLocalAuthState()
            return
        }

        if (
            !isGoogleUser(firebaseUser) &&
            !firebaseUser.isEmailVerified
        ) {
            _currentUserId.value = uid
            _uiState.value =
                AuthUiState.NeedsEmailVerification(
                    uid = uid,
                    email = email.orEmpty()
                )
            return
        }

        /*
         * Returning accounts can use the last successfully loaded profile
         * immediately. Firebase profile validation and refresh continue in
         * the background, so opening the app does not wait for a database
         * round trip on every cold start.
         */
        val cachedProfile = readCachedAuthProfile(uid)
        if (cachedProfile != null) {
            applyUserProfile(
                uid = uid,
                username = cachedProfile.username,
                displayName = cachedProfile.displayName,
                bio = cachedProfile.bio
            )

            _uiState.value = AuthUiState.LoggedIn(
                uid = uid,
                username = cachedProfile.username
            )

            (getApplication<Application>() as? InChatApplication)
                ?.ensureEncryptedMessagingProvisioned(uid)
            registerFcmToken(uid)
            refreshUserProfile(uid)
            return
        }

        viewModelScope.launch {

            try {

                val user =
                    userRepository
                        .getUserByIdFast(
                            uid
                        )

                if (auth.currentUser?.uid != uid) return@launch

                if (
                    user != null &&
                    user.username.isNotBlank()
                ) {

                    applyUserProfile(
                        uid =
                            user.uid,

                        username =
                            user.username,

                        displayName =
                            user.displayName,

                        bio =
                            user.bio
                    )

                    _uiState.value =
                        AuthUiState.LoggedIn(
                            uid =
                                user.uid,

                            username =
                                user.username
                        )

                    (getApplication<Application>() as? InChatApplication)
                        ?.ensureEncryptedMessagingProvisioned(user.uid)

                    registerFcmToken(
                        user.uid
                    )

                    refreshUserProfile(
                        user.uid
                    )

                } else if (
                    isGoogleUser(firebaseUser)
                ) {

                    _currentUserId.value =
                        uid

                    _uiState.value =
                        AuthUiState.NeedsUsernameSetup(
                            uid =
                                uid,

                            email =
                                email.orEmpty(),

                            suggestedUsername =
                                suggestedGoogleUsername(
                                    firebaseUser
                                )
                        )

                } else {

                    _uiState.value =
                        AuthUiState.LoggedOut
                }

            } catch (e: Exception) {

                Log.e(
                    "AuthViewModel",
                    "Fallback profile loading failed",
                    e
                )

                _uiState.value =
                    AuthUiState.LoggedOut
            }
        }
    }

    private fun isGoogleUser(
        firebaseUser: FirebaseUser
    ): Boolean {

        return firebaseUser.providerData.any {
            it.providerId ==
                    GoogleAuthProvider.PROVIDER_ID
        }
    }

    private fun suggestedGoogleUsername(
        firebaseUser: FirebaseUser
    ): String {

        val source =
            firebaseUser.email
                ?.substringBefore("@")
                ?.lowercase()
                ?: firebaseUser.displayName
                    ?.lowercase()
                    .orEmpty()

        val candidate =
            source
                .replace(
                    Regex("[^a-z0-9_.]"),
                    "_"
                )
                .trim(
                    '_',
                    '.'
                )
                .take(20)

        return if (
            candidate.length >= 3 &&
            candidate.matches(
                Regex("^[a-z0-9_.]{3,20}$")
            )
        ) {
            candidate
        } else {
            "inchatuser"
        }
    }

    /*
     * =========================================================
     * BACKGROUND PROFILE REFRESH
     * =========================================================
     */
    private fun refreshUserProfile(
        uid: String
    ) {

        if (
            uid.isBlank()
        ) {

            return
        }

        viewModelScope.launch {

            try {

                val cachedUser =
                    userRepository
                        .getUserByIdFast(
                            uid
                        )

                if (auth.currentUser?.uid != uid) return@launch

                if (
                    cachedUser != null &&
                    cachedUser.username.isNotBlank()
                ) {

                    applyUserProfile(
                        uid =
                            cachedUser.uid,

                        username =
                            cachedUser.username,

                        displayName =
                            cachedUser.displayName,

                        bio =
                            cachedUser.bio
                    )

                    _uiState.value =
                        AuthUiState.LoggedIn(
                            uid =
                                cachedUser.uid,

                            username =
                                cachedUser.username
                        )
                }

                try {

                    val serverUser =
                        userRepository
                            .getUserById(
                                uid
                            )

                    if (auth.currentUser?.uid != uid) return@launch

                    if (
                        serverUser == null ||
                        serverUser.username.isBlank()
                    ) {

                        Log.w(
                            "AuthViewModel",
                            "Authenticated account has no valid user profile"
                        )

                        auth.signOut()

                        clearLocalAuthState()

                        return@launch
                    }

                    applyUserProfile(
                        uid =
                            serverUser.uid,

                        username =
                            serverUser.username,

                        displayName =
                            serverUser.displayName,

                        bio =
                            serverUser.bio
                    )

                    _uiState.value =
                        AuthUiState.LoggedIn(
                            uid =
                                serverUser.uid,

                            username =
                                serverUser.username
                        )

                } catch (e: Exception) {

                    Log.w(
                        "AuthViewModel",
                        "Server profile refresh failed; keeping existing session",
                        e
                    )
                }

            } catch (e: Exception) {

                Log.e(
                    "AuthViewModel",
                    "Background profile refresh failed",
                    e
                )
            }
        }
    }

    /*
     * =========================================================
     * SYNC SAVED PROFILE STATE
     * =========================================================
     */
    fun applySavedProfileState(
        username: String? = null,
        displayName: String,
        bio: String
    ) {
        val cleanUsername = username
            ?.trim()
            ?.lowercase(Locale.ROOT)
            ?.takeIf { it.isNotBlank() }

        if (cleanUsername != null && cleanUsername != _username.value) {
            _username.value = cleanUsername
            val currentState = _uiState.value
            if (currentState is AuthUiState.LoggedIn) {
                _uiState.value = currentState.copy(username = cleanUsername)
            }
        }

        _displayName.value =
            displayName
                .trim()
                .ifBlank {
                    _username.value
                }

        _bio.value =
            bio.trim()

        persistCurrentProfileCache()
    }

    private fun persistCurrentProfileCache() {
        val uid = _currentUserId.value
        val cachedUsername = _username.value
        if (
            uid.isBlank() ||
            cachedUsername.isBlank() ||
            auth.currentUser?.uid != uid
        ) return

        getApplication<Application>()
            .getSharedPreferences(
                AUTH_SESSION_CACHE_PREFS,
                Context.MODE_PRIVATE
            )
            .edit()
            .putString(KEY_CACHED_PROFILE_UID, uid)
            .putString(KEY_CACHED_PROFILE_USERNAME, cachedUsername)
            .putString(KEY_CACHED_PROFILE_DISPLAY_NAME, _displayName.value)
            .putString(KEY_CACHED_PROFILE_BIO, _bio.value)
            .apply()
    }

    /*
     * =========================================================
     * UPDATE DISPLAY NAME + BIO
     * =========================================================
     */
    fun updateProfile(
        rawDisplayName: String,
        rawBio: String,
        onResult:
            (Boolean, String?) -> Unit
    ) {

        val uid =
            _currentUserId.value

        if (
            uid.isBlank()
        ) {

            onResult(
                false,
                "You are not logged in."
            )

            return
        }

        val cleanDisplayName =
            rawDisplayName.trim()

        val cleanBio =
            rawBio.trim()

        if (
            cleanDisplayName.length > 30
        ) {

            onResult(
                false,
                "Display name must be 30 characters or less."
            )

            return
        }

        if (
            cleanBio.length > 160
        ) {

            onResult(
                false,
                "Bio must be 160 characters or less."
            )

            return
        }

        viewModelScope.launch {

            userRepository
                .updateProfile(
                    uid =
                        uid,

                    displayName =
                        cleanDisplayName,

                    bio =
                        cleanBio
                )
                .onSuccess {

                    _displayName.value =
                        cleanDisplayName
                            .ifBlank {
                                _username.value
                            }

                    _bio.value =
                        cleanBio

                    persistCurrentProfileCache()

                    onResult(
                        true,
                        null
                    )
                }
                .onFailure { error ->

                    Log.e(
                        "AuthViewModel",
                        "Profile update failed",
                        error
                    )

                    onResult(
                        false,
                        error.message
                            ?: "Could not update your profile."
                    )
                }
        }
    }

    /*
     * =========================================================
     * DELETE ACCOUNT
     * =========================================================
     */
    fun usesGoogleSignIn(): Boolean {

        return auth.currentUser
            ?.providerData
            ?.any {
                it.providerId ==
                        GoogleAuthProvider.PROVIDER_ID
            } == true
    }

    fun hasPasswordSignIn(): Boolean {
        return auth.currentUser
            ?.providerData
            ?.any {
                it.providerId == EmailAuthProvider.PROVIDER_ID
            } == true
    }

    /**
     * Adds an email/password sign-in method to the currently authenticated
     * Google account. The existing Firebase UID and InChat data are retained.
     *
     * Use accounts:signUp with the existing ID token because Firebase's
     * email-enumeration protection disables linkWithCredential for
     * EmailAuthCredential.
     */
    fun addPasswordToGoogleAccount(
        googleIdToken: String,
        password: String,
        onResult: (Boolean, String?) -> Unit
    ) {
        val firebaseUser = auth.currentUser

        if (firebaseUser == null) {
            onResult(false, "Your sign-in session has expired. Please log in again.")
            return
        }

        if (!usesGoogleSignIn()) {
            onResult(false, "Sign in with Google before adding a password.")
            return
        }

        if (hasPasswordSignIn()) {
            onResult(false, "A password is already linked to this account.")
            return
        }

        val email = firebaseUser.email
        if (email.isNullOrBlank()) {
            onResult(false, "Your Google account does not have an email address.")
            return
        }

        if (!firebaseUser.isEmailVerified) {
            onResult(false, "Verify your Google email before adding a password.")
            return
        }

        if (googleIdToken.isBlank()) {
            onResult(false, "Google confirmation failed. Please try again.")
            return
        }

        if (password.length < 6) {
            onResult(false, "Password must be at least 6 characters.")
            return
        }

        viewModelScope.launch {
            try {
                val googleCredential = GoogleAuthProvider.getCredential(
                    googleIdToken,
                    null
                )

                // Confirm the account owner before adding another sign-in method.
                firebaseUser.reauthenticate(googleCredential).await()

                val freshIdToken = firebaseUser
                    .getIdToken(true)
                    .await()
                    .token
                    ?: throw IllegalStateException(
                        "Could not refresh your InChat session. Please try again."
                    )

                val apiKey = FirebaseApp.getInstance().options.apiKey
                if (apiKey.isBlank()) {
                    throw IllegalStateException(
                        "Firebase configuration is missing. Please try again."
                    )
                }

                val requestBody = JSONObject().apply {
                    put("idToken", freshIdToken)
                    put("email", email)
                    put("password", password)
                    put("returnSecureToken", true)
                }

                val (statusCode, responseBody) = withContext(Dispatchers.IO) {
                    val connection = (URL(
                        "https://identitytoolkit.googleapis.com/v1/accounts:signUp?key=$apiKey"
                    ).openConnection() as HttpURLConnection).apply {
                        requestMethod = "POST"
                        connectTimeout = 15000
                        readTimeout = 15000
                        doOutput = true
                        setRequestProperty(
                            "Content-Type",
                            "application/json; charset=UTF-8"
                        )
                    }

                    try {
                        connection.outputStream.use { output ->
                            output.write(
                                requestBody.toString().toByteArray(Charsets.UTF_8)
                            )
                        }

                        val responseCode = connection.responseCode
                        val responseStream = if (responseCode in 200..299) {
                            connection.inputStream
                        } else {
                            connection.errorStream
                        }

                        val responseText = responseStream
                            ?.bufferedReader(Charsets.UTF_8)
                            ?.use { it.readText() }
                            .orEmpty()

                        responseCode to responseText
                    } finally {
                        connection.disconnect()
                    }
                }

                val responseJson = runCatching {
                    JSONObject(responseBody)
                }.getOrNull()

                if (statusCode !in 200..299) {
                    val errorCode = responseJson
                        ?.optJSONObject("error")
                        ?.optString("message")
                        .orEmpty()

                    val message = when {
                        errorCode.startsWith("EMAIL_EXISTS") ->
                            "This email is already linked to another account. Contact support before making account changes."

                        errorCode.startsWith("OPERATION_NOT_ALLOWED") ->
                            "Email and password sign-in is disabled in Firebase. Enable the Email/Password provider in Firebase Authentication."

                        errorCode.startsWith("WEAK_PASSWORD") ->
                            "That password is too weak. Choose a stronger password."

                        errorCode.contains("CREDENTIAL_TOO_OLD_LOGIN_AGAIN") ||
                            errorCode.contains("TOKEN_EXPIRED") ||
                            errorCode.contains("INVALID_ID_TOKEN") ->
                            "For security, sign in with Google again and retry adding your password."

                        errorCode.contains("TOO_MANY_ATTEMPTS_TRY_LATER") ->
                            "Too many attempts. Please wait and try again."

                        else ->
                            "Could not add your password. Please try again."
                    }

                    throw IllegalStateException(message)
                }

                val linkedUid = responseJson?.optString("localId").orEmpty()
                if (linkedUid != firebaseUser.uid) {
                    throw IllegalStateException(
                        "Firebase returned an unexpected account. Your InChat data was not changed."
                    )
                }

                // The REST response confirms the password is linked to this UID.
                // Refresh local provider metadata best-effort; a refresh failure
                // must not report a failed link after Firebase has already saved it.
                try {
                    firebaseUser.reload().await()
                    auth.currentUser?.getIdToken(true)?.await()
                } catch (refreshError: Exception) {
                    Log.w(
                        "AuthViewModel",
                        "Password was linked but local auth metadata refresh failed",
                        refreshError
                    )
                }

                onResult(
                    true,
                    "Password added. You can now sign in with Google or your email and password."
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                Log.e(
                    "AuthViewModel",
                    "Could not add password to Google account",
                    e
                )
                onResult(
                    false,
                    e.message ?: "Could not add your password. Please try again."
                )
            }
        }
    }

    fun resendEmailVerification(
        onResult: (Boolean, String?) -> Unit
    ) {
        val firebaseUser = auth.currentUser
        if (firebaseUser == null) {
            onResult(false, "Your sign-in session has expired. Please log in again.")
            return
        }

        viewModelScope.launch {
            try {
                firebaseUser.sendEmailVerification().await()
                onResult(true, "A new verification email has been sent.")
            } catch (e: Exception) {
                Log.e("AuthViewModel", "Email verification resend failed", e)
                onResult(false, "Could not resend the verification email. Please try again later.")
            }
        }
    }

    fun checkEmailVerificationSilently(
        onComplete: (Boolean) -> Unit
    ) {
        val firebaseUser = auth.currentUser
        if (firebaseUser == null) {
            onComplete(false)
            return
        }

        viewModelScope.launch {
            try {
                firebaseUser.reload().await()
                val refreshedUser = auth.currentUser ?: firebaseUser

                if (refreshedUser.isEmailVerified) {
                    initializeAuthenticatedSession(refreshedUser)
                    onComplete(true)
                } else {
                    onComplete(false)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                Log.d("AuthViewModel", "Silent email verification poll skipped: ${e.message}")
                onComplete(false)
            }
        }
    }

    fun checkEmailVerification(
        onResult: (Boolean, String?) -> Unit
    ) {
        val firebaseUser = auth.currentUser
        if (firebaseUser == null) {
            onResult(false, "Your sign-in session has expired. Please log in again.")
            return
        }

        viewModelScope.launch {
            try {
                firebaseUser.reload().await()
                val refreshedUser = auth.currentUser ?: firebaseUser

                if (refreshedUser.isEmailVerified) {
                    initializeAuthenticatedSession(refreshedUser)
                    onResult(true, null)
                } else {
                    onResult(false, "The email is not verified yet. Open the link in your inbox, then check again.")
                }
            } catch (e: Exception) {
                Log.e("AuthViewModel", "Email verification check failed", e)
                onResult(false, "Could not check verification status. Please try again.")
            }
        }
    }

    fun sendPasswordResetEmail(
        rawEmail: String,
        onResult: (Boolean, String?) -> Unit
    ) {
        val cleanEmail = rawEmail.trim().lowercase(Locale.ROOT)
        if (
            cleanEmail.length > 254 ||
            !Patterns.EMAIL_ADDRESS.matcher(cleanEmail).matches()
        ) {
            onResult(false, "Enter a valid email address.")
            return
        }

        viewModelScope.launch {
            try {
                auth.sendPasswordResetEmail(cleanEmail).await()
                onResult(
                    true,
                    "If an InChat account uses that email address, a password-reset link has been sent. Check your inbox and spam folder."
                )
            } catch (e: Exception) {
                val errorText = e.message.orEmpty().lowercase(Locale.ROOT)
                if (
                    errorText.contains("user-not-found") ||
                    errorText.contains("no user record") ||
                    errorText.contains("no user found")
                ) {
                    // Keep the response indistinguishable from a successful request.
                    onResult(
                        true,
                        "If an InChat account uses that email address, a password-reset link has been sent. Check your inbox and spam folder."
                    )
                } else {
                    Log.e("AuthViewModel", "Password reset email request failed", e)
                    onResult(false, "Could not send the reset email. Please try again later.")
                }
            }
        }
    }

    fun changePassword(
        currentPassword: String,
        newPassword: String,
        onResult: (Boolean, String?) -> Unit
    ) {
        val firebaseUser = auth.currentUser
        val email = firebaseUser?.email?.trim().orEmpty()
        if (firebaseUser == null || email.isBlank()) {
            onResult(false, "You are not logged in.")
            return
        }

        if (!hasPasswordSignIn()) {
            onResult(false, "This account does not have a password set.")
            return
        }

        if (currentPassword.isEmpty()) {
            onResult(false, "Enter your current password.")
            return
        }

        if (newPassword.length < 6) {
            onResult(false, "New password must be at least 6 characters.")
            return
        }

        if (newPassword == currentPassword) {
            onResult(false, "New password must be different from your current password.")
            return
        }

        viewModelScope.launch {
            try {
                val credential = EmailAuthProvider.getCredential(email, currentPassword)
                firebaseUser.reauthenticate(credential).await()
                firebaseUser.updatePassword(newPassword).await()
                onResult(true, "Your password has been updated.")
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: FirebaseAuthInvalidCredentialsException) {
                onResult(false, "Current password is incorrect.")
            } catch (e: FirebaseAuthWeakPasswordException) {
                onResult(false, "New password is too weak. Choose a stronger password.")
            } catch (e: FirebaseAuthRecentLoginRequiredException) {
                onResult(false, "For security, please log in again and retry changing your password.")
            } catch (e: Exception) {
                Log.e("AuthViewModel", "Password change failed", e)
                val msg = e.message.orEmpty()
                val friendly = when {
                    msg.contains("TOO_MANY_ATTEMPTS_TRY_LATER", ignoreCase = true) ->
                        "Too many attempts. Please wait and try again."
                    msg.contains("password", ignoreCase = true) &&
                        msg.contains("invalid", ignoreCase = true) ->
                        "Current password is incorrect."
                    else -> "Could not update your password. Please try again."
                }
                onResult(false, friendly)
            }
        }
    }

    fun deleteAccount(
        password: String,
        onResult:
            (Boolean, String?) -> Unit
    ) {

        val firebaseUser =
            auth.currentUser

        val uid =
            _currentUserId.value

        val currentUsername =
            _username.value

        if (
            firebaseUser == null ||
            uid.isBlank() ||
            currentUsername.isBlank()
        ) {

            onResult(
                false,
                "You are not logged in."
            )

            return
        }

        if (!hasPasswordSignIn()) {
            onResult(
                false,
                "Confirm account deletion with Google."
            )
            return
        }

        val email =
            firebaseUser.email

        if (email.isNullOrBlank()) {
            onResult(
                false,
                "This account cannot be deleted from the app."
            )
            return
        }

        val cleanPassword =
            password.trim()

        if (cleanPassword.isBlank()) {
            onResult(
                false,
                "Enter your password."
            )
            return
        }

        viewModelScope.launch {

            try {

                val credential =
                    EmailAuthProvider
                        .getCredential(
                            email,
                            cleanPassword
                        )

                firebaseUser
                    .reauthenticate(
                        credential
                    )
                    .await()

                deleteAccountDataAndAuth(
                    firebaseUser =
                        firebaseUser,
                    uid =
                        uid,
                    username =
                        currentUsername
                )

                onResult(
                    true,
                    null
                )

            } catch (e: Exception) {

                reportAccountDeletionFailure(
                    e,
                    onResult
                )
            }
        }
    }

    fun deleteAccountWithGoogle(
        idToken: String,
        onResult:
            (Boolean, String?) -> Unit
    ) {

        val firebaseUser =
            auth.currentUser

        val uid =
            _currentUserId.value

        val currentUsername =
            _username.value

        if (
            firebaseUser == null ||
            uid.isBlank() ||
            currentUsername.isBlank()
        ) {
            onResult(
                false,
                "You are not logged in."
            )
            return
        }

        if (!usesGoogleSignIn()) {
            onResult(
                false,
                "This account does not use Google sign-in."
            )
            return
        }

        if (idToken.isBlank()) {
            onResult(
                false,
                "Google did not return a valid sign-in token."
            )
            return
        }

        viewModelScope.launch {

            try {

                val credential =
                    GoogleAuthProvider
                        .getCredential(
                            idToken,
                            null
                        )

                firebaseUser
                    .reauthenticate(
                        credential
                    )
                    .await()

                deleteAccountDataAndAuth(
                    firebaseUser =
                        firebaseUser,
                    uid =
                        uid,
                    username =
                        currentUsername
                )

                onResult(
                    true,
                    null
                )

            } catch (e: Exception) {

                reportAccountDeletionFailure(
                    e,
                    onResult
                )
            }
        }
    }

    private suspend fun deleteAccountDataAndAuth(
        firebaseUser: FirebaseUser,
        uid: String,
        username: String
    ) {

        val deleteDataResult =
            userRepository
                .deleteAccountData(
                    uid =
                        uid,
                    username =
                        username
                )

        if (deleteDataResult.isFailure) {
            throw deleteDataResult.exceptionOrNull()
                ?: IllegalStateException(
                    "Could not delete your account data."
                )
        }

        firebaseUser
            .delete()
            .await()

        clearLocalAuthState()
    }

    private fun reportAccountDeletionFailure(
        error: Exception,
        onResult: (Boolean, String?) -> Unit
    ) {

        Log.e(
            "AuthViewModel",
            "Account deletion failed",
            error
        )

        val message =
            when {
                error is FirebaseAuthInvalidCredentialsException ||
                    error.message
                        ?.contains(
                            "password",
                            ignoreCase = true
                        ) == true ->
                    "Incorrect password."

                error is FirebaseAuthRecentLoginRequiredException ||
                    error.message
                        ?.contains(
                            "recent",
                            ignoreCase = true
                        ) == true ->
                    "Please sign in again and try deleting the account."

                else ->
                    error.message
                        ?: "Could not delete your account."
            }

        onResult(
            false,
            message
        )
    }

    /*
     * =========================================================
     * GOOGLE SIGN-IN
     * =========================================================
     */
    fun signInWithGoogle(
        idToken: String,
        onResult: (String?) -> Unit
    ) {

        if (idToken.isBlank()) {
            onResult(
                "Google did not return a valid sign-in token."
            )
            return
        }

        viewModelScope.launch {

            try {

                val credential =
                    GoogleAuthProvider
                        .getCredential(
                            idToken,
                            null
                        )

                val authResult =
                    auth
                        .signInWithCredential(
                            credential
                        )
                        .await()

                val firebaseUser =
                    authResult.user
                        ?: auth.currentUser
                        ?: throw IllegalStateException(
                            "Firebase did not return a signed-in user."
                        )

                val savedUser =
                    userRepository
                        .getUserById(
                            firebaseUser.uid
                        )

                if (
                    savedUser != null &&
                    savedUser.username.isNotBlank()
                ) {

                    applyUserProfile(
                        uid =
                            savedUser.uid,
                        username =
                            savedUser.username,
                        displayName =
                            savedUser.displayName,
                        bio =
                            savedUser.bio
                    )

                    _uiState.value =
                        AuthUiState.LoggedIn(
                            uid =
                                savedUser.uid,
                            username =
                                savedUser.username
                        )

                    registerFcmToken(
                        savedUser.uid
                    )

                } else {

                    _currentUserId.value =
                        firebaseUser.uid

                    _username.value =
                        ""

                    _displayName.value =
                        ""

                    _bio.value =
                        ""

                    _uiState.value =
                        AuthUiState.NeedsUsernameSetup(
                            uid =
                                firebaseUser.uid,
                            email =
                                firebaseUser.email.orEmpty(),
                            suggestedUsername =
                                suggestedGoogleUsername(
                                    firebaseUser
                                )
                        )
                }

                onResult(null)

            } catch (e: Exception) {

                Log.e(
                    "AuthViewModel",
                    "Google sign-in failed",
                    e
                )

                onResult(
                    e.message
                        ?: "Google sign-in failed. Please try again."
                )
            }
        }
    }

    fun completeGoogleRegistration(
        rawUsername: String,
        onResult: (String?) -> Unit
    ) {

        val pending =
            _uiState.value as?
                    AuthUiState.NeedsUsernameSetup

        if (pending == null) {
            onResult(
                "No Google account is waiting for username setup."
            )
            return
        }

        val firebaseUser =
            auth.currentUser

        if (
            firebaseUser == null ||
            firebaseUser.uid != pending.uid
        ) {
            onResult(
                "Your Google session has expired. Please sign in again."
            )
            return
        }

        viewModelScope.launch {

            val username =
                rawUsername.trim().lowercase(Locale.ROOT)

            if (
                !username.matches(
                    Regex("^[a-z0-9_.]{3,20}$")
                )
            ) {
                onResult(
                    "Username must be 3-20 characters: letters, numbers, _ or ."
                )
                return@launch
            }

            try {

                val claimResult =
                    userRepository
                        .claimUsername(
                            username =
                                username,
                            uid =
                                pending.uid
                        )

                if (claimResult.isFailure) {
                    val claimError =
                        claimResult.exceptionOrNull()

                    onResult(
                        if (claimError is UsernameAlreadyTakenException) {
                            "That username is already taken."
                        } else {
                            claimError?.message
                                ?: "Could not reserve that username. Please try again."
                        }
                    )
                    return@launch
                }

                val saveResult =
                    userRepository
                        .saveUser(
                            uid =
                                pending.uid,
                            username =
                                username,
                            displayName =
                                firebaseUser.displayName
                                    ?.trim()
                                    .orEmpty()
                                    .ifBlank {
                                        username
                                    },
                            bio =
                                ""
                        )

                if (saveResult.isFailure) {

                    val persistedUser =
                        runCatching {
                            userRepository.getUserById(
                                pending.uid
                            )
                        }.getOrNull()

                    if (
                        persistedUser == null ||
                        persistedUser.username.isBlank()
                    ) {
                        userRepository.releaseUsername(
                            username,
                            pending.uid
                        )
                    }

                    onResult(
                        saveResult.exceptionOrNull()?.message
                            ?: "Could not finish your InChat profile. Please try again."
                    )
                    return@launch
                }

                val displayName =
                    firebaseUser.displayName
                        ?.trim()
                        .orEmpty()
                        .ifBlank {
                            username
                        }

                applyUserProfile(
                    uid =
                        pending.uid,
                    username =
                        username,
                    displayName =
                        displayName,
                    bio =
                        ""
                )

                _uiState.value =
                    AuthUiState.LoggedIn(
                        uid =
                            pending.uid,
                        username =
                            username
                    )

                registerFcmToken(
                    pending.uid
                )

                onResult(null)

            } catch (e: Exception) {

                Log.e(
                    "AuthViewModel",
                    "Google profile setup failed",
                    e
                )

                onResult(
                    e.message
                        ?: "Could not create your InChat profile. Please try again."
                )
            }
        }
    }

    fun cancelGoogleRegistration() {

        auth.signOut()

        clearLocalAuthState()
    }

    /*
     * =========================================================
     * FCM TOKEN
     * =========================================================
     */
    private fun registerFcmToken(
        uid: String
    ) {
        if (uid.isBlank()) return

        try {
            // Persist registration as unique WorkManager work. The worker
            // obtains the latest token and retries token/topic sync failures.
            FcmTokenRegistrationWorker.enqueue(
                context = getApplication<Application>(),
                uid = uid
            )
        } catch (error: Exception) {
            Log.e(
                "AuthViewModel",
                "Could not schedule FCM token registration.",
                error
            )
        }
    }

    /*
     * =========================================================
     * REGISTRATION
     * =========================================================
     */
    fun register(
        rawEmail: String,
        rawUsername: String,
        password: String,
        onResult: (String?) -> Unit
    ) {
        viewModelScope.launch {
            val email = rawEmail.trim().lowercase(Locale.ROOT)
            val username = rawUsername.trim().lowercase(Locale.ROOT)

            if (
                email.length > 254 ||
                !Patterns.EMAIL_ADDRESS.matcher(email).matches()
            ) {
                onResult("Enter a valid email address.")
                return@launch
            }

            if (email.endsWith("@inchat.app", ignoreCase = true)) {
                onResult("Please use a personal email address, not the old InChat test-account address.")
                return@launch
            }

            if (
                !username.matches(
                    Regex("^[a-z0-9_.]{3,20}$")
                )
            ) {
                onResult("Username must be 3-20 characters: letters, numbers, _ or .")
                return@launch
            }

            if (password.length < 6) {
                onResult("Password must be at least 6 characters.")
                return@launch
            }

            var createdUid: String? = null
            var usernameClaimed = false

            try {
                val authResult =
                    auth.createUserWithEmailAndPassword(
                        email,
                        password
                    ).await()

                val firebaseUser =
                    authResult.user
                        ?: throw IllegalStateException(
                            "Firebase did not return a user."
                        )

                val uid = firebaseUser.uid
                createdUid = uid

                val claimResult =
                    userRepository.claimUsername(
                        username = username,
                        uid = uid
                    )

                if (claimResult.isFailure) {
                    val error = claimResult.exceptionOrNull()

                    rollbackRegistration(
                        username = username,
                        uid = uid,
                        usernameClaimed = false
                    )

                    onResult(
                        if (error is UsernameAlreadyTakenException) {
                            "That username is already taken."
                        } else {
                            "Could not reserve that username. Please try again."
                        }
                    )
                    return@launch
                }

                usernameClaimed = true

                val saveResult =
                    userRepository.saveUser(
                        uid = uid,
                        username = username,
                        displayName = username,
                        bio = ""
                    )

                if (saveResult.isFailure) {
                    val saveErr = saveResult.exceptionOrNull()
                    Log.e("AuthViewModel", "Registration saveUser failed", saveErr)
                    rollbackRegistration(
                        username = username,
                        uid = uid,
                        usernameClaimed = usernameClaimed
                    )
                    onResult("Could not finish account creation. Please try again.")
                    return@launch
                }

                applyUserProfile(
                    uid = uid,
                    username = username,
                    displayName = username,
                    bio = ""
                )

                _currentUserId.value = uid
                _uiState.value =
                    AuthUiState.NeedsEmailVerification(
                        uid = uid,
                        email = email
                    )

                try {
                    firebaseUser.sendEmailVerification().await()
                } catch (emailError: Exception) {
                    Log.e(
                        "AuthViewModel",
                        "Initial email verification message could not be sent",
                        emailError
                    )
                    onResult(
                        "Your account was created, but the verification email could not be sent. Use Resend on the next screen."
                    )
                    return@launch
                }

                onResult(null)
            } catch (e: FirebaseAuthUserCollisionException) {
                onResult("An account with this email address already exists.")
            } catch (e: FirebaseAuthWeakPasswordException) {
                onResult("Password is too weak. Use a stronger password.")
            } catch (e: FirebaseAuthInvalidCredentialsException) {
                onResult("Enter a valid email address.")
            } catch (e: FirebaseNetworkException) {
                onResult("Check your internet connection and try again.")
            } catch (e: FirebaseTooManyRequestsException) {
                onResult("Too many attempts. Please wait a bit and try again.")
            } catch (e: FirebaseAuthException) {
                Log.e("AuthViewModel", "Registration auth error: ${e.errorCode}", e)
                val uid = createdUid
                if (uid != null) {
                    rollbackRegistration(
                        username = username,
                        uid = uid,
                        usernameClaimed = usernameClaimed
                    )
                }
                onResult("Registration failed (${e.errorCode}). Please try again.")
            } catch (e: Exception) {
                Log.e("AuthViewModel", "Registration failed", e)

                val uid = createdUid
                if (uid != null) {
                    rollbackRegistration(
                        username = username,
                        uid = uid,
                        usernameClaimed = usernameClaimed
                    )
                }

                onResult("Registration failed. Please try again.")
            }
        }
    }

    /*
     * =========================================================
     * COMPLETE REGISTRATION
     * =========================================================
     */
    fun completeRegistration() {

        val uid =
            _currentUserId.value

        val currentUsername =
            _username.value

        if (
            uid.isBlank() ||
            currentUsername.isBlank()
        ) {

            return
        }

        _uiState.value =
            AuthUiState.LoggedIn(
                uid =
                    uid,

                username =
                    currentUsername
            )
    }

        /*
     * =========================================================
     * PASSKEY CUSTOM TOKEN LOGIN
     * =========================================================
     */
    suspend fun getCurrentIdToken(forceRefresh: Boolean = false): String {
        val user = auth.currentUser
            ?: throw IllegalStateException("Please sign in first.")
        return user.getIdToken(forceRefresh).await().token
            ?: throw IllegalStateException("Could not verify your session.")
    }

    fun signInWithPasskeyCustomToken(
        customToken: String,
        onResult: (String?) -> Unit
    ) {
        viewModelScope.launch {
            if (customToken.isBlank()) {
                onResult("Passkey sign-in failed. Please try again.")
                return@launch
            }
            try {
                val result = auth.signInWithCustomToken(customToken).await()
                val signedInUser = result.user ?: auth.currentUser
                if (signedInUser == null) {
                    onResult("Passkey sign-in failed. Please try again.")
                    return@launch
                }

                runCatching { signedInUser.reload().await() }
                val firebaseUser = auth.currentUser ?: signedInUser

                if (
                    !isGoogleUser(firebaseUser) &&
                    !firebaseUser.isEmailVerified
                ) {
                    _currentUserId.value = firebaseUser.uid
                    _uiState.value = AuthUiState.NeedsEmailVerification(
                        uid = firebaseUser.uid,
                        email = firebaseUser.email.orEmpty()
                    )
                    onResult(null)
                    return@launch
                }

                val uid = firebaseUser.uid
                val user = userRepository.getUserById(uid)
                if (user == null || user.username.isBlank()) {
                    auth.signOut()
                    clearLocalAuthState()
                    onResult("This account is incomplete. Please create a new account or contact support.")
                    return@launch
                }

                applyUserProfile(
                    uid = uid,
                    username = user.username,
                    displayName = user.displayName,
                    bio = user.bio
                )
                _uiState.value = AuthUiState.LoggedIn(
                    uid = uid,
                    username = user.username
                )
                (getApplication<Application>() as? InChatApplication)
                    ?.ensureEncryptedMessagingProvisioned(uid)
                registerFcmToken(uid)
                onResult(null)
            } catch (e: Exception) {
                Log.e("AuthViewModel", "Passkey sign-in failed", e)
                onResult("Passkey sign-in failed. Please try again.")
            }
        }
    }

        /*
     * =========================================================
     * LOGIN
     * =========================================================
     */
    fun login(
        rawEmail: String,
        password: String,
        onResult: (String?) -> Unit
    ) {
        viewModelScope.launch {
            val trimmedInput = rawEmail.trim()

            if (trimmedInput.isBlank() || password.isBlank()) {
                onResult("Enter your email or username and password.")
                return@launch
            }

            val isUsernameLogin = !trimmedInput.contains("@") ||
                (trimmedInput.startsWith("@") && !trimmedInput.drop(1).contains("@"))

            val email = if (isUsernameLogin) {
                val username = trimmedInput.removePrefix("@").lowercase(Locale.ROOT)
                if (!username.matches(Regex("^[a-z0-9_.]{3,20}$"))) {
                    onResult("Enter a valid email address or username.")
                    return@launch
                }

                when (val resolution = resolveEmailForUsernameLogin(username, password)) {
                    is UsernameLoginResolution.Success -> resolution.email
                    is UsernameLoginResolution.Failure -> {
                        onResult(resolution.message)
                        return@launch
                    }
                }
            } else {
                val cleanEmail = trimmedInput.lowercase(Locale.ROOT)
                if (
                    cleanEmail.length > 254 ||
                    !Patterns.EMAIL_ADDRESS.matcher(cleanEmail).matches()
                ) {
                    onResult("Enter a valid email address or username.")
                    return@launch
                }

                if (cleanEmail.endsWith("@inchat.app", ignoreCase = true)) {
                    onResult("That is an old InChat test account. Create a new account with a real email address.")
                    return@launch
                }
                cleanEmail
            }

            try {
                val result =
                    auth.signInWithEmailAndPassword(
                        email,
                        password
                    ).await()

                val signedInUser =
                    result.user
                        ?: auth.currentUser
                        ?: throw IllegalStateException(
                            "Firebase did not return a signed-in user."
                        )

                /*
                 * Sign-in can return a FirebaseUser with stale profile
                 * metadata. Reload it before enforcing email verification.
                 */
                var verificationRefreshSucceeded = false
                try {
                    signedInUser.reload().await()
                    verificationRefreshSucceeded = true
                } catch (refreshError: Exception) {
                    Log.w(
                        "AuthViewModel",
                        "Could not refresh Firebase user after sign-in",
                        refreshError
                    )
                }

                val firebaseUser =
                    auth.currentUser ?: signedInUser

                if (
                    !verificationRefreshSucceeded &&
                    !isGoogleUser(firebaseUser) &&
                    !firebaseUser.isEmailVerified
                ) {
                    auth.signOut()
                    clearLocalAuthState()
                    onResult(
                        "Couldn't confirm your email verification. Check your internet connection and try signing in again."
                    )
                    return@launch
                }

                if (
                    !isGoogleUser(firebaseUser) &&
                    !firebaseUser.isEmailVerified
                ) {
                    _currentUserId.value = firebaseUser.uid
                    _uiState.value =
                        AuthUiState.NeedsEmailVerification(
                            uid = firebaseUser.uid,
                            email = firebaseUser.email.orEmpty()
                        )
                    onResult(null)
                    return@launch
                }

                val uid = firebaseUser.uid
                val user =
                    userRepository.getUserById(uid)

                if (user == null || user.username.isBlank()) {
                    auth.signOut()
                    clearLocalAuthState()
                    onResult(
                        "This account is incomplete. Please create a new account or contact support."
                    )
                    return@launch
                }

                applyUserProfile(
                    uid = uid,
                    username = user.username,
                    displayName = user.displayName,
                    bio = user.bio
                )

                _uiState.value =
                    AuthUiState.LoggedIn(
                        uid = uid,
                        username = user.username
                    )

                (getApplication<Application>() as? InChatApplication)
                    ?.ensureEncryptedMessagingProvisioned(uid)
                registerFcmToken(uid)
                onResult(null)
            } catch (e: Exception) {
                Log.e("AuthViewModel", "Login failed", e)
                onResult("Invalid email, username, or password.")
            }
        }
    }

    private sealed interface UsernameLoginResolution {
        data class Success(val email: String) : UsernameLoginResolution
        data class Failure(val message: String) : UsernameLoginResolution
    }

    private suspend fun resolveEmailForUsernameLogin(
        username: String,
        password: String
    ): UsernameLoginResolution = withContext(Dispatchers.IO) {
        if (!CloudflareWorkerConfig.isConfigured) {
            return@withContext UsernameLoginResolution.Failure(
                "Username sign-in is unavailable right now. Use your email address instead."
            )
        }

        val endpoint = URL("${CloudflareWorkerConfig.API_BASE_URL}/auth/login-with-username")
        var connection: HttpURLConnection? = null
        try {
            connection = (endpoint.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 10_000
                readTimeout = 15_000
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }

            val payload = JSONObject()
                .put("username", username)
                .put("password", password)
                .toString()

            connection.outputStream.use { output ->
                output.write(payload.toByteArray(Charsets.UTF_8))
            }

            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val bodyText = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            val bodyJson = runCatching { JSONObject(bodyText) }.getOrNull()

            if (status in 200..299) {
                val resolvedEmail = bodyJson?.optString("email").orEmpty().trim().lowercase(Locale.ROOT)
                return@withContext if (resolvedEmail.isNotBlank()) {
                    UsernameLoginResolution.Success(resolvedEmail)
                } else {
                    UsernameLoginResolution.Failure("Invalid username or password.")
                }
            }

            val serverError = bodyJson?.optString("error").orEmpty().trim()
            UsernameLoginResolution.Failure(
                serverError.ifBlank {
                    if (status == 401) {
                        "Invalid username or password."
                    } else {
                        "Could not sign in right now. Please try again."
                    }
                }
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Log.w("AuthViewModel", "Username login lookup failed", error)
            UsernameLoginResolution.Failure(
                "Could not reach the sign-in service. Check your internet connection and try again."
            )
        } finally {
            connection?.disconnect()
        }
    }

    /*
     * =========================================================
     * LOGOUT
     * =========================================================
     */
    fun logout() {
        if (_isLoggingOut.value) return
        _isLoggingOut.value = true

        val uid = _currentUserId.value
        com.example.inchat.ui.chat.ChatLockStore.clearSessionUnlocks(uid.ifBlank { null })
        com.example.inchat.ui.chat.ChatViewModel.clearTimelineCacheForUser(uid)
        com.example.inchat.notification.InAppNotificationCenter.dismiss()

        viewModelScope.launch {
            try {
                if (uid.isNotBlank()) {
                    // Prevent a queued token-refresh worker from restoring the
                    // account's private token after logout cleanup has started.
                    FcmTokenRegistrationWorker.cancel(
                        context = getApplication<Application>(),
                        uid = uid
                    )

                    val olmDeviceId = runCatching {
                        DeviceIdentityRepository(getApplication<Application>())
                            .existingDeviceIdForDelivery()
                    }.getOrNull()

                    // Cap network cleanup so logout never leaves the user waiting
                    // indefinitely on a slow or offline connection.
                    withTimeoutOrNull(1_500L) {
                        userRepository
                            .clearFcmToken(uid, olmDeviceId)
                            .onFailure { error ->
                                Log.w(
                                    "AuthViewModel",
                                    "Could not fully clear notification registration during logout.",
                                    error
                                )
                            }
                    }
                }
            } finally {
                auth.signOut()
                clearLocalAuthState()
                _isLoggingOut.value = false
            }
        }
    }

    /*
     * =========================================================
     * CLEAR LOCAL STATE
     * =========================================================
     */
    private fun clearLocalAuthState() {

        getApplication<Application>()
            .getSharedPreferences(
                AUTH_SESSION_CACHE_PREFS,
                Context.MODE_PRIVATE
            )
            .edit()
            .clear()
            .apply()

        _username.value =
            ""

        _displayName.value =
            ""

        _bio.value =
            ""

        _email.value =
            ""

        _currentUserId.value =
            ""

        _uiState.value =
            AuthUiState.LoggedOut
    }

    /*
     * =========================================================
     * ROLLBACK REGISTRATION
     * =========================================================
     */
    private suspend fun rollbackRegistration(
        username: String,
        uid: String,
        usernameClaimed: Boolean
    ) {

        if (
            usernameClaimed
        ) {

            userRepository
                .releaseUsername(
                    username,
                    uid
                )
        }

        try {

            auth.currentUser
                ?.delete()
                ?.await()

        } catch (
            e:
            Exception
        ) {

            Log.e(
                "AuthViewModel",
                "Failed to delete incomplete Firebase account",
                e
            )

            auth.signOut()
        }
    }
}