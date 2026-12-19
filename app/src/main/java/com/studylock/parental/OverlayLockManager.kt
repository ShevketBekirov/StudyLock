package com.studylock.parental

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import android.view.ContextThemeWrapper
import android.view.Display
import android.view.Gravity
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.Toast
import com.studylock.parental.databinding.ViewOverlayLockBinding

class OverlayLockManager(private val serviceContext: Context) {

    enum class OverlayMode {
        NONE,
        TASKS_LOCK,
        SETTINGS_PIN_BLOCK
    }

    private val overlayContext: Context = run {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                val dm = serviceContext.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
                val display = dm?.getDisplay(Display.DEFAULT_DISPLAY)
                if (display != null) {
                    serviceContext.createDisplayContext(display)
                        .createWindowContext(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null)
                } else {
                    serviceContext
                }
            } catch (_: Exception) {
                serviceContext
            }
        } else {
            serviceContext
        }
    }

    private val windowManager =
        overlayContext.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val prefs = PrefsManager(serviceContext)
    private val handler = Handler(Looper.getMainLooper())

    private var rootContainer: FrameLayout? = null
    private var binding: ViewOverlayLockBinding? = null
    private var isViewAddedToWindow = false

    var currentMode: OverlayMode = OverlayMode.NONE
        private set

    val isShowing: Boolean
        get() = isViewAddedToWindow && currentMode != OverlayMode.NONE

    private var tasks: List<StudyTask> = emptyList()
    private var currentIndex = 0
    private var errorCount = 0
    private var sessionAge = -1
    private var isTransitioning = false

    private var currentMathInput = ""
    private var currentPinInput = ""
    private var pinOpenedFromTasks = false

    fun forceShowNewTasksLock() {
        handler.removeCallbacksAndMessages(null)
        isTransitioning = false
        tasks = emptyList()
        currentIndex = 0
        errorCount = 0
        pinOpenedFromTasks = false
        showTasksLock()
    }

    fun showTasksLock() {
        if (!Settings.canDrawOverlays(serviceContext)) return
        ensureViewCreated()
        val b = binding ?: return

        val needNewSession = tasks.isEmpty() || currentIndex >= tasks.size || sessionAge != prefs.childAge
        if (needNewSession) {
            startNewSession()
        } else if (currentMode != OverlayMode.TASKS_LOCK) {
            pinOpenedFromTasks = false
            b.panelPinEntry.visibility = View.GONE
            b.panelErrors.visibility = View.GONE
            b.panelTasks.visibility = View.VISIBLE
            b.panelBottomBar.visibility = View.VISIBLE
            renderCurrentTask()
        }

        refreshUpdateBanner()
        currentMode = OverlayMode.TASKS_LOCK
        attachToWindowIfNeeded()
    }

    fun showSettingsPinBlock() {
        if (!Settings.canDrawOverlays(serviceContext)) return
        ensureViewCreated()
        val b = binding ?: return

        if (currentMode == OverlayMode.SETTINGS_PIN_BLOCK && isViewAddedToWindow) {
            refreshUpdateBanner()
            return
        }

        pinOpenedFromTasks = false
        currentPinInput = ""
        updatePinDisplay()

        b.tvOverlayHeader.text = "Защита установки, удаления и настроек"
        b.tvOverlayProgress.text = "Доступ только по ПИН-коду родителя"
        b.overlayProgressBar.max = 1
        b.overlayProgressBar.progress = 1

        b.panelTasks.visibility = View.GONE
        b.panelErrors.visibility = View.GONE
        b.panelPinEntry.visibility = View.VISIBLE
        b.panelBottomBar.visibility = View.GONE

        b.tvPinTitle.text = "Установка и настройки защищены"
        b.tvPinSubtitle.text =
            "Устанавливать или удалять приложения и менять настройки может только родитель. Введите ПИН-код."
        b.btnPinCancelOrHome.text = "Вернуться на главный экран"

        refreshUpdateBanner()
        currentMode = OverlayMode.SETTINGS_PIN_BLOCK
        attachToWindowIfNeeded()
    }

    fun hide() {
        val container = rootContainer
        if (container != null && isViewAddedToWindow) {
            try {
                windowManager.removeViewImmediate(container)
            } catch (_: Exception) {
                try {
                    windowManager.removeView(container)
                } catch (_: Exception) {
                }
            }
        }
        isViewAddedToWindow = false
        currentMode = OverlayMode.NONE
    }

    fun destroy() {
        handler.removeCallbacksAndMessages(null)
        hide()
        rootContainer = null
        binding = null
    }

    fun refreshUpdateBanner() {
        val b = binding ?: return
        val readyTag = UpdateChecker.downloadedTag
        val readyFile = UpdateChecker.downloadedApkFile
        if (readyTag != null && readyFile != null && readyFile.exists()) {
            b.btnUpdateBanner.visibility = View.VISIBLE
            b.btnUpdateBanner.text = "Доступно обновление $readyTag — нажмите для установки"
            b.btnUpdateBanner.setOnClickListener {
                hide()
                UpdateChecker.installDownloadedApk(serviceContext)
            }
        } else {
            b.btnUpdateBanner.visibility = View.GONE
        }
    }

    private fun ensureViewCreated() {
        if (rootContainer != null && binding != null) return

        val themedContext = ContextThemeWrapper(overlayContext, R.style.Theme_StudyLock)
        val container = object : FrameLayout(themedContext) {
            override fun dispatchKeyEvent(event: KeyEvent?): Boolean {
                if (event?.keyCode == KeyEvent.KEYCODE_BACK) {
                    if (event.action == KeyEvent.ACTION_UP) {
                        handleBackKey()
                    }
                    return true
                }
                return super.dispatchKeyEvent(event)
            }
        }

        val b = ViewOverlayLockBinding.inflate(LayoutInflater.from(themedContext), container, true)
        binding = b
        rootContainer = container

        setupMathKeypad(b)
        setupPinKeypad(b)
        setupBottomButtons(b)

        b.btnRetryTasks.setOnClickListener {
            startNewSession()
        }
    }

    private fun buildLayoutParams(): WindowManager.LayoutParams {
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val flags = WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON

        return WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            type,
            flags,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
    }

    private fun attachToWindowIfNeeded() {
        var container = rootContainer ?: return
        container.visibility = View.VISIBLE
        if (isViewAddedToWindow) {
            return
        }

        val params = buildLayoutParams()
        try {
            windowManager.addView(container, params)
            isViewAddedToWindow = true
        } catch (e: IllegalStateException) {
            // View was already added
            isViewAddedToWindow = true
        } catch (e: Exception) {
            Log.e("OverlayLockManager", "Retrying overlay attach with fresh view", e)
            rootContainer = null
            binding = null
            isViewAddedToWindow = false
            ensureViewCreated()
            container = rootContainer ?: return
            try {
                windowManager.addView(container, params)
                isViewAddedToWindow = true
            } catch (e2: Exception) {
                Log.e("OverlayLockManager", "Failed to attach overlay", e2)
            }
        }
    }

    private fun handleBackKey() {
        val b = binding ?: return
        if (currentMode == OverlayMode.SETTINGS_PIN_BLOCK) {
            sendUserToHomeScreen()
        } else if (pinOpenedFromTasks) {
            pinOpenedFromTasks = false
            b.panelPinEntry.visibility = View.GONE
            b.panelTasks.visibility = View.VISIBLE
            b.panelBottomBar.visibility = View.VISIBLE
            renderCurrentTask()
        } else {
            sendUserToHomeScreen()
        }
    }

    private fun setupMathKeypad(b: ViewOverlayLockBinding) {
        val digitButtons = listOf(
            b.btnMath0 to "0",
            b.btnMath1 to "1",
            b.btnMath2 to "2",
            b.btnMath3 to "3",
            b.btnMath4 to "4",
            b.btnMath5 to "5",
            b.btnMath6 to "6",
            b.btnMath7 to "7",
            b.btnMath8 to "8",
            b.btnMath9 to "9"
        )
        for ((btn, digit) in digitButtons) {
            btn.setOnClickListener {
                if (isTransitioning) return@setOnClickListener
                if (currentMathInput.replace("-", "").length < 7) {
                    currentMathInput += digit
                    updateMathDisplay()
                }
            }
        }

        b.btnMathMinus.setOnClickListener {
            if (isTransitioning) return@setOnClickListener
            currentMathInput = if (currentMathInput.startsWith("-")) {
                currentMathInput.removePrefix("-")
            } else {
                "-$currentMathInput"
            }
            updateMathDisplay()
        }

        b.btnMathDel.setOnClickListener {
            if (isTransitioning) return@setOnClickListener
            if (currentMathInput.isNotEmpty()) {
                currentMathInput = currentMathInput.dropLast(1)
                updateMathDisplay()
            }
        }

        b.btnMathSubmit.setOnClickListener {
            if (isTransitioning || currentIndex >= tasks.size) return@setOnClickListener
            val cleaned = currentMathInput.trim()
            if (cleaned.isEmpty() || cleaned == "-") {
                Toast.makeText(serviceContext, "Введите число", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            handleTaskAnswer(cleaned, tasks[currentIndex].correctAnswer)
        }
    }

    private fun updateMathDisplay() {
        val b = binding ?: return
        if (currentMathInput.isEmpty()) {
            b.tvMathInputDisplay.text = "Введите ответ"
            b.tvMathInputDisplay.setTextColor(Color.parseColor("#94A3B8"))
        } else {
            b.tvMathInputDisplay.text = currentMathInput
            b.tvMathInputDisplay.setTextColor(Color.parseColor("#0F172A"))
        }
    }

    private fun setupPinKeypad(b: ViewOverlayLockBinding) {
        val digitButtons = listOf(
            b.btnPin0 to "0",
            b.btnPin1 to "1",
            b.btnPin2 to "2",
            b.btnPin3 to "3",
            b.btnPin4 to "4",
            b.btnPin5 to "5",
            b.btnPin6 to "6",
            b.btnPin7 to "7",
            b.btnPin8 to "8",
            b.btnPin9 to "9"
        )
        for ((btn, digit) in digitButtons) {
            btn.setOnClickListener {
                if (currentPinInput.length < 8) {
                    currentPinInput += digit
                    updatePinDisplay()
                }
            }
        }

        b.btnPinClear.setOnClickListener {
            currentPinInput = ""
            updatePinDisplay()
        }

        b.btnPinDel.setOnClickListener {
            if (currentPinInput.isNotEmpty()) {
                currentPinInput = currentPinInput.dropLast(1)
                updatePinDisplay()
            }
        }

        b.btnPinSubmit.setOnClickListener {
            if (currentPinInput == prefs.pinCode) {
                currentPinInput = ""
                updatePinDisplay()
                if (currentMode == OverlayMode.SETTINGS_PIN_BLOCK) {
                    WhitelistHelper.grantParentBypass(120_000L)
                    hide()
                    Toast.makeText(
                        serviceContext,
                        "Доступ к Настройкам и установке открыт на 2 минуты",
                        Toast.LENGTH_SHORT
                    ).show()
                } else {
                    // From TASKS_LOCK: let parent choose instant unlock into the app OR open ParentSettingsActivity
                    pinOpenedFromTasks = false
                    showParentPinSuccessOptions(b)
                }
            } else {
                currentPinInput = ""
                updatePinDisplay()
                Toast.makeText(serviceContext, "Неверный ПИН-код", Toast.LENGTH_SHORT).show()
            }
        }

        b.btnPinCancelOrHome.setOnClickListener {
            if (currentMode == OverlayMode.SETTINGS_PIN_BLOCK) {
                sendUserToHomeScreen()
            } else {
                pinOpenedFromTasks = false
                b.panelPinEntry.visibility = View.GONE
                b.panelTasks.visibility = View.VISIBLE
                b.panelBottomBar.visibility = View.VISIBLE
                renderCurrentTask()
            }
        }
    }

    private fun showParentPinSuccessOptions(b: ViewOverlayLockBinding) {
        b.panelPinEntry.visibility = View.GONE
        b.panelTasks.visibility = View.GONE
        b.panelErrors.visibility = View.VISIBLE
        b.panelBottomBar.visibility = View.GONE

        b.tvErrorsTitle.text = "Доступ родителя подтверждён"
        b.tvErrorsTitle.setTextColor(Color.parseColor("#1565C0"))
        b.tvErrorsMessage.text =
            "Нажмите «Разблокировать на ${prefs.unlockDurationMinutes} мин», чтобы сразу открыть приложение, или перейдите в Настройки."
        b.btnRetryTasks.text = "Разблокировать на ${prefs.unlockDurationMinutes} мин"
        b.btnRetryTasks.setOnClickListener {
            tasks = emptyList()
            currentIndex = 0
            prefs.grantUnlockTime(prefs.unlockDurationMinutes)
            hide()
            Toast.makeText(
                serviceContext,
                "Разблокировано на ${prefs.unlockDurationMinutes} мин",
                Toast.LENGTH_SHORT
            ).show()
        }

        // Also allow tapping "Настройки" via tvErrorsMessage or button? Let's use btnUpdateBanner as secondary button or btnOverlayParent!
        b.panelBottomBar.visibility = View.VISIBLE
        b.btnOverlayParent.text = "Настройки"
        b.btnOverlayParent.setOnClickListener {
            resetRetryAndParentButtons(b)
            ParentSettingsActivity.markLaunching()
            hide()
            launchActivityFromOverlay(
                Intent(serviceContext, ParentSettingsActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                }
            )
        }
    }

    private fun resetRetryAndParentButtons(b: ViewOverlayLockBinding) {
        b.tvErrorsTitle.setTextColor(Color.parseColor("#C62828"))
        b.btnRetryTasks.text = "Начать новую серию"
        b.btnRetryTasks.setOnClickListener {
            startNewSession()
        }
        b.btnOverlayParent.text = "Родитель"
        b.btnOverlayParent.setOnClickListener {
            pinOpenedFromTasks = true
            currentPinInput = ""
            updatePinDisplay()
            b.panelTasks.visibility = View.GONE
            b.panelErrors.visibility = View.GONE
            b.panelPinEntry.visibility = View.VISIBLE
            b.tvPinTitle.text = "Вход для родителя"
            b.tvPinSubtitle.text = "Введите ПИН-код для разблокировки или настроек"
            b.btnPinCancelOrHome.text = "Отмена"
        }
    }

    private fun updatePinDisplay() {
        val b = binding ?: return
        b.tvPinDisplay.text = "•".repeat(currentPinInput.length)
    }

    private fun setupBottomButtons(b: ViewOverlayLockBinding) {
        b.btnOverlayHome.setOnClickListener {
            sendUserToHomeScreen()
        }

        b.btnOverlayCall.setOnClickListener {
            val dialIntent = Intent(Intent.ACTION_DIAL).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val resolvedPkg = dialIntent.resolveActivity(serviceContext.packageManager)?.packageName
                ?: "com.google.android.dialer"
            WhitelistHelper.markAllowedAppLaunched(resolvedPkg, 3_500L)
            hide()
            if (!launchActivityFromOverlay(dialIntent)) {
                Toast.makeText(serviceContext, "Приложение Звонки не найдено", Toast.LENGTH_SHORT).show()
                showTasksLock()
            }
        }

        b.btnOverlayWhatsapp.setOnClickListener {
            val waPkg = WhitelistHelper.findWhatsAppPackage(serviceContext)
            val launchIntent = waPkg?.let { serviceContext.packageManager.getLaunchIntentForPackage(it) }
            if (waPkg != null && launchIntent != null) {
                launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                WhitelistHelper.markAllowedAppLaunched(waPkg, 3_500L)
                hide()
                if (!launchActivityFromOverlay(launchIntent)) {
                    showTasksLock()
                }
            } else {
                Toast.makeText(serviceContext, "WhatsApp не установлен", Toast.LENGTH_SHORT).show()
            }
        }

        b.btnOverlayParent.setOnClickListener {
            pinOpenedFromTasks = true
            currentPinInput = ""
            updatePinDisplay()
            b.panelTasks.visibility = View.GONE
            b.panelErrors.visibility = View.GONE
            b.panelPinEntry.visibility = View.VISIBLE
            b.tvPinTitle.text = "Вход для родителя"
            b.tvPinSubtitle.text = "Введите ПИН-код для открытия настроек приложения"
            b.btnPinCancelOrHome.text = "Отмена"
        }
    }

    private fun sendUserToHomeScreen() {
        val homeIntent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_HOME)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val homePkg = homeIntent.resolveActivity(serviceContext.packageManager)?.packageName
            ?: "com.miui.home"
        WhitelistHelper.markAllowedAppLaunched(homePkg, 2_000L)
        hide()
        val sentByAcc = AppLockAccessibilityService.performHome()
        if (!sentByAcc) {
            launchActivityFromOverlay(homeIntent)
        }
    }

    private fun launchActivityFromOverlay(intent: Intent): Boolean {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        AppLockAccessibilityService.instance?.let { acc ->
            try {
                acc.startActivity(intent)
                return true
            } catch (_: Exception) {
            }
        }
        return try {
            serviceContext.startActivity(intent)
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun startNewSession() {
        val b = binding ?: return
        sessionAge = prefs.childAge
        tasks = TaskGenerator.generateSession(prefs)
        currentIndex = 0
        errorCount = 0
        isTransitioning = false
        pinOpenedFromTasks = false
        resetRetryAndParentButtons(b)

        b.panelPinEntry.visibility = View.GONE
        b.panelErrors.visibility = View.GONE
        b.panelTasks.visibility = View.VISIBLE
        b.panelBottomBar.visibility = View.VISIBLE

        renderCurrentTask()
    }

    private fun renderCurrentTask() {
        val b = binding ?: return
        if (currentIndex >= tasks.size) {
            finishSession()
            return
        }

        val task = tasks[currentIndex]
        val maxErrors = prefs.maxAllowedErrors()

        b.tvOverlayHeader.text =
            "Уровень: ${prefs.childAge} лет (${TaskGenerator.swedishGradeLabel(prefs.childAge)}) • Время не ограничено"
        b.tvOverlayProgress.text =
            "Задание ${currentIndex + 1} из ${tasks.size}  •  Ошибок: $errorCount из $maxErrors доп. (${prefs.maxErrorPercent}%)"
        b.overlayProgressBar.max = tasks.size
        b.overlayProgressBar.progress = currentIndex

        b.tvOverlayCategory.text = task.categoryLabel
        b.tvOverlayQuestion.text = task.question
        b.tvOverlayFeedback.visibility = View.INVISIBLE

        if (task.options != null) {
            b.panelSwedishOptions.visibility = View.VISIBLE
            b.panelMathKeypad.visibility = View.GONE
            val buttons = listOf(b.btnOpt1, b.btnOpt2, b.btnOpt3, b.btnOpt4)
            buttons.forEachIndexed { idx, btn ->
                if (idx < task.options.size) {
                    btn.visibility = View.VISIBLE
                    btn.text = task.options[idx]
                    btn.isEnabled = true
                    btn.setOnClickListener {
                        handleTaskAnswer(task.options[idx], task.correctAnswer)
                    }
                } else {
                    btn.visibility = View.GONE
                }
            }
        } else {
            b.panelSwedishOptions.visibility = View.GONE
            b.panelMathKeypad.visibility = View.VISIBLE
            currentMathInput = ""
            updateMathDisplay()
            setInputsEnabled(true)
        }
    }

    private fun handleTaskAnswer(given: String, correct: String) {
        val b = binding ?: return
        if (isTransitioning) return
        isTransitioning = true
        setInputsEnabled(false)

        val isCorrect = given.equals(correct, ignoreCase = true)
        b.tvOverlayFeedback.visibility = View.VISIBLE
        if (isCorrect) {
            b.tvOverlayFeedback.text = "Верно!"
            b.tvOverlayFeedback.setTextColor(Color.parseColor("#2E7D32"))
        } else {
            errorCount++
            b.tvOverlayFeedback.text = "Неверно. Правильный ответ: $correct"
            b.tvOverlayFeedback.setTextColor(Color.parseColor("#C62828"))
        }

        handler.postDelayed({
            currentIndex++
            isTransitioning = false
            renderCurrentTask()
        }, 1100L)
    }

    private fun setInputsEnabled(enabled: Boolean) {
        val b = binding ?: return
        listOf(b.btnOpt1, b.btnOpt2, b.btnOpt3, b.btnOpt4).forEach { it.isEnabled = enabled }
        b.btnMathSubmit.isEnabled = enabled
    }

    private fun finishSession() {
        val b = binding ?: return
        val maxErrors = prefs.maxAllowedErrors()
        val total = tasks.size
        b.overlayProgressBar.progress = total

        if (errorCount <= maxErrors) {
            val mins = prefs.unlockDurationMinutes
            tasks = emptyList()
            currentIndex = 0
            prefs.grantUnlockTime(mins)
            hide()
            Toast.makeText(
                serviceContext,
                "Отлично! Ошибок: $errorCount из $total. Телефон разблокирован на $mins мин.",
                Toast.LENGTH_LONG
            ).show()
        } else {
            b.panelTasks.visibility = View.GONE
            b.panelErrors.visibility = View.VISIBLE
            val pct = if (total > 0) (errorCount * 100) / total else 0
            b.tvErrorsTitle.text = "Слишком много ошибок ($pct%)"
            b.tvErrorsMessage.text =
                "Допущено ошибок: $errorCount из $total.\nМаксимум допускается ${prefs.maxErrorPercent}% ($maxErrors из $total).\n\nПопробуйте новую серию заданий!"
        }
    }
}
