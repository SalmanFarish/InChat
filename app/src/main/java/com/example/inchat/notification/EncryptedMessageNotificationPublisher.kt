package com.example.inchat.notification

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.inchat.MainActivity
import com.example.inchat.R
import com.example.inchat.ui.chat.ChatLockStore
import com.example.inchat.ui.chat.ChatMuteStore
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.FirebaseDatabase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.tasks.await

/** Posts a privacy-preserving alert after an encrypted message is committed locally. */
internal class EncryptedMessageNotificationPublisher(context: Context) {
    private val appContext = context.applicationContext

    /**
     * Immediately acknowledge a background high-priority FCM wake-up with a
     * privacy-safe, silent notification. The inbox worker removes it only after
     * encrypted messages and their conversation notifications are reconciled.
     */
    fun notifyEncryptedWakeup(recipientUserId: String) {
        if (recipientUserId.isBlank()) return
        postEncryptedWakeup(
            tag = NotificationPayloadPolicy.encryptedWakeupNotificationTag(recipientUserId),
            notificationId = NotificationPayloadPolicy.encryptedWakeupNotificationId(
                recipientUserId = recipientUserId,
                fallbackId = ENCRYPTED_WAKEUP_NOTIFICATION_ID,
            ),
            intentUri = "inchat://encrypted-wakeup/" +
                NotificationPayloadPolicy.encryptedWakeupNotificationTag(recipientUserId),
        )
    }

    /** Cold-start callbacks can precede Firebase Auth restoring the account. */
    fun notifyEncryptedWakeupWithoutResolvedAccount() {
        postEncryptedWakeup(
            tag = AUTH_PENDING_WAKEUP_TAG,
            notificationId = AUTH_PENDING_WAKEUP_NOTIFICATION_ID,
            intentUri = "inchat://encrypted-wakeup/pending-auth",
        )
    }

    private fun postEncryptedWakeup(tag: String, notificationId: Int, intentUri: String) {
        if (ActiveConversationTracker.isAppInForeground()) return
        if (!NotificationPreferences.isDirectMessagesEnabled(appContext) &&
            !NotificationPreferences.isGroupMessagesEnabled(appContext)
        ) return
        if (ContextCompat.checkSelfPermission(appContext, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) return

        val notifications = NotificationManagerCompat.from(appContext)
        if (!notifications.areNotificationsEnabled()) return

        val manager = appContext.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(
                ENCRYPTED_WAKEUP_CHANNEL_ID,
                "Encrypted message sync",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "A new encrypted message is being received securely"
            },
        )
        val intent = Intent(appContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            data = Uri.parse(intentUri)
        }
        val pendingIntent = PendingIntent.getActivity(
            appContext,
            notificationId,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(appContext, ENCRYPTED_WAKEUP_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_inchat)
            .setContentTitle("InChat")
            .setContentText("New encrypted message")
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setOnlyAlertOnce(true)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()
        notifications.notify(tag, notificationId, notification)
    }

    /** Remove the temporary wake-up after the durable inbox/notification outboxes are drained. */
    fun clearEncryptedWakeup(recipientUserId: String) {
        if (recipientUserId.isBlank()) return
        val tag = NotificationPayloadPolicy.encryptedWakeupNotificationTag(recipientUserId)
        val notificationId = NotificationPayloadPolicy.encryptedWakeupNotificationId(
            recipientUserId = recipientUserId,
            fallbackId = ENCRYPTED_WAKEUP_NOTIFICATION_ID,
        )
        NotificationManagerCompat.from(appContext).cancel(tag, notificationId)
    }

    fun clearPendingAuthEncryptedWakeup() {
        NotificationManagerCompat.from(appContext).cancel(
            AUTH_PENDING_WAKEUP_TAG,
            AUTH_PENDING_WAKEUP_NOTIFICATION_ID,
        )
    }

    fun notifyDirectMessage(conversationId: String, senderUserId: String) {
        if (!NotificationPreferences.isDirectMessagesEnabled(appContext)) return
        post(
            chatId = conversationId,
            senderUserId = senderUserId,
            senderName = "InChat",
            title = "InChat",
            body = "New encrypted message",
            notificationType = InChatFirebaseMessagingService.NOTIFICATION_TYPE_CHAT,
        )
    }

    fun notifyGroupMessage(groupId: String, senderUserId: String) {
        if (!NotificationPreferences.isGroupMessagesEnabled(appContext)) return
        post(
            chatId = groupId,
            senderUserId = senderUserId,
            senderName = "InChat",
            title = "Group message",
            body = "New encrypted group message",
            notificationType = InChatFirebaseMessagingService.NOTIFICATION_TYPE_GROUP,
        )
    }

    /**
     * Resolve display-only identity metadata locally after the encrypted message
     * has been committed. This read is deliberately outside the send/receive
     * transaction; failures retain a generic notification rather than blocking
     * message delivery or the durable notification outbox.
     */
    suspend fun notifyDirectMessageWithMetadata(
        conversationId: String,
        senderUserId: String,
        recipientUserId: String,
        messagePreview: suspend () -> String,
    ) = coroutineScope {
        if (!NotificationPreferences.isDirectMessagesEnabled(appContext)) return@coroutineScope
        if (!NotificationPreferences.isShowPreviewsEnabled(appContext) ||
            ChatLockStore.isLocked(appContext, recipientUserId, conversationId)
        ) {
            post(
                chatId = conversationId,
                senderUserId = senderUserId,
                senderName = "InChat",
                title = "InChat",
                body = "New encrypted message",
                notificationType = InChatFirebaseMessagingService.NOTIFICATION_TYPE_CHAT,
            )
            return@coroutineScope
        }
        // Decrypt the already-committed local Room row while the existing
        // conversation metadata read is in flight; neither task delays the other.
        val conversationTask = async(Dispatchers.IO) {
            readConversationMetadata(recipientUserId, conversationId)
        }
        val avatarTask = async(Dispatchers.IO) {
            NotificationAvatarHelper.loadCircularAvatar(senderUserId)
        }
        val previewTask = async(Dispatchers.Default) { messagePreview() }
        val conversation = conversationTask.await()
        val avatarBitmap = avatarTask.await()
        val preview = previewTask.await().toNotificationPreview()
        val inboxPeerId = conversation?.child("otherUserId")?.getValue(String::class.java).orEmpty()
        val inboxPeerName = conversation?.child("otherUsername")?.getValue(String::class.java).orEmpty()
        val lastSenderId = conversation?.child("lastSenderId")?.getValue(String::class.java).orEmpty()
        val lastSenderName = conversation?.child("lastSenderNickname")?.getValue(String::class.java).orEmpty()
        val senderName = when {
            inboxPeerId == senderUserId && inboxPeerName.isNotBlank() -> inboxPeerName
            lastSenderId == senderUserId && lastSenderName.isNotBlank() -> lastSenderName
            else -> readSenderUsername(recipientUserId, senderUserId)
        }.ifBlank { "InChat" }

        post(
            chatId = conversationId,
            senderUserId = senderUserId,
            senderName = senderName,
            title = senderName,
            body = preview.ifBlank { "New encrypted message" },
            notificationType = InChatFirebaseMessagingService.NOTIFICATION_TYPE_CHAT,
            avatarBitmap = avatarBitmap,
        )
    }

    suspend fun notifyGroupMessageWithMetadata(
        groupId: String,
        senderUserId: String,
        recipientUserId: String,
        messagePreview: suspend () -> String,
    ) = coroutineScope {
        if (!NotificationPreferences.isGroupMessagesEnabled(appContext)) return@coroutineScope
        if (!NotificationPreferences.isShowPreviewsEnabled(appContext) ||
            ChatLockStore.isLocked(appContext, recipientUserId, groupId)
        ) {
            post(
                chatId = groupId,
                senderUserId = senderUserId,
                senderName = "InChat",
                title = "Group message",
                body = "New encrypted group message",
                notificationType = InChatFirebaseMessagingService.NOTIFICATION_TYPE_GROUP,
            )
            return@coroutineScope
        }
        // Keep local AES-GCM decryption concurrent with the existing metadata read.
        val conversationTask = async(Dispatchers.IO) {
            readConversationMetadata(recipientUserId, groupId)
        }
        val previewTask = async(Dispatchers.Default) { messagePreview() }
        val conversation = conversationTask.await()
        val preview = previewTask.await().toNotificationPreview()
        val groupName = conversation?.child("groupName")?.getValue(String::class.java)
            ?.trim()
            .orEmpty()
            .ifBlank { "Group message" }
        val lastSenderId = conversation?.child("lastSenderId")?.getValue(String::class.java).orEmpty()
        val lastSenderName = conversation?.child("lastSenderNickname")?.getValue(String::class.java).orEmpty()
        val senderName = if (lastSenderId == senderUserId && lastSenderName.isNotBlank()) {
            lastSenderName
        } else {
            readSenderUsername(recipientUserId, senderUserId)
        }
        val body = when {
            senderName.isNotBlank() && preview.isNotBlank() -> "$senderName: $preview"
            senderName.isNotBlank() -> "$senderName: New encrypted message"
            preview.isNotBlank() -> preview
            else -> "New encrypted group message"
        }

        post(
            chatId = groupId,
            senderUserId = senderUserId,
            senderName = senderName.ifBlank { "InChat" },
            title = groupName,
            body = body,
            notificationType = InChatFirebaseMessagingService.NOTIFICATION_TYPE_GROUP,
        )
    }

    private fun String.toNotificationPreview(): String =
        NotificationPreviewFormatter.formatRaw(this)
            .take(MAX_NOTIFICATION_PREVIEW_CHARS)

    private suspend fun readConversationMetadata(
        recipientUserId: String,
        chatId: String,
    ): DataSnapshot? {
        if (recipientUserId.isBlank() || chatId.isBlank() ||
            FirebaseAuth.getInstance().currentUser?.uid != recipientUserId
        ) return null
        return try {
            FirebaseDatabase.getInstance()
                .getReference("userChats")
                .child(recipientUserId)
                .child(chatId)
                .get()
                .await()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun readSenderUsername(
        recipientUserId: String,
        senderUserId: String,
    ): String {
        if (recipientUserId.isBlank() || senderUserId.isBlank() ||
            FirebaseAuth.getInstance().currentUser?.uid != recipientUserId
        ) return ""
        return try {
            FirebaseDatabase.getInstance()
                .getReference("users")
                .child(senderUserId)
                .child("username")
                .get()
                .await()
                .getValue(String::class.java)
                .orEmpty()
                .trim()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            ""
        }
    }

    private fun post(
        chatId: String,
        senderUserId: String,
        senderName: String,
        title: String,
        body: String,
        notificationType: String,
        avatarBitmap: android.graphics.Bitmap? = null,
    ) {
        val recipientUserId = FirebaseAuth.getInstance().currentUser?.uid.orEmpty()
        if (recipientUserId.isBlank() || chatId.isBlank() || senderUserId.isBlank()) return
        if (ActiveConversationTracker.shouldSuppressNotification(chatId, recipientUserId)) return
        if (ChatMuteStore.isMuted(appContext, recipientUserId, chatId)) return
        if (ActiveConversationTracker.isAppInForeground()) {
            InAppNotificationCenter.postBanner(
                context = appContext,
                recipientUserId = recipientUserId,
                chatId = chatId,
                otherUserId = senderUserId,
                senderName = senderName,
                title = title,
                body = body,
                isGroup = notificationType == InChatFirebaseMessagingService.NOTIFICATION_TYPE_GROUP,
            )
            return
        }

        val manager = appContext.getSystemService(NotificationManager::class.java)
        manager.deleteNotificationChannel(LEGACY_CHANNEL_ID)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Messages", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "New InChat messages"
                enableVibration(true)
                vibrationPattern = longArrayOf(0L, 250L, 120L, 250L)
            },
        )
        manager.createNotificationChannel(
            NotificationChannel(
                SILENT_VIBRATE_CHANNEL_ID,
                "Messages (no vibration)",
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = "New InChat messages without vibration"
                enableVibration(false)
            },
        )
        if (ContextCompat.checkSelfPermission(appContext, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) return

        val tag = NotificationPayloadPolicy.notificationTagForChat(chatId, recipientUserId)
        val notificationId = NotificationPayloadPolicy.notificationIdForChat(
            chatId = chatId,
            fallbackId = DEFAULT_NOTIFICATION_ID,
            recipientUserId = recipientUserId,
        )
        val intent = Intent(appContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            data = Uri.parse("inchat://encrypted-notification/$tag")
            putExtra(InChatFirebaseMessagingService.EXTRA_NOTIFICATION_TYPE, notificationType)
            putExtra(InChatFirebaseMessagingService.EXTRA_CHAT_ID, chatId)
            putExtra(InChatFirebaseMessagingService.EXTRA_RECIPIENT_USER_ID, recipientUserId)
            putExtra(InChatFirebaseMessagingService.EXTRA_OTHER_USER_ID, senderUserId)
            putExtra(InChatFirebaseMessagingService.EXTRA_OTHER_USER_NICKNAME, senderName)
        }
        val pendingIntent = PendingIntent.getActivity(
            appContext, notificationId, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val vibrationEnabled = NotificationPreferences.isVibrationEnabled(appContext)
        val targetChannelId = if (vibrationEnabled) CHANNEL_ID else SILENT_VIBRATE_CHANNEL_ID
        val notification = NotificationCompat.Builder(appContext, targetChannelId)
            .setSmallIcon(R.drawable.ic_stat_inchat)
            .apply {
                if (avatarBitmap != null) {
                    setLargeIcon(avatarBitmap)
                }
            }
            .setContentTitle(title)
            .setContentText(body)
            .apply {
                if (NotificationPreferences.isShowPreviewsEnabled(appContext) &&
                    !ChatLockStore.isLocked(appContext, recipientUserId, chatId)
                ) {
                    setStyle(NotificationCompat.BigTextStyle().bigText(body))
                }
            }
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .apply {
                if (vibrationEnabled) {
                    setDefaults(NotificationCompat.DEFAULT_VIBRATE)
                }
            }
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        // Propagate transient notification-manager failures so the durable
        // Room notification outbox can retry on the next inbox worker pass.
        NotificationManagerCompat.from(appContext).notify(tag, notificationId, notification)
    }

    private companion object {
        const val CHANNEL_ID = "inchat_messages_v2"
        const val SILENT_VIBRATE_CHANNEL_ID = "inchat_messages_no_vibrate_v1"
        const val LEGACY_CHANNEL_ID = "inchat_messages"
        const val DEFAULT_NOTIFICATION_ID = 1001
        const val ENCRYPTED_WAKEUP_CHANNEL_ID = "inchat_encrypted_wakeup"
        const val ENCRYPTED_WAKEUP_NOTIFICATION_ID = 1002
        const val AUTH_PENDING_WAKEUP_TAG = "inchat_encrypted_wakeup_pending_auth"
        const val AUTH_PENDING_WAKEUP_NOTIFICATION_ID = 1003
        const val MAX_NOTIFICATION_PREVIEW_CHARS = 180
    }
}
