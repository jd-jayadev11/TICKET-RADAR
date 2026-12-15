package com.example.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.example.data.RadarRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * BroadcastReceiver wired to the "MUTE SHOW" notification action.
 * Adds the showKey to the persisted mutedShowKeys set in DataStore and immediately dismisses
 * that specific alert notification ID.
 */
class MuteShowReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != ACTION_MUTE_SHOW) return
        val showKey = intent.getStringExtra(EXTRA_SHOW_KEY).orEmpty().trim()
        val notificationId = intent.getIntExtra(EXTRA_NOTIFICATION_ID, -1)

        val repository = RadarRepository.getInstance(context.applicationContext)
        repository.alertNotifier.dismissNotification(notificationId)

        if (showKey.isBlank()) return

        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                repository.muteShowKey(showKey)
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        const val ACTION_MUTE_SHOW = "com.example.receiver.ACTION_MUTE_SHOW"
        const val EXTRA_SHOW_KEY = "extra_show_key"
        const val EXTRA_NOTIFICATION_ID = "extra_notification_id"
    }
}
