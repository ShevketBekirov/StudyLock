package com.studylock.parental

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.telecom.TelecomManager
import android.view.inputmethod.InputMethodManager

object WhitelistHelper {

    @Volatile
    var allowedTransitionUntil: Long = 0L

    @Volatile
    var parentBypassUntil: Long = 0L

    @Volatile
    var lastAccessibilityPackage: String? = null

    fun markAllowedAppLaunched(durationMs: Long = 8_000L) {
        allowedTransitionUntil = System.currentTimeMillis() + durationMs
    }

    fun isInAllowedTransition(): Boolean {
        return System.currentTimeMillis() < allowedTransitionUntil
    }

    fun grantParentBypass(durationMs: Long = 120_000L) {
        parentBypassUntil = System.currentTimeMillis() + durationMs
    }

    fun isParentBypassActive(): Boolean {
        return System.currentTimeMillis() < parentBypassUntil
    }

    private val staticAllowedPackages = setOf(
        "com.studylock.parental",
        // WhatsApp
        "com.whatsapp",
        "com.whatsapp.w4b",
        // Phone / Dialer / InCallUI / Contacts across OEMs (including Xiaomi/Poco HyperOS)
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
        // System UI, keyboards, permission dialogs (so typing/calling/permissions inside WhatsApp/Dialer never kick out)
        "com.android.systemui",
        "com.miui.systemui",
        "com.lbe.security.miui",
        "com.google.android.permissioncontroller",
        "com.android.permissioncontroller",
        "com.google.android.inputmethod.latin",
        "com.miui.inputmethod",
        "com.sohu.inputmethod.sogou.xiaomi",
        "com.iflytek.inputmethod.miui",
        "com.baidu.input_mi",
        "com.google.android.gms"
    )

    // Protected system apps blocked even during 1-hour unlock so child cannot uninstall or disable StudyLock
    val protectedAdminPackages = setOf(
        "com.android.settings",
        "com.miui.securitycenter",
        "com.miui.securityadd",
        "com.android.packageinstaller",
        "com.google.android.packageinstaller",
        "com.miui.packageinstaller",
        "com.miui.global.packageinstaller"
    )

    fun getAllowedPackages(context: Context): Set<String> {
        val allowed = staticAllowedPackages.toMutableSet()
        try {
            val telecom = context.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager
            telecom?.defaultDialerPackage?.let { allowed.add(it) }
        } catch (_: Exception) {
        }

        try {
            val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            imm?.enabledInputMethodList?.forEach { info ->
                allowed.add(info.packageName)
            }
        } catch (_: Exception) {
        }

        val intents = listOf(
            Intent(Intent.ACTION_DIAL),
            Intent(Intent.ACTION_CALL),
            Intent(Intent.ACTION_VIEW, Uri.parse("tel:123"))
        )
        for (intent in intents) {
            try {
                val resolved = context.packageManager.queryIntentActivities(
                    intent,
                    PackageManager.MATCH_ALL
                )
                for (info in resolved) {
                    info.activityInfo?.packageName?.let { allowed.add(it) }
                }
            } catch (_: Exception) {
            }
        }
        return allowed
    }

    fun isPackageAllowed(context: Context, packageName: String?): Boolean {
        if (packageName.isNullOrBlank()) return false
        return getAllowedPackages(context).contains(packageName)
    }

    fun isProtectedAdminPackage(packageName: String?): Boolean {
        if (packageName.isNullOrBlank()) return false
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
