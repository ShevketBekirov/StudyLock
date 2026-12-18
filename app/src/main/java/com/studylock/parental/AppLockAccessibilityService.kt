package com.studylock.parental

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.view.accessibility.AccessibilityEvent

class AppLockAccessibilityService : AccessibilityService() {

    private lateinit var prefs: PrefsManager

    override fun onCreate() {
        super.onCreate()
        prefs = PrefsManager(this)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        if (!prefs.isControlEnabled) return
        if (ParentSettingsActivity.isVisible || MainActivity.isVisible || WhitelistHelper.isParentBypassActive()) return

        val pkg = event.packageName?.toString() ?: return
        WhitelistHelper.lastAccessibilityPackage = pkg

        // Even during 1-hour unlock, block Settings and PackageInstaller (uninstall) unless parent bypassed
        if (!prefs.isLockedNow()) {
            if (!WhitelistHelper.isParentBypassActive() &&
                WhitelistHelper.isProtectedAdminPackage(pkg)
            ) {
                launchLock(pinOnlyBlock = true)
            }
            return
        }

        if (WhitelistHelper.isInAllowedTransition()) return
        if (WhitelistHelper.isPackageAllowed(this, pkg)) return

        if (!LockActivity.isVisible) {
            launchLock(pinOnlyBlock = false)
        }
    }

    private fun launchLock(pinOnlyBlock: Boolean = false) {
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

    override fun onInterrupt() {
    }
}
