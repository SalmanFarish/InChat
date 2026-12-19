package com.example.inchat.notification

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class NotificationSettingsState(
    val directMessagesEnabled: Boolean = true,
    val groupMessagesEnabled: Boolean = true,
    val showPreviews: Boolean = true,
    val callNotificationsEnabled: Boolean = true,
    val inAppBannersEnabled: Boolean = true,
    val vibrationEnabled: Boolean = true,
)

object NotificationPreferences {
    private const val PREFS_NAME = "inchat_notification_prefs"
    private const val KEY_DIRECT_MESSAGES = "direct_messages_enabled"
    private const val KEY_GROUP_MESSAGES = "group_messages_enabled"
    private const val KEY_SHOW_PREVIEWS = "show_previews"
    private const val KEY_CALL_NOTIFICATIONS = "call_notifications_enabled"
    private const val KEY_IN_APP_BANNERS = "in_app_banners_enabled"
    private const val KEY_VIBRATION = "vibration_enabled"

    @Volatile
    private var loaded = false

    private val _state = MutableStateFlow(NotificationSettingsState())
    val state: StateFlow<NotificationSettingsState> = _state.asStateFlow()

    fun ensureLoaded(context: Context): NotificationSettingsState {
        if (loaded) return _state.value
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val initial = NotificationSettingsState(
            directMessagesEnabled = prefs.getBoolean(KEY_DIRECT_MESSAGES, true),
            groupMessagesEnabled = prefs.getBoolean(KEY_GROUP_MESSAGES, true),
            showPreviews = prefs.getBoolean(KEY_SHOW_PREVIEWS, true),
            callNotificationsEnabled = prefs.getBoolean(KEY_CALL_NOTIFICATIONS, true),
            inAppBannersEnabled = prefs.getBoolean(KEY_IN_APP_BANNERS, true),
            vibrationEnabled = prefs.getBoolean(KEY_VIBRATION, true),
        )
        _state.value = initial
        loaded = true
        return initial
    }

    fun isDirectMessagesEnabled(context: Context): Boolean =
        ensureLoaded(context).directMessagesEnabled

    fun isGroupMessagesEnabled(context: Context): Boolean =
        ensureLoaded(context).groupMessagesEnabled

    fun isShowPreviewsEnabled(context: Context): Boolean =
        ensureLoaded(context).showPreviews

    fun isCallNotificationsEnabled(context: Context): Boolean =
        ensureLoaded(context).callNotificationsEnabled

    fun isInAppBannersEnabled(context: Context): Boolean =
        ensureLoaded(context).inAppBannersEnabled

    fun isVibrationEnabled(context: Context): Boolean =
        ensureLoaded(context).vibrationEnabled

    fun setDirectMessagesEnabled(context: Context, enabled: Boolean) {
        update(context) { it.copy(directMessagesEnabled = enabled) }
    }

    fun setGroupMessagesEnabled(context: Context, enabled: Boolean) {
        update(context) { it.copy(groupMessagesEnabled = enabled) }
    }

    fun setShowPreviews(context: Context, enabled: Boolean) {
        update(context) { it.copy(showPreviews = enabled) }
    }

    fun setCallNotificationsEnabled(context: Context, enabled: Boolean) {
        update(context) { it.copy(callNotificationsEnabled = enabled) }
    }

    fun setInAppBannersEnabled(context: Context, enabled: Boolean) {
        update(context) { it.copy(inAppBannersEnabled = enabled) }
    }

    fun setVibrationEnabled(context: Context, enabled: Boolean) {
        update(context) { it.copy(vibrationEnabled = enabled) }
    }

    private fun update(
        context: Context,
        transform: (NotificationSettingsState) -> NotificationSettingsState,
    ) {
        val updated = transform(ensureLoaded(context))
        _state.value = updated
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_DIRECT_MESSAGES, updated.directMessagesEnabled)
            .putBoolean(KEY_GROUP_MESSAGES, updated.groupMessagesEnabled)
            .putBoolean(KEY_SHOW_PREVIEWS, updated.showPreviews)
            .putBoolean(KEY_CALL_NOTIFICATIONS, updated.callNotificationsEnabled)
            .putBoolean(KEY_IN_APP_BANNERS, updated.inAppBannersEnabled)
            .putBoolean(KEY_VIBRATION, updated.vibrationEnabled)
            .apply()
    }
}
