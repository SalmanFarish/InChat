package com.example.inchat.calls

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import com.example.inchat.MainActivity
import com.example.inchat.R
import com.example.inchat.notification.NotificationAvatarHelper

/**
 * Foreground microphone service that keeps an active 1-to-1 WebRTC audio call
 * alive with CPU and low-latency Wi-Fi locks when the screen locks or the user
 * switches apps.
 */
class CallForegroundService : Service() {

    private var cpuWakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null

    companion object {
        private const val CHANNEL_ID = "inchat_active_call"
        private const val NOTIFICATION_ID = 4209
        private const val EXTRA_PEER_NAME = "extra_peer_name"
        private const val EXTRA_STATUS_TEXT = "extra_status_text"
        private const val EXTRA_IS_CONNECTED = "extra_is_connected"
        private const val EXTRA_CONNECTED_AT_MS = "extra_connected_at_ms"
        private const val EXTRA_PEER_UID = "extra_peer_uid"
        private const val EXTRA_PEER_PHOTO_URL = "extra_peer_photo_url"
        private const val WAKE_LOCK_TIMEOUT_MS = 2 * 60 * 60 * 1000L

        fun start(
            context: Context,
            peerName: String,
            statusText: String,
            isConnected: Boolean = statusText.contains("in progress", ignoreCase = true),
            connectedAtMs: Long = 0L,
            peerUid: String = "",
            peerPhotoUrl: String = "",
        ): Boolean {
            val intent = Intent(context, CallForegroundService::class.java).apply {
                putExtra(EXTRA_PEER_NAME, peerName)
                putExtra(EXTRA_STATUS_TEXT, statusText)
                putExtra(EXTRA_IS_CONNECTED, isConnected)
                putExtra(EXTRA_CONNECTED_AT_MS, connectedAtMs)
                putExtra(EXTRA_PEER_UID, peerUid)
                putExtra(EXTRA_PEER_PHOTO_URL, peerPhotoUrl)
            }
            return runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
                true
            }.getOrDefault(false)
        }

        fun stop(context: Context) {
            runCatching {
                context.stopService(Intent(context, CallForegroundService::class.java))
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ensureChannel()
        if (intent == null && InChatCallCoordinator.callState.value.status == CallStatus.IDLE) {
            releaseCallLocks()
            stopSelf()
            return START_NOT_STICKY
        }

        acquireCallLocks()

        val currentState = InChatCallCoordinator.callState.value
        val peerName = intent?.getStringExtra(EXTRA_PEER_NAME)
            ?.takeIf { it.isNotBlank() }
            ?: currentState.peerName.ifBlank { "InChat Call" }
        val statusText = intent?.getStringExtra(EXTRA_STATUS_TEXT)
            ?.takeIf { it.isNotBlank() }
            ?: "Audio call in progress"
        val isConnected = intent?.getBooleanExtra(EXTRA_IS_CONNECTED, false) == true ||
            currentState.status == CallStatus.ACTIVE
        val connectedAtMs = intent?.getLongExtra(EXTRA_CONNECTED_AT_MS, 0L)
            ?.takeIf { it > 0L }
            ?: currentState.connectedAtMs
        val peerUid = intent?.getStringExtra(EXTRA_PEER_UID)
            ?.takeIf { it.isNotBlank() }
            ?: currentState.peerUid
        val peerPhotoUrl = intent?.getStringExtra(EXTRA_PEER_PHOTO_URL)
            ?.takeIf { it.isNotBlank() }
            ?: currentState.peerPhotoUrl
        val notification = buildNotification(
            peerName = peerName,
            statusText = statusText,
            isConnected = isConnected,
            connectedAtMs = connectedAtMs,
            peerUid = peerUid,
            peerPhotoUrl = peerPhotoUrl,
        )

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE,
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        } catch (_: SecurityException) {
            releaseCallLocks()
            stopSelf()
            return START_NOT_STICKY
        } catch (_: RuntimeException) {
            releaseCallLocks()
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    override fun onDestroy() {
        releaseCallLocks()
        super.onDestroy()
    }

    private fun acquireCallLocks() {
        runCatching {
            val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
            if (pm != null) {
                val lock = cpuWakeLock ?: pm.newWakeLock(
                    PowerManager.PARTIAL_WAKE_LOCK,
                    "InChat:CallCpu",
                ).apply {
                    setReferenceCounted(false)
                }
                cpuWakeLock = lock
                if (!lock.isHeld) {
                    lock.acquire(WAKE_LOCK_TIMEOUT_MS)
                }
            }
        }
        runCatching {
            val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            if (wm != null) {
                val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    WifiManager.WIFI_MODE_FULL_LOW_LATENCY
                } else {
                    @Suppress("DEPRECATION")
                    WifiManager.WIFI_MODE_FULL_HIGH_PERF
                }
                val lock = wifiLock ?: wm.createWifiLock(mode, "InChat:CallWifi").apply {
                    setReferenceCounted(false)
                }
                wifiLock = lock
                if (!lock.isHeld) {
                    lock.acquire()
                }
            }
        }
    }

    private fun releaseCallLocks() {
        runCatching {
            val lock = cpuWakeLock
            if (lock != null && lock.isHeld) {
                lock.release()
            }
        }
        cpuWakeLock = null
        runCatching {
            val lock = wifiLock
            if (lock != null && lock.isHeld) {
                lock.release()
            }
        }
        wifiLock = null
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Audio Calls",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "Active InChat audio calls"
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    private fun buildNotification(
        peerName: String,
        statusText: String,
        isConnected: Boolean,
        connectedAtMs: Long,
        peerUid: String,
        peerPhotoUrl: String,
    ): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val endIntent = Intent(this, CallActionReceiver::class.java).apply {
            action = CallActionReceiver.ACTION_END_CALL
        }
        val endPendingIntent = PendingIntent.getBroadcast(
            this,
            1,
            endIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val avatar = NotificationAvatarHelper.tryDecodeCachedCircularAvatar(peerUid, peerPhotoUrl)
        val chronometerStart = if (connectedAtMs > 0L) connectedAtMs else System.currentTimeMillis()

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_inchat)
            .apply {
                if (avatar != null) {
                    setLargeIcon(avatar)
                }
            }
            .setContentTitle(peerName)
            .setContentText(statusText)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setUsesChronometer(isConnected)
            .setWhen(chronometerStart)
            .setShowWhen(isConnected)
            .setContentIntent(pendingIntent)
            .addAction(0, "End call", endPendingIntent)
            .build()
    }
}
