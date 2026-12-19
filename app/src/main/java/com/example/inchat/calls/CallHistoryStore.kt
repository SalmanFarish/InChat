package com.example.inchat.calls

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

enum class CallOutcome {
    COMPLETED,
    MISSED,
    DECLINED,
    NO_ANSWER,
    CANCELLED,
}

data class CallLogEntry(
    val id: String,
    val peerUid: String,
    val peerName: String = "",
    val peerPhotoUrl: String = "",
    val isOutgoing: Boolean,
    val outcome: CallOutcome,
    val durationSeconds: Long,
    val timestampMs: Long,
)

/**
 * Local-first call history store backed by SharedPreferences + StateFlow so
 * call-log cards appear in 1-to-1 chats without touching Room or E2EE messaging.
 */
object CallHistoryStore {

    private const val PREFS_NAME = "inchat_call_history"
    private const val MAX_ENTRIES_PER_CHAT = 50
    private const val MAX_ENTRY_AGE_MS = 30L * 24L * 60L * 60L * 1000L // 30 days

    private val _historyByChatKey = MutableStateFlow<Map<String, List<CallLogEntry>>>(emptyMap())
    val historyByChatKey: StateFlow<Map<String, List<CallLogEntry>>> = _historyByChatKey.asStateFlow()

    fun chatKey(ownerUid: String, peerUid: String): String = "$ownerUid:$peerUid"

    @Synchronized
    fun loadForChat(context: Context, ownerUid: String, peerUid: String): List<CallLogEntry> {
        if (ownerUid.isBlank() || peerUid.isBlank()) return emptyList()
        val key = chatKey(ownerUid, peerUid)
        val now = System.currentTimeMillis()
        _historyByChatKey.value[key]?.let { cached ->
            val fresh = pruneExpired(cached, now)
            if (fresh.size != cached.size) {
                _historyByChatKey.value = _historyByChatKey.value + (key to fresh)
                persistChatEntries(context, key, fresh)
            }
            return fresh
        }

        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(key, null).orEmpty()
        val parsed = parseEntries(raw)
        val fresh = pruneExpired(parsed, now)
        if (fresh.size != parsed.size) {
            persistChatEntries(context, key, fresh)
        }
        _historyByChatKey.value = _historyByChatKey.value + (key to fresh)
        return fresh
    }

    @Synchronized
    fun loadAllForOwner(context: Context, ownerUid: String): List<CallLogEntry> {
        if (ownerUid.isBlank()) return emptyList()
        val prefix = "$ownerUid:"
        val now = System.currentTimeMillis()
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val merged = mutableListOf<CallLogEntry>()
        val cacheUpdates = mutableMapOf<String, List<CallLogEntry>>()
        val editor = prefs.edit()
        var prefsDirty = false

        for ((key, value) in prefs.all) {
            if (!key.startsWith(prefix)) continue
            val raw = value as? String ?: continue
            val parsed = parseEntries(raw)
            val fresh = pruneExpired(parsed, now)
            if (fresh.size != parsed.size) {
                prefsDirty = true
                if (fresh.isEmpty()) {
                    editor.remove(key)
                } else {
                    editor.putString(key, serializeEntries(fresh))
                }
            }
            cacheUpdates[key] = fresh
            merged.addAll(fresh)
        }
        if (prefsDirty) {
            editor.apply()
        }
        if (cacheUpdates.isNotEmpty()) {
            _historyByChatKey.value = _historyByChatKey.value + cacheUpdates
        }
        return merged.sortedByDescending { it.timestampMs }
    }

    @Synchronized
    fun clearAllForOwner(context: Context, ownerUid: String) {
        if (ownerUid.isBlank()) return
        val prefix = "$ownerUid:"
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val editor = prefs.edit()
        val keysToRemove = prefs.all.keys.filter { it.startsWith(prefix) }
        keysToRemove.forEach { editor.remove(it) }
        editor.apply()
        _historyByChatKey.value = _historyByChatKey.value.filterKeys { !it.startsWith(prefix) }
    }

    @Synchronized
    fun recordCall(
        context: Context,
        ownerUid: String,
        peerUid: String,
        peerName: String = "",
        peerPhotoUrl: String = "",
        callId: String,
        isOutgoing: Boolean,
        outcome: CallOutcome,
        durationSeconds: Long,
        timestampMs: Long = System.currentTimeMillis(),
    ) {
        if (ownerUid.isBlank() || peerUid.isBlank()) return
        val key = chatKey(ownerUid, peerUid)
        val existing = loadForChat(context, ownerUid, peerUid)
        if (callId.isNotBlank() && existing.any { it.id == callId }) return

        val entry = CallLogEntry(
            id = callId.ifBlank { "call_$timestampMs" },
            peerUid = peerUid,
            peerName = peerName,
            peerPhotoUrl = peerPhotoUrl,
            isOutgoing = isOutgoing,
            outcome = outcome,
            durationSeconds = durationSeconds.coerceAtLeast(0L),
            timestampMs = timestampMs,
        )
        val updated = (existing + entry)
            .sortedBy { it.timestampMs }
            .takeLast(MAX_ENTRIES_PER_CHAT)
        _historyByChatKey.value = _historyByChatKey.value + (key to updated)
        persistChatEntries(context, key, updated)
    }

    @Synchronized
    fun deleteCall(context: Context, ownerUid: String, peerUid: String, callId: String) {
        if (callId.isBlank()) return
        deleteCalls(context, ownerUid, peerUid, setOf(callId))
    }

    @Synchronized
    fun deleteCalls(context: Context, ownerUid: String, peerUid: String, callIds: Set<String>) {
        if (ownerUid.isBlank() || peerUid.isBlank() || callIds.isEmpty()) return
        val key = chatKey(ownerUid, peerUid)
        val existing = loadForChat(context, ownerUid, peerUid)
        val updated = existing.filterNot { it.id in callIds }
        if (updated.size == existing.size) return
        _historyByChatKey.value = _historyByChatKey.value + (key to updated)
        persistChatEntries(context, key, updated)
    }

    private fun pruneExpired(entries: List<CallLogEntry>, nowMs: Long): List<CallLogEntry> {
        val cutoffMs = nowMs - MAX_ENTRY_AGE_MS
        return entries.filter { it.timestampMs >= cutoffMs }
    }

    private fun persistChatEntries(context: Context, key: String, entries: List<CallLogEntry>) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val editor = prefs.edit()
        if (entries.isEmpty()) {
            editor.remove(key)
        } else {
            editor.putString(key, serializeEntries(entries))
        }
        editor.apply()
    }

    private fun parseEntries(raw: String): List<CallLogEntry> {
        if (raw.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            List(arr.length()) { i ->
                val obj = arr.getJSONObject(i)
                val outcomeName = obj.optString("outcome", CallOutcome.COMPLETED.name)
                val outcome = runCatching { CallOutcome.valueOf(outcomeName) }.getOrDefault(CallOutcome.COMPLETED)
                CallLogEntry(
                    id = obj.optString("id"),
                    peerUid = obj.optString("peerUid"),
                    peerName = obj.optString("peerName"),
                    peerPhotoUrl = obj.optString("peerPhotoUrl"),
                    isOutgoing = obj.optBoolean("isOutgoing", false),
                    outcome = outcome,
                    durationSeconds = obj.optLong("durationSeconds", 0L),
                    timestampMs = obj.optLong("timestampMs", 0L),
                )
            }
        }.getOrDefault(emptyList())
    }

    private fun serializeEntries(entries: List<CallLogEntry>): String {
        val arr = JSONArray()
        entries.forEach { entry ->
            arr.put(
                JSONObject().apply {
                    put("id", entry.id)
                    put("peerUid", entry.peerUid)
                    put("peerName", entry.peerName)
                    put("peerPhotoUrl", entry.peerPhotoUrl)
                    put("isOutgoing", entry.isOutgoing)
                    put("outcome", entry.outcome.name)
                    put("durationSeconds", entry.durationSeconds)
                    put("timestampMs", entry.timestampMs)
                }
            )
        }
        return arr.toString()
    }
}
