package com.example.inchat.notification

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.PackageManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.IconCompat
import com.example.inchat.MainActivity
import com.example.inchat.crypto.SimpleE2eeKeyManager
import com.example.inchat.data.local.LocalChatDatabase
import com.example.inchat.data.local.toCachedEntity
import com.example.inchat.data.media.EncryptedMediaCache
import com.example.inchat.data.media.toAttachment
import com.example.inchat.data.model.Message
import com.example.inchat.calls.CallNotificationHelper
import com.example.inchat.calls.CallSignalingRepository
import com.example.inchat.calls.InChatCallCoordinator
import com.example.inchat.data.repository.DirectE2eeMessageService
import com.example.inchat.data.repository.ChatRepository
import com.example.inchat.data.worker.FcmTokenRegistrationWorker
import com.example.inchat.data.worker.EncryptedOlmFcmWakeResolverWorker
import com.example.inchat.data.worker.EncryptedOlmForegroundAcknowledgementMonitor
import com.example.inchat.data.worker.EncryptedOlmForegroundInboxMonitor
import com.example.inchat.ui.chat.ChatLockStore
import com.example.inchat.ui.chat.ChatMuteStore
import com.example.inchat.ui.chat.ChatViewModel
import com.example.inchat.ui.chat.GroupChatViewModel
import com.example.inchat.ui.profile.ProfilePhotoCache
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

class InChatFirebaseMessagingService :
    FirebaseMessagingService() {

    companion object {

        private const val CHANNEL_ID =
            "inchat_messages_v2"

        private const val SILENT_VIBRATE_CHANNEL_ID =
            "inchat_messages_no_vibrate_v1"

        private const val LEGACY_CHANNEL_ID =
            "inchat_messages"

        private const val CHANNEL_NAME =
            "Messages"

        private const val CHANNEL_DESCRIPTION =
            "New InChat messages"

        private const val DEFAULT_NOTIFICATION_ID =
            1001

        /*
         * Intent extras used when a notification is tapped.
         */
        const val EXTRA_NOTIFICATION_TYPE =
            "notification_type"

        const val EXTRA_CHAT_ID =
            "chatId"

        const val EXTRA_RECIPIENT_USER_ID =
            "recipientUserId"

        const val EXTRA_OTHER_USER_ID =
            "otherUserId"

        const val EXTRA_OTHER_USER_NICKNAME =
            "otherUserNickname"

        const val NOTIFICATION_TYPE_CHAT =
            "chat_message"

        const val NOTIFICATION_TYPE_GROUP =
            "group_message"

        const val TYPE_MESSAGE_DELETED =
            "message_deleted"

    }

    /**
     * FCM may discard a backlog after a device has been disconnected for too
     * long or too many pending messages accumulate. The push stream is only a
     * hint: reconcile the complete durable ciphertext inbox instead of trying
     * to infer which messages were lost.
     */
    override fun onDeletedMessages() {
        super.onDeletedMessages()

        val uid = FirebaseAuth.getInstance().currentUser?.uid
        runCatching {
            if (uid.isNullOrBlank()) {
                EncryptedOlmFcmWakeResolverWorker.scheduleInboxAfterAuth(applicationContext)
            } else {
                EncryptedOlmFcmWakeResolverWorker.scheduleInbox(applicationContext, uid)
            }
        }.onFailure { error ->
            Log.w("InChatFCM", "Could not schedule full encrypted inbox reconciliation.", error)
        }
    }

    override fun onMessageReceived(
        remoteMessage: RemoteMessage
    ) {
        val pushType = remoteMessage.data["type"]
        if (pushType == "incoming_call") {
            val uid = FirebaseAuth.getInstance().currentUser?.uid.orEmpty()
            val callId = remoteMessage.data["callId"].orEmpty()
            val callerName = remoteMessage.data["callerName"].orEmpty()
            val callerUid = remoteMessage.data["callerUid"].orEmpty()
            val isPeerMuted = uid.isNotBlank() && callerUid.isNotBlank() &&
                ChatMuteStore.isMuted(
                    context = applicationContext,
                    uid = uid,
                    chatId = ChatRepository().getChatRoomId(uid, callerUid),
                )
            if (uid.isNotBlank() && callId.isNotBlank()) {
                val inForeground = ActiveConversationTracker.isAppInForeground()
                val callsAllowed = NotificationPreferences.isCallNotificationsEnabled(applicationContext)
                if (!inForeground && (!callsAllowed || isPeerMuted)) {
                    return
                }

                // Post the high-priority CallStyle notification immediately on push arrival
                // instead of blocking on a cold RTDB socket handshake first.
                if (!inForeground && !CallNotificationHelper.hasPostedIncomingCall(callId)) {
                    CallNotificationHelper.showIncomingCallNotification(
                        context = applicationContext,
                        callId = callId,
                        callerName = callerName,
                        callerUid = callerUid,
                    )
                }

                InChatCallCoordinator.startListening(applicationContext, uid)

                val appCtx = applicationContext
                // Run within FCM's background execution window so Android does not suspend
                // the process before marking the call as ringing on the caller's device.
                // On slow/low-range connections, allow up to 6s and only mark missed when
                // the server explicitly confirms the invite no longer exists.
                runBlocking {
                    withTimeoutOrNull(6_000L) {
                        val inviteResult = runCatching {
                            FirebaseDatabase.getInstance().reference
                                .child("call_invites")
                                .child(uid)
                                .child(callId)
                                .get()
                                .await()
                        }
                        val inviteSnap = inviteResult.getOrNull()
                        if (inviteSnap == null || inviteSnap.exists()) {
                            CallSignalingRepository().markCalleeRinging(callId)
                        } else {
                            CallNotificationHelper.cancelIncomingCallNotification(appCtx)
                            if (!inForeground && callerUid.isNotBlank() && !isPeerMuted) {
                                CallNotificationHelper.showMissedCallNotification(
                                    context = appCtx,
                                    callId = callId,
                                    recipientUserId = uid,
                                    callerUid = callerUid,
                                    callerName = callerName,
                                )
                            }
                        }
                    }
                }
            }
            return
        }

        // Message deletion signal: cancel or update the conversation notification
        // and remove the deleted message from local cache.
        if (pushType == TYPE_MESSAGE_DELETED) {
            handleMessageDeletedPush(remoteMessage.data)
            return
        }

        // Fast RTDB-direct E2EE push (type = encrypted_message / encrypted_group_message):
        // fetch & decrypt message locally so the notification shows the sender, group name, and message text.
        if ((pushType == NotificationPayloadPolicy.TYPE_ENCRYPTED_CHAT ||
                pushType == NotificationPayloadPolicy.TYPE_ENCRYPTED_GROUP) &&
            !remoteMessage.data["chatId"].isNullOrBlank() &&
            !remoteMessage.data["messageId"].isNullOrBlank()
        ) {
            handleDirectE2eePush(remoteMessage.data)
            return
        }

        // The encrypted wake-up type is reserved. A malformed instance must
        // be discarded, never reinterpreted as a legacy plaintext notification.
        if (NotificationPayloadPolicy.isEncryptedOlmWakeupType(remoteMessage.data)) {
            if (NotificationPayloadPolicy.isEncryptedOlmWakeup(remoteMessage.data)) {
                logEncryptedWakePriority("message", remoteMessage)
                scheduleEncryptedInboxWake(remoteMessage.data, remoteMessage.sentTime)
            } else {
                Log.w("InChatFCM", "Ignored an invalid encrypted message wake-up.")
            }
            return
        }

        // Sender acknowledgements are wake-ups only: they do not create a
        // user-visible notification or carry message content.
        if (NotificationPayloadPolicy.isEncryptedOlmAckWakeupType(remoteMessage.data)) {
            if (NotificationPayloadPolicy.isEncryptedOlmAckWakeup(remoteMessage.data)) {
                logEncryptedWakePriority("acknowledgement", remoteMessage)
                scheduleEncryptedSenderWake(remoteMessage.data, remoteMessage.sentTime)
            } else {
                Log.w("InChatFCM", "Ignored an invalid encrypted acknowledgement wake-up.")
            }
            return
        }

        if (!NotificationPayloadPolicy.isValidMessagePayload(remoteMessage.data)) {
            Log.w("InChatFCM", "Ignored a message notification with invalid routing identifiers.")
            return
        }

        val recipientUserId = FirebaseAuth.getInstance().currentUser?.uid.orEmpty()
        if (!NotificationPayloadPolicy.isIntendedForAccount(remoteMessage.data, recipientUserId)) {
            Log.w("InChatFCM", "Ignored a message notification addressed to another account.")
            return
        }

        val presentation = NotificationPayloadPolicy.from(
            data = remoteMessage.data,
            fallbackTitle = remoteMessage.notification?.title,
            fallbackBody = remoteMessage.notification?.body,
        )

        // Do not log conversation IDs or message content. Encrypted pushes are
        // intentionally indistinguishable in system-visible notification text.
        Log.i(
            "InChatFCM",
            "Push received: type=" + (remoteMessage.data["type"] ?: "unknown")
        )

        if (ActiveConversationTracker.shouldSuppressNotification(presentation.chatId, recipientUserId)) {
            Log.i("InChatFCM", "Suppressed push because this chat is currently open.")
            return
        }

        showNotification(
            senderName = presentation.senderName,
            notificationTitle = presentation.title,
            notificationBody = presentation.body,
            messageText = presentation.messageText,
            notificationType = presentation.notificationType,
            chatId = presentation.chatId,
            otherUserId = presentation.senderId,
            messageId = presentation.messageId,
            includeMessageHistory = presentation.includeMessageHistory && recipientUserId.isNotBlank(),
            recipientUserId = recipientUserId,
        )
    }

    private fun handleMessageDeletedPush(data: Map<String, String>) {
        val chatId = data["chatId"]?.trim().orEmpty()
        val messageId = data["messageId"]?.trim().orEmpty()
        val recipientFromPayload = data["recipientUserId"]?.trim().orEmpty()
        val recipientUserId = FirebaseAuth.getInstance().currentUser?.uid.orEmpty()
        if (recipientUserId.isBlank() || chatId.isBlank() || messageId.isBlank()) return
        if (recipientFromPayload.isNotBlank() && recipientFromPayload != recipientUserId) return

        MessageNotificationDismissal.onMessageDeleted(
            context = applicationContext,
            recipientUserId = recipientUserId,
            chatId = chatId,
            messageId = messageId,
        )

        runBlocking {
            withTimeoutOrNull(3_000L) {
                withContext(Dispatchers.IO) {
                    runCatching {
                        LocalChatDatabase.getInstance(applicationContext)
                            .messageDao()
                            .deleteMessage(recipientUserId, chatId, messageId)
                    }
                    ChatViewModel.invalidateTimelineCache(recipientUserId, chatId)
                    GroupChatViewModel.invalidateTimelineCache(recipientUserId, chatId)
                    runCatching {
                        EncryptedMediaCache.deleteMedia(applicationContext, messageId)
                    }
                }
            }
        }
    }

    private fun handleDirectE2eePush(data: Map<String, String>) {
        val chatId = data["chatId"]?.trim().orEmpty()
        val messageId = data["messageId"]?.trim().orEmpty()
        val senderIdFromPayload = data["senderId"]?.trim().orEmpty()
        val recipientFromPayload = data["recipientUserId"]?.trim().orEmpty()
        val isGroup = data["type"] == "encrypted_group_message"

        val recipientUserId = FirebaseAuth.getInstance().currentUser?.uid.orEmpty()
        if (recipientUserId.isBlank()) {
            Log.w("InChatFCM", "Ignored direct E2EE push because no user is signed in.")
            return
        }
        if (recipientFromPayload.isNotBlank() && recipientFromPayload != recipientUserId) {
            Log.w("InChatFCM", "Ignored direct E2EE push addressed to another account.")
            return
        }
        if (ActiveConversationTracker.shouldSuppressNotification(chatId, recipientUserId)) {
            Log.i("InChatFCM", "Suppressed direct E2EE push because this chat is currently open.")
            return
        }

        runBlocking {
            withTimeoutOrNull(8_000L) {
                withContext(Dispatchers.IO) {
                    val db = FirebaseDatabase.getInstance()
                    val (msgSnap, prefetchedGroupName, prefetchedKey) = coroutineScope {
                        val msgDeferred = async {
                            runCatching {
                                db.getReference("chats")
                                    .child(chatId)
                                    .child("messages")
                                    .child(messageId)
                                    .get()
                                    .await()
                            }.getOrNull()
                        }
                        val groupNameDeferred = if (isGroup) {
                            async {
                                runCatching {
                                    db.getReference("chats").child(chatId).child("name").get().await()
                                        .getValue(String::class.java)?.trim()
                                }.getOrNull()?.takeIf { it.isNotBlank() } ?: "Group chat"
                            }
                        } else {
                            null
                        }
                        val keyDeferred = when {
                            isGroup -> async {
                                runCatching {
                                    SimpleE2eeKeyManager.getOrCreateGroupKey(
                                        myUid = recipientUserId,
                                        groupId = chatId,
                                        memberUids = emptyList(),
                                    )
                                }.getOrNull()
                            }
                            senderIdFromPayload.isNotBlank() -> async {
                                runCatching {
                                    SimpleE2eeKeyManager.getDirectChatKey(
                                        myUid = recipientUserId,
                                        peerUid = senderIdFromPayload,
                                        chatId = chatId,
                                    )
                                }.getOrNull()
                            }
                            else -> null
                        }
                        Triple(
                            msgDeferred.await(),
                            groupNameDeferred?.await().orEmpty(),
                            keyDeferred?.await(),
                        )
                    }

                    val msgSenderId = msgSnap?.child("senderId")?.getValue(String::class.java)
                        ?.takeIf { it.isNotBlank() }
                        ?: senderIdFromPayload
                    if (msgSenderId == recipientUserId) return@withContext

                    if (msgSnap?.child("deleted")?.getValue(Boolean::class.java) == true) {
                        MessageNotificationDismissal.onMessageDeleted(
                            context = applicationContext,
                            recipientUserId = recipientUserId,
                            chatId = chatId,
                            messageId = messageId,
                        )
                        return@withContext
                    }

                    val msgTs = msgSnap?.child("timestamp")?.getValue(Long::class.java)
                        ?: System.currentTimeMillis()
                    // Update deliveredBy in the background so it never delays the notification popup.
                    launch {
                        DirectE2eeMessageService.markDelivered(
                            chatId = chatId,
                            currentUserId = recipientUserId,
                            latestIncomingTimestamp = msgTs,
                        )
                    }

                    val ct = msgSnap?.child("ciphertext")?.getValue(String::class.java)
                    val nonce = msgSnap?.child("nonce")?.getValue(String::class.java)
                    val version = msgSnap?.child("e2eeVersion")?.getValue(Long::class.java) ?: 0L
                    var senderName = msgSnap?.child("senderNickname")?.getValue(String::class.java)
                        ?.trim()
                        .orEmpty()

                    if (senderName.isBlank() && msgSenderId.isNotBlank()) {
                        val userSnap = runCatching {
                            db.getReference("users").child(msgSenderId).get().await()
                        }.getOrNull()
                        senderName = userSnap?.child("displayName")?.getValue(String::class.java)
                            ?.trim()
                            ?.takeIf { it.isNotBlank() }
                            ?: userSnap?.child("username")?.getValue(String::class.java)
                                ?.trim()
                                .orEmpty()
                        val photoUrl = userSnap?.child("profilePhotoUrl")?.getValue(String::class.java)
                            ?.trim()
                            .orEmpty()
                        if (photoUrl.isNotBlank()) {
                            ProfilePhotoCache.savePhotoForUser(msgSenderId, photoUrl)
                        }
                    }
                    if (senderName.isBlank()) senderName = "New message"

                    val groupName = prefetchedGroupName

                    var decryptedContent: com.example.inchat.crypto.DecodedEncryptedMessageContent? = null
                    if (version == 1L && !ct.isNullOrBlank() && !nonce.isNullOrBlank() && msgSenderId.isNotBlank()) {
                        decryptedContent = runCatching {
                            val key = if (!isGroup && msgSenderId != senderIdFromPayload) {
                                SimpleE2eeKeyManager.getDirectChatKey(
                                    myUid = recipientUserId,
                                    peerUid = msgSenderId,
                                    chatId = chatId,
                                )
                            } else {
                                prefetchedKey ?: if (isGroup) {
                                    SimpleE2eeKeyManager.getOrCreateGroupKey(
                                        myUid = recipientUserId,
                                        groupId = chatId,
                                        memberUids = emptyList(),
                                    )
                                } else {
                                    SimpleE2eeKeyManager.getDirectChatKey(
                                        myUid = recipientUserId,
                                        peerUid = msgSenderId,
                                        chatId = chatId,
                                    )
                                }
                            }
                            SimpleE2eeKeyManager.decryptText(
                                key = key,
                                chatId = chatId,
                                messageId = messageId,
                                senderId = msgSenderId,
                                ciphertextBase64 = ct,
                                nonceBase64 = nonce,
                            )
                        }.getOrNull()

                        if (decryptedContent == null && !isGroup) {
                            decryptedContent = runCatching {
                                val refreshedKey = SimpleE2eeKeyManager.getDirectChatKey(
                                    myUid = recipientUserId,
                                    peerUid = msgSenderId,
                                    chatId = chatId,
                                    forceRefreshPeerKey = true,
                                )
                                SimpleE2eeKeyManager.decryptText(
                                    key = refreshedKey,
                                    chatId = chatId,
                                    messageId = messageId,
                                    senderId = msgSenderId,
                                    ciphertextBase64 = ct,
                                    nonceBase64 = nonce,
                                )
                            }.getOrNull()
                        }
                    }

                    if (decryptedContent != null) {
                        val decoded = decryptedContent
                        launch {
                            runCatching {
                                val cachedMsg = Message(
                                    id = messageId,
                                    senderId = msgSenderId,
                                    senderNickname = senderName,
                                    text = decoded.text,
                                    timestamp = msgTs,
                                    replyTo = decoded.replyTo,
                                    attachment = decoded.media?.toAttachment(),
                                )
                                LocalChatDatabase.getInstance(applicationContext)
                                    .messageDao()
                                    .upsertMessages(
                                        listOf(
                                            cachedMsg.toCachedEntity(
                                                ownerUserId = recipientUserId,
                                                chatId = chatId,
                                                isPending = false,
                                            ),
                                        ),
                                    )
                                if (isGroup) {
                                    GroupChatViewModel.refreshTimelineCache(
                                        currentUserId = recipientUserId,
                                        groupId = chatId,
                                    )
                                } else if (msgSenderId.isNotBlank()) {
                                    ChatViewModel.refreshTimelineCache(
                                        currentUserId = recipientUserId,
                                        otherUserId = msgSenderId,
                                        otherUserNickname = senderName,
                                    )
                                }
                            }
                        }
                    }

                    val formattedPreview = NotificationPreviewFormatter.formatDecoded(decryptedContent)
                    val bodyText = formattedPreview.ifBlank { "New message" }
                    val title = if (isGroup) groupName else senderName
                    val notificationBody = if (isGroup) "$senderName: $bodyText" else bodyText

                    showNotification(
                        senderName = senderName,
                        notificationTitle = title,
                        notificationBody = notificationBody,
                        messageText = bodyText,
                        notificationType = if (isGroup) NOTIFICATION_TYPE_GROUP else NOTIFICATION_TYPE_CHAT,
                        chatId = chatId,
                        otherUserId = msgSenderId,
                        messageId = messageId,
                        includeMessageHistory = decryptedContent != null && formattedPreview.isNotBlank(),
                        recipientUserId = recipientUserId,
                    )
                }
            } ?: run {
                Log.w("InChatFCM", "Direct E2EE push decryption timed out for $chatId/$messageId")
                showNotification(
                    senderName = "InChat",
                    notificationTitle = if (isGroup) "Group message" else "New message",
                    notificationBody = "You have a new message",
                    messageText = "You have a new message",
                    notificationType = if (isGroup) NOTIFICATION_TYPE_GROUP else NOTIFICATION_TYPE_CHAT,
                    chatId = chatId,
                    otherUserId = senderIdFromPayload,
                    messageId = messageId,
                    includeMessageHistory = false,
                    recipientUserId = recipientUserId,
                )
            }
        }
    }

    private fun scheduleEncryptedInboxWake(data: Map<String, String>, fcmSentAtMillis: Long) {
        if (!NotificationPayloadPolicy.isEncryptedOlmWakeup(data)) {
            Log.w("InChatFCM", "Ignored an invalid encrypted message wake-up.")
            return
        }

        val uid = FirebaseAuth.getInstance().currentUser?.uid
        val receivedAtMillis = System.currentTimeMillis()
        runCatching {
            val publisher = EncryptedMessageNotificationPublisher(applicationContext)
            if (uid.isNullOrBlank()) {
                publisher.notifyEncryptedWakeupWithoutResolvedAccount()
            } else {
                publisher.notifyEncryptedWakeup(uid)
            }
        }.onFailure { error ->
            Log.w("InChatFCM", "Could not display the privacy-safe encrypted wake-up notification.", error)
        }

        runCatching {
            if (uid.isNullOrBlank()) {
                EncryptedOlmFcmWakeResolverWorker.scheduleInboxAfterAuth(
                    context = applicationContext,
                    wakeReceivedAtMillis = receivedAtMillis,
                )
            } else {
                // Cloudflare relays do not emit RTDB child events. Route their FCM
                // wake through the same in-process foreground pipeline when this
                // account/device is active; otherwise the monitor uses WorkManager.
                EncryptedOlmForegroundInboxMonitor.wakeFromPush(
                    context = applicationContext,
                    expectedOwnerUserId = uid,
                    wakeReceivedAtMillis = receivedAtMillis,
                )
            }
        }.onFailure { error ->
            Log.w("InChatFCM", "Could not schedule encrypted inbox recovery.", error)
        }
        logEncryptedFcmTransit("message", fcmSentAtMillis, receivedAtMillis)
    }

    private fun logEncryptedWakePriority(kind: String, remoteMessage: RemoteMessage) {
        Log.i(
            "InChatFCM",
            "Encrypted " + kind + " wake priority: original=" + remoteMessage.originalPriority +
                ", delivered=" + remoteMessage.priority + ".",
        )
    }

    private fun logEncryptedFcmTransit(kind: String, sentAtMillis: Long, receivedAtMillis: Long) {
        val transitMillis = if (sentAtMillis > 0L) {
            (receivedAtMillis - sentAtMillis).coerceAtLeast(0L)
        } else {
            -1L
        }
        Log.i("InChatFCM", "Encrypted " + kind + " FCM transit ms=" + transitMillis + ".")
    }

    /*
     * Firebase may rotate the registration token at any time. Queue durable
     * work instead of launching an untracked coroutine; the worker fetches
     * the latest token again when it runs and retries database/topic failures.
     */
    override fun onNewToken(
        token: String
    ) {
        val uid =
            FirebaseAuth
                .getInstance()
                .currentUser
                ?.uid
                .orEmpty()

        if (uid.isBlank()) {
            Log.i(
                "InChatFCM",
                "FCM token refreshed while signed out; it will be registered after the next login."
            )
            return
        }

        Log.i(
            "InChatFCM",
            "FCM token refreshed; scheduling durable registration (length=${token.length})."
        )

        try {
            FcmTokenRegistrationWorker.enqueue(
                context = this,
                uid = uid
            )
        } catch (error: Exception) {
            Log.e(
                "InChatFCM",
                "Could not schedule refreshed FCM token registration.",
                error
            )
        }
    }

    private fun scheduleEncryptedSenderWake(data: Map<String, String>, fcmSentAtMillis: Long) {
        if (!NotificationPayloadPolicy.isEncryptedOlmAckWakeup(data)) return
        val uid = FirebaseAuth.getInstance().currentUser?.uid
        val expectedDeviceId = data["senderDeviceId"].orEmpty()
        val receivedAtMillis = System.currentTimeMillis()
        runCatching {
            if (uid.isNullOrBlank()) {
                EncryptedOlmFcmWakeResolverWorker.scheduleAcknowledgementAfterAuth(
                    context = applicationContext,
                    expectedSenderDeviceId = expectedDeviceId,
                    wakeReceivedAtMillis = receivedAtMillis,
                )
            } else {
                // Foreground app sessions can reconcile this ACK immediately,
                // including Cloudflare ACKs which have no RTDB child event.
                // The monitor also persists WorkManager recovery before returning.
                EncryptedOlmForegroundAcknowledgementMonitor.wakeFromPush(
                    context = applicationContext,
                    expectedOwnerUserId = uid,
                    expectedSenderDeviceId = expectedDeviceId,
                    wakeReceivedAtMillis = receivedAtMillis,
                )
            }
        }.onFailure { error ->
            Log.w("InChatFCM", "Could not schedule encrypted sender acknowledgement recovery.", error)
        }
        logEncryptedFcmTransit("acknowledgement", fcmSentAtMillis, receivedAtMillis)
    }

    private fun showNotification(
        senderName: String,
        notificationTitle: String,
        notificationBody: String,
        messageText: String,
        notificationType: String,
        chatId: String,
        otherUserId: String,
        messageId: String,
        includeMessageHistory: Boolean,
        recipientUserId: String,
    ) {
        createNotificationChannel()

        val isGroup = notificationType == NOTIFICATION_TYPE_GROUP
        if (isGroup && !NotificationPreferences.isGroupMessagesEnabled(this)) return
        if (!isGroup && !NotificationPreferences.isDirectMessagesEnabled(this)) return
        if (recipientUserId.isNotBlank() && ChatMuteStore.isMuted(this, recipientUserId, chatId)) return

        val isLocked = recipientUserId.isNotBlank() && ChatLockStore.isLocked(this, recipientUserId, chatId)
        val showPreviews = NotificationPreferences.isShowPreviewsEnabled(this) && !isLocked
        val resolvedTitle = when {
            isLocked -> if (isGroup) "Locked group" else "Locked chat"
            showPreviews -> notificationTitle
            else -> "InChat"
        }
        val resolvedBody = if (showPreviews) notificationBody else {
            if (isGroup) "New encrypted group message" else "New encrypted message"
        }

        if (ActiveConversationTracker.isAppInForeground()) {
            InAppNotificationCenter.postBanner(
                context = applicationContext,
                recipientUserId = recipientUserId,
                chatId = chatId,
                otherUserId = otherUserId,
                senderName = senderName,
                title = resolvedTitle,
                body = resolvedBody,
                isGroup = isGroup,
                messageId = messageId,
            )
            return
        }

        val vibrationEnabled = NotificationPreferences.isVibrationEnabled(this)

        /*
         * Android 13+ requires POST_NOTIFICATIONS.
         */
        if (
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            Log.w("InChatFCM", "Push arrived, but POST_NOTIFICATIONS permission is not granted.")
            return
        }

        /*
         * The notification opens MainActivity.
         *
         * MainActivity will read these extras and navigate to
         * the exact chat after authentication state is ready.
         */
        val intent =
            Intent(
                this,
                MainActivity::class.java
            ).apply {

                flags =
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_CLEAR_TOP or
                            Intent.FLAG_ACTIVITY_SINGLE_TOP

                putExtra(
                    EXTRA_NOTIFICATION_TYPE,
                    notificationType
                )

                putExtra(
                    EXTRA_CHAT_ID,
                    chatId
                )

                putExtra(
                    EXTRA_RECIPIENT_USER_ID,
                    recipientUserId
                )

                putExtra(
                    EXTRA_OTHER_USER_ID,
                    otherUserId
                )

                putExtra(
                    EXTRA_OTHER_USER_NICKNAME,
                    senderName
                )
            }

        /*
         * Reuse one notification and PendingIntent per conversation.
         * New messages update that conversation instead of creating
         * another notification for every incoming message.
         */
        // A conversation's notification and PendingIntent IDs must be stable
        // across process restarts, but String.hashCode() has easy collisions
        // (for example, distinct strings can overwrite one another's alerts).
        val notificationTag = NotificationPayloadPolicy.notificationTagForChat(
            chatId = chatId,
            recipientUserId = recipientUserId,
        )
        // PendingIntent matching ignores extras. A stable data URI keeps
        // otherwise-identical MainActivity intents distinct per account/chat.
        intent.data = android.net.Uri.parse("inchat://notification/$notificationTag")

        val notificationId = NotificationPayloadPolicy.notificationIdForChat(
            chatId = chatId,
            fallbackId = DEFAULT_NOTIFICATION_ID,
            recipientUserId = recipientUserId,
        )

        val pendingIntent =
            PendingIntent.getActivity(
                this,
                notificationId,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or
                        PendingIntent.FLAG_IMMUTABLE
            )

        val avatarBitmap = if (showPreviews && !isLocked && !isGroup && otherUserId.isNotBlank()) {
            NotificationAvatarHelper.tryDecodeCachedCircularAvatar(otherUserId)
        } else {
            null
        }

        val targetChannelId = if (vibrationEnabled) CHANNEL_ID else SILENT_VIBRATE_CHANNEL_ID
        val notificationBuilder =
            NotificationCompat
                .Builder(
                    this,
                    targetChannelId
                )
                .setSmallIcon(
                    com.example.inchat.R.drawable.ic_stat_inchat
                )
                .apply {
                    if (avatarBitmap != null) {
                        setLargeIcon(avatarBitmap)
                    }
                }
                .setContentTitle(
                    resolvedTitle
                )
                .setContentText(
                    resolvedBody
                )
                .setPriority(
                    NotificationCompat
                        .PRIORITY_HIGH
                )
                .apply {
                    if (vibrationEnabled) {
                        setDefaults(NotificationCompat.DEFAULT_VIBRATE)
                    }
                }
                .setCategory(
                    NotificationCompat
                        .CATEGORY_MESSAGE
                )
                .setAutoCancel(
                    true
                )
                .setWhen(
                    System.currentTimeMillis()
                )
                .setShowWhen(
                    true
                )
                .setContentIntent(
                    pendingIntent
                )
                .setVisibility(
                    NotificationCompat
                        .VISIBILITY_PRIVATE
                )

        // Legacy plaintext pushes retain their conversation history. Encrypted
        // pushes never create MessagingStyle entries or persist message text.
        if (includeMessageHistory && showPreviews) {
            notificationBuilder.setStyle(
                buildMessagingStyle(
                    chatId = chatId,
                    senderName = senderName,
                    senderId = otherUserId,
                    messageText = messageText,
                    messageId = messageId,
                    recipientUserId = recipientUserId,
                    isGroupMessage = notificationType == NOTIFICATION_TYPE_GROUP,
                    groupName = notificationTitle,
                    senderAvatar = avatarBitmap,
                )
            )
        }

        val notification = notificationBuilder.build()

        try {

            NotificationManagerCompat
                .from(this)
                .notify(
                    notificationTag,
                    notificationId,
                    notification
                )

            Log.i("InChatFCM", "Notification posted: id=$notificationId type=$notificationType")
        } catch (
            e: SecurityException
        ) {
            Log.e("InChatFCM", "Android rejected the notification post.", e)
        }
    }


    /**
     * Retains a short, recent message history for each conversation so
     * repeated pushes update one Android MessagingStyle notification.
     * Message IDs prevent duplicate entries if FCM redelivers a push.
     */
    private fun buildMessagingStyle(
        chatId: String,
        senderName: String,
        senderId: String,
        messageText: String,
        messageId: String,
        recipientUserId: String,
        isGroupMessage: Boolean,
        groupName: String,
        senderAvatar: android.graphics.Bitmap? = null,
    ): NotificationCompat.MessagingStyle {
        val preferences =
            getSharedPreferences(
                "inchat_notification_history",
                MODE_PRIVATE
            )

        // Legacy unscoped history is intentionally not reused: it cannot be
        // safely attributed after multiple accounts have used this installation.
        val historyKey = NotificationPayloadPolicy.notificationHistoryKey(
            recipientUserId = recipientUserId,
            chatId = chatId,
        )
        val now = System.currentTimeMillis()
        val cutoff = now - 24L * 60L * 60L * 1000L

        val storedHistory =
            runCatching {
                org.json.JSONArray(
                    preferences.getString(historyKey, "[]")
                )
            }.getOrElse {
                org.json.JSONArray()
            }

        val recentHistory = org.json.JSONArray()
        var alreadyStored = false

        for (index in 0 until storedHistory.length()) {
            val item = storedHistory.optJSONObject(index) ?: continue
            if (item.optLong("timestamp") < cutoff) continue

            recentHistory.put(item)
            if (messageId.isNotBlank() && item.optString("id") == messageId) {
                alreadyStored = true
            }
        }

        if (!alreadyStored) {
            recentHistory.put(
                org.json.JSONObject()
                    .put("id", messageId)
                    .put("sender", senderName)
                    .put("senderId", senderId)
                    .put("text", messageText)
                    .put("timestamp", now)
                    .put("isGroup", isGroupMessage)
                    .put("groupName", groupName)
            )
        }

        while (recentHistory.length() > 8) {
            recentHistory.remove(0)
        }

        preferences.edit()
            .putString(historyKey, recentHistory.toString())
            .apply()

        val style =
            NotificationCompat.MessagingStyle(
                androidx.core.app.Person.Builder()
                    .setName("You")
                    .build()
            ).setGroupConversation(isGroupMessage)

        if (isGroupMessage) {
            style.setConversationTitle(groupName)
        }

        for (index in 0 until recentHistory.length()) {
            val item = recentHistory.optJSONObject(index) ?: continue
            val itemSenderId = item.optString("senderId")
            val personBuilder =
                androidx.core.app.Person.Builder()
                    .setName(item.optString("sender", senderName))
            if (senderAvatar != null && (itemSenderId == senderId || !isGroupMessage)) {
                personBuilder.setIcon(IconCompat.createWithBitmap(senderAvatar))
            }
            val person = personBuilder.build()

            style.addMessage(
                item.optString("text"),
                item.optLong("timestamp"),
                person
            )
        }

        return style
    }

    private fun createNotificationChannel() {
        val manager =
            getSystemService(
                NotificationManager::class.java
            ) ?: return

        if (manager.getNotificationChannel(LEGACY_CHANNEL_ID) != null) {
            manager.deleteNotificationChannel(LEGACY_CHANNEL_ID)
        }
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            val channel =
                NotificationChannel(
                    CHANNEL_ID,
                    CHANNEL_NAME,
                    NotificationManager
                        .IMPORTANCE_HIGH
                ).apply {
                    description =
                        CHANNEL_DESCRIPTION
                    enableVibration(true)
                    vibrationPattern = longArrayOf(0L, 250L, 120L, 250L)
                }
            manager.createNotificationChannel(channel)
        }
        if (manager.getNotificationChannel(SILENT_VIBRATE_CHANNEL_ID) == null) {
            manager.createNotificationChannel(
                NotificationChannel(
                    SILENT_VIBRATE_CHANNEL_ID,
                    "Messages (no vibration)",
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = "New InChat messages without vibration"
                    enableVibration(false)
                }
            )
        }
    }
}
