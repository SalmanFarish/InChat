package com.example.inchat.ui.chat

import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.example.inchat.ui.theme.GoogleSansFlex
import com.example.inchat.ui.theme.InChatMotion
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlin.math.ceil

enum class MuteDuration(
    val label: String,
    val subtitle: String,
    val durationMs: Long,
) {
    EIGHT_HOURS("8 hours", "Silence for 8 hours", 8L * 60L * 60L * 1000L),
    ONE_WEEK("1 week", "Silence for 7 days", 7L * 24L * 60L * 60L * 1000L),
    ALWAYS("Always", "Until you unmute", Long.MAX_VALUE),
}

object ChatMuteStore {
    private const val PREFS_NAME = "inchat_chat_mute"
    private const val KEY_PREFIX = "muted_"

    private val _mutedUntilByChatKey = MutableStateFlow<Map<String, Long>>(emptyMap())
    val mutedUntilByChatKey: StateFlow<Map<String, Long>> = _mutedUntilByChatKey.asStateFlow()

    @Volatile
    private var loadedUids = emptySet<String>()

    fun chatKey(uid: String, chatId: String): String = "${uid}_$chatId"

    private fun prefKey(uid: String, chatId: String): String = "$KEY_PREFIX${uid}_$chatId"

    fun loadForUser(context: Context, uid: String) {
        if (uid.isBlank() || uid in loadedUids) return
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val prefix = "$KEY_PREFIX${uid}_"
        val now = System.currentTimeMillis()
        val active = LinkedHashMap<String, Long>()
        var editor: android.content.SharedPreferences.Editor? = null
        for ((key, value) in prefs.all) {
            if (!key.startsWith(prefix)) continue
            val chatId = key.removePrefix(prefix)
            val untilMs = (value as? Number)?.toLong() ?: 0L
            if (untilMs == Long.MAX_VALUE || untilMs > now) {
                active[chatKey(uid, chatId)] = untilMs
            } else {
                editor = (editor ?: prefs.edit()).remove(key)
            }
        }
        editor?.apply()
        _mutedUntilByChatKey.update { current ->
            val retained = current.filterKeys { !it.startsWith("${uid}_") }
            retained + active
        }
        loadedUids = loadedUids + uid
    }

    fun isMutedValue(mutedUntilMs: Long?, nowMs: Long = System.currentTimeMillis()): Boolean =
        mutedUntilMs != null && (mutedUntilMs == Long.MAX_VALUE || mutedUntilMs > nowMs)

    fun isMuted(
        context: Context,
        uid: String,
        chatId: String,
        nowMs: Long = System.currentTimeMillis(),
    ): Boolean {
        if (uid.isBlank() || chatId.isBlank()) return false
        loadForUser(context, uid)
        val key = chatKey(uid, chatId)
        val untilMs = _mutedUntilByChatKey.value[key] ?: return false
        if (isMutedValue(untilMs, nowMs)) return true
        unmute(context, uid, chatId)
        return false
    }

    fun mute(
        context: Context,
        uid: String,
        chatId: String,
        duration: MuteDuration,
    ) {
        if (uid.isBlank() || chatId.isBlank()) return
        loadForUser(context, uid)
        val untilMs = if (duration == MuteDuration.ALWAYS) {
            Long.MAX_VALUE
        } else {
            System.currentTimeMillis() + duration.durationMs
        }
        val key = chatKey(uid, chatId)
        _mutedUntilByChatKey.update { it + (key to untilMs) }
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putLong(prefKey(uid, chatId), untilMs)
            .apply()
    }

    fun unmute(context: Context, uid: String, chatId: String) {
        if (uid.isBlank() || chatId.isBlank()) return
        val key = chatKey(uid, chatId)
        _mutedUntilByChatKey.update { it - key }
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .remove(prefKey(uid, chatId))
            .apply()
    }

    fun formatMutedLabel(
        mutedUntilMs: Long?,
        nowMs: Long = System.currentTimeMillis(),
    ): String {
        if (!isMutedValue(mutedUntilMs, nowMs)) return "Off"
        val untilMs = mutedUntilMs ?: return "Off"
        if (untilMs == Long.MAX_VALUE) return "Muted always"
        val remainingMs = (untilMs - nowMs).coerceAtLeast(0L)
        val hours = ceil(remainingMs / 3_600_000.0).toLong()
        return when {
            hours >= 48L -> "Muted · ${ceil(remainingMs / 86_400_000.0).toLong()}d left"
            hours >= 1L -> "Muted · ${hours}h left"
            else -> "Muted · <1h left"
        }
    }
}

@Composable
fun MuteDurationDialog(
    onSelectDuration: (MuteDuration) -> Unit,
    onDismiss: () -> Unit,
) {
    Dialog(onDismissRequest = onDismiss) {
        val visibilityState = remember {
            MutableTransitionState(false).apply { targetState = true }
        }
        AnimatedVisibility(
            visibleState = visibilityState,
            enter = fadeIn(animationSpec = InChatMotion.effects(160)) +
                scaleIn(
                    initialScale = 0.90f,
                    animationSpec = InChatMotion.dialogSpring(),
                ),
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 336.dp),
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            border = BorderStroke(
                width = 1.dp,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
            ),
            tonalElevation = 6.dp,
            shadowElevation = 8.dp,
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 20.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.size(36.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Outlined.NotificationsOff,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(19.dp),
                            )
                        }
                    }
                    Text(
                        text = "Mute notifications",
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontFamily = GoogleSansFlex,
                            fontWeight = FontWeight.SemiBold,
                        ),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }

                Text(
                    text = "Choose how long to silence message and call notifications for this chat.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 4.dp),
                )

                MuteDuration.entries.forEach { option ->
                    Surface(
                        onClick = { onSelectDuration(option) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp),
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(
                            width = 1.dp,
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
                        ),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = option.label,
                                style = MaterialTheme.typography.titleSmall.copy(
                                    fontFamily = GoogleSansFlex,
                                    fontSize = 13.5.sp,
                                ),
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = option.subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
        }
    }
}
