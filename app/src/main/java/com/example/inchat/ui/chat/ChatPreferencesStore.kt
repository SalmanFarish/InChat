package com.example.inchat.ui.chat

import android.content.Context
import com.example.inchat.InChatApplication
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Lightweight, persisted chat behavior preferences shared by DMs, groups,
 * and the Chat Preferences settings screen.
 */
object ChatPreferencesStore {
    private const val PREFS_NAME = "inchat_chat_prefs"
    private const val KEY_SEND_WITH_ENTER = "send_with_enter"
    private const val KEY_ALWAYS_SHOW_TIMESTAMPS = "always_show_timestamps"
    private const val KEY_LARGE_EMOJI = "large_emoji"

    private val prefs by lazy {
        InChatApplication.instance.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    private val _sendWithEnter = MutableStateFlow(prefs.getBoolean(KEY_SEND_WITH_ENTER, false))
    val sendWithEnter: StateFlow<Boolean> = _sendWithEnter.asStateFlow()

    private val _alwaysShowTimestamps = MutableStateFlow(prefs.getBoolean(KEY_ALWAYS_SHOW_TIMESTAMPS, false))
    val alwaysShowTimestamps: StateFlow<Boolean> = _alwaysShowTimestamps.asStateFlow()

    private val _largeEmoji = MutableStateFlow(prefs.getBoolean(KEY_LARGE_EMOJI, true))
    val largeEmoji: StateFlow<Boolean> = _largeEmoji.asStateFlow()

    fun setSendWithEnter(context: Context, enabled: Boolean) {
        _sendWithEnter.value = enabled
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_SEND_WITH_ENTER, enabled)
            .apply()
    }

    fun setAlwaysShowTimestamps(context: Context, enabled: Boolean) {
        _alwaysShowTimestamps.value = enabled
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_ALWAYS_SHOW_TIMESTAMPS, enabled)
            .apply()
    }

    fun setLargeEmoji(context: Context, enabled: Boolean) {
        _largeEmoji.value = enabled
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_LARGE_EMOJI, enabled)
            .apply()
    }
}
