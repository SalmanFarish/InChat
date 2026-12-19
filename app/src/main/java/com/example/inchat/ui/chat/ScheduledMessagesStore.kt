package com.example.inchat.ui.chat

import android.Manifest
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.example.inchat.MainActivity
import com.google.firebase.auth.FirebaseAuth
import java.util.concurrent.TimeUnit
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.EditCalendar
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import com.example.inchat.ui.theme.InChatMotion
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.inchat.InChatApplication
import com.example.inchat.ui.theme.GoogleSansFlex
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.UUID

data class ScheduledMessageEntry(
    val id: String,
    val ownerUid: String,
    val chatId: String,
    val isGroup: Boolean,
    val otherUserId: String,
    val otherUserNickname: String,
    val senderNickname: String,
    val text: String,
    val scheduledAtMs: Long,
    val createdAtMs: Long,
)

/**
 * 100% free, on-device scheduled message queue persisted in SharedPreferences.
 */
object ScheduledMessagesStore {
    private const val PREFS_NAME = "inchat_scheduled_messages"
    private const val KEY_ITEMS = "scheduled_items_json"

    private val _items = MutableStateFlow<List<ScheduledMessageEntry>>(
        loadFromPrefs(InChatApplication.instance)
    )
    val items: StateFlow<List<ScheduledMessageEntry>> = _items.asStateFlow()

    @Synchronized
    fun schedule(
        context: Context,
        ownerUid: String,
        chatId: String,
        isGroup: Boolean,
        otherUserId: String = "",
        otherUserNickname: String = "",
        senderNickname: String,
        text: String,
        scheduledAtMs: Long,
    ): ScheduledMessageEntry {
        val entry = ScheduledMessageEntry(
            id = UUID.randomUUID().toString(),
            ownerUid = ownerUid,
            chatId = chatId,
            isGroup = isGroup,
            otherUserId = otherUserId,
            otherUserNickname = otherUserNickname,
            senderNickname = senderNickname,
            text = text.trim(),
            scheduledAtMs = scheduledAtMs,
            createdAtMs = System.currentTimeMillis(),
        )
        val updated = (_items.value + entry).sortedBy { it.scheduledAtMs }
        persist(context, updated)
        enqueueDueWork(context, entry)
        return entry
    }

    @Synchronized
    fun cancel(context: Context, id: String) {
        val updated = _items.value.filterNot { it.id == id }
        persist(context, updated)
        cancelDueWork(context, id)
    }

    @Synchronized
    fun reschedule(context: Context, id: String, newScheduledAtMs: Long) {
        val updated = _items.value
            .map { if (it.id == id) it.copy(scheduledAtMs = newScheduledAtMs) else it }
            .sortedBy { it.scheduledAtMs }
        persist(context, updated)
        updated.firstOrNull { it.id == id }?.let { enqueueDueWork(context, it) }
    }

    @Synchronized
    fun popDueMessages(
        context: Context,
        ownerUid: String,
        chatId: String,
        nowMs: Long = System.currentTimeMillis(),
    ): List<ScheduledMessageEntry> {
        val all = _items.value
        val due = all.filter {
            it.ownerUid == ownerUid && it.chatId == chatId && it.scheduledAtMs <= nowMs
        }
        if (due.isEmpty()) return emptyList()
        val dueIds = due.mapTo(mutableSetOf()) { it.id }
        persist(context, all.filterNot { it.id in dueIds })
        dueIds.forEach { cancelDueWork(context, it) }
        return due
    }

    private fun enqueueDueWork(context: Context, entry: ScheduledMessageEntry) {
        runCatching {
            val delayMs = (entry.scheduledAtMs - System.currentTimeMillis()).coerceAtLeast(0L)
            val request = OneTimeWorkRequestBuilder<ScheduledMessageDueWorker>()
                .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
                .setInputData(workDataOf(ScheduledMessageDueWorker.KEY_ENTRY_ID to entry.id))
                .build()
            WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
                uniqueWorkName(entry.id),
                ExistingWorkPolicy.REPLACE,
                request,
            )
        }
    }

    private fun cancelDueWork(context: Context, id: String) {
        runCatching {
            WorkManager.getInstance(context.applicationContext).cancelUniqueWork(uniqueWorkName(id))
        }
    }

    private fun uniqueWorkName(id: String): String = "scheduled_msg_$id"

    private fun persist(context: Context, list: List<ScheduledMessageEntry>) {
        _items.value = list
        val arr = JSONArray()
        list.forEach { item ->
            arr.put(
                JSONObject().apply {
                    put("id", item.id)
                    put("ownerUid", item.ownerUid)
                    put("chatId", item.chatId)
                    put("isGroup", item.isGroup)
                    put("otherUserId", item.otherUserId)
                    put("otherUserNickname", item.otherUserNickname)
                    put("senderNickname", item.senderNickname)
                    put("text", item.text)
                    put("scheduledAtMs", item.scheduledAtMs)
                    put("createdAtMs", item.createdAtMs)
                }
            )
        }
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_ITEMS, arr.toString())
            .apply()
    }

    private fun loadFromPrefs(context: Context): List<ScheduledMessageEntry> {
        val raw = context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_ITEMS, null)
            ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val id = obj.optString("id")
                    val ownerUid = obj.optString("ownerUid")
                    val chatId = obj.optString("chatId")
                    val text = obj.optString("text")
                    val scheduledAtMs = obj.optLong("scheduledAtMs", 0L)
                    if (id.isNotBlank() && ownerUid.isNotBlank() && chatId.isNotBlank() && text.isNotBlank() && scheduledAtMs > 0L) {
                        add(
                            ScheduledMessageEntry(
                                id = id,
                                ownerUid = ownerUid,
                                chatId = chatId,
                                isGroup = obj.optBoolean("isGroup", false),
                                otherUserId = obj.optString("otherUserId", ""),
                                otherUserNickname = obj.optString("otherUserNickname", ""),
                                senderNickname = obj.optString("senderNickname", ""),
                                text = text,
                                scheduledAtMs = scheduledAtMs,
                                createdAtMs = obj.optLong("createdAtMs", 0L),
                            )
                        )
                    }
                }
            }.sortedBy { it.scheduledAtMs }
        }.getOrDefault(emptyList())
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun ScheduleMessageBottomSheet(
    messagePreview: String,
    onDismiss: () -> Unit,
    onSchedule: (messageText: String, scheduledAtMs: Long) -> Unit,
    initialTimeMs: Long? = null,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var draftText by remember(messagePreview) { mutableStateOf(messagePreview) }
    val hasInitialText = remember(messagePreview) { messagePreview.isNotBlank() }

    val nowMs = remember { System.currentTimeMillis() }
    val defaultTargetMs = remember(nowMs, initialTimeMs) {
        val candidate = initialTimeMs ?: (nowMs + 30L * 60_000L)
        candidate.coerceAtLeast(nowMs + 60_000L)
    }

    val dayFormat = remember { SimpleDateFormat("EEE, MMM d", Locale.getDefault()) }
    val dateOptions = remember(nowMs) {
        val baseCal = Calendar.getInstance().apply {
            timeInMillis = nowMs
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        List(60) { offset ->
            val cal = (baseCal.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, offset) }
            val label = dayFormat.format(cal.time)
            cal.timeInMillis to label
        }
    }

    val hourOptions = remember { (1..12).map { it.toString() } }
    val minuteOptions = remember { (0..59).map { String.format(Locale.US, "%02d", it) } }
    val amPmOptions = remember { listOf("AM", "PM") }

    val initialIndices = remember(defaultTargetMs, dateOptions) {
        val cal = Calendar.getInstance().apply { timeInMillis = defaultTargetMs }
        val targetDayStart = (cal.clone() as Calendar).apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val dateIdx = dateOptions.indexOfFirst { it.first == targetDayStart }.coerceAtLeast(0)
        val hour24 = cal.get(Calendar.HOUR_OF_DAY)
        val isPm = hour24 >= 12
        val hour12 = when {
            hour24 == 0 -> 12
            hour24 > 12 -> hour24 - 12
            else -> hour24
        }
        val hourIdx = (hour12 - 1).coerceIn(0, 11)
        val minuteIdx = cal.get(Calendar.MINUTE).coerceIn(0, 59)
        val amPmIdx = if (isPm) 1 else 0
        intArrayOf(dateIdx, hourIdx, minuteIdx, amPmIdx)
    }

    var selectedDateIdx by remember { mutableIntStateOf(initialIndices[0]) }
    var selectedHourIdx by remember { mutableIntStateOf(initialIndices[1]) }
    var selectedMinuteIdx by remember { mutableIntStateOf(initialIndices[2]) }
    var selectedAmPmIdx by remember { mutableIntStateOf(initialIndices[3]) }

    val selectedTimestampMs = remember(
        selectedDateIdx,
        selectedHourIdx,
        selectedMinuteIdx,
        selectedAmPmIdx,
        dateOptions,
    ) {
        val dayStartMs = dateOptions[selectedDateIdx].first
        val hour12 = selectedHourIdx + 1
        val isPm = selectedAmPmIdx == 1
        val hour24 = when {
            !isPm && hour12 == 12 -> 0
            isPm && hour12 == 12 -> 12
            isPm -> hour12 + 12
            else -> hour12
        }
        Calendar.getInstance().apply {
            timeInMillis = dayStartMs
            set(Calendar.HOUR_OF_DAY, hour24)
            set(Calendar.MINUTE, selectedMinuteIdx)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }

    val isFutureTime = selectedTimestampMs > System.currentTimeMillis() + 30_000L
    val ctaLabel = remember(
        selectedDateIdx,
        selectedHourIdx,
        selectedMinuteIdx,
        selectedAmPmIdx,
        isFutureTime,
        dateOptions,
    ) {
        if (!isFutureTime) {
            "Choose a future time"
        } else {
            val dayPart = when (selectedDateIdx) {
                0 -> "today"
                1 -> "tomorrow"
                else -> dateOptions[selectedDateIdx].second
            }
            val hour12 = selectedHourIdx + 1
            val minuteStr = if (selectedMinuteIdx == 0) "" else ":${minuteOptions[selectedMinuteIdx]}"
            val amPm = amPmOptions[selectedAmPmIdx]
            "Send $dayPart at $hour12$minuteStr $amPm"
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        dragHandle = { BottomSheetDefaults.DragHandle() },
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurface,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .animateContentSize(animationSpec = InChatMotion.sheetContentSpring())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // Header row: Cancel on left, centered title
            Box(modifier = Modifier.fillMaxWidth()) {
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.align(Alignment.CenterStart),
                ) {
                    Text(
                        text = "Cancel",
                        style = MaterialTheme.typography.bodyLarge.copy(
                            fontFamily = GoogleSansFlex,
                            fontWeight = FontWeight.Medium,
                        ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                Text(
                    text = "Schedule message",
                    modifier = Modifier.align(Alignment.Center),
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontFamily = GoogleSansFlex,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 18.sp,
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }

            Spacer(Modifier.height(6.dp))

            Text(
                text = "Choose the date and time to send the message. Time zone is based on your device settings.",
                style = MaterialTheme.typography.bodySmall.copy(
                    fontFamily = GoogleSansFlex,
                    lineHeight = 18.sp,
                ),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 12.dp),
            )

            if (!hasInitialText) {
                Spacer(Modifier.height(14.dp))
                OutlinedTextField(
                    value = draftText,
                    onValueChange = { draftText = it.take(2000) },
                    placeholder = { Text("Type your message…") },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            Spacer(Modifier.height(18.dp))

            // 4-column snapping wheel picker (Date | Hour | Minute | AM/PM)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ScheduleWheelColumn(
                    items = dateOptions.map { it.second },
                    selectedIndex = selectedDateIdx,
                    onSelectedIndexChange = { selectedDateIdx = it },
                    modifier = Modifier.weight(1.85f),
                )
                ScheduleWheelColumn(
                    items = hourOptions,
                    selectedIndex = selectedHourIdx,
                    onSelectedIndexChange = { selectedHourIdx = it },
                    modifier = Modifier.weight(0.75f),
                )
                ScheduleWheelColumn(
                    items = minuteOptions,
                    selectedIndex = selectedMinuteIdx,
                    onSelectedIndexChange = { selectedMinuteIdx = it },
                    modifier = Modifier.weight(0.75f),
                )
                ScheduleWheelColumn(
                    items = amPmOptions,
                    selectedIndex = selectedAmPmIdx,
                    onSelectedIndexChange = { selectedAmPmIdx = it },
                    modifier = Modifier.weight(0.85f),
                )
            }

            Spacer(Modifier.height(22.dp))

            Button(
                onClick = { onSchedule(draftText.trim(), selectedTimestampMs) },
                enabled = draftText.isNotBlank() && isFutureTime,
                shapes = ButtonDefaults.shapes(),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
            ) {
                Text(
                    text = ctaLabel,
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontFamily = GoogleSansFlex,
                        fontSize = 15.5.sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ScheduleWheelColumn(
    items: List<String>,
    selectedIndex: Int,
    onSelectedIndexChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val itemHeight = 46.dp
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = selectedIndex.coerceIn(0, (items.size - 1).coerceAtLeast(0)))
    val snapFlingBehavior = rememberSnapFlingBehavior(lazyListState = listState)
    val coroutineScope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val currentSelectedIndex by rememberUpdatedState(selectedIndex)
    val currentOnSelectedIndexChange by rememberUpdatedState(onSelectedIndexChange)
    val consumeVerticalNestedScroll = remember {
        object : NestedScrollConnection {
            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource,
            ): Offset = Offset(0f, available.y)

            override suspend fun onPostFling(
                consumed: Velocity,
                available: Velocity,
            ): Velocity = Velocity(0f, available.y)
        }
    }

    LaunchedEffect(listState) {
        snapshotFlow { listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset }
            .distinctUntilChanged()
            .collect {
                val layoutInfo = listState.layoutInfo
                val viewportCenter = (layoutInfo.viewportStartOffset + layoutInfo.viewportEndOffset) / 2
                val closest = layoutInfo.visibleItemsInfo.minByOrNull { item ->
                    kotlin.math.abs((item.offset + item.size / 2) - viewportCenter)
                }
                val newIndex = closest?.index
                if (newIndex != null && newIndex in items.indices && newIndex != currentSelectedIndex) {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    currentOnSelectedIndexChange(newIndex)
                }
            }
    }

    Box(
        modifier = modifier
            .height(itemHeight * 3)
            .nestedScroll(consumeVerticalNestedScroll),
        contentAlignment = Alignment.Center,
    ) {
        LazyColumn(
            state = listState,
            flingBehavior = snapFlingBehavior,
            contentPadding = PaddingValues(vertical = itemHeight),
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.fillMaxWidth(),
        ) {
            items(items.size) { index ->
                val isSelected = index == selectedIndex
                val textColor by animateColorAsState(
                    targetValue = if (isSelected) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.48f)
                    },
                    animationSpec = InChatMotion.effects(120),
                    label = "wheelItemColor",
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(itemHeight)
                        .clickable {
                            coroutineScope.launch {
                                listState.animateScrollToItem(index)
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = items[index],
                        style = MaterialTheme.typography.bodyLarge.copy(
                            fontFamily = GoogleSansFlex,
                            fontSize = if (isSelected) 17.sp else 15.sp,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                        ),
                        color = textColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        // Top and bottom divider lines framing the center selection row
        HorizontalDivider(
            modifier = Modifier
                .align(Alignment.Center)
                .padding(bottom = itemHeight)
                .fillMaxWidth(),
            thickness = 1.dp,
            color = MaterialTheme.colorScheme.outlineVariant,
        )
        HorizontalDivider(
            modifier = Modifier
                .align(Alignment.Center)
                .padding(top = itemHeight)
                .fillMaxWidth(),
            thickness = 1.dp,
            color = MaterialTheme.colorScheme.outlineVariant,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun ScheduledMessagesListBottomSheet(
    entries: List<ScheduledMessageEntry>,
    onDismiss: () -> Unit,
    onCancelEntry: (String) -> Unit,
    onSendNow: ((ScheduledMessageEntry) -> Unit)? = null,
    showRecipient: Boolean = false,
    onReschedule: ((ScheduledMessageEntry) -> Unit)? = null,
    onOpenEntry: ((ScheduledMessageEntry) -> Unit)? = null,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val formatter = remember { SimpleDateFormat("EEE, MMM d · h:mm a", Locale.getDefault()) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        dragHandle = { BottomSheetDefaults.DragHandle() },
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurface,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .animateContentSize(animationSpec = InChatMotion.sheetContentSpring())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = if (entries.isEmpty()) "Scheduled messages" else "Scheduled messages (${entries.size})",
                style = MaterialTheme.typography.titleMedium.copy(
                    fontFamily = GoogleSansFlex,
                    fontWeight = FontWeight.SemiBold,
                ),
            )

            if (entries.isEmpty()) {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Schedule,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(30.dp),
                        )
                        Text(
                            text = "No scheduled messages",
                            style = MaterialTheme.typography.titleSmall.copy(
                                fontFamily = GoogleSansFlex,
                                fontWeight = FontWeight.SemiBold,
                            ),
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = "Tap the + button in any chat and choose Schedule to queue a message for later.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(entries, key = { it.id }) { entry ->
                        val recipientLabel = entry.otherUserNickname.trim().ifBlank {
                            if (entry.isGroup) "Group chat" else "Private chat"
                        }
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .then(
                                    if (onOpenEntry != null) {
                                        Modifier.clickable { onOpenEntry(entry) }
                                    } else {
                                        Modifier
                                    }
                                )
                                .animateItem(
                                    fadeInSpec = InChatMotion.effects(150),
                                    fadeOutSpec = InChatMotion.effects(150),
                                    placementSpec = InChatMotion.sheetContentSpring(),
                                ),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    if (showRecipient) {
                                        Text(
                                            text = if (entry.isGroup) "$recipientLabel · Group" else recipientLabel,
                                            style = MaterialTheme.typography.labelMedium.copy(
                                                fontFamily = GoogleSansFlex,
                                                fontWeight = FontWeight.SemiBold,
                                            ),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Spacer(Modifier.height(2.dp))
                                    }
                                    Text(
                                        text = entry.text,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Spacer(Modifier.height(3.dp))
                                    Text(
                                        text = formatter.format(Date(entry.scheduledAtMs)),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                }
                                if (onReschedule != null) {
                                    IconButton(
                                        onClick = { onReschedule(entry) },
                                        modifier = Modifier.size(34.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.EditCalendar,
                                            contentDescription = "Reschedule message",
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(19.dp),
                                        )
                                    }
                                }
                                if (onSendNow != null) {
                                    IconButton(
                                        onClick = { onSendNow(entry) },
                                        modifier = Modifier.size(34.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.ArrowUpward,
                                            contentDescription = "Send now",
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(19.dp),
                                        )
                                    }
                                }
                                IconButton(
                                    onClick = { onCancelEntry(entry.id) },
                                    modifier = Modifier.size(34.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.DeleteOutline,
                                        contentDescription = "Cancel scheduled message",
                                        tint = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.size(19.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Button(
                onClick = onDismiss,
                shapes = ButtonDefaults.shapes(),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Done")
            }
        }
    }
}

class ScheduledMessageDueWorker(
    appContext: Context,
    workerParams: WorkerParameters,
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val entryId = inputData.getString(KEY_ENTRY_ID).orEmpty()
        if (entryId.isBlank()) return Result.success()

        val entry = ScheduledMessagesStore.items.value.firstOrNull { it.id == entryId }
            ?: return Result.success()

        val currentUid = FirebaseAuth.getInstance().currentUser?.uid
        if (currentUid.isNullOrBlank() || currentUid != entry.ownerUid) {
            return Result.success()
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                applicationContext,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return Result.success()
        }

        val recipient = entry.otherUserNickname.trim().ifBlank {
            if (entry.isGroup) "group chat" else "chat"
        }
        val launchIntent = Intent(applicationContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            applicationContext,
            entry.id.hashCode(),
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val notification = NotificationCompat.Builder(
            applicationContext,
            InChatApplication.MESSAGE_CHANNEL_ID,
        )
            .setSmallIcon(applicationContext.applicationInfo.icon)
            .setContentTitle("Scheduled message ready for $recipient")
            .setContentText("Tap to open InChat and send encrypted message")
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()

        NotificationManagerCompat.from(applicationContext)
            .notify(entry.id.hashCode(), notification)

        return Result.success()
    }

    companion object {
        const val KEY_ENTRY_ID = "scheduled_entry_id"
    }
}
