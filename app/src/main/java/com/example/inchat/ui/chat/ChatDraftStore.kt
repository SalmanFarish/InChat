package com.example.inchat.ui.chat

import android.content.Context
import com.example.inchat.InChatApplication
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.ConcurrentHashMap

/**
 * Lightweight per-conversation draft store backed by an in-memory map and
 * SharedPreferences so unsent drafts survive leaving a chat or switching apps.
 */
object ChatDraftStore {
    private const val PREFS_NAME = "inchat_chat_drafts"
    private val cache = ConcurrentHashMap<String, String>()
    private val _drafts = MutableStateFlow<Map<String, String>>(emptyMap())
    val drafts: StateFlow<Map<String, String>> = _drafts.asStateFlow()
    @Volatile
    private var preloadedAll = false

    private fun key(userId: String, chatId: String): String = "$userId:$chatId"

    private fun prefs() =
        InChatApplication.instance.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun preloadForUser(userId: String) {
        if (userId.isBlank() || preloadedAll) return
        synchronized(this) {
            if (preloadedAll) return
            val all = prefs().all
            for ((k, v) in all) {
                val text = v as? String
                if (!text.isNullOrBlank()) {
                    cache.putIfAbsent(k, text)
                }
            }
            _drafts.value = HashMap(cache)
            preloadedAll = true
        }
    }

    fun getDraft(userId: String, chatId: String): String {
        if (userId.isBlank() || chatId.isBlank()) return ""
        val k = key(userId, chatId)
        return cache[k] ?: prefs().getString(k, "").orEmpty().also { loaded ->
            if (loaded.isNotBlank()) {
                cache[k] = loaded
                _drafts.value = HashMap(cache)
            }
        }
    }

    fun setDraft(userId: String, chatId: String, text: String) {
        if (userId.isBlank() || chatId.isBlank()) return
        val k = key(userId, chatId)
        if (text.isBlank()) {
            cache.remove(k)
            _drafts.value = HashMap(cache)
            prefs().edit().remove(k).apply()
        } else {
            cache[k] = text
            _drafts.value = HashMap(cache)
            prefs().edit().putString(k, text).apply()
        }
    }

    fun clearDraft(userId: String, chatId: String) {
        if (userId.isBlank() || chatId.isBlank()) return
        val k = key(userId, chatId)
        cache.remove(k)
        _drafts.value = HashMap(cache)
        prefs().edit().remove(k).apply()
    }
}
