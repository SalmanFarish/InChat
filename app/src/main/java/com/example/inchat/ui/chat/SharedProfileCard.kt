package com.example.inchat.ui.chat

import android.net.Uri
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.inchat.data.repository.UserRepository
import com.example.inchat.ui.profile.InChatProfileAvatar
import com.example.inchat.ui.theme.GoogleSansFlex

private const val SHARED_PROFILE_PREFIX = "[[inchat_profile:"
private const val SHARED_PROFILE_SUFFIX = "]]"

data class SharedProfilePayload(
    val uid: String,
    val username: String,
    val displayName: String,
)

fun encodeSharedProfileMessage(
    uid: String,
    username: String,
    displayName: String,
): String {
    val cleanUsername = username.trim().removePrefix("@")
    val cleanName = displayName.trim().ifBlank { cleanUsername }
    return buildString {
        append(SHARED_PROFILE_PREFIX)
        append("uid=").append(Uri.encode(uid.trim()))
        append("&username=").append(Uri.encode(cleanUsername))
        append("&name=").append(Uri.encode(cleanName))
        append(SHARED_PROFILE_SUFFIX)
    }
}

fun parseSharedProfileMessage(text: String): SharedProfilePayload? {
    val trimmed = text.trim()
    if (!trimmed.startsWith(SHARED_PROFILE_PREFIX) || !trimmed.endsWith(SHARED_PROFILE_SUFFIX)) {
        return null
    }
    val body = trimmed
        .removePrefix(SHARED_PROFILE_PREFIX)
        .removeSuffix(SHARED_PROFILE_SUFFIX)
        .trim()
    if (body.isBlank()) return null

    var uid = ""
    var username = ""
    var name = ""
    body.split("&").forEach { pair ->
        val idx = pair.indexOf('=')
        if (idx <= 0) return@forEach
        val key = pair.substring(0, idx)
        val value = Uri.decode(pair.substring(idx + 1))
        when (key) {
            "uid" -> uid = value.trim()
            "username" -> username = value.trim().removePrefix("@")
            "name" -> name = value.trim()
        }
    }
    if (username.isBlank() && uid.isBlank()) return null
    return SharedProfilePayload(
        uid = uid,
        username = username,
        displayName = name.ifBlank { username.ifBlank { "InChat user" } },
    )
}

fun formatSharedProfilePreview(text: String): String {
    val payload = parseSharedProfileMessage(text) ?: return text
    return if (payload.username.isNotBlank()) {
        "Profile · @${payload.username}"
    } else {
        "Profile · ${payload.displayName}"
    }
}

@Composable
fun SharedProfileMessageCard(
    payload: SharedProfilePayload,
    isMe: Boolean,
    textColor: Color,
    chatTheme: ChatTheme,
    enabled: Boolean = true,
    onViewProfile: () -> Unit,
) {
    val repository = remember { UserRepository() }
    var resolvedUid by remember(payload.uid, payload.username) {
        mutableStateOf(payload.uid)
    }
    var resolvedUsername by remember(payload.uid, payload.username) {
        mutableStateOf(payload.username)
    }
    var resolvedName by remember(payload.displayName, payload.username) {
        mutableStateOf(payload.displayName.ifBlank { payload.username })
    }
    var photoUrl by remember(payload.uid) {
        mutableStateOf(
            if (payload.uid.isNotBlank()) {
                repository.getCachedPhotoForUser(payload.uid)
            } else {
                ""
            }
        )
    }

    LaunchedEffect(payload.uid, payload.username) {
        val user = if (payload.uid.isNotBlank()) {
            runCatching { repository.getUserByIdFast(payload.uid) }.getOrNull()
        } else if (payload.username.isNotBlank()) {
            runCatching { repository.getUserByUsername(payload.username) }.getOrNull()
        } else {
            null
        }
        if (user != null) {
            if (resolvedUid.isBlank()) {
                resolvedUid = user.uid
            }
            val liveUsername = user.username.trim().removePrefix("@")
            if (liveUsername.isNotBlank()) {
                resolvedUsername = liveUsername
            }
            val liveName = user.displayName.trim().ifBlank { liveUsername }
            if (liveName.isNotBlank()) {
                resolvedName = liveName
            }
            val livePhoto = user.profilePhotoData.ifBlank { user.profilePhotoUrl }
            if (livePhoto.isNotBlank()) {
                photoUrl = livePhoto
            }
        }
    }

    LaunchedEffect(resolvedUid) {
        if (resolvedUid.isBlank()) return@LaunchedEffect
        repository.observeUserPhoto(resolvedUid).collect { livePhoto ->
            if (livePhoto.isNotBlank()) {
                photoUrl = livePhoto
            }
        }
    }

    val buttonBg = if (isMe) {
        textColor.copy(alpha = 0.14f)
    } else {
        chatTheme.statusAccentColor.copy(alpha = 0.14f)
    }
    val buttonContentColor = if (isMe) {
        textColor
    } else {
        chatTheme.statusAccentColor
    }
    val buttonBorderColor = if (isMe) {
        textColor.copy(alpha = 0.20f)
    } else {
        chatTheme.statusAccentColor.copy(alpha = 0.24f)
    }

    Column(
        modifier = Modifier
            .widthIn(min = 212.dp, max = 264.dp)
            .padding(vertical = 2.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            InChatProfileAvatar(
                profilePhotoUrl = photoUrl,
                modifier = Modifier.size(46.dp),
                iconSize = 24.dp,
                contentDescription = resolvedName,
            )

            Spacer(Modifier.width(11.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = resolvedName.ifBlank { "InChat user" },
                    fontFamily = GoogleSansFlex,
                    fontSize = 15.5.sp,
                    lineHeight = 20.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = textColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (resolvedUsername.isNotBlank()) {
                    Spacer(Modifier.height(1.dp))
                    Text(
                        text = "@$resolvedUsername",
                        fontFamily = GoogleSansFlex,
                        fontSize = 12.5.sp,
                        lineHeight = 16.sp,
                        color = textColor.copy(alpha = 0.72f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .height(36.dp)
                .clip(RoundedCornerShape(50))
                .clickable(enabled = enabled, onClick = onViewProfile),
            shape = RoundedCornerShape(50),
            color = buttonBg,
            border = BorderStroke(0.8.dp, buttonBorderColor),
            tonalElevation = 0.dp,
        ) {
            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Person,
                        contentDescription = null,
                        tint = buttonContentColor,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = "View profile",
                        fontFamily = GoogleSansFlex,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = buttonContentColor,
                    )
                }
            }
        }
    }
}
