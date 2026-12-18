package com.studylock.parental

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat

class MonitorService : Service() {

    private lateinit var prefs: PrefsManager
    private val handler = Handler(Looper.getMainLooper())
    private var lastNotificationUpdate = 0L
    private var lastForegroundPackage: String? = null

    private val checkRunnable = object : Runnable {
        override fun run() {
            checkAndEnforce()
            handler.postDelayed(this, CHECK_INTERVAL_MS)
        }
    }

    override fun onCreate() {
        super.onCreate()
        prefs = PrefsManager(this)
        createNotificationChannel()
        startForeground(NOTIFICATION_ID, buildNotification())
        handler.post(checkRunnable)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        updateNotification(force = true)
        return START_STICKY
    }

    override fun onDestroy() {
        handler.removeCallbacks(checkRunnable)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun checkAndEnforce() {
        updateNotification(force = false)
        UpdateChecker.checkInBackground(this)

        if (!prefs.isControlEnabled) {
            return
        }

        if (ParentSettingsActivity.isVisible || MainActivity.isVisible || WhitelistHelper.isParentBypassActive()) {
            return
        }

        val currentPkg = getForegroundPackage() ?: WhitelistHelper.lastAccessibilityPackage ?: lastForegroundPackage
        if (currentPkg != null) {
            lastForegroundPackage = currentPkg
        }

        // Even during 1-hour unlock, block Settings and PackageInstaller (uninstall) unless parent bypassed
        if (!prefs.isLockedNow()) {
            if (!WhitelistHelper.isParentBypassActive() &&
                WhitelistHelper.isProtectedAdminPackage(currentPkg)
            ) {
                launchLockScreen(pinOnlyBlock = true)
            }
            return
        }

        // Give WhatsApp / Dialer a grace period to open without being kicked back
        if (WhitelistHelper.isInAllowedTransition()) {
            return
        }

        if (!LockActivity.isVisible) {
            val accPkg = WhitelistHelper.lastAccessibilityPackage
            if (WhitelistHelper.isPackageAllowed(this, accPkg)) {
                return
            }
            if (currentPkg != null && !WhitelistHelper.isPackageAllowed(this, currentPkg)) {
                launchLockScreen(pinOnlyBlock = false)
            }
        }
    }

    private fun getForegroundPackage(): String? {
        return try {
            val usm = getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
            val now = System.currentTimeMillis()
            val events = usm.queryEvents(now - 600_000L, now)
            val event = UsageEvents.Event()
            var recentPkg: String? = null
            var recentTime = 0L
            while (events.hasNextEvent()) {
                events.getNextEvent(event)
                val isForegroundEvent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    event.eventType == UsageEvents.Event.ACTIVITY_RESUMED
                } else {
                    @Suppress("DEPRECATION")
                    event.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND
                }
                if (isForegroundEvent && event.timeStamp >= recentTime) {
                    recentTime = event.timeStamp
                    recentPkg = event.packageName
                }
            }
            recentPkg
        } catch (_: Exception) {
            null
        }
    }

    private fun launchLockScreen(pinOnlyBlock: Boolean = false) {
        val intent = Intent(this, LockActivity::class.java).apply {
            putExtra(LockActivity.EXTRA_PIN_ONLY_BLOCK, pinOnlyBlock)
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or
                    Intent.FLAG_ACTIVITY_NO_ANIMATION
            )
        }
        startActivity(intent)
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
                description = "Отслеживает время работы телефона и показывает блокировку"
            }
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(channel)
        }
    }

    companion object {
        private const val CHANNEL_ID = "studylock_monitor_channel"
        private const val NOTIFICATION_ID = 1001
        private const val CHECK_INTERVAL_MS = 400L

        fun start(context: Context) {
            val intent = Intent(context, MonitorService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }
    }
}
