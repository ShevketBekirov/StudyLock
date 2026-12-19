package com.studylock.parental

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import androidx.core.app.NotificationCompat

class MonitorService : Service() {

    private lateinit var prefs: PrefsManager
    private lateinit var overlayLockManager: OverlayLockManager
    private val handler = Handler(Looper.getMainLooper())
    private var lastNotificationUpdate = 0L
    private var lastUsageQueryTime = 0L
    private var previousWasAllowedDuringLock = false

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val action = intent?.action
            if (action == Intent.ACTION_SCREEN_ON || action == Intent.ACTION_USER_PRESENT) {
                handler.post { checkAndEnforce() }
            }
        }
    }

    private val checkRunnable = object : Runnable {
        override fun run() {
            checkAndEnforce()
            handler.postDelayed(this, CHECK_INTERVAL_MS)
        }
    }

    override fun onCreate() {
        super.onCreate()
        activeInstance = this
        prefs = PrefsManager(this)
        overlayLockManager = OverlayLockManager(this)
        createNotificationChannel()
        startForeground(NOTIFICATION_ID, buildNotification())

        try {
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_USER_PRESENT)
            }
            registerReceiver(screenReceiver, filter)
        } catch (_: Exception) {
        }

        scheduleWatchdogAlarm(60_000L)
        handler.post(checkRunnable)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        activeInstance = this
        val action = intent?.action
        updateNotification(force = true)
        scheduleWatchdogAlarm(60_000L)

        if (action == ACTION_FORCE_LOCK_NOW) {
            previousWasAllowedDuringLock = false
            WhitelistHelper.resetForImmediateLock()
            prefs.lockNow()
            handler.post {
                overlayLockManager.forceShowNewTasksLock()
                updateNotification(force = true)
            }
        } else {
            handler.post { checkAndEnforce() }
        }
        return START_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        if (prefs.shouldProtectSettingsAndUninstall()) {
            scheduleWatchdogAlarm(500L)
        }
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        if (activeInstance === this) {
            activeInstance = null
        }
        handler.removeCallbacks(checkRunnable)
        try {
            unregisterReceiver(screenReceiver)
        } catch (_: Exception) {
        }
        overlayLockManager.destroy()
        if (prefs.shouldProtectSettingsAndUninstall()) {
            scheduleWatchdogAlarm(1_000L)
        }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    fun triggerImmediateCheck() {
        handler.post { checkAndEnforce() }
    }

    fun executeForceLockNow() {
        previousWasAllowedDuringLock = false
        WhitelistHelper.resetForImmediateLock()
        prefs.lockNow()
        handler.post {
            overlayLockManager.forceShowNewTasksLock()
            updateNotification(force = true)
        }
    }

    fun onUpdateDownloaded() {
        handler.post {
            overlayLockManager.refreshUpdateBanner()
        }
    }

    private fun checkAndEnforce() {
        updateNotification(force = false)
        UpdateChecker.checkInBackground(this)

        if (!prefs.shouldProtectSettingsAndUninstall()) {
            overlayLockManager.hide()
            return
        }

        if (ParentSettingsActivity.isActiveOrLaunching()) {
            overlayLockManager.hide()
            return
        }

        // Right after parent presses "Включить контроль" or "Заблокировать сейчас", keep TASKS_LOCK unconditionally visible
        if (WhitelistHelper.isForceLockGraceActive() && prefs.isLockedNow()) {
            previousWasAllowedDuringLock = false
            overlayLockManager.showTasksLock()
            return
        }

        pollForegroundPackage()
        val currentPkg = WhitelistHelper.realtimeForegroundPackage

        // Allow self-update PackageInstaller window when an update is actively installing
        if (WhitelistHelper.isSelfUpdateLaunching() ||
            (WhitelistHelper.isSelfUpdateBypassActive() && WhitelistHelper.isPackageInstaller(currentPkg))
        ) {
            overlayLockManager.hide()
            return
        }

        // PRIORITY 1: Always protect Settings, App Info (MIUI SecurityCenter), and PackageInstaller with Parent PIN
        if (!WhitelistHelper.isParentBypassActive() &&
            WhitelistHelper.isProtectedAdminPackage(currentPkg)
        ) {
            overlayLockManager.showSettingsPinBlock()
            return
        }

        // PRIORITY 2: Enforce 1-hour lock timer
        if (!prefs.isLockedNow()) {
            overlayLockManager.hide()
            return
        }

        // Phone is locked: allow incoming/active carrier phone calls, WhatsApp, and Dialer
        if (isCarrierPhoneCallActive()) {
            previousWasAllowedDuringLock = true
            overlayLockManager.hide()
            return
        }

        val allowedNow = WhitelistHelper.isPackageAllowedDuringLock(
            this,
            currentPkg,
            previousAllowedApp = previousWasAllowedDuringLock
        )

        if (allowedNow) {
            previousWasAllowedDuringLock = true
            overlayLockManager.hide()
        } else if (WhitelistHelper.isInAllowedTransition() && currentPkg == WhitelistHelper.pendingAllowedPackage) {
            previousWasAllowedDuringLock = true
            overlayLockManager.hide()
        } else {
            WhitelistHelper.clearAllowedTransition()
            previousWasAllowedDuringLock = false
            if (MainActivity.isVisible && WhitelistHelper.isParentBypassActive()) {
                overlayLockManager.hide()
            } else {
                overlayLockManager.showTasksLock()
            }
        }
    }

    private fun pollForegroundPackage() {
        // 1. Live window check via AccessibilityService if enabled
        val liveAccPkg = AppLockAccessibilityService.getActiveNonTransientPackage(this)
        if (!liveAccPkg.isNullOrBlank() && liveAccPkg != packageName) {
            WhitelistHelper.realtimeForegroundPackage = liveAccPkg
            WhitelistHelper.realtimePackageTimestamp = System.currentTimeMillis()
        }

        // 2. UsageStatsManager continuous event stream
        try {
            val usm = getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
            val now = System.currentTimeMillis()
            val queryStart = if (lastUsageQueryTime == 0L) {
                now - 7_200_000L // 2 hours on cold start
            } else {
                (lastUsageQueryTime - 3_000L).coerceAtLeast(now - 300_000L)
            }
            lastUsageQueryTime = now

            val events = usm.queryEvents(queryStart, now + 500L)
            val event = UsageEvents.Event()
            var newestPkg: String? = null
            var newestTime = WhitelistHelper.realtimePackageTimestamp

            while (events.hasNextEvent()) {
                events.getNextEvent(event)
                val isForegroundEvent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    event.eventType == UsageEvents.Event.ACTIVITY_RESUMED
                } else {
                    @Suppress("DEPRECATION")
                    event.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND
                }
                if (isForegroundEvent && event.timeStamp >= newestTime) {
                    val pkg = event.packageName
                    if (!WhitelistHelper.isTransientSystemPackage(this, pkg) &&
                        !(pkg == packageName && overlayLockManager.isShowing)
                    ) {
                        newestTime = event.timeStamp
                        newestPkg = pkg
                    }
                }
            }

            if (newestPkg != null) {
                WhitelistHelper.realtimeForegroundPackage = newestPkg
                WhitelistHelper.realtimePackageTimestamp = newestTime
            }
        } catch (_: Exception) {
        }
    }

    private fun isCarrierPhoneCallActive(): Boolean {
        return try {
            val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val mode = am.mode
            mode == AudioManager.MODE_RINGTONE || mode == AudioManager.MODE_IN_CALL
        } catch (_: Exception) {
            false
        }
    }

    private fun scheduleWatchdogAlarm(delayMs: Long) {
        try {
            val am = getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val intent = Intent(this, BootReceiver::class.java).apply {
                action = BootReceiver.ACTION_WATCHDOG_RESTART
            }
            val pi = PendingIntent.getBroadcast(
                this,
                777,
                intent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            val triggerAt = SystemClock.elapsedRealtime() + delayMs
            am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt, pi)
        } catch (_: Exception) {
        }
    }

    private fun updateNotification(force: Boolean) {
        val now = System.currentTimeMillis()
        if (!force && now - lastNotificationUpdate < 5_000L) return
        lastNotificationUpdate = now
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIFICATION_ID, buildNotification())
    }

    private fun buildNotification(): Notification {
        val statusText = when {
            !prefs.isControlEnabled && prefs.isSettingsProtected -> "Защита настроек активна"
            !prefs.isControlEnabled -> "Контроль приостановлен"
            prefs.isLockedNow() -> "Телефон заблокирован — решите задания"
            else -> {
                val mins = (prefs.getRemainingUnlockMillis() / 60_000L) + 1
                "Разблокировано: осталось ~$mins мин"
            }
        }

        val openIntent = Intent(this, MainActivity::class.java)
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("StudyLock — Контроль времени")
            .setContentText(statusText)
            .setSmallIcon(R.drawable.ic_app_icon)
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .setSilent(true)
            .build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "StudyLock Фоновый контроль",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Отслеживает время работы телефона и защищает от удаления"
            }
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(channel)
        }
    }

    companion object {
        private const val CHANNEL_ID = "studylock_monitor_channel"
        private const val NOTIFICATION_ID = 1001
        private const val CHECK_INTERVAL_MS = 300L
        const val ACTION_FORCE_LOCK_NOW = "com.studylock.parental.ACTION_FORCE_LOCK_NOW"

        @Volatile
        var activeInstance: MonitorService? = null

        fun start(context: Context) {
            try {
                val intent = Intent(context, MonitorService::class.java)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            } catch (_: Exception) {
            }
        }

        fun forceLockNow(context: Context) {
            ParentSettingsActivity.clearActiveAndLaunching()
            MainActivity.isVisible = false
            WhitelistHelper.resetForImmediateLock()
            PrefsManager(context).lockNow()

            val svc = activeInstance
            if (svc != null) {
                svc.executeForceLockNow()
            }
            try {
                val intent = Intent(context, MonitorService::class.java).apply {
                    action = ACTION_FORCE_LOCK_NOW
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            } catch (_: Exception) {
            }
        }

        fun isOverlayCurrentlyShowing(): Boolean {
            return activeInstance?.overlayLockManager?.isShowing == true
        }

        fun onRealtimePackageChanged(context: Context) {
            val svc = activeInstance
            if (svc != null) {
                svc.triggerImmediateCheck()
            } else {
                start(context)
            }
        }
    }
}
