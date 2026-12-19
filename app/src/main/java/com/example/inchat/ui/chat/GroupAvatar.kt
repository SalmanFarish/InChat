package com.example.inchat.ui.chat

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.inchat.ui.profile.InChatProfileAvatar

@Composable
fun GroupAvatar(
    groupName: String,
    modifier: Modifier = Modifier,
    fontSize: TextUnit = 24.sp,
    groupPhotoUrl: String = ""
) {
    if (groupPhotoUrl.isNotBlank()) {
        InChatProfileAvatar(
            profilePhotoUrl = groupPhotoUrl,
            modifier = modifier,
            contentDescription = "$groupName group photo"
        )
        return
    }

    val iconSize = (fontSize.value * 1.35f).dp.coerceAtLeast(18.dp)

    Surface(
        modifier = modifier,
        shape = CircleShape,
        color = MaterialTheme.colorScheme.primaryContainer
    ) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.Groups,
                contentDescription = "$groupName group avatar",
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.size(iconSize)
            )
        }
    }
}
