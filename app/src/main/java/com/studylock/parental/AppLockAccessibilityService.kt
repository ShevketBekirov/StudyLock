package com.studylock.parental

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent

class AppLockAccessibilityService : AccessibilityService() {

    private lateinit var prefs: PrefsManager

    override fun onCreate() {
        super.onCreate()
        prefs = PrefsManager(this)
        instance = this
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        if (prefs.shouldProtectSettingsAndUninstall()) {
            MonitorService.start(this)
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        instance = this
        if (event == null) return
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return

        val pkg = event.packageName?.toString() ?: return
        WhitelistHelper.onForegroundPackageDetected(this, pkg)

        if (prefs.shouldProtectSettingsAndUninstall()) {
            MonitorService.onRealtimePackageChanged(this)
        }
    }

    override fun onInterrupt() {
    }

    override fun onDestroy() {
        if (instance === this) {
            instance = null
        }
        super.onDestroy()
    }

    companion object {
        @Volatile
        var instance: AppLockAccessibilityService? = null

        fun performHome(): Boolean {
            val svc = instance ?: return false
            return try {
                svc.performGlobalAction(GLOBAL_ACTION_HOME)
            } catch (_: Exception) {
                false
            }
        }
    }
}
