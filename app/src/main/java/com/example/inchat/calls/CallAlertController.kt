package com.example.inchat.calls

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.media.ToneGenerator
import android.os.Build
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Safely manages incoming ringtone/vibration, outgoing ringback tone,
 * and ear proximity screen-off wake lock during active earpiece calls.
 */
object CallAlertController {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val ringLock = Any()
    private val ringbackLock = Any()

    @Volatile
    private var ringtonePlayer: MediaPlayer? = null
    @Volatile
    private var vibratorRef: Vibrator? = null
    @Volatile
    private var incomingRingActive = false
    private var ringJob: Job? = null

    @Volatile
    private var ringbackJob: Job? = null
    @Volatile
    private var toneGenerator: ToneGenerator? = null
    @Volatile
    private var ringbackActive = false

    private var proximityWakeLock: PowerManager.WakeLock? = null

    fun startIncomingRing(context: Context) {
        stopIncomingRing()
        val appCtx = context.applicationContext
        val audioManager = appCtx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        val ringerMode = audioManager?.ringerMode ?: AudioManager.RINGER_MODE_NORMAL
        incomingRingActive = true

        if (ringerMode == AudioManager.RINGER_MODE_NORMAL) {
            ringJob = scope.launch {
                val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
                    ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                    ?: return@launch
                var createdPlayer: MediaPlayer? = null
                runCatching {
                    val player = MediaPlayer().apply {
                        setAudioAttributes(
                            AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                                .build()
                        )
                        setOnErrorListener { mp, _, _ ->
                            runCatching { mp.release() }
                            synchronized(ringLock) {
                                if (ringtonePlayer === mp) ringtonePlayer = null
                            }
                            true
                        }
                        setDataSource(appCtx, uri)
                        isLooping = true
                        prepare()
                    }
                    createdPlayer = player
                    synchronized(ringLock) {
                        if (!incomingRingActive) {
                            runCatching { player.release() }
                            return@launch
                        }
                        ringtonePlayer = player
                        player.start()
                    }
                }.onFailure {
                    runCatching { createdPlayer?.release() }
                }
            }
        }

        if (ringerMode == AudioManager.RINGER_MODE_NORMAL || ringerMode == AudioManager.RINGER_MODE_VIBRATE) {
            runCatching {
                val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    (appCtx.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
                } else {
                    @Suppress("DEPRECATION")
                    appCtx.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
                }
                synchronized(ringLock) {
                    if (!incomingRingActive) return
                    vibratorRef = vibrator
                }
                val pattern = longArrayOf(0L, 550L, 900L)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    vibrator?.vibrate(VibrationEffect.createWaveform(pattern, 0))
                } else {
                    @Suppress("DEPRECATION")
                    vibrator?.vibrate(pattern, 0)
                }
            }
        }
    }

    fun stopIncomingRing() {
        incomingRingActive = false
        ringJob?.cancel()
        ringJob = null
        synchronized(ringLock) {
            runCatching { ringtonePlayer?.stop() }
            runCatching { ringtonePlayer?.release() }
            ringtonePlayer = null

            runCatching { vibratorRef?.cancel() }
            vibratorRef = null
        }
    }

    fun startOutgoingRingback() {
        stopOutgoingRingback()
        ringbackActive = true
        ringbackJob = scope.launch {
            val tg = runCatching { ToneGenerator(AudioManager.STREAM_VOICE_CALL, 65) }.getOrNull()
                ?: return@launch
            synchronized(ringbackLock) {
                if (!ringbackActive) {
                    runCatching { tg.release() }
                    return@launch
                }
                toneGenerator = tg
            }
            try {
                while (isActive && ringbackActive) {
                    runCatching { tg.startTone(ToneGenerator.TONE_SUP_RINGTONE, 1_100) }
                    delay(1_150L)
                    runCatching { tg.stopTone() }
                    delay(2_600L)
                }
            } finally {
                synchronized(ringbackLock) {
                    runCatching { tg.stopTone() }
                    runCatching { tg.release() }
                    if (toneGenerator === tg) {
                        toneGenerator = null
                    }
                }
            }
        }
    }

    fun stopOutgoingRingback() {
        ringbackActive = false
        ringbackJob?.cancel()
        ringbackJob = null
        synchronized(ringbackLock) {
            runCatching { toneGenerator?.stopTone() }
            runCatching { toneGenerator?.release() }
            toneGenerator = null
        }
    }

    fun stopAllTones() {
        stopIncomingRing()
        stopOutgoingRingback()
    }

    fun updateProximityLock(context: Context, shouldEnable: Boolean) {
        if (!shouldEnable) {
            releaseProximityLock()
            return
        }
        runCatching {
            val existing = proximityWakeLock
            if (existing?.isHeld == true) return
            val pm = context.applicationContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
                ?: return
            if (!pm.isWakeLockLevelSupported(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK)) return
            val lock = existing ?: pm.newWakeLock(
                PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK,
                "InChat:CallProximity",
            ).apply {
                setReferenceCounted(false)
            }
            proximityWakeLock = lock
            lock.acquire(60 * 60 * 1000L)
        }
    }

    fun releaseProximityLock() {
        runCatching {
            val lock = proximityWakeLock
            if (lock != null && lock.isHeld) {
                lock.release()
            }
        }
        proximityWakeLock = null
    }
}
