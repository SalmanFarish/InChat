package com.example.inchat.ui.chat

import android.content.Context
import android.content.ContextWrapper
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.example.inchat.ui.theme.GoogleSansFlex
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

object ChatLockStore {
    private const val PREFS_NAME = "inchat_chat_lock"
    private const val KEY_PREFIX = "locked_chats_"

    private val _lockedChatIdsByUid = MutableStateFlow<Map<String, Set<String>>>(emptyMap())
    val lockedChatIdsByUid: StateFlow<Map<String, Set<String>>> = _lockedChatIdsByUid.asStateFlow()

    private val _unlockedInSessionByUid = MutableStateFlow<Map<String, Set<String>>>(emptyMap())
    val unlockedInSessionByUid: StateFlow<Map<String, Set<String>>> = _unlockedInSessionByUid.asStateFlow()

    fun markSessionUnlocked(uid: String, chatId: String) {
        if (uid.isBlank() || chatId.isBlank()) return
        _unlockedInSessionByUid.update { map ->
            map + (uid to (map[uid].orEmpty() + chatId))
        }
    }

    fun markAllSessionUnlocked(uid: String, chatIds: Collection<String>) {
        if (uid.isBlank() || chatIds.isEmpty()) return
        _unlockedInSessionByUid.update { map ->
            map + (uid to (map[uid].orEmpty() + chatIds))
        }
    }

    fun clearSessionUnlocks(uid: String? = null) {
        if (uid.isNullOrBlank()) {
            _unlockedInSessionByUid.value = emptyMap()
        } else {
            _unlockedInSessionByUid.update { map -> map - uid }
        }
    }

    fun loadForUser(context: Context, uid: String): Set<String> {
        if (uid.isBlank()) return emptySet()
        _lockedChatIdsByUid.value[uid]?.let { return it }
        val saved = context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getStringSet("$KEY_PREFIX$uid", emptySet())
            .orEmpty()
            .toSet()
        _lockedChatIdsByUid.update { map -> map + (uid to (map[uid] ?: saved)) }
        return _lockedChatIdsByUid.value[uid] ?: saved
    }

    fun isLocked(context: Context, uid: String, chatId: String): Boolean {
        if (uid.isBlank() || chatId.isBlank()) return false
        return chatId in loadForUser(context, uid)
    }

    fun setLocked(context: Context, uid: String, chatId: String, locked: Boolean) {
        if (uid.isBlank() || chatId.isBlank()) return
        var updatedSet: Set<String> = emptySet()
        _lockedChatIdsByUid.update { map ->
            val current = map[uid] ?: loadForUser(context, uid)
            updatedSet = if (locked) current + chatId else current - chatId
            map + (uid to updatedSet)
        }
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putStringSet("$KEY_PREFIX$uid", updatedSet)
            .apply()
    }

    fun authenticateChatLock(
        context: Context,
        title: String,
        subtitle: String,
        onSuccess: () -> Unit,
        onError: (String) -> Unit,
    ) {
        val activity = context.findFragmentActivity()
        if (activity == null) {
            onError("Unable to start device authentication right now.")
            return
        }

        val authenticators =
            BiometricManager.Authenticators.BIOMETRIC_STRONG or
                BiometricManager.Authenticators.DEVICE_CREDENTIAL

        val biometricManager = BiometricManager.from(activity)
        when (biometricManager.canAuthenticate(authenticators)) {
            BiometricManager.BIOMETRIC_SUCCESS -> Unit
            BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED -> {
                onError("Set up a screen lock, PIN, or biometric in device Settings to use Chat Lock.")
                return
            }
            else -> {
                onError("Device authentication is not available on this device.")
                return
            }
        }

        val executor = ContextCompat.getMainExecutor(activity)
        val prompt = BiometricPrompt(
            activity,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    super.onAuthenticationSucceeded(result)
                    onSuccess()
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    super.onAuthenticationError(errorCode, errString)
                    val isUserCancelled =
                        errorCode == BiometricPrompt.ERROR_USER_CANCELED ||
                            errorCode == BiometricPrompt.ERROR_NEGATIVE_BUTTON ||
                            errorCode == BiometricPrompt.ERROR_CANCELED
                    if (!isUserCancelled) {
                        onError(errString.toString().ifBlank { "Authentication failed." })
                    }
                }
            },
        )

        val promptInfo = BiometricPrompt.PromptInfo.Builder()
            .setTitle(title)
            .setSubtitle(subtitle)
            .setAllowedAuthenticators(authenticators)
            .build()

        prompt.authenticate(promptInfo)
    }

    private tailrec fun Context.findFragmentActivity(): FragmentActivity? =
        when (this) {
            is FragmentActivity -> this
            is ContextWrapper -> baseContext.findFragmentActivity()
            else -> null
        }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ChatLockGateScreen(
    title: String,
    errorMessage: String?,
    onUnlockClick: () -> Unit,
    onBackClick: () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 28.dp),
            contentAlignment = Alignment.Center,
        ) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(28.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp, vertical = 28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Surface(
                        modifier = Modifier.size(68.dp),
                        shape = MaterialShapes.Cookie9Sided.toShape(),
                        color = MaterialTheme.colorScheme.primaryContainer,
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Outlined.Lock,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(30.dp),
                            )
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                    Text(
                        text = "$title is locked",
                        fontFamily = GoogleSansFlex,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = errorMessage ?: "Confirm your fingerprint or device PIN to read and send messages.",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (errorMessage != null) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(22.dp))
                    Button(
                        onClick = onUnlockClick,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp),
                        shapes = ButtonDefaults.shapes(),
                    ) {
                        Text(
                            text = "Unlock",
                            fontFamily = GoogleSansFlex,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = onBackClick,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(46.dp),
                        shapes = ButtonDefaults.shapes(),
                    ) {
                        Text(
                            text = "Back",
                            fontFamily = GoogleSansFlex,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
            }
        }
    }
}
