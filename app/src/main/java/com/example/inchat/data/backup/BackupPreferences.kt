package com.example.inchat.data.backup

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

enum class BackupSchedule(val label: String, val intervalDays: Long?) {
    OFF("Off", null),
    DAILY("Daily", 1L),
    WEEKLY("Weekly", 7L),
}

data class BackupStatusState(
    val schedule: BackupSchedule = BackupSchedule.OFF,
    val lastBackupAtMillis: Long = 0L,
    val lastBackupMessageCount: Int = 0,
    val lastBackupSizeBytes: Long = 0L,
    val hasStoredAutoPin: Boolean = false,
    val lastBackupError: String? = null,
)

internal object BackupPreferences {

    private const val PREFS_NAME = "inchat_backup_prefs"
    private const val KEYSTORE_ALIAS = "com.example.inchat.backup-pin.wrap.v1"
    private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    private const val AES_GCM = "AES/GCM/NoPadding"

    private val _state = MutableStateFlow(BackupStatusState())
    val state: StateFlow<BackupStatusState> = _state.asStateFlow()

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun load(context: Context, uid: String): BackupStatusState {
        val p = prefs(context)
        val scheduleName = p.getString("schedule_$uid", BackupSchedule.OFF.name)
        val schedule = BackupSchedule.entries.firstOrNull { it.name == scheduleName } ?: BackupSchedule.OFF
        val status = BackupStatusState(
            schedule = schedule,
            lastBackupAtMillis = p.getLong("last_at_$uid", 0L),
            lastBackupMessageCount = p.getInt("last_msgs_$uid", 0),
            lastBackupSizeBytes = p.getLong("last_size_$uid", 0L),
            hasStoredAutoPin = !p.getString("pin_ct_$uid", null).isNullOrBlank() &&
                !p.getString("pin_iv_$uid", null).isNullOrBlank(),
            lastBackupError = p.getString("last_err_$uid", null),
        )
        _state.value = status
        return status
    }

    fun recordBackupSuccess(
        context: Context,
        uid: String,
        timestampMillis: Long,
        messageCount: Int,
        sizeBytes: Long,
    ) {
        prefs(context).edit()
            .putLong("last_at_$uid", timestampMillis)
            .putInt("last_msgs_$uid", messageCount)
            .putLong("last_size_$uid", sizeBytes)
            .remove("last_err_$uid")
            .apply()
        load(context, uid)
    }

    fun setLastBackupError(context: Context, uid: String, error: String?) {
        val editor = prefs(context).edit()
        if (error.isNullOrBlank()) {
            editor.remove("last_err_$uid")
        } else {
            editor.putString("last_err_$uid", error)
        }
        editor.apply()
        load(context, uid)
    }

    fun clearBackupMetadata(context: Context, uid: String) {
        prefs(context).edit()
            .remove("last_at_$uid")
            .remove("last_msgs_$uid")
            .remove("last_size_$uid")
            .remove("last_err_$uid")
            .apply()
        load(context, uid)
    }

    fun setSchedule(context: Context, uid: String, schedule: BackupSchedule) {
        val editor = prefs(context).edit().putString("schedule_$uid", schedule.name)
        if (schedule == BackupSchedule.OFF) {
            editor.remove("pin_ct_$uid").remove("pin_iv_$uid").remove("last_err_$uid")
        }
        editor.apply()
        load(context, uid)
    }

    fun clearStoredAutoPin(context: Context, uid: String) {
        prefs(context).edit()
            .remove("pin_ct_$uid")
            .remove("pin_iv_$uid")
            .apply()
        load(context, uid)
    }

    fun savePinForAutoBackup(context: Context, uid: String, pin: String) {
        if (pin.length < 6) return
        val cipher = Cipher.getInstance(AES_GCM)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateWrapKey())
        val ct = Base64.encodeToString(
            cipher.doFinal(pin.toByteArray(StandardCharsets.UTF_8)),
            Base64.NO_WRAP,
        )
        val iv = Base64.encodeToString(cipher.iv, Base64.NO_WRAP)
        prefs(context).edit()
            .putString("pin_ct_$uid", ct)
            .putString("pin_iv_$uid", iv)
            .apply()
        load(context, uid)
    }

    fun loadPinForAutoBackup(context: Context, uid: String): String? {
        val p = prefs(context)
        val ct = p.getString("pin_ct_$uid", null) ?: return null
        val iv = p.getString("pin_iv_$uid", null) ?: return null
        return runCatching {
            val cipher = Cipher.getInstance(AES_GCM)
            cipher.init(
                Cipher.DECRYPT_MODE,
                getOrCreateWrapKey(),
                GCMParameterSpec(128, Base64.decode(iv, Base64.NO_WRAP)),
            )
            String(cipher.doFinal(Base64.decode(ct, Base64.NO_WRAP)), StandardCharsets.UTF_8)
        }.getOrNull()
    }

    fun isRestorePromptDismissed(context: Context, uid: String): Boolean =
        prefs(context).getBoolean("restore_prompt_dismissed_$uid", false)

    fun markRestorePromptDismissed(context: Context, uid: String) {
        prefs(context).edit()
            .putBoolean("restore_prompt_dismissed_$uid", true)
            .apply()
    }

    private fun getOrCreateWrapKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        if (keyStore.containsAlias(KEYSTORE_ALIAS)) {
            return keyStore.getKey(KEYSTORE_ALIAS, null) as SecretKey
        }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                KEYSTORE_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setRandomizedEncryptionRequired(true)
                .build(),
        )
        return generator.generateKey()
    }
}
