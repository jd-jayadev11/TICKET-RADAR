package com.example.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import com.example.data.RadarRepository
import com.example.model.LogLevel
import com.example.service.RadarMonitorService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Android 15-Compliant Boot Recovery Receiver.
 *
 * Android 15 (API 35+) prohibits launching dataSync ForegroundServices directly from BOOT_COMPLETED.
 * On API 35+ (or whenever safe resume is preferred), if wasRadarArmed == true in DataStore, we NEVER
 * call startForegroundService from BOOT_COMPLETED; instead we post a high-priority
 * "SHOWRADAR PAUSED BY REBOOT - TAP TO RESUME WATCHING" notification whose PendingIntent opens
 * MainActivity with EXTRA_AUTO_RESUME_RADAR = true to restart RadarMonitorService safely.
 */
class BootCompletedReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_LOCKED_BOOT_COMPLETED) {
            return
        }

        val appContext = context.applicationContext
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val repository = RadarRepository.getInstance(appContext)
                val persisted = runCatching { repository.dataStore.stateFlow.first() }.getOrNull()
                    ?: return@launch

                if (!persisted.isRadarArmed) return@launch

                val movieTitle = persisted.movieTarget.movieName
                    .ifBlank { persisted.movieTarget.eventCode }
                    .ifBlank { "Watched Movie" }

                if (shouldUseTapToResumeOnBoot(Build.VERSION.SDK_INT)) {
                    repository.setArmedState(false)
                    repository.appendLog(
                        tag = "BOOT",
                        message = "Device rebooted on Android 15+ \u2014 posted tap-to-resume notification for \"$movieTitle\"",
                        level = LogLevel.WARN
                    )
                    repository.alertNotifier.postBootPausedNotification(movieTitle)
                } else {
                    repository.appendLog(
                        tag = "BOOT",
                        message = "Device rebooted \u2014 resuming 24/7 RadarMonitorService for \"$movieTitle\"",
                        level = LogLevel.STATE
                    )
                    runCatching {
                        RadarMonitorService.start(appContext)
                    }.onFailure {
                        repository.setArmedState(false)
                        repository.alertNotifier.postBootPausedNotification(movieTitle)
                    }
                }
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        /**
         * Returns true on Android 15 (API 35) and above where dataSync ForegroundService
         * cannot be launched directly from BOOT_COMPLETED.
         */
        fun shouldUseTapToResumeOnBoot(sdkInt: Int): Boolean =
            sdkInt >= Build.VERSION_CODES.VANILLA_ICE_CREAM
    }
}
