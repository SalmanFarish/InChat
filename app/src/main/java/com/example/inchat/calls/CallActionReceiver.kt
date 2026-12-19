package com.example.inchat.calls

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import com.example.inchat.MainActivity

class CallActionReceiver : BroadcastReceiver() {

    companion object {
        const val ACTION_ACCEPT_CALL = "com.example.inchat.calls.ACTION_ACCEPT_CALL"
        const val ACTION_DECLINE_CALL = "com.example.inchat.calls.ACTION_DECLINE_CALL"
        const val ACTION_END_CALL = "com.example.inchat.calls.ACTION_END_CALL"
        const val EXTRA_CALL_ID = "extra_call_id"
    }

    override fun onReceive(context: Context, intent: Intent) {
        val callId = intent.getStringExtra(EXTRA_CALL_ID).orEmpty()
        CallNotificationHelper.cancelIncomingCallNotification(context)

        when (intent.action) {
            ACTION_DECLINE_CALL -> {
                val pendingResult = goAsync()
                InChatCallCoordinator.rejectIncomingCallFromNotification(context, callId) {
                    pendingResult.finish()
                }
            }

            ACTION_ACCEPT_CALL -> {
                val hasMic = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.RECORD_AUDIO,
                ) == PackageManager.PERMISSION_GRANTED
                if (hasMic) {
                    InChatCallCoordinator.handleNotificationAction(context, callId, accept = true)
                }
                val openIntent = Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                }
                context.startActivity(openIntent)
            }

            ACTION_END_CALL -> {
                InChatCallCoordinator.endCall()
            }
        }
    }
}
