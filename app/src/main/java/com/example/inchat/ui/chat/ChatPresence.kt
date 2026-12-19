package com.example.inchat.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.example.inchat.data.model.Presence
import com.example.inchat.data.repository.FirebaseServerClock

@Composable
fun PresenceStatus(
    presence: Presence,
    isTyping: Boolean,
    secondaryColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    accentColor: Color = MaterialTheme.colorScheme.primary,
) {
    var clock by remember {
        mutableLongStateOf(FirebaseServerClock.now())
    }

    LaunchedEffect(presence.online, presence.lastSeen) {
        while (!presence.online && presence.lastSeen > 0L) {
            clock = FirebaseServerClock.now()
            delay(15_000L)
        }
    }

    if (
        isTyping
    ) {

        Text(

            text =
                "typing…",

            style =
                MaterialTheme
                    .typography
                    .labelSmall,

            color = accentColor
        )

        return
    }

    if (
        presence.online
    ) {

        Row(

            verticalAlignment =
                Alignment.CenterVertically
        ) {

            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(accentColor)
            )

            Spacer(
                modifier =
                    Modifier.width(
                        5.dp
                    )
            )

            Text(

                text =
                    "Online",

                style =
                    MaterialTheme
                        .typography
                        .labelSmall,

                color = secondaryColor
            )
        }

    } else {

        Text(

            text =
                formatLastSeen(
                    presence.lastSeen,
                    clock
                ),

            style =
                MaterialTheme
                    .typography
                    .labelSmall,

            color = secondaryColor
        )
    }
}