package com.example.inchat.ui.settings

import android.content.Context
import android.os.SystemClock
import android.view.Window
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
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
import com.example.inchat.ui.theme.GoogleSansFlex
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class AppLockTimeout(val durationMs: Long, val label: String) {
    IMMEDIATE(0L, "Immediately"),
    ONE_MINUTE(60_000L, "After 1 minute"),
    FIVE_MINUTES(5 * 60_000L, "After 5 minutes"),
    THIRTY_MINUTES(30 * 60_000L, "After 30 minutes");

    companion object {
        fun fromDurationMs(ms: Long): AppLockTimeout =
            entries.firstOrNull { it.durationMs == ms } ?: IMMEDIATE
    }
}

object AppLockStore {
    private const val PREFS_NAME = "inchat_app_lock"
    private const val KEY_ENABLED_PREFIX = "app_lock_enabled_"
    private const val KEY_TIMEOUT_PREFIX = "app_lock_timeout_"

    private val _enabledByUid = MutableStateFlow<Map<String, Boolean>>(emptyMap())
    val enabledByUid: StateFlow<Map<String, Boolean>> = _enabledByUid.asStateFlow()

    private val _timeoutByUid = MutableStateFlow<Map<String, AppLockTimeout>>(emptyMap())
    val timeoutByUid: StateFlow<Map<String, AppLockTimeout>> = _timeoutByUid.asStateFlow()

    private val _isLocked = MutableStateFlow(false)
    val isLocked: StateFlow<Boolean> = _isLocked.asStateFlow()

    @Volatile
    private var lastBackgroundElapsedMs: Long = 0L

    @Volatile
    private var hasUnlockedThisSessionForUid: String? = null

    fun loadForUser(context: Context, uid: String): Boolean {
        if (uid.isBlank()) return false
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val enabled = _enabledByUid.value[uid] ?: prefs.getBoolean("$KEY_ENABLED_PREFIX$uid", false).also {
            _enabledByUid.update { map -> map + (uid to it) }
        }
        if (!_timeoutByUid.value.containsKey(uid)) {
            val timeoutMs = prefs.getLong("$KEY_TIMEOUT_PREFIX$uid", AppLockTimeout.IMMEDIATE.durationMs)
            _timeoutByUid.update { map -> map + (uid to AppLockTimeout.fromDurationMs(timeoutMs)) }
        }
        return enabled
    }

    fun isEnabled(context: Context, uid: String): Boolean = loadForUser(context, uid)

    fun getTimeout(context: Context, uid: String): AppLockTimeout {
        if (uid.isBlank()) return AppLockTimeout.IMMEDIATE
        loadForUser(context, uid)
        return _timeoutByUid.value[uid] ?: AppLockTimeout.IMMEDIATE
    }

    fun setEnabled(context: Context, uid: String, enabled: Boolean) {
        if (uid.isBlank()) return
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean("$KEY_ENABLED_PREFIX$uid", enabled)
            .apply()
        _enabledByUid.update { map -> map + (uid to enabled) }
        if (enabled) {
            hasUnlockedThisSessionForUid = uid
            _isLocked.value = false
        } else {
            _isLocked.value = false
        }
    }

    fun setTimeout(context: Context, uid: String, timeout: AppLockTimeout) {
        if (uid.isBlank()) return
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putLong("$KEY_TIMEOUT_PREFIX$uid", timeout.durationMs)
            .apply()
        _timeoutByUid.update { map -> map + (uid to timeout) }
    }

    fun onAppBackgrounded(context: Context, uid: String?) {
        if (uid.isNullOrBlank()) return
        if (isEnabled(context, uid)) {
            lastBackgroundElapsedMs = SystemClock.elapsedRealtime()
        }
    }

    fun onAppForegrounded(context: Context, uid: String?) {
        if (uid.isNullOrBlank()) {
            _isLocked.value = false
            return
        }
        if (!isEnabled(context, uid)) {
            _isLocked.value = false
            return
        }
        val timeout = getTimeout(context, uid)
        val shouldLock = if (hasUnlockedThisSessionForUid != uid) {
            true
        } else if (lastBackgroundElapsedMs > 0L) {
            val elapsed = (SystemClock.elapsedRealtime() - lastBackgroundElapsedMs).coerceAtLeast(0L)
            elapsed >= timeout.durationMs
        } else {
            false
        }
        if (shouldLock) {
            _isLocked.value = true
        }
    }

    fun unlock(uid: String) {
        hasUnlockedThisSessionForUid = uid
        lastBackgroundElapsedMs = 0L
        _isLocked.value = false
    }

    fun resetForLogout() {
        hasUnlockedThisSessionForUid = null
        lastBackgroundElapsedMs = 0L
        _isLocked.value = false
    }
}

object ScreenSecurityStore {
    private const val PREFS_NAME = "inchat_app_lock"
    private const val KEY_SCREEN_SECURITY_PREFIX = "screen_security_enabled_"

    private val _enabledByUid = MutableStateFlow<Map<String, Boolean>>(emptyMap())
    val enabledByUid: StateFlow<Map<String, Boolean>> = _enabledByUid.asStateFlow()

    fun loadForUser(context: Context, uid: String): Boolean {
        if (uid.isBlank()) return false
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val enabled = _enabledByUid.value[uid]
            ?: prefs.getBoolean("$KEY_SCREEN_SECURITY_PREFIX$uid", false).also {
                _enabledByUid.update { map -> map + (uid to it) }
            }
        return enabled
    }

    fun setEnabled(context: Context, uid: String, enabled: Boolean) {
        if (uid.isBlank()) return
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean("$KEY_SCREEN_SECURITY_PREFIX$uid", enabled)
            .apply()
        _enabledByUid.update { map -> map + (uid to enabled) }
    }

    fun applyToWindow(window: Window?, enabled: Boolean) {
        if (window == null) return
        if (enabled) {
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun AppLockGateScreen(
    errorMessage: String?,
    onUnlockClick: () -> Unit,
) {
    BackHandler(enabled = true) { }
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
                        text = "InChat is locked",
                        fontFamily = GoogleSansFlex,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = errorMessage ?: "Confirm your fingerprint or device PIN to open InChat.",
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
                }
            }
        }
    }
}
