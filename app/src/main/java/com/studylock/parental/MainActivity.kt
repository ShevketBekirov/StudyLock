package com.studylock.parental

import android.Manifest
import android.accessibilityservice.AccessibilityServiceInfo
import android.app.AppOpsManager
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.Process
import android.provider.Settings
import android.view.View
import android.view.accessibility.AccessibilityManager
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.studylock.parental.databinding.ActivityMainBinding

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var prefs: PrefsManager
    private val handler = Handler(Looper.getMainLooper())

    private val notificationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) {
            refreshStatus()
        }

    private val ticker = object : Runnable {
        override fun run() {
            refreshStatus()
            handler.postDelayed(this, 1000L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        prefs = PrefsManager(this)
        setupButtons()
    }

    override fun onResume() {
        super.onResume()
        isVisible = true
        refreshStatus()
        handler.post(ticker)
        if (prefs.shouldProtectSettingsAndUninstall()) {
            MonitorService.start(this)
        }
        UpdateChecker.checkForUpdates(this, silentIfUpToDate = true)
    }

    override fun onPause() {
        isVisible = false
        handler.removeCallbacks(ticker)
        super.onPause()
    }

    companion object {
        @Volatile
        var isVisible: Boolean = false
    }

    private fun runProtectedPermissionAction(action: () -> Unit) {
        if (!prefs.shouldProtectSettingsAndUninstall() || WhitelistHelper.isParentBypassActive()) {
            WhitelistHelper.grantParentBypass(120_000L)
            action()
        } else {
            PinDialogHelper.showPinPrompt(this, "Введите ПИН-код для изменения разрешений") {
                WhitelistHelper.grantParentBypass(120_000L)
                action()
            }
        }
    }

    private fun setupButtons() {
        if (isXiaomiOrPoco()) {
            binding.btnPermMiui.visibility = View.VISIBLE
            binding.btnPermMiui.setOnClickListener {
                runProtectedPermissionAction {
                    openXiaomiPermissions()
                }
            }
        }

        binding.btnPermOverlay.setOnClickListener {
            runProtectedPermissionAction {
                val intent = Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:$packageName")
                )
                startActivity(intent)
            }
        }

        binding.btnPermUsage.setOnClickListener {
            runProtectedPermissionAction {
                startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
            }
        }

        binding.btnPermBattery.setOnClickListener {
            runProtectedPermissionAction {
                val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                    data = Uri.parse("package:$packageName")
                }
                try {
                    startActivity(intent)
                } catch (_: Exception) {
                    startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                }
            }
        }

        binding.btnPermAdmin.setOnClickListener {
            runProtectedPermissionAction {
                requestDeviceAdmin()
            }
        }

        binding.btnPermAccessibility.setOnClickListener {
            runProtectedPermissionAction {
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            }
        }

        binding.btnPermNotifications.setOnClickListener {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }

        binding.btnPermInstallUpdates.setOnClickListener {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                runProtectedPermissionAction {
                    val intent = Intent(
                        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:$packageName")
                    )
                    startActivity(intent)
                }
            }
        }

        binding.btnCheckUpdates.setOnClickListener {
            UpdateChecker.checkForUpdates(this, silentIfUpToDate = false)
        }

        binding.btnStartLock.setOnClickListener {
            if (!hasOverlayPermission()) {
                Toast.makeText(this, "Сначала включите «Поверх всех окон»", Toast.LENGTH_LONG).show()
                binding.btnPermOverlay.performClick()
                return@setOnClickListener
            }
            if (!hasUsageStatsPermission()) {
                Toast.makeText(this, "Сначала включите «Статистику использования»", Toast.LENGTH_LONG).show()
                binding.btnPermUsage.performClick()
                return@setOnClickListener
            }
            if (!isDeviceAdminActive()) {
                MaterialAlertDialogBuilder(this)
                    .setTitle("Включите защиту от удаления")
                    .setMessage("Чтобы ребёнок не смог удалить приложение с главного экрана или через Настройки, необходимо активировать «Защиту от удаления» (Администратор устройства).")
                    .setPositiveButton("Включить защиту") { _, _ ->
                        WhitelistHelper.grantParentBypass(120_000L)
                        requestDeviceAdmin()
                    }
                    .setNegativeButton("Отмена", null)
                    .show()
                return@setOnClickListener
            }

            MonitorService.forceLockNow(this)
            val homeIntent = Intent(Intent.ACTION_MAIN).apply {
                addCategory(Intent.CATEGORY_HOME)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }
            startActivity(homeIntent)
            finish()
        }

        binding.btnParentSettings.setOnClickListener {
            PinDialogHelper.showPinPrompt(this) {
                ParentSettingsActivity.markLaunching()
                startActivity(Intent(this, ParentSettingsActivity::class.java))
            }
        }
    }

    private fun requestDeviceAdmin() {
        val compName = ComponentName(this, AdminReceiver::class.java)
        val intent = Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).apply {
            putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, compName)
            putExtra(
                DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                "Защищает StudyLock от удаления без ввода ПИН-кода родителя."
            )
        }
        startActivity(intent)
    }

    private fun openXiaomiPermissions() {
        try {
            val intent = Intent("miui.intent.action.APP_PERM_EDITOR").apply {
                setClassName(
                    "com.miui.securitycenter",
                    "com.miui.permcenter.permissions.PermissionsEditorActivity"
                )
                putExtra("extra_pkgname", packageName)
            }
            startActivity(intent)
            Toast.makeText(
                this,
                "Включите «Всплывающие окна в фоновом режиме» и «Показывать на экране блокировки»",
                Toast.LENGTH_LONG
            ).show()
        } catch (_: Exception) {
            val fallback = Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:$packageName")
            )
            startActivity(fallback)
        }
    }

    private fun isXiaomiOrPoco(): Boolean {
        val m = "${Build.MANUFACTURER} ${Build.BRAND}".lowercase()
        return m.contains("xiaomi") || m.contains("poco") || m.contains("redmi")
    }

    private fun refreshStatus() {
        val statusText = when {
            !prefs.isControlEnabled && prefs.isSettingsProtected ->
                "Статус: Таймер на паузе • Настройки и удаление защищены ПИН"
            !prefs.isControlEnabled -> "Статус: Контроль не запущен"
            prefs.isLockedNow() -> "Статус: ЗАБЛОКИРОВАН (ожидает решения заданий)"
            else -> {
                val remSec = prefs.getRemainingUnlockMillis() / 1000L
                val min = remSec / 60
                val sec = remSec % 60
                String.format("Статус: Разблокирован • Осталось %02d:%02d", min, sec)
            }
        }
        binding.tvStatus.text = statusText
        binding.tvConfigSummary.text =
            "Возраст: ${prefs.childAge} лет (${TaskGenerator.swedishGradeLabel(prefs.childAge)}) • Разблокировка: ${prefs.unlockDurationMinutes} мин • Ошибки: до ${prefs.maxErrorPercent}%"

        binding.btnPermOverlay.text =
            if (hasOverlayPermission()) "✅ 1. Поверх всех окон (готово)" else "⚠️ 1. Разрешить поверх всех окон (обяз.)"
        binding.btnPermUsage.text =
            if (hasUsageStatsPermission()) "✅ 2. Статистика использования (готово)" else "⚠️ 2. Статистика использования (обяз.)"
        binding.btnPermAdmin.text =
            if (isDeviceAdminActive()) "✅ 3. Защита от удаления (готово)" else "⚠️ 3. Включить защиту от удаления (обяз.)"
        binding.btnPermBattery.text =
            if (isIgnoringBatteryOptimizations()) "✅ Без ограничений батареи (готово)" else "⚠️ Отключить оптимизацию батареи"
        binding.btnPermAccessibility.text =
            if (isAccessibilityEnabled()) "✅ Спец. возможности (мгновенная защита)" else "ℹ️ Спец. возможности (рекомендуется)"

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            binding.btnPermNotifications.text =
                if (granted) "✅ Уведомления (готово)" else "⚠️ Разрешить уведомления"
        } else {
            binding.btnPermNotifications.text = "✅ Уведомления (готово)"
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val canInstall = packageManager.canRequestPackageInstalls()
            binding.btnPermInstallUpdates.text =
                if (canInstall) "✅ Автообновление с GitHub (готово)" else "⚠️ Разрешить автообновление с GitHub"
        } else {
            binding.btnPermInstallUpdates.text = "✅ Автообновление с GitHub (готово)"
        }
        binding.btnCheckUpdates.text = "Проверить обновления (v${BuildConfig.VERSION_NAME})"
    }

    private fun hasOverlayPermission(): Boolean = Settings.canDrawOverlays(this)

    private fun hasUsageStatsPermission(): Boolean {
        val appOps = getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            appOps.unsafeCheckOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                packageName
            )
        } else {
            @Suppress("DEPRECATION")
            appOps.checkOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                packageName
            )
        }
        return mode == AppOpsManager.MODE_ALLOWED
    }

    private fun isIgnoringBatteryOptimizations(): Boolean {
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        return pm.isIgnoringBatteryOptimizations(packageName)
    }

    private fun isDeviceAdminActive(): Boolean {
        val dpm = getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
        return dpm.isAdminActive(ComponentName(this, AdminReceiver::class.java))
    }

    private fun isAccessibilityEnabled(): Boolean {
        val am = getSystemService(Context.ACCESSIBILITY_SERVICE) as AccessibilityManager
        val enabled = am.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_GENERIC)
        return enabled.any { it.resolveInfo.serviceInfo.packageName == packageName }
    }
}
