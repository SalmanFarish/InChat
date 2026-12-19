package com.example.inchat.notification

import android.content.Context
import androidx.core.app.NotificationManagerCompat
import com.example.inchat.InChatApplication

/**
 * Tracks which account/conversation is visible so a foreground push cannot
 * suppress another account's notification merely because its chat ID matches.
 */
object ActiveConversationTracker {
    private const val DEFAULT_NOTIFICATION_ID = 1001
    private const val NOTIFICATION_HISTORY_PREFS = "inchat_notification_history"

    private data class ActiveConversation(
        val chatId: String,
        val recipientUserId: String,
    )

    @Volatile
    private var appInForeground: Boolean = false

    @Volatile
    private var activeConversation: ActiveConversation? = null

    fun setAppInForeground(foreground: Boolean) {
        appInForeground = foreground
    }

    fun isAppInForeground(): Boolean = appInForeground

    fun setActiveChat(chatId: String, recipientUserId: String) {
        if (chatId.isBlank() || recipientUserId.isBlank()) return
        activeConversation = ActiveConversation(chatId, recipientUserId)
        clearConversationNotificationAndHistory(chatId, recipientUserId)
    }

    fun clearActiveChat(chatId: String, recipientUserId: String) {
        val expected = ActiveConversation(chatId, recipientUserId)
        if (activeConversation == expected) {
            activeConversation = null
        }
        clearConversationNotificationAndHistory(chatId, recipientUserId)
    }

    private fun clearConversationNotificationAndHistory(chatId: String, recipientUserId: String) {
        if (chatId.isBlank() || recipientUserId.isBlank()) return
        runCatching {
            val context = InChatApplication.instance
            val historyKey = NotificationPayloadPolicy.notificationHistoryKey(
                recipientUserId = recipientUserId,
                chatId = chatId,
            )
            context.getSharedPreferences(NOTIFICATION_HISTORY_PREFS, Context.MODE_PRIVATE)
                .edit()
                .remove(historyKey)
                .apply()

            val tag = NotificationPayloadPolicy.notificationTagForChat(
                chatId = chatId,
                recipientUserId = recipientUserId,
            )
            val id = NotificationPayloadPolicy.notificationIdForChat(
                chatId = chatId,
                fallbackId = DEFAULT_NOTIFICATION_ID,
                recipientUserId = recipientUserId,
            )
            NotificationManagerCompat.from(context).cancel(tag, id)
        }
    }

    fun shouldSuppressNotification(chatId: String, recipientUserId: String): Boolean {
        if (!appInForeground || chatId.isBlank() || recipientUserId.isBlank()) return false
        return activeConversation == ActiveConversation(chatId, recipientUserId)
    }
}
