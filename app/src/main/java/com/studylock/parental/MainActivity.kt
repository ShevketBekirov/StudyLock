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
import android.view.accessibility.AccessibilityManager
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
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
        if (prefs.isControlEnabled) {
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

    private fun setupButtons() {
        binding.btnPermOverlay.setOnClickListener {
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:$packageName")
            )
            startActivity(intent)
        }

        binding.btnPermUsage.setOnClickListener {
            startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
        }

        binding.btnPermBattery.setOnClickListener {
            val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                data = Uri.parse("package:$packageName")
            }
            try {
                startActivity(intent)
            } catch (_: Exception) {
                startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            }
        }

        binding.btnPermAdmin.setOnClickListener {
            val compName = ComponentName(this, AdminReceiver::class.java)
            val intent = Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).apply {
                putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, compName)
                putExtra(
                    DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                    "Защищает приложение от удаления ребёнком без ведома родителя."
                )
            }
            startActivity(intent)
        }

        binding.btnPermAccessibility.setOnClickListener {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }

        binding.btnPermNotifications.setOnClickListener {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }

        binding.btnPermInstallUpdates.setOnClickListener {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val intent = Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:$packageName")
                )
                startActivity(intent)
            }
        }

        binding.btnCheckUpdates.setOnClickListener {
            UpdateChecker.checkForUpdates(this, silentIfUpToDate = false)
        }

        binding.btnStartLock.setOnClickListener {
            if (!hasOverlayPermission() || !hasUsageStatsPermission()) {
                Toast.makeText(
                    this,
                    "Сначала выдайте обязательные разрешения: Поверх окон и Статистика использования",
                    Toast.LENGTH_LONG
                ).show()
                return@setOnClickListener
            }
            prefs.lockNow()
            MonitorService.start(this)
            startActivity(Intent(this, LockActivity::class.java))
        }

        binding.btnParentSettings.setOnClickListener {
            PinDialogHelper.showPinPrompt(this) {
                startActivity(Intent(this, ParentSettingsActivity::class.java))
            }
        }
    }

    private fun refreshStatus() {
        val statusText = when {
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
            "Возраст: ${prefs.childAge} лет • Разблокировка: ${prefs.unlockDurationMinutes} мин • Допуск ошибок: ${prefs.maxErrorPercent}%"

        binding.btnPermOverlay.text =
            if (hasOverlayPermission()) "✅ Поверх всех окон (готово)" else "⚠️ Разрешить поверх всех окон"
        binding.btnPermUsage.text =
            if (hasUsageStatsPermission()) "✅ Статистика использования (готово)" else "⚠️ Разрешить статистику использования"
        binding.btnPermBattery.text =
            if (isIgnoringBatteryOptimizations()) "✅ Без ограничений батареи (готово)" else "⚠️ Отключить оптимизацию батареи"
        binding.btnPermAdmin.text =
            if (isDeviceAdminActive()) "✅ Защита от удаления (готово)" else "⚠️ Включить защиту от удаления"
        binding.btnPermAccessibility.text =
            if (isAccessibilityEnabled()) "✅ Спец. возможности (мгновенная блокировка)" else "ℹ️ Спец. возможности (рекомендуется)"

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
