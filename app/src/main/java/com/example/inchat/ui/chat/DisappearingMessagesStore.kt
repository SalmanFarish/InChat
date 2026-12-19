package com.example.inchat.ui.chat

import android.content.Context
import com.example.inchat.data.local.LocalChatDatabase
import com.example.inchat.data.media.EncryptedMediaCache
import com.example.inchat.data.model.Message
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

enum class DisappearingTimer(val durationMs: Long, val label: String) {
    OFF(0L, "Off"),
    HOURS_24(24L * 60L * 60L * 1000L, "24 hours"),
    DAYS_7(7L * 24L * 60L * 60L * 1000L, "7 days"),
    DAYS_30(30L * 24L * 60L * 60L * 1000L, "30 days");

    companion object {
        fun fromDurationMs(ms: Long): DisappearingTimer =
            entries.firstOrNull { it.durationMs == ms } ?: OFF
    }
}

/**
 * Local per-chat disappearing messages timer backed by SharedPreferences + StateFlow.
 * Filters expired messages and call logs in the chat view without modifying Room or E2EE storage.
 */
object DisappearingMessagesStore {

    private const val PREFS_NAME = "inchat_disappearing_messages"
    private const val ENABLED_AT_SUFFIX = "_enabled_at"
    private const val EVENTS_SUFFIX = "_events"
    private const val MAX_EVENTS_PER_CHAT = 20

    private val _timersByChatKey = MutableStateFlow<Map<String, DisappearingTimer>>(emptyMap())
    val timersByChatKey: StateFlow<Map<String, DisappearingTimer>> = _timersByChatKey.asStateFlow()

    private val _enabledAtByChatKey = MutableStateFlow<Map<String, Long>>(emptyMap())
    val enabledAtByChatKey: StateFlow<Map<String, Long>> = _enabledAtByChatKey.asStateFlow()

    private val _eventsByChatKey = MutableStateFlow<Map<String, List<Message>>>(emptyMap())
    val eventsByChatKey: StateFlow<Map<String, List<Message>>> = _eventsByChatKey.asStateFlow()

    fun chatKey(ownerUid: String, chatId: String): String = "$ownerUid:$chatId"

    fun getTimer(context: Context, ownerUid: String, chatId: String): DisappearingTimer {
        if (ownerUid.isBlank() || chatId.isBlank()) return DisappearingTimer.OFF
        val key = chatKey(ownerUid, chatId)
        val cachedTimer = _timersByChatKey.value[key]
        val hasEnabledAt = cachedTimer == DisappearingTimer.OFF || _enabledAtByChatKey.value.containsKey(key)
        val hasEvents = _eventsByChatKey.value.containsKey(key)
        if (cachedTimer != null && hasEnabledAt && hasEvents) {
            return cachedTimer
        }

        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val ms = prefs.getLong(key, 0L)
        val timer = DisappearingTimer.fromDurationMs(ms)
        var enabledAt = prefs.getLong(key + ENABLED_AT_SUFFIX, 0L)
        if (timer != DisappearingTimer.OFF && enabledAt <= 0L) {
            enabledAt = System.currentTimeMillis()
            prefs.edit().putLong(key + ENABLED_AT_SUFFIX, enabledAt).apply()
        }
        val events = decodeEvents(prefs.getString(key + EVENTS_SUFFIX, null), ownerUid)
        _timersByChatKey.value = _timersByChatKey.value + (key to timer)
        _enabledAtByChatKey.value = _enabledAtByChatKey.value + (key to enabledAt)
        _eventsByChatKey.value = _eventsByChatKey.value + (key to events)
        return timer
    }

    fun setTimer(
        context: Context,
        ownerUid: String,
        chatId: String,
        timer: DisappearingTimer,
        recordLocalEvent: Boolean = true,
    ) {
        if (ownerUid.isBlank() || chatId.isBlank()) return
        val key = chatKey(ownerUid, chatId)
        val prevTimer = getTimer(context, ownerUid, chatId)
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val nowMs = System.currentTimeMillis()
        val enabledAt = if (timer == DisappearingTimer.OFF) 0L else nowMs

        val existingEvents = _eventsByChatKey.value[key]
            ?: decodeEvents(prefs.getString(key + EVENTS_SUFFIX, null), ownerUid)
        val updatedEvents = if (recordLocalEvent && prevTimer != timer) {
            val eventText = when {
                timer == DisappearingTimer.OFF ->
                    "You turned off disappearing messages."
                prevTimer == DisappearingTimer.OFF ->
                    "You turned on disappearing messages. New messages will disappear after ${timer.label.lowercase()}."
                else ->
                    "You changed disappearing messages to ${timer.label.lowercase()}."
            }
            val newEvent = Message(
                id = "sys_disappearing_${nowMs}_${existingEvents.size}",
                senderId = ownerUid,
                text = eventText,
                timestamp = nowMs,
                systemEvent = "disappearing_messages",
            )
            (existingEvents + newEvent).takeLast(MAX_EVENTS_PER_CHAT)
        } else {
            existingEvents
        }

        prefs.edit().apply {
            putLong(key, timer.durationMs)
            if (enabledAt > 0L) {
                putLong(key + ENABLED_AT_SUFFIX, enabledAt)
            } else {
                remove(key + ENABLED_AT_SUFFIX)
            }
            if (recordLocalEvent && prevTimer != timer) {
                putString(key + EVENTS_SUFFIX, encodeEvents(updatedEvents))
            }
        }.apply()
        _timersByChatKey.value = _timersByChatKey.value + (key to timer)
        _enabledAtByChatKey.value = _enabledAtByChatKey.value + (key to enabledAt)
        _eventsByChatKey.value = _eventsByChatKey.value + (key to updatedEvents)
    }

    fun applySyncedTimer(
        context: Context,
        ownerUid: String,
        chatId: String,
        timer: DisappearingTimer,
        changedAtMs: Long,
    ) {
        if (ownerUid.isBlank() || chatId.isBlank() || changedAtMs <= 0L) return
        val key = chatKey(ownerUid, chatId)
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val lastSyncedAt = prefs.getLong(key + "_synced_at", 0L)
        if (changedAtMs <= lastSyncedAt) return

        val enabledAt = if (timer == DisappearingTimer.OFF) 0L else changedAtMs
        prefs.edit().apply {
            putLong(key, timer.durationMs)
            putLong(key + "_synced_at", changedAtMs)
            if (enabledAt > 0L) {
                putLong(key + ENABLED_AT_SUFFIX, enabledAt)
            } else {
                remove(key + ENABLED_AT_SUFFIX)
            }
        }.apply()
        _timersByChatKey.value = _timersByChatKey.value + (key to timer)
        _enabledAtByChatKey.value = _enabledAtByChatKey.value + (key to enabledAt)
    }

    suspend fun purgeExpiredMessages(
        context: Context,
        ownerUid: String,
        chatId: String,
        isGroup: Boolean,
        nowMs: Long = System.currentTimeMillis(),
        messagesForMediaCleanup: List<Message> = emptyList(),
    ) = withContext(Dispatchers.IO) {
        if (ownerUid.isBlank() || chatId.isBlank()) return@withContext
        val timer = getTimer(context, ownerUid, chatId)
        if (timer == DisappearingTimer.OFF || timer.durationMs <= 0L) return@withContext
        val enabledAtMs = _enabledAtByChatKey.value[chatKey(ownerUid, chatId)] ?: 0L
        if (enabledAtMs <= 0L) return@withContext
        val cutoffMs = nowMs - timer.durationMs
        if (cutoffMs <= enabledAtMs) return@withContext

        runCatching {
            val expiredStarIds = StarredMessagesStore.loadForChat(context, ownerUid, chatId)
                .filter { it.timestamp in enabledAtMs until cutoffMs }
                .mapTo(mutableSetOf()) { it.messageId }
            if (expiredStarIds.isNotEmpty()) {
                StarredMessagesStore.removeStars(context, ownerUid, chatId, expiredStarIds)
            }
            if (messagesForMediaCleanup.isNotEmpty()) {
                val expiredMediaMessages = messagesForMediaCleanup.filter { msg ->
                    msg.systemEvent.isBlank() &&
                        msg.attachment != null &&
                        isTimestampExpired(
                            timestampMs = msg.timestamp,
                            timer = timer,
                            enabledAtMs = enabledAtMs,
                            nowMs = nowMs,
                        )
                }
                if (expiredMediaMessages.isNotEmpty()) {
                    EncryptedMediaCache.deleteMediaForMessages(context, expiredMediaMessages)
                }
            }
            val db = LocalChatDatabase.getInstance(context.applicationContext)
            db.messageDao().deleteExpiredMessages(
                ownerUserId = ownerUid,
                chatId = chatId,
                enabledAtMs = enabledAtMs,
                cutoffMs = cutoffMs,
            )
            if (isGroup) {
                db.encryptedGroupMessageDao().deleteExpiredMessages(
                    ownerUserId = ownerUid,
                    groupId = chatId,
                    enabledAtMs = enabledAtMs,
                    cutoffMs = cutoffMs,
                )
            } else {
                db.encryptedOlmMessageDao().deleteExpiredMessages(
                    ownerUserId = ownerUid,
                    conversationId = chatId,
                    enabledAtMs = enabledAtMs,
                    cutoffMs = cutoffMs,
                )
            }
        }
    }

    private fun encodeEvents(events: List<Message>): String {
        val arr = JSONArray()
        events.forEach { msg ->
            arr.put(
                JSONObject().apply {
                    put("id", msg.id)
                    put("text", msg.text)
                    put("ts", msg.timestamp)
                }
            )
        }
        return arr.toString()
    }

    private fun decodeEvents(raw: String?, ownerUid: String): List<Message> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val id = obj.optString("id")
                    val text = obj.optString("text")
                    val ts = obj.optLong("ts", 0L)
                    if (id.isNotBlank() && text.isNotBlank()) {
                        add(
                            Message(
                                id = id,
                                senderId = ownerUid,
                                text = text,
                                timestamp = ts,
                                systemEvent = "disappearing_messages",
                            )
                        )
                    }
                }
            }
        }.getOrDefault(emptyList())
    }

    fun isPreviewExpired(
        context: Context,
        ownerUid: String,
        chatId: String,
        timestampMs: Long,
        nowMs: Long = System.currentTimeMillis(),
    ): Boolean {
        val timer = getTimer(context, ownerUid, chatId)
        if (timer == DisappearingTimer.OFF) return false
        val enabledAtMs = _enabledAtByChatKey.value[chatKey(ownerUid, chatId)] ?: 0L
        return isTimestampExpired(
            timestampMs = timestampMs,
            timer = timer,
            enabledAtMs = enabledAtMs,
            nowMs = nowMs,
        )
    }

    fun isTimestampExpired(
        timestampMs: Long,
        timer: DisappearingTimer,
        enabledAtMs: Long = 0L,
        nowMs: Long = System.currentTimeMillis(),
    ): Boolean {
        if (timer == DisappearingTimer.OFF || timer.durationMs <= 0L || timestampMs <= 0L) return false
        if (enabledAtMs > 0L && timestampMs < enabledAtMs) return false
        return timestampMs < (nowMs - timer.durationMs)
    }

    fun filterMessages(
        messages: List<Message>,
        timer: DisappearingTimer,
        enabledAtMs: Long = 0L,
        nowMs: Long = System.currentTimeMillis(),
    ): List<Message> {
        if (timer == DisappearingTimer.OFF || timer.durationMs <= 0L) return messages
        return messages.filterNot { msg ->
            msg.systemEvent.isBlank() &&
                isTimestampExpired(
                    timestampMs = msg.timestamp,
                    timer = timer,
                    enabledAtMs = enabledAtMs,
                    nowMs = nowMs,
                )
        }
    }
}
