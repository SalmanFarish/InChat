package com.example.inchat.calls

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.IconCompat
import com.example.inchat.MainActivity
import com.example.inchat.R
import com.example.inchat.data.repository.ChatRepository
import com.example.inchat.notification.InChatFirebaseMessagingService
import com.example.inchat.notification.NotificationAvatarHelper
import com.example.inchat.notification.NotificationPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Posts and cancels high-priority incoming call notifications with Accept / Decline
 * actions and full-screen intent support when the app is backgrounded.
 */
object CallNotificationHelper {

    private const val CHANNEL_ID = "inchat_incoming_calls_v2"
    private const val MISSED_CHANNEL_ID = "inchat_missed_calls_v1"
    private const val NOTIFICATION_ID = 4210
    private const val MISSED_NOTIFICATION_BASE_ID = 4300
    const val EXTRA_CALL_ACTION = "extra_call_action"
    const val EXTRA_CALL_ID = "extra_call_id"
    const val ACTION_ACCEPT = "accept"

    private val avatarScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var lastPostedIncomingCallId: String? = null

    fun hasPostedIncomingCall(callId: String): Boolean =
        callId.isNotBlank() && lastPostedIncomingCallId == callId

    fun showIncomingCallNotification(
        context: Context,
        callId: String,
        callerName: String,
        callerUid: String = "",
        callerPhotoUrl: String = "",
    ) {
        val appCtx = context.applicationContext
        if (!NotificationPreferences.isCallNotificationsEnabled(appCtx)) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                appCtx,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }

        ensureChannel(appCtx)
        lastPostedIncomingCallId = callId

        val cachedAvatar = NotificationAvatarHelper.tryDecodeCachedCircularAvatar(
            uid = callerUid,
            photoUrlHint = callerPhotoUrl,
        )
        postIncomingCallInternal(
            appCtx = appCtx,
            callId = callId,
            callerName = callerName,
            avatar = cachedAvatar,
            silentUpdate = false,
        )

        if (cachedAvatar == null && (callerUid.isNotBlank() || callerPhotoUrl.isNotBlank())) {
            avatarScope.launch {
                val loadedAvatar = NotificationAvatarHelper.loadCircularAvatar(
                    uid = callerUid,
                    photoUrlHint = callerPhotoUrl,
                ) ?: return@launch
                if (lastPostedIncomingCallId == callId) {
                    postIncomingCallInternal(
                        appCtx = appCtx,
                        callId = callId,
                        callerName = callerName,
                        avatar = loadedAvatar,
                        silentUpdate = true,
                    )
                }
            }
        }
    }

    private fun postIncomingCallInternal(
        appCtx: Context,
        callId: String,
        callerName: String,
        avatar: android.graphics.Bitmap?,
        silentUpdate: Boolean,
    ) {

        val openIntent = Intent(appCtx, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            data = Uri.parse("inchat://call/$callId/open")
        }
        val openPendingIntent = PendingIntent.getActivity(
            appCtx,
            100,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val acceptIntent = Intent(appCtx, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            data = Uri.parse("inchat://call/$callId/accept")
            putExtra(EXTRA_CALL_ACTION, ACTION_ACCEPT)
            putExtra(EXTRA_CALL_ID, callId)
        }
        val acceptPendingIntent = PendingIntent.getActivity(
            appCtx,
            101,
            acceptIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val declineIntent = Intent(appCtx, CallActionReceiver::class.java).apply {
            action = CallActionReceiver.ACTION_DECLINE_CALL
            data = Uri.parse("inchat://call/$callId/decline")
            putExtra(CallActionReceiver.EXTRA_CALL_ID, callId)
        }
        val declinePendingIntent = PendingIntent.getBroadcast(
            appCtx,
            102,
            declineIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val displayCaller = callerName.ifBlank { "InChat user" }
        val callerPerson = Person.Builder()
            .setName(displayCaller)
            .setImportant(true)
            .apply {
                if (avatar != null) {
                    setIcon(IconCompat.createWithBitmap(avatar))
                }
            }
            .build()

        val builder = NotificationCompat.Builder(appCtx, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_inchat)
            .apply {
                if (avatar != null) {
                    setLargeIcon(avatar)
                }
            }
            .setContentTitle(displayCaller)
            .setContentText("Incoming audio call")
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setOnlyAlertOnce(silentUpdate)
            .setAutoCancel(false)
            .setTimeoutAfter(42_000L)
            .setWhen(System.currentTimeMillis())
            .setShowWhen(true)
            .setContentIntent(openPendingIntent)
            .setStyle(
                NotificationCompat.CallStyle.forIncomingCall(
                    callerPerson,
                    declinePendingIntent,
                    acceptPendingIntent,
                )
            )

        val notifManager = appCtx.getSystemService(NotificationManager::class.java)
        val canFullScreen = Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE ||
            (notifManager?.canUseFullScreenIntent() == true)
        if (canFullScreen) {
            builder.setFullScreenIntent(openPendingIntent, true)
        }

        val notification = builder.build()

        runCatching {
            NotificationManagerCompat.from(appCtx).notify(NOTIFICATION_ID, notification)
        }
    }

    fun cancelIncomingCallNotification(context: Context) {
        lastPostedIncomingCallId = null
        runCatching {
            NotificationManagerCompat.from(context.applicationContext).cancel(NOTIFICATION_ID)
        }
    }

    fun showMissedCallNotification(
        context: Context,
        callId: String,
        recipientUserId: String,
        callerUid: String,
        callerName: String,
    ) {
        val appCtx = context.applicationContext
        if (!NotificationPreferences.isCallNotificationsEnabled(appCtx)) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                appCtx,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }

        ensureMissedChannel(appCtx)

        val safeCallerName = callerName.trim().ifBlank { "InChat user" }
        val chatId = if (recipientUserId.isNotBlank() && callerUid.isNotBlank()) {
            ChatRepository().getChatRoomId(recipientUserId, callerUid)
        } else {
            ""
        }

        val openChatIntent = Intent(appCtx, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            data = Uri.parse("inchat://missed-call/${callId.ifBlank { callerUid }}")
            if (chatId.isNotBlank()) {
                putExtra(
                    InChatFirebaseMessagingService.EXTRA_NOTIFICATION_TYPE,
                    InChatFirebaseMessagingService.NOTIFICATION_TYPE_CHAT,
                )
                putExtra(InChatFirebaseMessagingService.EXTRA_RECIPIENT_USER_ID, recipientUserId)
                putExtra(InChatFirebaseMessagingService.EXTRA_CHAT_ID, chatId)
                putExtra(InChatFirebaseMessagingService.EXTRA_OTHER_USER_ID, callerUid)
                putExtra(InChatFirebaseMessagingService.EXTRA_OTHER_USER_NICKNAME, safeCallerName)
            }
        }

        val notificationId = MISSED_NOTIFICATION_BASE_ID + (callerUid.hashCode() and 0x0FFF)
        val openPendingIntent = PendingIntent.getActivity(
            appCtx,
            notificationId,
            openChatIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val cachedAvatar = NotificationAvatarHelper.tryDecodeCachedCircularAvatar(uid = callerUid)

        fun buildMissedNotification(avatar: android.graphics.Bitmap?) =
            NotificationCompat.Builder(appCtx, MISSED_CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_inchat)
                .apply {
                    if (avatar != null) {
                        setLargeIcon(avatar)
                    }
                }
                .setContentTitle("Missed call")
                .setContentText("Missed audio call from $safeCallerName")
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .setCategory(NotificationCompat.CATEGORY_MISSED_CALL)
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .setAutoCancel(true)
                .setOnlyAlertOnce(true)
                .setWhen(System.currentTimeMillis())
                .setShowWhen(true)
                .setContentIntent(openPendingIntent)
                .build()

        runCatching {
            NotificationManagerCompat.from(appCtx).notify(notificationId, buildMissedNotification(cachedAvatar))
        }

        if (cachedAvatar == null && callerUid.isNotBlank()) {
            avatarScope.launch {
                val loaded = NotificationAvatarHelper.loadCircularAvatar(uid = callerUid) ?: return@launch
                runCatching {
                    NotificationManagerCompat.from(appCtx).notify(notificationId, buildMissedNotification(loaded))
                }
            }
        }
    }

    private fun ensureMissedChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(MISSED_CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            MISSED_CHANNEL_ID,
            "Missed Calls",
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = "Notifications for missed InChat audio calls"
            enableVibration(true)
        }
        manager.createNotificationChannel(channel)
    }

    private fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Incoming Calls",
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = "Alerts for incoming InChat audio calls"
            val ringtoneUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            setSound(ringtoneUri, attrs)
            enableVibration(true)
            lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
        }
        manager.createNotificationChannel(channel)
    }
}
