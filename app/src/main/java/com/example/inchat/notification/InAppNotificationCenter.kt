package com.example.inchat.notification

import android.content.Context
import com.example.inchat.ui.chat.ChatLockStore
import com.example.inchat.ui.chat.ChatMuteStore
import com.example.inchat.ui.profile.ProfilePhotoCache
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID

data class InAppNotificationBanner(
    val id: String = UUID.randomUUID().toString(),
    val recipientUserId: String,
    val chatId: String,
    val otherUserId: String,
    val senderName: String,
    val title: String,
    val body: String,
    val isGroup: Boolean,
    val isLocked: Boolean,
    val photoUrl: String = "",
    val messageId: String = "",
    val timestamp: Long = System.currentTimeMillis(),
)

object InAppNotificationCenter {
    private val _currentBanner = MutableStateFlow<InAppNotificationBanner?>(null)
    val currentBanner: StateFlow<InAppNotificationBanner?> = _currentBanner.asStateFlow()

    fun postBanner(
        context: Context,
        recipientUserId: String,
        chatId: String,
        otherUserId: String,
        senderName: String,
        title: String,
        body: String,
        isGroup: Boolean,
        messageId: String = "",
    ) {
        if (!ActiveConversationTracker.isAppInForeground()) return
        if (!NotificationPreferences.isInAppBannersEnabled(context)) return
        if (isGroup && !NotificationPreferences.isGroupMessagesEnabled(context)) return
        if (!isGroup && !NotificationPreferences.isDirectMessagesEnabled(context)) return
        if (recipientUserId.isBlank() || chatId.isBlank()) return
        if (ActiveConversationTracker.shouldSuppressNotification(chatId, recipientUserId)) return
        if (ChatMuteStore.isMuted(context, recipientUserId, chatId)) return

        val locked = ChatLockStore.isLocked(context, recipientUserId, chatId)
        val showPreviews = NotificationPreferences.isShowPreviewsEnabled(context)
        val safeTitle = when {
            locked -> if (isGroup) "Locked group" else "Locked chat"
            !showPreviews -> if (isGroup) "Group message" else "InChat"
            else -> title.ifBlank { senderName.ifBlank { "InChat" } }
        }
        val safeBody = if (locked || !showPreviews) {
            "New message"
        } else {
            body.ifBlank { "New message" }
        }

        val safePhotoUrl = if (locked || !showPreviews || isGroup || otherUserId.isBlank()) {
            ""
        } else {
            ProfilePhotoCache.getCachedPhotoString(otherUserId).orEmpty()
        }

        _currentBanner.value = InAppNotificationBanner(
            recipientUserId = recipientUserId,
            chatId = chatId,
            otherUserId = otherUserId,
            senderName = senderName.ifBlank { safeTitle },
            title = safeTitle,
            body = safeBody,
            isGroup = isGroup,
            isLocked = locked,
            photoUrl = safePhotoUrl,
            messageId = messageId,
        )
    }

    fun dismissForMessage(chatId: String, messageId: String) {
        val current = _currentBanner.value ?: return
        if (current.chatId == chatId &&
            (messageId.isBlank() || current.messageId.isBlank() || current.messageId == messageId)
        ) {
            _currentBanner.value = null
        }
    }

    fun dismiss(id: String? = null) {
        val current = _currentBanner.value ?: return
        if (id == null || current.id == id) {
            _currentBanner.value = null
        }
    }
}
