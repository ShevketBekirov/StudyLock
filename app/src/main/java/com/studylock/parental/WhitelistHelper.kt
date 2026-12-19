package com.studylock.parental

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Telephony
import android.telecom.TelecomManager
import android.view.inputmethod.InputMethodManager

object WhitelistHelper {

    @Volatile
    var allowedTransitionUntil: Long = 0L

    @Volatile
    var parentBypassUntil: Long = 0L

    @Volatile
    var selfUpdateBypassUntil: Long = 0L

    @Volatile
    var selfUpdateLaunchUntil: Long = 0L

    @Volatile
    var forceLockGraceUntil: Long = 0L

    @Volatile
    var realtimeForegroundPackage: String? = null

    @Volatile
    var realtimePackageTimestamp: Long = 0L

    @Volatile
    var pendingAllowedPackage: String? = null

    fun markAllowedAppLaunched(pkg: String? = null, durationMs: Long = 3_500L) {
        val now = System.currentTimeMillis()
        forceLockGraceUntil = 0L
        pendingAllowedPackage = pkg
        allowedTransitionUntil = now + durationMs
        if (!pkg.isNullOrBlank()) {
            realtimeForegroundPackage = pkg
            realtimePackageTimestamp = now
        }
    }

    fun isInAllowedTransition(): Boolean {
        return System.currentTimeMillis() < allowedTransitionUntil
    }

    fun clearAllowedTransition() {
        allowedTransitionUntil = 0L
        pendingAllowedPackage = null
    }

    fun grantParentBypass(durationMs: Long = 120_000L) {
        forceLockGraceUntil = 0L
        clearAllowedTransition()
        parentBypassUntil = System.currentTimeMillis() + durationMs
    }

    fun clearParentBypass() {
        parentBypassUntil = 0L
    }

    fun isParentBypassActive(): Boolean {
        return System.currentTimeMillis() < parentBypassUntil
    }

    fun grantSelfUpdateBypass(durationMs: Long = 90_000L) {
        val now = System.currentTimeMillis()
        forceLockGraceUntil = 0L
        clearAllowedTransition()
        selfUpdateBypassUntil = now + durationMs
        selfUpdateLaunchUntil = now + 8_000L
    }

    fun isSelfUpdateBypassActive(): Boolean {
        return System.currentTimeMillis() < selfUpdateBypassUntil
    }

    fun isSelfUpdateLaunching(): Boolean {
        return System.currentTimeMillis() < selfUpdateLaunchUntil
    }

    fun isForceLockGraceActive(): Boolean {
        return System.currentTimeMillis() < forceLockGraceUntil
    }

    fun resetForImmediateLock() {
        val now = System.currentTimeMillis()
        allowedTransitionUntil = 0L
        pendingAllowedPackage = null
        parentBypassUntil = 0L
        selfUpdateBypassUntil = 0L
        selfUpdateLaunchUntil = 0L
        forceLockGraceUntil = now + 2_500L
        realtimeForegroundPackage = "com.studylock.parental"
        realtimePackageTimestamp = now
    }

    fun onForegroundPackageDetected(context: Context, pkg: String?) {
        if (pkg.isNullOrBlank()) return
        if (isTransientSystemPackage(context, pkg)) return
        if (pkg == context.packageName && MonitorService.isOverlayCurrentlyShowing()) return
        realtimeForegroundPackage = pkg
        realtimePackageTimestamp = System.currentTimeMillis()
        if (isInAllowedTransition() && !isPackageAllowedDuringLock(context, pkg, previousAllowedApp = true)) {
            clearAllowedTransition()
        }
    }

    // Transient system overlays / keyboards that must NOT overwrite which app is currently open
    private val staticTransientPackages = setOf(
        "android.systemui",
        "com.android.systemui",
        "com.miui.systemui",
        "com.google.android.inputmethod.latin",
        "com.miui.inputmethod",
        "com.sohu.inputmethod.sogou.xiaomi",
        "com.iflytek.inputmethod.miui",
        "com.baidu.input_mi",
        "com.samsung.android.honeyboard",
        "com.touchtype.swiftkey",
        "android"
    )

    // Always allowed without tasks: Home Launcher, WhatsApp, Calls/Dialer, SMS/Messages
    private val staticAllowedDuringLockPackages = setOf(
        // WhatsApp
        "com.whatsapp",
        "com.whatsapp.w4b",
        // Calls / Dialer / InCallUI / Contacts
        "com.android.dialer",
        "com.google.android.dialer",
        "com.samsung.android.dialer",
        "com.samsung.android.incallui",
        "com.android.incallui",
        "com.android.server.telecom",
        "com.android.phone",
        "com.miui.dialer",
        "com.miui.contacts",
        "com.google.android.contacts",
        "com.android.contacts",
        "com.oneplus.dialer",
        "com.coloros.dialer",
        "com.oppo.dialer",
        "com.vivo.dialer",
        "com.huawei.contacts",
        "com.android.emergency",
        // SMS / Messages
        "com.google.android.apps.messaging",
        "com.android.mms",
        "com.miui.mms",
        "com.samsung.android.messaging",
        "com.oneplus.mms",
        "com.sonyericsson.conversations",
        // Common Home Launchers (so user stays on Home screen and tasks trigger when opening other apps)
        "com.miui.home",
        "com.mi.android.globallauncher",
        "com.android.launcher",
        "com.android.launcher3",
        "com.google.android.apps.nexuslauncher",
        "com.sec.android.app.launcher",
        "com.oppo.launcher",
        "com.huawei.android.launcher"
    )

    private val permissionDialogPackages = setOf(
        "com.lbe.security.miui",
        "com.google.android.permissioncontroller",
        "com.android.permissioncontroller"
    )

    private val packageInstallerPackages = setOf(
        "com.android.packageinstaller",
        "com.google.android.packageinstaller",
        "com.miui.packageinstaller",
        "com.miui.global.packageinstaller"
    )

    // Protected system apps & App Stores blocked with Parent PIN BOTH during lock AND during 1-hour unlock
    val protectedAdminPackages = setOf(
        // Settings & MIUI Security
        "com.android.settings",
        "com.miui.securitycenter",
        "com.miui.securityadd",
        "com.miui.cleanmaster",
        // Package Installers (installing APKs & uninstalling apps)
        "com.android.packageinstaller",
        "com.google.android.packageinstaller",
        "com.miui.packageinstaller",
        "com.miui.global.packageinstaller",
        // App Stores (installing new apps requires Parent PIN)
        "com.android.vending",
        "com.xiaomi.mipicks",
        "com.xiaomi.market",
        "com.sec.android.app.samsungapps",
        "com.huawei.appmarket",
        "ru.vk.store"
    )

    fun isTransientSystemPackage(context: Context, packageName: String?): Boolean {
        if (packageName.isNullOrBlank()) return true
        if (staticTransientPackages.contains(packageName)) return true
        try {
            val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            if (imm?.enabledInputMethodList?.any { it.packageName == packageName } == true) {
                return true
            }
        } catch (_: Exception) {
        }
        return false
    }

    fun getAllowedDuringLockPackages(context: Context): Set<String> {
        val allowed = staticAllowedDuringLockPackages.toMutableSet()

        // Default Dialer
        try {
            val telecom = context.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager
            telecom?.defaultDialerPackage?.let { allowed.add(it) }
        } catch (_: Exception) {
        }

        // Default SMS app
        try {
            Telephony.Sms.getDefaultSmsPackage(context)?.let { allowed.add(it) }
        } catch (_: Exception) {
        }

        val intents = listOf(
            Intent(Intent.ACTION_DIAL),
            Intent(Intent.ACTION_CALL),
            Intent(Intent.ACTION_VIEW, Uri.parse("tel:123")),
            Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:123")),
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        )
        for (intent in intents) {
            try {
                val resolved = context.packageManager.queryIntentActivities(
                    intent,
                    PackageManager.MATCH_ALL
                )
                for (info in resolved) {
                    info.activityInfo?.packageName?.let { pkg ->
                        if (!protectedAdminPackages.contains(pkg)) {
                            allowed.add(pkg)
                        }
                    }
                }
            } catch (_: Exception) {
            }
        }
        return allowed
    }

    fun isPackageAllowedDuringLock(
        context: Context,
        packageName: String?,
        previousAllowedApp: Boolean = false
    ): Boolean {
        if (packageName.isNullOrBlank()) return false
        if (protectedAdminPackages.contains(packageName)) return false
        if (permissionDialogPackages.contains(packageName) && previousAllowedApp) return true
        return getAllowedDuringLockPackages(context).contains(packageName)
    }

    fun isPackageInstaller(packageName: String?): Boolean {
        if (packageName.isNullOrBlank()) return false
        return packageInstallerPackages.contains(packageName)
    }

    fun isProtectedAdminPackage(packageName: String?): Boolean {
        if (packageName.isNullOrBlank()) return false
        if (isPackageInstaller(packageName) && isSelfUpdateBypassActive()) {
            return false
        }
        return protectedAdminPackages.contains(packageName)
    }

    fun findWhatsAppPackage(context: Context): String? {
        val pm = context.packageManager
        for (pkg in listOf("com.whatsapp", "com.whatsapp.w4b")) {
            try {
                pm.getPackageInfo(pkg, 0)
                return pkg
            } catch (_: PackageManager.NameNotFoundException) {
            }
        }
        return null
    }
}
