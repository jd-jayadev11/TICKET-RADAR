package com.example.notification

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R
import com.example.engine.DispatchableAlert
import com.example.engine.SinglePollEngine
import com.example.model.AlertEventType
import com.example.model.AlertHistoryItem
import com.example.receiver.MuteShowReceiver
import java.util.concurrent.atomic.AtomicInteger

data class FormattedAlertContent(
    val title: String,
    val compactSubtitle: String,
    val expandedBody: String,
    val statusDot: String
)

/**
 * Alarm-grade high-priority lock-screen Notification dispatcher for SHOW RADAR.
 *
 * - Channel: "showradar_ticket_alerts_v2" (IMPORTANCE_HIGH, tactile vibration, alarm/notification
 *   sound, CATEGORY_ALARM, VISIBILITY_PUBLIC for full lock-screen visibility).
 * - Strict Android 12-15 no-trampoline compliance:
 *   - contentIntent & Action 1 ("BOOK SEAT MAP"): direct PendingIntent.getActivity(ACTION_VIEW, seatMapUrl)
 *   - Action 2 ("DISTRICT"): direct PendingIntent.getActivity(ACTION_VIEW, districtUrl)
 *   - Action 3 ("MUTE SHOW"): PendingIntent.getBroadcast -> MuteShowReceiver
 * - Unique requestCode per PendingIntent so simultaneous show alerts never overwrite each other.
 */
class AlertNotifier(context: Context) {

    private val appContext = context.applicationContext
    private val notificationManager: NotificationManager? =
        appContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager

    init {
        ensureAlertChannel()
    }

    fun ensureAlertChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = notificationManager ?: return
            if (manager.getNotificationChannel(CHANNEL_ID) != null) return

            val soundUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            val audioAttrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()

            val channel = NotificationChannel(
                CHANNEL_ID,
                appContext.getString(R.string.notif_channel_alerts_name),
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = appContext.getString(R.string.notif_channel_alerts_desc)
                enableVibration(true)
                vibrationPattern = VIBRATION_PATTERN
                setSound(soundUri, audioAttrs)
                lockscreenVisibility = NotificationCompat.VISIBILITY_PUBLIC
                enableLights(true)
                setBypassDnd(false)
            }
            manager.createNotificationChannel(channel)
        }
    }

    fun dispatchAlert(alert: DispatchableAlert): AlertHistoryItem {
        ensureAlertChannel()
        val formatted = formatAlertContent(alert)
        val notificationId = nextNotificationId()

        val bookIntent = Intent(Intent.ACTION_VIEW, Uri.parse(alert.primaryBookUrl)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val contentPendingIntent = PendingIntent.getActivity(
            appContext,
            nextRequestCode(),
            bookIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val bookActionPendingIntent = PendingIntent.getActivity(
            appContext,
            nextRequestCode(),
            Intent(Intent.ACTION_VIEW, Uri.parse(alert.primaryBookUrl)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val districtPendingIntent = PendingIntent.getActivity(
            appContext,
            nextRequestCode(),
            Intent(Intent.ACTION_VIEW, Uri.parse(alert.districtUrl)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val soundUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)

        val builder = NotificationCompat.Builder(appContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_radar)
            .setContentTitle(formatted.title)
            .setContentText(formatted.compactSubtitle)
            .setStyle(NotificationCompat.BigTextStyle().bigText(formatted.expandedBody))
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setAutoCancel(true)
            .setVibrate(VIBRATION_PATTERN)
            .setSound(soundUri)
            .setContentIntent(contentPendingIntent)
            .addAction(
                0,
                appContext.getString(R.string.notif_action_book_seat_map),
                bookActionPendingIntent
            )
            .addAction(
                0,
                appContext.getString(R.string.notif_action_district),
                districtPendingIntent
            )

        if (alert.showKey.isNotBlank() && alert.eventType != AlertEventType.TEST_ALERT) {
            val muteIntent = Intent(appContext, MuteShowReceiver::class.java).apply {
                action = MuteShowReceiver.ACTION_MUTE_SHOW
                putExtra(MuteShowReceiver.EXTRA_SHOW_KEY, alert.showKey)
                putExtra(MuteShowReceiver.EXTRA_NOTIFICATION_ID, notificationId)
            }
            val mutePendingIntent = PendingIntent.getBroadcast(
                appContext,
                nextRequestCode(),
                muteIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.addAction(
                0,
                appContext.getString(R.string.notif_action_mute_show),
                mutePendingIntent
            )
        }

        runCatching {
            notificationManager?.notify(notificationId, builder.build())
        }

        return AlertHistoryItem(
            id = "alert_${notificationId}_${System.currentTimeMillis()}",
            timestampLabel = SinglePollEngine.currentPollClock(),
            eventType = alert.eventType,
            title = formatted.title,
            subtitle = formatted.compactSubtitle,
            statusDot = formatted.statusDot,
            bookUrl = alert.primaryBookUrl,
            showKey = alert.showKey
        )
    }

    /**
     * Android 15 (API 35+) compliant reboot recovery notification:
     * Never starts dataSync ForegroundService directly from BOOT_COMPLETED on API 35+;
     * instead posts a high-priority tap-to-resume notification opening MainActivity with
     * EXTRA_AUTO_RESUME_RADAR = true so the service restarts cleanly from a user tap.
     */
    fun postBootPausedNotification(movieTitle: String) {
        ensureAlertChannel()
        val resumeIntent = Intent(appContext, MainActivity::class.java).apply {
            action = MainActivity.ACTION_AUTO_RESUME_RADAR
            putExtra(MainActivity.EXTRA_AUTO_RESUME_RADAR, true)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        val resumePendingIntent = PendingIntent.getActivity(
            appContext,
            REQ_BOOT_RESUME,
            resumeIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val safeTitle = movieTitle.ifBlank { "your watched movie" }
        val notification = NotificationCompat.Builder(appContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_radar)
            .setContentTitle("SHOWRADAR PAUSED BY REBOOT \u2014 TAP TO RESUME WATCHING")
            .setContentText("Tap to safely restart 24/7 ticket monitoring for $safeTitle.")
            .setStyle(
                NotificationCompat.BigTextStyle().bigText(
                    "Android reboot paused Show Radar while watching $safeTitle.\nTap this notification to resume 24/7 background monitoring immediately."
                )
            )
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setAutoCancel(true)
            .setContentIntent(resumePendingIntent)
            .build()

        runCatching {
            notificationManager?.notify(BOOT_PAUSED_NOTIFICATION_ID, notification)
        }
    }

    fun dismissNotification(notificationId: Int) {
        if (notificationId > 0) {
            runCatching { notificationManager?.cancel(notificationId) }
        }
    }

    companion object {
        const val CHANNEL_ID = "showradar_ticket_alerts_v2"
        const val BOOT_PAUSED_NOTIFICATION_ID = 4999
        private const val REQ_BOOT_RESUME = 49990

        val VIBRATION_PATTERN: LongArray = longArrayOf(0, 400, 150, 400, 150, 600)

        private val notificationIdCounter = AtomicInteger(4100)
        private val requestCodeCounter = AtomicInteger(51000)

        fun nextNotificationId(): Int = notificationIdCounter.getAndIncrement()
        fun nextRequestCode(): Int = requestCodeCounter.getAndIncrement()

        fun formatAlertContent(alert: DispatchableAlert): FormattedAlertContent {
            return when (alert) {
                is DispatchableAlert.SingleShow -> {
                    val s = alert.show
                    val actionPhrase = when (alert.eventType) {
                        AlertEventType.SEATS_REOPENED -> "SEATS OPEN"
                        AlertEventType.TEST_ALERT -> "SEATS OPEN"
                        else -> "NEW SHOW"
                    }
                    val title = "${s.time} \u00B7 $actionPhrase ${s.statusDot} \u00B7 ${alert.venueName}"
                    val venueLine = if (alert.venueArea.isNotBlank() &&
                        !alert.venueName.contains(alert.venueArea, ignoreCase = true)
                    ) {
                        "${alert.venueName}, ${alert.venueArea}"
                    } else {
                        alert.venueName
                    }
                    val pricing = s.categoryPricingSummary.ifBlank { s.priceRange }
                    val statusLine = buildString {
                        append("Status: ${s.statusDot} ${s.statusText}")
                        if (pricing.isNotBlank()) {
                            append(" \u00B7 $pricing")
                        }
                    }
                    val body = buildString {
                        appendLine("Show: ${s.time} \u00B7 ${s.screenAndFormatLabel}")
                        appendLine("Venue: $venueLine")
                        appendLine("Movie: ${alert.movieTitle} \u00B7 ${alert.formattedDateLabel}")
                        append(statusLine)
                    }
                    val compact = "${s.screenAndFormatLabel} \u00B7 ${alert.movieTitle} \u00B7 ${alert.formattedDateLabel}"
                    FormattedAlertContent(
                        title = title,
                        compactSubtitle = compact,
                        expandedBody = body,
                        statusDot = s.statusDot
                    )
                }

                is DispatchableAlert.GroupedVenueDrop -> {
                    val openCount = alert.shows.count { !it.isSoldOut }.takeIf { it > 0 } ?: alert.shows.size
                    val leadDot = alert.shows.firstOrNull { !it.isSoldOut }?.statusDot ?: "\uD83D\uDFE2"
                    val title = "$openCount SHOWS OPEN $leadDot \u00B7 ${alert.venueName}"
                    val timeSummary = alert.shows.joinToString(" \u00B7 ") { "${it.time} ${it.statusDot}" }
                    val venueLine = if (alert.venueArea.isNotBlank() &&
                        !alert.venueName.contains(alert.venueArea, ignoreCase = true)
                    ) {
                        "${alert.venueName}, ${alert.venueArea}"
                    } else {
                        alert.venueName
                    }
                    val body = buildString {
                        appendLine("Shows: $timeSummary")
                        appendLine("Venue: $venueLine")
                        appendLine("Movie: ${alert.movieTitle} \u00B7 ${alert.formattedDateLabel}")
                        append("Status: $leadDot Full chart drop (${alert.shows.size} matched shows)")
                    }
                    val compact = "${alert.shows.take(4).joinToString(" \u00B7 ") { it.time }} \u00B7 ${alert.movieTitle}"
                    FormattedAlertContent(
                        title = title,
                        compactSubtitle = compact,
                        expandedBody = body,
                        statusDot = leadDot
                    )
                }

                is DispatchableAlert.DateOpenedCitywide -> {
                    val title = "DATE OPEN \uD83D\uDFE2 \u00B7 ${alert.formattedDateLabel} \u00B7 Chennai"
                    val body = buildString {
                        appendLine("Movie: ${alert.movieTitle} \u00B7 ${alert.formattedDateLabel}")
                        append("Date is now bookable in Chennai (${alert.totalVenuesOnPage} venues) \u2014 watching your screens.")
                    }
                    val compact = "Date is now bookable in Chennai \u2014 watching your screens"
                    FormattedAlertContent(
                        title = title,
                        compactSubtitle = compact,
                        expandedBody = body,
                        statusDot = "\uD83D\uDFE2"
                    )
                }
            }
        }
    }
}
