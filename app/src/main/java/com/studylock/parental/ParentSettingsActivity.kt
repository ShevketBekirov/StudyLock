package com.studylock.parental

import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.studylock.parental.databinding.ActivityParentSettingsBinding

class ParentSettingsActivity : AppCompatActivity() {

    private lateinit var binding: ActivityParentSettingsBinding
    private lateinit var prefs: PrefsManager
    private var selectedAge = PrefsManager.DEFAULT_AGE

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityParentSettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)

        prefs = PrefsManager(this)
        loadCurrentSettings()
        setupListeners()
    }

    override fun onResume() {
        super.onResume()
        isVisible = true
        MonitorService.activeInstance?.triggerImmediateCheck()
    }

    override fun onPause() {
        isVisible = false
        super.onPause()
        MonitorService.activeInstance?.triggerImmediateCheck()
    }

    private fun loadCurrentSettings() {
        selectedAge = prefs.childAge
        updateAgeText()

        binding.etUnlockMinutes.setText(prefs.unlockDurationMinutes.toString())
        binding.etMaxErrorPercent.setText(prefs.maxErrorPercent.toString())

        if (prefs.tasksPerSession >= 10) {
            binding.rbTasks10.isChecked = true
        } else {
            binding.rbTasks5.isChecked = true
        }

        binding.cbSwedish.isChecked = prefs.enableSwedish
        binding.cbAddition.isChecked = prefs.enableAddition
        binding.cbMultiplication.isChecked = prefs.enableMultiplication
        binding.cbEquations.isChecked = prefs.enableEquations

        binding.switchControlEnabled.isChecked = prefs.isControlEnabled
    }

    private fun updateAgeText() {
        binding.tvAgeValue.text = "$selectedAge лет (${TaskGenerator.swedishGradeLabel(selectedAge)})"
    }

    private fun setupListeners() {
        binding.btnAgeMinus.setOnClickListener {
            if (selectedAge > 6) {
                selectedAge--
                updateAgeText()
            }
        }

        binding.btnAgePlus.setOnClickListener {
            if (selectedAge < 18) {
                selectedAge++
                updateAgeText()
            }
        }

        binding.btnSaveSettings.setOnClickListener {
            saveSettings()
        }

        binding.btnUnlockNow.setOnClickListener {
            val mins = binding.etUnlockMinutes.text.toString().toIntOrNull() ?: prefs.unlockDurationMinutes
            WhitelistHelper.clearParentBypass()
            prefs.grantUnlockTime(mins)
            MonitorService.start(this)
            Toast.makeText(
                this,
                "Телефон разблокирован на $mins мин (Настройки и удаление защищены ПИН)",
                Toast.LENGTH_SHORT
            ).show()
            exitToHomeScreen()
        }

        binding.btnLockNow.setOnClickListener {
            WhitelistHelper.clearParentBypass()
            prefs.lockNow()
            MonitorService.start(this)
            Toast.makeText(this, "Телефон заблокирован", Toast.LENGTH_SHORT).show()
            exitToHomeScreen()
        }

        binding.btnOpenSystemSettings.setOnClickListener {
            WhitelistHelper.grantParentBypass(120_000L)
            Toast.makeText(this, "Доступ к Настройкам открыт на 2 минуты", Toast.LENGTH_SHORT).show()
            startActivity(Intent(Settings.ACTION_SETTINGS))
        }

        binding.btnCheckUpdates.setOnClickListener {
            UpdateChecker.checkForUpdates(this, silentIfUpToDate = false)
        }

        binding.btnExitToHome.setOnClickListener {
            WhitelistHelper.clearParentBypass()
            prefs.isControlEnabled = false
            prefs.isSettingsProtected = true
            MonitorService.start(this)
            Toast.makeText(
                this,
                "Задания на паузе. Защита от удаления и Настроек остаётся активной!",
                Toast.LENGTH_LONG
            ).show()
            exitToHomeScreen()
        }

        binding.btnUninstallApp.setOnClickListener {
            MaterialAlertDialogBuilder(this)
                .setTitle("Удаление StudyLock")
                .setMessage("Снять защиту администратора устройства и удалить приложение StudyLock с телефона?")
                .setPositiveButton("Снять защиту и удалить") { _, _ ->
                    removeProtectionAndUninstall()
                }
                .setNegativeButton("Отмена", null)
                .show()
        }

        binding.btnBack.setOnClickListener {
            WhitelistHelper.clearParentBypass()
            finish()
        }
    }

    private fun removeProtectionAndUninstall() {
        prefs.isControlEnabled = false
        prefs.isSettingsProtected = false
        WhitelistHelper.grantParentBypass(120_000L)
        try {
            val dpm = getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
            val comp = ComponentName(this, AdminReceiver::class.java)
            if (dpm.isAdminActive(comp)) {
                dpm.removeActiveAdmin(comp)
            }
        } catch (_: Exception) {
        }
        stopService(Intent(this, MonitorService::class.java))
        val uninstallIntent = Intent(Intent.ACTION_DELETE).apply {
            data = Uri.parse("package:$packageName")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        startActivity(uninstallIntent)
        finishAffinity()
    }

    private fun exitToHomeScreen() {
        isVisible = false
        val homeIntent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_HOME)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        startActivity(homeIntent)
        finishAffinity()
    }

    companion object {
        @Volatile
        var isVisible: Boolean = false
    }

    private fun saveSettings() {
        val unlockMins = binding.etUnlockMinutes.text.toString().toIntOrNull()
        if (unlockMins == null || unlockMins < 1 || unlockMins > 360) {
            Toast.makeText(this, "Укажите время разблокировки от 1 до 360 мин", Toast.LENGTH_SHORT).show()
            return
        }

        val errPct = binding.etMaxErrorPercent.text.toString().toIntOrNull()
        if (errPct == null || errPct < 0 || errPct > 50) {
            Toast.makeText(this, "Допустимые ошибки: от 0 до 50%", Toast.LENGTH_SHORT).show()
            return
        }

        if (!binding.cbSwedish.isChecked &&
            !binding.cbAddition.isChecked &&
            !binding.cbMultiplication.isChecked &&
            !binding.cbEquations.isChecked
        ) {
            Toast.makeText(this, "Выберите хотя бы один тип заданий", Toast.LENGTH_SHORT).show()
            return
        }

        val newPin = binding.etNewPin.text.toString().trim()
        if (newPin.isNotEmpty()) {
            if (newPin.length < 4) {
                Toast.makeText(this, "ПИН-код должен быть не короче 4 цифр", Toast.LENGTH_SHORT).show()
                return
            }
            prefs.pinCode = newPin
        }

        prefs.childAge = selectedAge
        prefs.unlockDurationMinutes = unlockMins
        prefs.maxErrorPercent = errPct
        prefs.tasksPerSession = if (binding.rbTasks10.isChecked) 10 else 5

        prefs.enableSwedish = binding.cbSwedish.isChecked
        prefs.enableAddition = binding.cbAddition.isChecked
        prefs.enableMultiplication = binding.cbMultiplication.isChecked
        prefs.enableEquations = binding.cbEquations.isChecked

        prefs.isControlEnabled = binding.switchControlEnabled.isChecked
        prefs.isSettingsProtected = true
        WhitelistHelper.clearParentBypass()
        MonitorService.start(this)

        Toast.makeText(this, "Настройки сохранены", Toast.LENGTH_SHORT).show()
        if (!prefs.isLockedNow()) {
            exitToHomeScreen()
        } else {
            finish()
        }
    }
}
