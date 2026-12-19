package com.example.inchat.ui.chat

import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.inchat.InChatApplication
import com.example.inchat.data.model.Message
import com.example.inchat.ui.theme.GoogleSansFlex
import com.example.inchat.ui.theme.InChatMotion
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.ConcurrentHashMap

/**
 * Lightweight per-conversation pinned message store backed by an in-memory map,
 * StateFlow, and SharedPreferences.
 */
object PinnedMessageStore {
    private const val PREFS_NAME = "inchat_pinned_messages"
    private const val SYNCED_AT_SUFFIX = "_synced_at"
    private val cache = ConcurrentHashMap<String, String>()
    private val _pinnedByChatKey = MutableStateFlow<Map<String, String?>>(emptyMap())
    val pinnedByChatKey: StateFlow<Map<String, String?>> = _pinnedByChatKey.asStateFlow()

    private fun key(userId: String, chatId: String): String = "$userId:$chatId"

    private fun prefs() =
        InChatApplication.instance.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun getPinnedMessageId(userId: String, chatId: String): String? {
        if (userId.isBlank() || chatId.isBlank()) return null
        val k = key(userId, chatId)
        val resolved = cache[k] ?: prefs().getString(k, null)?.takeIf(String::isNotBlank)?.also { loaded ->
            cache[k] = loaded
        }
        if (!_pinnedByChatKey.value.containsKey(k)) {
            _pinnedByChatKey.value = _pinnedByChatKey.value + (k to resolved)
        }
        return resolved
    }

    fun pinMessage(userId: String, chatId: String, messageId: String) {
        if (userId.isBlank() || chatId.isBlank() || messageId.isBlank()) return
        val k = key(userId, chatId)
        cache[k] = messageId
        prefs().edit()
            .putString(k, messageId)
            .putLong(k + SYNCED_AT_SUFFIX, System.currentTimeMillis())
            .apply()
        _pinnedByChatKey.value = _pinnedByChatKey.value + (k to messageId)
    }

    fun unpinMessage(userId: String, chatId: String) {
        if (userId.isBlank() || chatId.isBlank()) return
        val k = key(userId, chatId)
        cache.remove(k)
        prefs().edit()
            .remove(k)
            .putLong(k + SYNCED_AT_SUFFIX, System.currentTimeMillis())
            .apply()
        _pinnedByChatKey.value = _pinnedByChatKey.value + (k to null)
    }

    fun applySyncedPin(
        userId: String,
        chatId: String,
        targetMessageId: String,
        updatedAtMs: Long,
    ) {
        if (userId.isBlank() || chatId.isBlank() || updatedAtMs <= 0L) return
        val k = key(userId, chatId)
        val p = prefs()
        val lastSyncedAt = p.getLong(k + SYNCED_AT_SUFFIX, 0L)
        if (updatedAtMs <= lastSyncedAt) return

        val cleanTarget = targetMessageId.trim()
        if (cleanTarget.isBlank()) {
            cache.remove(k)
            p.edit()
                .remove(k)
                .putLong(k + SYNCED_AT_SUFFIX, updatedAtMs)
                .apply()
            _pinnedByChatKey.value = _pinnedByChatKey.value + (k to null)
        } else {
            cache[k] = cleanTarget
            p.edit()
                .putString(k, cleanTarget)
                .putLong(k + SYNCED_AT_SUFFIX, updatedAtMs)
                .apply()
            _pinnedByChatKey.value = _pinnedByChatKey.value + (k to cleanTarget)
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun PinnedMessageBanner(
    pinnedMessage: Message?,
    onClick: () -> Unit,
    onUnpin: () -> Unit,
    modifier: Modifier = Modifier,
    chatTheme: ChatTheme = ChatTheme.BITCHAT_GREEN,
) {
    AnimatedVisibility(
        visible = pinnedMessage != null,
        enter = fadeIn(animationSpec = InChatMotion.effects(160)) + expandVertically(),
        exit = fadeOut(animationSpec = InChatMotion.effects(120)) + shrinkVertically(),
        modifier = modifier,
    ) {
        val message = pinnedMessage ?: return@AnimatedVisibility
        val previewText = message.text.trim()
            .let(::formatSharedProfilePreview)
            .let(::formatSharedLocationPreview)
            .ifBlank {
                when (message.attachment?.type) {
                    "photo" -> "Photo"
                    "video" -> "Video"
                    "audio" -> "Voice message"
                    else -> message.attachment?.fileName?.ifBlank { "Attachment" } ?: "Pinned message"
                }
            }

        Surface(
            color = chatTheme.chromeContainerColor.copy(alpha = 0.94f),
            contentColor = chatTheme.chromeOnContainerColor,
            shape = RoundedCornerShape(18.dp),
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 4.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .clickable(onClick = onClick)
                    .padding(start = 12.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .width(3.dp)
                        .height(30.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(chatTheme.statusAccentColor)
                )
                Spacer(Modifier.width(10.dp))
                Icon(
                    imageVector = Icons.Outlined.PushPin,
                    contentDescription = null,
                    tint = chatTheme.statusAccentColor,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(8.dp))
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(1.dp),
                ) {
                    Text(
                        text = "Pinned message",
                        fontFamily = GoogleSansFlex,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = chatTheme.statusAccentColor,
                        maxLines = 1,
                    )
                    Text(
                        text = previewText,
                        style = MaterialTheme.typography.bodySmall,
                        color = chatTheme.chromeOnContainerColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                IconButton(
                    onClick = onUnpin,
                    modifier = Modifier.size(34.dp),
                    shapes = IconButtonDefaults.shapes(),
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Unpin message",
                        tint = chatTheme.secondaryTextColor,
                        modifier = Modifier.size(17.dp),
                    )
                }
            }
        }
    }
}

@Composable
internal fun DisappearingMessagesBanner(
    timer: DisappearingTimer,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    chatTheme: ChatTheme = ChatTheme.BITCHAT_GREEN,
) {
    AnimatedVisibility(
        visible = timer != DisappearingTimer.OFF,
        enter = fadeIn(animationSpec = InChatMotion.effects(160)) + expandVertically(),
        exit = fadeOut(animationSpec = InChatMotion.effects(120)) + shrinkVertically(),
        modifier = modifier,
    ) {
        Surface(
            color = chatTheme.chromeContainerColor.copy(alpha = 0.94f),
            contentColor = chatTheme.chromeOnContainerColor,
            shape = RoundedCornerShape(16.dp),
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 3.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .clickable(onClick = onClick)
                    .padding(horizontal = 12.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Outlined.Timer,
                    contentDescription = null,
                    tint = chatTheme.statusAccentColor,
                    modifier = Modifier.size(15.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "Disappearing messages · ${timer.label}",
                    modifier = Modifier.weight(1f),
                    fontFamily = GoogleSansFlex,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = chatTheme.chromeOnContainerColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Icon(
                    imageVector = Icons.Outlined.ChevronRight,
                    contentDescription = "Change disappearing timer",
                    tint = chatTheme.secondaryTextColor,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}
