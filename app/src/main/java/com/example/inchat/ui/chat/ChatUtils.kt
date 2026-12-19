package com.example.inchat.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.inchat.data.model.Message
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import com.example.inchat.ui.theme.GoogleSansFlex

@Composable
fun NewMessagesSeparator(
    chatTheme: ChatTheme? = null,
) {
    val lineColor = chatTheme?.secondaryTextColor?.copy(alpha = 0.28f)
        ?: MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.72f)
    val labelColor = chatTheme?.secondaryTextColor
        ?: MaterialTheme.colorScheme.onSurfaceVariant

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 9.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .weight(1f)
                .height(1.dp)
                .background(lineColor)
        )
        Text(
            text = "NEW",
            style = MaterialTheme.typography.labelSmall.copy(
                fontFamily = GoogleSansFlex,
                fontSize = 9.sp,
                letterSpacing = 0.8.sp
            ),
            fontWeight = FontWeight.Medium,
            color = labelColor
        )
        Box(
            modifier = Modifier
                .weight(1f)
                .height(1.dp)
                .background(lineColor)
        )
    }
}

@Composable
fun DaySeparator(
    timestamp: Long,
    chatTheme: ChatTheme? = null,
) {

    if (
        timestamp <= 0L
    ) {

        return
    }

    val containerColor = chatTheme?.chromeContainerColor
        ?: MaterialTheme.colorScheme.surfaceContainerHigh
    val labelColor = chatTheme?.secondaryTextColor
        ?: MaterialTheme.colorScheme.onSurfaceVariant

    Box(

        modifier =
            Modifier
                .fillMaxWidth()
                .padding(
                    vertical =
                        12.dp
                ),

        contentAlignment =
            Alignment.Center
    ) {

        Surface(
            shape = RoundedCornerShape(14.dp),
            color = containerColor,
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
        ) {

            Text(

                text =
                    formatDaySeparator(timestamp).uppercase(Locale.getDefault()),

                modifier =
                    Modifier.padding(
                        start =
                            12.dp,

                        top =
                            5.dp,

                        end =
                            12.dp,

                        bottom =
                            5.dp
                    ),

                style =
                    MaterialTheme.typography.labelSmall.copy(
                        fontFamily = GoogleSansFlex,
                        fontSize = 10.sp,
                        letterSpacing = 0.55.sp
                    ),

                fontWeight =
                    FontWeight.Medium,

                color =
                    labelColor
            )
        }
    }
}

fun countDaySeparators(
    messages: List<Message>
): Int {

    if (
        messages.isEmpty()
    ) {

        return 0
    }

    var count = 0
    var lastValidTimestamp = 0L

    messages.forEach { message ->
        if (message.timestamp > 0L) {
            if (
                lastValidTimestamp <= 0L ||
                !isSameCalendarDay(
                    lastValidTimestamp,
                    message.timestamp
                )
            ) {
                count++
            }
            lastValidTimestamp = message.timestamp
        }
    }

    return count
}

fun countDaySeparatorsBeforeIndex(
    messages: List<Message>,
    targetIndex: Int
): Int {

    if (
        messages.isEmpty() ||
        targetIndex <= 0
    ) {

        return 0
    }

    var count = 0
    var lastValidTimestamp = 0L
    val limit = targetIndex.coerceAtMost(messages.size)

    for (index in 0 until limit) {
        val message = messages[index]
        if (message.timestamp <= 0L) {
            continue
        }
        if (
            lastValidTimestamp <= 0L ||
            !isSameCalendarDay(
                lastValidTimestamp,
                message.timestamp
            )
        ) {
            count++
        }
        lastValidTimestamp = message.timestamp
    }

    return count
}

fun getBlockedMessage(
    blockState: BlockState,
    otherUserNickname: String
): String {

    return when (
        blockState
    ) {

        BlockState.I_BLOCKED_THEM ->
            "You blocked $otherUserNickname"

        BlockState.THEY_BLOCKED_ME ->
            "$otherUserNickname has blocked you"

        BlockState.NONE ->
            ""
    }
}

fun formatMessageTime(
    timestamp: Long
): String {

    if (
        timestamp <= 0L
    ) {

        return ""
    }

    return SimpleDateFormat(
        "hh:mm a",
        Locale.getDefault()
    ).format(
        Date(
            timestamp
        )
    )
}

fun isSameCalendarDay(
    firstTimestamp: Long,
    secondTimestamp: Long
): Boolean {

    if (
        firstTimestamp <= 0L ||
        secondTimestamp <= 0L
    ) {

        return true
    }

    val first =
        Calendar.getInstance().apply {

            timeInMillis =
                firstTimestamp
        }

    val second =
        Calendar.getInstance().apply {

            timeInMillis =
                secondTimestamp
        }

    return first.get(
        Calendar.ERA
    ) ==
            second.get(
                Calendar.ERA
            ) &&

            first.get(
                Calendar.YEAR
            ) ==
            second.get(
                Calendar.YEAR
            ) &&

            first.get(
                Calendar.DAY_OF_YEAR
            ) ==
            second.get(
                Calendar.DAY_OF_YEAR
            )
}

fun getDayKey(
    timestamp: Long
): String {

    val calendar =
        Calendar.getInstance().apply {

            timeInMillis =
                timestamp
        }

    return "${calendar.get(Calendar.YEAR)}_" +
            "${calendar.get(Calendar.DAY_OF_YEAR)}"
}

fun formatDaySeparator(
    timestamp: Long
): String {

    val todayCalendar =
        Calendar.getInstance()

    val yesterdayCalendar =
        Calendar.getInstance().apply {

            add(
                Calendar.DAY_OF_YEAR,
                -1
            )
        }

    val messageCalendar =
        Calendar.getInstance().apply {

            timeInMillis =
                timestamp
        }

    return when {

        isSameCalendarDay(
            messageCalendar.timeInMillis,
            todayCalendar.timeInMillis
        ) -> {

            "Today"
        }

        isSameCalendarDay(
            messageCalendar.timeInMillis,
            yesterdayCalendar.timeInMillis
        ) -> {

            "Yesterday"
        }

        else -> {

            SimpleDateFormat(
                "d MMM yyyy",
                Locale.getDefault()
            ).format(
                Date(
                    timestamp
                )
            )
        }
    }
}

fun formatLastSeen(
    timestamp: Long,
    currentTimeMillis: Long = System.currentTimeMillis()
): String {

    if (
        timestamp <= 0L
    ) {

        return "Offline"
    }

    val difference =
        currentTimeMillis -
                timestamp

    val minute =
        60_000L

    val hour =
        60 *
                minute

    val day =
        24 *
                hour

    val safeDifference =
        difference.coerceAtLeast(0L)

    return when {

        safeDifference < minute ->
            "Last seen just now"

        safeDifference < hour ->
            "Last seen " + (safeDifference / minute) + " min ago"

        safeDifference < day ->
            "Last seen " + (safeDifference / hour) + " hr ago"

        safeDifference < 7 * day ->
            "Last seen " + (safeDifference / day) + " days ago"

        else ->
            "Last seen recently"
    }
}