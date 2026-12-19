package com.example.inchat.ui.chat

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.inchat.data.model.Message
import com.example.inchat.ui.theme.GoogleSansFlex
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class StarredMessageEntry(
    val messageId: String,
    val senderId: String,
    val senderNickname: String,
    val text: String,
    val timestamp: Long,
    val attachmentType: String = "",
    val starredAt: Long = System.currentTimeMillis(),
)

object StarredMessagesStore {
    private const val PREFS_NAME = "inchat_starred_messages"

    private val _starredByChatKey =
        MutableStateFlow<Map<String, List<StarredMessageEntry>>>(emptyMap())
    val starredByChatKey: StateFlow<Map<String, List<StarredMessageEntry>>> =
        _starredByChatKey.asStateFlow()

    fun chatKey(uid: String, chatId: String): String = "${uid}_$chatId"

    fun loadForChat(context: Context, uid: String, chatId: String): List<StarredMessageEntry> {
        if (uid.isBlank() || chatId.isBlank()) return emptyList()
        val key = chatKey(uid, chatId)
        _starredByChatKey.value[key]?.let { return it }
        val raw = context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(key, null)
        val parsed = decodeEntries(raw)
        _starredByChatKey.value = _starredByChatKey.value + (key to parsed)
        return parsed
    }

    fun toggleStar(
        context: Context,
        uid: String,
        chatId: String,
        message: Message,
    ): Boolean {
        if (uid.isBlank() || chatId.isBlank() || message.id.isBlank()) return false
        val current = loadForChat(context, uid, chatId)
        val alreadyStarred = current.any { it.messageId == message.id }
        val updated = if (alreadyStarred) {
            current.filterNot { it.messageId == message.id }
        } else {
            val entry = StarredMessageEntry(
                messageId = message.id,
                senderId = message.senderId,
                senderNickname = message.senderNickname,
                text = message.text,
                timestamp = message.timestamp,
                attachmentType = message.attachment?.type.orEmpty(),
                starredAt = System.currentTimeMillis(),
            )
            (listOf(entry) + current).sortedByDescending { it.starredAt }
        }
        persist(context, uid, chatId, updated)
        return !alreadyStarred
    }

    fun removeStar(context: Context, uid: String, chatId: String, messageId: String) {
        if (uid.isBlank() || chatId.isBlank() || messageId.isBlank()) return
        val current = loadForChat(context, uid, chatId)
        val updated = current.filterNot { it.messageId == messageId }
        if (updated.size != current.size) {
            persist(context, uid, chatId, updated)
        }
    }

    fun removeStars(context: Context, uid: String, chatId: String, messageIds: Set<String>) {
        if (uid.isBlank() || chatId.isBlank() || messageIds.isEmpty()) return
        val current = loadForChat(context, uid, chatId)
        val updated = current.filterNot { it.messageId in messageIds }
        if (updated.size != current.size) {
            persist(context, uid, chatId, updated)
        }
    }

    fun clearChat(context: Context, uid: String, chatId: String) {
        if (uid.isBlank() || chatId.isBlank()) return
        val key = chatKey(uid, chatId)
        _starredByChatKey.value = _starredByChatKey.value - key
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .remove(key)
            .apply()
    }

    private fun persist(
        context: Context,
        uid: String,
        chatId: String,
        entries: List<StarredMessageEntry>,
    ) {
        val key = chatKey(uid, chatId)
        _starredByChatKey.value = _starredByChatKey.value + (key to entries)
        val json = JSONArray().apply {
            entries.forEach { e ->
                put(
                    JSONObject().apply {
                        put("messageId", e.messageId)
                        put("senderId", e.senderId)
                        put("senderNickname", e.senderNickname)
                        put("text", e.text)
                        put("timestamp", e.timestamp)
                        put("attachmentType", e.attachmentType)
                        put("starredAt", e.starredAt)
                    }
                )
            }
        }.toString()
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(key, json)
            .apply()
    }

    private fun decodeEntries(raw: String?): List<StarredMessageEntry> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList(arr.length()) {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val id = obj.optString("messageId")
                    if (id.isBlank()) continue
                    add(
                        StarredMessageEntry(
                            messageId = id,
                            senderId = obj.optString("senderId"),
                            senderNickname = obj.optString("senderNickname"),
                            text = obj.optString("text"),
                            timestamp = obj.optLong("timestamp"),
                            attachmentType = obj.optString("attachmentType"),
                            starredAt = obj.optLong("starredAt"),
                        )
                    )
                }
            }.sortedByDescending { it.starredAt }
        }.getOrDefault(emptyList())
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun StarredMessagesDialog(
    entries: List<StarredMessageEntry>,
    currentUserId: String,
    fallbackOtherName: String = "Contact",
    onJumpToMessage: ((String) -> Unit)? = null,
    onUnstar: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 28.dp)
                .heightIn(max = 560.dp),
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            border = BorderStroke(
                width = 1.dp,
                color = MaterialTheme.colorScheme.outlineVariant,
            ),
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 20.dp, end = 12.dp, top = 14.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Surface(
                        modifier = Modifier.size(34.dp),
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primaryContainer,
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Filled.Star,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Starred messages",
                            fontFamily = GoogleSansFlex,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = if (entries.isEmpty()) {
                                "No starred messages yet"
                            } else {
                                "${entries.size} ${if (entries.size == 1) "message" else "messages"}"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    FilledTonalIconButton(
                        onClick = onDismiss,
                        shapes = IconButtonDefaults.shapes(),
                        modifier = Modifier.size(36.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = "Close",
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }

                if (entries.isEmpty()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 28.dp, vertical = 42.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Surface(
                            modifier = Modifier.size(64.dp),
                            shape = MaterialShapes.Cookie9Sided.toShape(),
                            color = MaterialTheme.colorScheme.primaryContainer,
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Outlined.StarOutline,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.size(28.dp),
                                )
                            }
                        }
                        Spacer(Modifier.height(14.dp))
                        Text(
                            text = "Nothing starred yet",
                            fontFamily = GoogleSansFlex,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "Long-press any message in this chat and tap Star to keep it handy here.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth(),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(entries, key = { it.messageId }) { entry ->
                            val senderLabel = when {
                                entry.senderId == currentUserId -> "You"
                                entry.senderNickname.isNotBlank() -> entry.senderNickname
                                else -> fallbackOtherName
                            }
                            val previewBody = formatSharedLocationPreview(
                                formatSharedProfilePreview(entry.text)
                            ).ifBlank {
                                when (entry.attachmentType) {
                                    "photo" -> "Photo"
                                    "video" -> "Video"
                                    "audio" -> "Voice message"
                                    else -> "Message"
                                }
                            }
                            val timeLabel = if (entry.timestamp > 0L) {
                                SimpleDateFormat("dd MMM, hh:mm a", Locale.getDefault())
                                    .format(Date(entry.timestamp))
                            } else {
                                ""
                            }

                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .then(
                                        if (onJumpToMessage != null && entry.messageId.isNotBlank()) {
                                            Modifier.clickable { onJumpToMessage(entry.messageId) }
                                        } else {
                                            Modifier
                                        }
                                    ),
                                shape = RoundedCornerShape(18.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                border = BorderStroke(
                                    width = 0.8.dp,
                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f),
                                ),
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.Top,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            Text(
                                                text = senderLabel,
                                                fontFamily = GoogleSansFlex,
                                                fontSize = 12.5.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.primary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            if (timeLabel.isNotBlank()) {
                                                Text(
                                                    text = "· $timeLabel",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 1,
                                                )
                                            }
                                        }
                                        Spacer(Modifier.height(4.dp))
                                        Text(
                                            text = previewBody,
                                            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp),
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 4,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }

                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        if (onJumpToMessage != null && entry.messageId.isNotBlank()) {
                                            IconButton(
                                                onClick = { onJumpToMessage(entry.messageId) },
                                                modifier = Modifier.size(34.dp),
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Outlined.ChatBubbleOutline,
                                                    contentDescription = "Show in chat",
                                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    modifier = Modifier.size(17.dp),
                                                )
                                            }
                                        }
                                        if (entry.text.isNotBlank()) {
                                            IconButton(
                                                onClick = {
                                                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                                    clipboard.setPrimaryClip(
                                                        ClipData.newPlainText("Starred message", entry.text)
                                                    )
                                                },
                                                modifier = Modifier.size(34.dp),
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Outlined.ContentCopy,
                                                    contentDescription = "Copy message",
                                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    modifier = Modifier.size(17.dp),
                                                )
                                            }
                                        }
                                        IconButton(
                                            onClick = { onUnstar(entry.messageId) },
                                            modifier = Modifier.size(34.dp),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Filled.Star,
                                                contentDescription = "Unstar message",
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(18.dp),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
