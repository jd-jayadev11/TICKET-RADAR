package com.example.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.data.PersistedRadarState
import com.example.data.RadarRepository
import com.example.engine.SinglePollEngine
import com.example.model.LogLevel
import com.example.network.FetchEngine
import com.example.network.FetchVerdict
import com.example.util.DateStripGenerator
import com.example.util.SystemGuardrails
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.random.Random

/**
 * Android 14/15 Persistent 24/7 Foreground Service (foregroundServiceType = dataSync).
 *
 * - Runs a coroutine polling loop across all selected target dates with 3-4s multi-date stagger.
 * - Acquires a partial PowerManager.WakeLock (30s safety cap) ONLY while a network/WebView poll
 *   is executing and releases it immediately during coroutine delay() sleep.
 * - Enforces MIN_POLL_SECONDS = 30 with +/- 5s jitter and exponential backoff (120s -> 240s ->
 *   480s -> 960s -> max 1800s) when Cloudflare blocks persist even after StealthWebViewFetcher,
 *   resetting immediately to 30s on the next HTTP 200 OK.
 * - Publishes a silent IMPORTANCE_LOW persistent notification with an instant DISARM action.
 */
class RadarMonitorService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var repository: RadarRepository
    private var pollingJob: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onCreate() {
        super.onCreate()
        repository = RadarRepository.getInstance(applicationContext)
        ensureNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_DISARM -> {
                disarmAndStop(reason = "DISARM tapped from notification")
                return START_NOT_STICKY
            }
            else -> {
                val initialNotification = buildNotification(
                    movieTitle = "Initializing...",
                    statusText = "Starting background monitor \u2022 Next check soon"
                )
                promoteToForeground(initialNotification)
                repository.setArmedState(true)
                startPollingLoopIfNeeded()
                return START_STICKY
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        pollingJob?.cancel()
        releaseWakeLockSafely()
        repository.setArmedState(false)
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun promoteToForeground(notification: Notification) {
        val fgType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        } else {
            0
        }
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, fgType)
    }

    private fun startPollingLoopIfNeeded() {
        if (pollingJob?.isActive == true) return

        pollingJob = serviceScope.launch {
            repository.appendLog(
                tag = "SERVICE",
                message = "24/7 Foreground Service started (dataSync) \u2022 WakeLock scoped to active polls",
                level = LogLevel.STATE
            )

            var currentBackoffSec = 0
            var consecutiveBlocks = 0
            var totalPolls = 0

            try {
                while (isActive) {
                    val persisted = repository.dataStore.stateFlow.first()
                    if (!persisted.isRadarArmed) {
                        disarmAndStop(reason = "Radar disarmed in app state")
                        break
                    }

                    val target = persisted.movieTarget
                    val effectiveUrl = target.resolvedPollingUrl.trim().ifBlank { target.rawInput.trim() }
                    val fallbackUrl = target.fallbackDistrictUrl.trim()
                    val selectedVenues = persisted.venues.filter { it.isSelected }
                    val movieLabel = target.movieName.ifBlank { target.eventCode.ifBlank { "No Target" } }

                    if (!effectiveUrl.startsWith("http") && !fallbackUrl.startsWith("http")) {
                        val waitSec = maxOf(MIN_POLL_SECONDS, persisted.pollIntervalSeconds)
                        updateNotification(
                            movieTitle = movieLabel,
                            statusText = "Waiting for movie target \u2022 ${selectedVenues.size} Venues \u2022 Next ~${waitSec}s"
                        )
                        repository.updateServiceStatus {
                            it.copy(
                                isServiceRunning = true,
                                lastVerdictLabel = "NO TARGET",
                                nextCheckSeconds = waitSec
                            )
                        }
                        delay(waitSec * 1000L)
                        continue
                    }

                    if (!SystemGuardrails.isNetworkAvailable(this@RadarMonitorService)) {
                        val offlineWaitSec = maxOf(MIN_POLL_SECONDS, persisted.pollIntervalSeconds)
                        updateNotification(
                            movieTitle = movieLabel,
                            statusText = "Offline \u2014 Waiting for network \u2022 Next ~${offlineWaitSec}s"
                        )
                        repository.updateServiceStatus {
                            it.copy(
                                isServiceRunning = true,
                                lastVerdictLabel = "OFFLINE",
                                nextCheckSeconds = offlineWaitSec
                            )
                        }
                        repository.appendLog(
                            tag = "NETWORK",
                            message = "OFFLINE \u2014 Waiting for network (WakeLock skipped)",
                            level = LogLevel.WARN
                        )
                        delay(offlineWaitSec * 1000L)
                        continue
                    }

                    val datesToPoll = resolveActiveDates(persisted)
                    var cycleHadOk = false
                    var cycleHadBlock = false
                    var lastEngine = FetchEngine.OKHTTP
                    var lastHttpCode: Int? = null
                    var lastVerdictSummary = "OK"

                    // Acquire partial WakeLock (30s timeout cap per poll) ONLY during active poll work
                    for ((index, dateCode) in datesToPoll.withIndex()) {
                        if (!isActive) break

                        val outcome = acquirePollWakeLock {
                            repository.pollEngine.executeSinglePoll(
                                target = target,
                                selectedVenues = selectedVenues,
                                formatFilters = persisted.selectedFormatFilters,
                                fallbackMode = persisted.fallbackMode,
                                enrichFromVenuePage = persisted.enrichFromVenuePage,
                                targetDateCode = dateCode
                            )
                        }

                        totalPolls++
                        lastEngine = outcome.engineUsed
                        lastHttpCode = outcome.snapshot.httpCode
                        lastVerdictSummary = when {
                            outcome.snapshot.verdict is FetchVerdict.Ok && !outcome.snapshot.bookingsOpenCitywide ->
                                "200 STANDBY"
                            outcome.snapshot.verdict is FetchVerdict.Ok ->
                                "${outcome.snapshot.httpCode ?: 200} OK"
                            else ->
                                "${outcome.snapshot.httpCode ?: "ERR"} ${outcome.snapshot.verdict.shortLabel}"
                        }

                        if (outcome.snapshot.verdict is FetchVerdict.Ok) {
                            cycleHadOk = true
                        } else if (outcome.snapshot.verdict.isChallengeOrBlocked) {
                            cycleHadBlock = true
                        }

                        // Persist discovered venue URLs if any new ones appeared
                        if (outcome.discoveredVenueUrls.isNotEmpty()) {
                            val updatedVenues = persisted.venues.map { v ->
                                val discovered = outcome.discoveredVenueUrls[v.id]
                                if (v.customUrl.isBlank() && !discovered.isNullOrBlank()) {
                                    v.copy(customUrl = discovered)
                                } else {
                                    v
                                }
                            }
                            if (updatedVenues != persisted.venues) {
                                repository.dataStore.saveVenues(updatedVenues)
                            }
                        }

                        // Run AlertDiffEngine, fire alarm-grade notifications, and persist bms_watch_state
                        repository.recordArmedPollOutcome(
                            outcome = outcome,
                            target = target,
                            watchRules = persisted.watchRules
                        )

                        // Stagger multi-date requests by 3-4 seconds (WakeLock already released!)
                        if (index < datesToPoll.lastIndex && isActive) {
                            delay(Random.nextLong(MULTI_DATE_STAGGER_MIN_MS, MULTI_DATE_STAGGER_MAX_MS + 1L))
                        }
                    }

                    // Exact bms_watch.py backoff & reset rules
                    if (cycleHadOk) {
                        if (currentBackoffSec > 0) {
                            repository.appendLog(
                                tag = "BACKOFF",
                                message = "Recovered 200 OK via ${lastEngine.displayLabel} \u2014 cadence reset to ${maxOf(MIN_POLL_SECONDS, persisted.pollIntervalSeconds)}s",
                                level = LogLevel.STATE
                            )
                        }
                        currentBackoffSec = 0
                        consecutiveBlocks = 0
                    } else if (cycleHadBlock) {
                        consecutiveBlocks++
                        currentBackoffSec = computeNextBackoffSeconds(currentBackoffSec)
                        repository.appendLog(
                            tag = "BACKOFF",
                            message = "Blocked/Challenge persisted after ${lastEngine.displayLabel} (#$consecutiveBlocks) \u2014 backing off to ${currentBackoffSec}s",
                            level = LogLevel.WARN
                        )
                    }

                    val nextDelaySec = computeNextPollDelaySeconds(
                        configuredIntervalSeconds = persisted.pollIntervalSeconds,
                        backoffSeconds = currentBackoffSec,
                        jitterDeltaSeconds = Random.nextInt(-JITTER_SECONDS, JITTER_SECONDS + 1)
                    )

                    val notifBody = if (currentBackoffSec > 0) {
                        "Last: $lastVerdictSummary (${lastEngine.displayLabel}) \u00B7 ${selectedVenues.size} Venues \u00B7 Backoff ~${nextDelaySec}s"
                    } else {
                        "Last: $lastVerdictSummary (${lastEngine.displayLabel}) \u00B7 ${selectedVenues.size} Venues \u00B7 Next check ~${nextDelaySec}s"
                    }

                    updateNotification(
                        movieTitle = movieLabel,
                        statusText = notifBody
                    )

                    repository.updateServiceStatus {
                        it.copy(
                            isServiceRunning = true,
                            lastEngineTag = lastEngine.shortTag,
                            lastHttpCode = lastHttpCode,
                            lastVerdictLabel = lastVerdictSummary,
                            nextCheckSeconds = nextDelaySec,
                            currentBackoffSeconds = currentBackoffSec,
                            consecutiveBlockCount = consecutiveBlocks,
                            totalBackgroundPolls = totalPolls,
                            lastPollClock = SinglePollEngine.currentPollClock()
                        )
                    }

                    // WakeLock is guaranteed released here while sleeping between polls
                    delay(nextDelaySec * 1000L)
                }
            } catch (_: CancellationException) {
                // Clean shutdown
            } finally {
                releaseWakeLockSafely()
            }
        }
    }

    private fun resolveActiveDates(persisted: PersistedRadarState): List<String> {
        val selected = persisted.movieTarget.selectedDateCodes
            .filter { it.length == 8 }
            .sorted()
        if (selected.isNotEmpty()) return selected
        return DateStripGenerator.nextTenDays().firstOrNull()?.let { listOf(it.dateCode) } ?: emptyList()
    }

    private suspend fun <T> acquirePollWakeLock(block: suspend () -> T): T {
        val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
        val lock = pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, WAKELOCK_TAG)?.apply {
            setReferenceCounted(false)
            acquire(WAKELOCK_TIMEOUT_MS)
        }
        wakeLock = lock
        return try {
            block()
        } finally {
            releaseWakeLockSafely()
        }
    }

    private fun releaseWakeLockSafely() {
        runCatching {
            val lock = wakeLock
            if (lock != null && lock.isHeld) {
                lock.release()
            }
        }
        wakeLock = null
    }

    private fun disarmAndStop(reason: String) {
        pollingJob?.cancel()
        releaseWakeLockSafely()
        repository.setArmedState(false)
        repository.appendLog("SERVICE", "Foreground Service stopped ($reason)", LogLevel.INFO)
        CoroutineScope(Dispatchers.IO).launch {
            runCatching { repository.dataStore.saveRadarArmed(false) }
        }
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java) ?: return
            val existing = manager.getNotificationChannel(CHANNEL_ID)
            if (existing == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    getString(R.string.notif_channel_radar_name),
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = getString(R.string.notif_channel_radar_desc)
                    setShowBadge(false)
                    enableLights(false)
                    enableVibration(false)
                    setSound(null, null)
                }
                manager.createNotificationChannel(channel)
            }
        }
    }

    private fun updateNotification(movieTitle: String, statusText: String) {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        manager.notify(NOTIFICATION_ID, buildNotification(movieTitle, statusText))
    }

    private fun buildNotification(movieTitle: String, statusText: String): Notification {
        val openAppIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentPendingIntent = PendingIntent.getActivity(
            this,
            REQ_OPEN_APP,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val disarmIntent = Intent(this, RadarMonitorService::class.java).apply {
            action = ACTION_DISARM
        }
        val disarmPendingIntent = PendingIntent.getService(
            this,
            REQ_DISARM,
            disarmIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_radar)
            .setContentTitle("SHOWRADAR ACTIVE \u00B7 $movieTitle")
            .setContentText(statusText)
            .setStyle(NotificationCompat.BigTextStyle().bigText(statusText))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setContentIntent(contentPendingIntent)
            .addAction(
                0,
                getString(R.string.notif_action_disarm),
                disarmPendingIntent
            )
            .build()
    }

    companion object {
        const val CHANNEL_ID = "show_radar_active_monitor"
        const val NOTIFICATION_ID = 3001
        const val ACTION_START = "com.example.service.ACTION_START_RADAR"
        const val ACTION_DISARM = "com.example.service.ACTION_DISARM_RADAR"

        const val MIN_POLL_SECONDS = 30
        const val JITTER_SECONDS = 5
        const val INITIAL_BACKOFF_SECONDS = 120
        const val MAX_BACKOFF_SECONDS = 1800
        private const val MULTI_DATE_STAGGER_MIN_MS = 3_000L
        private const val MULTI_DATE_STAGGER_MAX_MS = 4_000L
        private const val WAKELOCK_TIMEOUT_MS = 30_000L
        private const val WAKELOCK_TAG = "ShowRadar::ActivePollWakeLock"

        private const val REQ_OPEN_APP = 101
        private const val REQ_DISARM = 102

        fun start(context: Context) {
            val intent = Intent(context.applicationContext, RadarMonitorService::class.java).apply {
                action = ACTION_START
            }
            ContextCompat.startForegroundService(context.applicationContext, intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context.applicationContext, RadarMonitorService::class.java).apply {
                action = ACTION_DISARM
            }
            context.applicationContext.stopService(intent)
        }

        /**
         * Exponential backoff schedule ported from bms_watch.py:
         * 0 -> 120 -> 240 -> 480 -> 960 -> 1800 (capped at 1800s).
         */
        fun computeNextBackoffSeconds(currentBackoffSeconds: Int): Int {
            if (currentBackoffSeconds <= 0) return INITIAL_BACKOFF_SECONDS
            return (currentBackoffSeconds * 2).coerceAtMost(MAX_BACKOFF_SECONDS)
        }

        /**
         * Computes next poll delay enforcing MIN_POLL_SECONDS = 30 with +/- 5s jitter,
         * or applies active exponential backoff when blocked.
         */
        fun computeNextPollDelaySeconds(
            configuredIntervalSeconds: Int,
            backoffSeconds: Int,
            jitterDeltaSeconds: Int
        ): Int {
            val clampedJitter = jitterDeltaSeconds.coerceIn(-JITTER_SECONDS, JITTER_SECONDS)
            if (backoffSeconds > 0) {
                return (backoffSeconds + clampedJitter).coerceAtLeast(INITIAL_BACKOFF_SECONDS - JITTER_SECONDS)
            }
            val floorInterval = maxOf(MIN_POLL_SECONDS, configuredIntervalSeconds)
            return (floorInterval + clampedJitter).coerceAtLeast(MIN_POLL_SECONDS - JITTER_SECONDS)
        }
    }
}
