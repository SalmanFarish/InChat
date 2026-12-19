package com.example.inchat.notification

import android.Manifest
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import androidx.core.content.ContextCompat
import com.example.inchat.MainActivity
import com.example.inchat.R
import com.example.inchat.ui.chat.ChatLockStore
import org.json.JSONArray
import org.json.JSONObject

/**
 * Cancels or silently updates conversation notifications when a message is deleted.
 */
internal object MessageNotificationDismissal {
    private const val HISTORY_PREFS = "inchat_notification_history"
    private const val DEFAULT_NOTIFICATION_ID = 1001
    private const val CHANNEL_ID = "inchat_messages_v2"
    private const val SILENT_VIBRATE_CHANNEL_ID = "inchat_messages_no_vibrate_v1"
    private const val HISTORY_WINDOW_MS = 24L * 60L * 60L * 1000L

    fun onMessageDeleted(
        context: Context,
        recipientUserId: String,
        chatId: String,
        messageId: String,
    ) {
        if (recipientUserId.isBlank() || chatId.isBlank()) return
        val appContext = context.applicationContext

        InAppNotificationCenter.dismissForMessage(chatId = chatId, messageId = messageId)

        val tag = NotificationPayloadPolicy.notificationTagForChat(
            chatId = chatId,
            recipientUserId = recipientUserId,
        )
        val notificationId = NotificationPayloadPolicy.notificationIdForChat(
            chatId = chatId,
            fallbackId = DEFAULT_NOTIFICATION_ID,
            recipientUserId = recipientUserId,
        )

        val prefs = appContext.getSharedPreferences(HISTORY_PREFS, Context.MODE_PRIVATE)
        val historyKey = NotificationPayloadPolicy.notificationHistoryKey(
            recipientUserId = recipientUserId,
            chatId = chatId,
        )
        val rawHistory = prefs.getString(historyKey, null)
        if (rawHistory.isNullOrBlank()) {
            NotificationManagerCompat.from(appContext).cancel(tag, notificationId)
            return
        }

        val now = System.currentTimeMillis()
        val cutoff = now - HISTORY_WINDOW_MS
        val storedHistory = runCatching { JSONArray(rawHistory) }.getOrElse { JSONArray() }
        val remaining = JSONArray()
        var removedTarget = false

        for (index in 0 until storedHistory.length()) {
            val item = storedHistory.optJSONObject(index) ?: continue
            val itemId = item.optString("id")
            if (messageId.isNotBlank() && itemId == messageId) {
                removedTarget = true
                continue
            }
            if (item.optLong("timestamp") < cutoff) continue
            remaining.put(item)
        }

        if (remaining.length() == 0) {
            prefs.edit().remove(historyKey).apply()
            NotificationManagerCompat.from(appContext).cancel(tag, notificationId)
            return
        }

        if (!removedTarget) {
            // The deleted message was not in MessagingStyle history (for example,
            // it was posted by the Olm/Megolm publisher without history).
            // Cancel if that notification is currently active so a deleted message
            // never lingers in the shade.
            return
        }

        prefs.edit().putString(historyKey, remaining.toString()).apply()

        val manager = appContext.getSystemService(NotificationManager::class.java) ?: return
        val isCurrentlyPosted = manager.activeNotifications.any { sbn ->
            sbn.id == notificationId && sbn.tag == tag
        }
        if (!isCurrentlyPosted) return

        if (ContextCompat.checkSelfPermission(appContext, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }

        val lastItem = remaining.optJSONObject(remaining.length() - 1) ?: run {
            NotificationManagerCompat.from(appContext).cancel(tag, notificationId)
            return
        }
        val isGroup = lastItem.optBoolean("isGroup", false)
        val groupName = lastItem.optString("groupName").trim()
        val lastSender = lastItem.optString("sender", "InChat").ifBlank { "InChat" }
        val lastText = lastItem.optString("text", "New message").ifBlank { "New message" }

        val showPreviews = NotificationPreferences.isShowPreviewsEnabled(appContext)
        val isLocked = ChatLockStore.isLocked(appContext, recipientUserId, chatId)
        val notificationType = if (isGroup) {
            InChatFirebaseMessagingService.NOTIFICATION_TYPE_GROUP
        } else {
            InChatFirebaseMessagingService.NOTIFICATION_TYPE_CHAT
        }

        val title = when {
            isLocked -> if (isGroup) "Locked group" else "Locked chat"
            !showPreviews -> "InChat"
            isGroup -> groupName.ifBlank { "Group message" }
            else -> lastSender
        }
        val body = when {
            isLocked || !showPreviews -> {
                if (isGroup) "New encrypted group message" else "New encrypted message"
            }
            isGroup -> "$lastSender: $lastText"
            else -> lastText
        }

        val intent = Intent(appContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            data = Uri.parse("inchat://notification/$tag")
            putExtra(InChatFirebaseMessagingService.EXTRA_NOTIFICATION_TYPE, notificationType)
            putExtra(InChatFirebaseMessagingService.EXTRA_CHAT_ID, chatId)
            putExtra(InChatFirebaseMessagingService.EXTRA_RECIPIENT_USER_ID, recipientUserId)
            putExtra(InChatFirebaseMessagingService.EXTRA_OTHER_USER_ID, lastItem.optString("senderId"))
            putExtra(InChatFirebaseMessagingService.EXTRA_OTHER_USER_NICKNAME, lastSender)
        }
        val pendingIntent = PendingIntent.getActivity(
            appContext,
            notificationId,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val targetChannelId = if (NotificationPreferences.isVibrationEnabled(appContext)) {
            CHANNEL_ID
        } else {
            SILENT_VIBRATE_CHANNEL_ID
        }

        val builder = NotificationCompat.Builder(appContext, targetChannelId)
            .setSmallIcon(R.drawable.ic_stat_inchat)
            .setContentTitle(title)
            .setContentText(body)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setContentIntent(pendingIntent)

        if (showPreviews && !isLocked) {
            val style = NotificationCompat.MessagingStyle(
                Person.Builder().setName("You").build(),
            ).setGroupConversation(isGroup)
            if (isGroup && groupName.isNotBlank()) {
                style.setConversationTitle(groupName)
            }
            for (index in 0 until remaining.length()) {
                val item: JSONObject = remaining.optJSONObject(index) ?: continue
                val person = Person.Builder()
                    .setName(item.optString("sender", lastSender).ifBlank { "InChat" })
                    .build()
                style.addMessage(
                    item.optString("text"),
                    item.optLong("timestamp"),
                    person,
                )
            }
            builder.setStyle(style)
        }

        NotificationManagerCompat.from(appContext).notify(tag, notificationId, builder.build())
    }
}
