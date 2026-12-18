package com.studylock.parental

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import com.studylock.parental.databinding.ActivityLockBinding

class LockActivity : AppCompatActivity() {

    private lateinit var binding: ActivityLockBinding
    private lateinit var prefs: PrefsManager
    private val handler = Handler(Looper.getMainLooper())

    private var tasks: List<StudyTask> = emptyList()
    private var currentIndex = 0
    private var errorCount = 0
    private var isTransitioning = false
    private var isPinOnlyBlock = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(
            WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED
        )

        binding = ActivityLockBinding.inflate(layoutInflater)
        setContentView(binding.root)

        prefs = PrefsManager(this)
        isPinOnlyBlock = intent.getBooleanExtra(EXTRA_PIN_ONLY_BLOCK, false)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (isPinOnlyBlock) {
                    val homeIntent = Intent(Intent.ACTION_MAIN).apply {
                        addCategory(Intent.CATEGORY_HOME)
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK
                    }
                    startActivity(homeIntent)
                    finish()
                }
            }
        })

        setupBottomButtons()
        setupMathSubmit()
        if (isPinOnlyBlock) {
            showPinOnlyBlocker()
        } else {
            startNewSession()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val pinOnly = intent.getBooleanExtra(EXTRA_PIN_ONLY_BLOCK, false)
        if (pinOnly && !prefs.isLockedNow()) {
            isPinOnlyBlock = true
            showPinOnlyBlocker()
        } else if (prefs.isLockedNow() && (isPinOnlyBlock || tasks.isEmpty())) {
            isPinOnlyBlock = false
            startNewSession()
        }
    }

    override fun onResume() {
        super.onResume()
        isVisible = true
        instance = java.lang.ref.WeakReference(this)
        if (!isPinOnlyBlock && !prefs.isLockedNow()) {
            finish()
            return
        }
        UpdateChecker.checkForUpdates(this, silentIfUpToDate = true)
    }

    override fun onPause() {
        super.onPause()
        isVisible = false
    }

    override fun onDestroy() {
        isVisible = false
        if (instance?.get() === this) {
            instance = null
        }
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    private fun setupBottomButtons() {
        binding.btnCall.setOnClickListener {
            try {
                WhitelistHelper.markAllowedAppLaunched(8_000L)
                startActivity(Intent(Intent.ACTION_DIAL))
            } catch (_: Exception) {
                Toast.makeText(this, "Приложение для звонков не найдено", Toast.LENGTH_SHORT).show()
            }
        }

        binding.btnWhatsapp.setOnClickListener {
            val waPkg = WhitelistHelper.findWhatsAppPackage(this)
            if (waPkg != null) {
                val launchIntent = packageManager.getLaunchIntentForPackage(waPkg)
                if (launchIntent != null) {
                    WhitelistHelper.markAllowedAppLaunched(8_000L)
                    startActivity(launchIntent)
                    return@setOnClickListener
                }
            }
            Toast.makeText(this, "WhatsApp не установлен", Toast.LENGTH_SHORT).show()
        }

        binding.btnParentPin.setOnClickListener {
            PinDialogHelper.showPinPrompt(this, "Вход для родителя") {
                WhitelistHelper.markAllowedAppLaunched(4_000L)
                startActivity(Intent(this, ParentSettingsActivity::class.java))
            }
        }

        binding.btnRetrySession.setOnClickListener {
            if (isPinOnlyBlock) {
                PinDialogHelper.showPinPrompt(this, "Доступ к Настройкам") {
                    WhitelistHelper.grantParentBypass(120_000L)
                    Toast.makeText(this, "Доступ к настройкам открыт на 2 минуты", Toast.LENGTH_SHORT).show()
                    finish()
                }
            } else {
                startNewSession()
            }
        }
    }

    private fun showPinOnlyBlocker() {
        binding.layoutTask.visibility = View.GONE
        binding.layoutResult.visibility = View.VISIBLE
        binding.tvHeaderAge.text = "Защита от удаления и изменения настроек"
        binding.tvProgress.text = "Требуется ПИН-код родителя"
        binding.tvResultTitle.text = "Настройки защищены"
        binding.tvResultMessage.text =
            "Для входа в Настройки телефона или удаления приложения введите ПИН-код родителя.\n\nНажмите «Назад», чтобы вернуться на рабочий стол."
        binding.btnRetrySession.text = "Ввести ПИН-код родителя"
    }

    private fun setupMathSubmit() {
        binding.btnSubmitAnswer.setOnClickListener {
            submitMathAnswer()
        }
        binding.etMathAnswer.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                submitMathAnswer()
                true
            } else {
                false
            }
        }
    }

    private fun startNewSession() {
        tasks = TaskGenerator.generateSession(prefs)
        currentIndex = 0
        errorCount = 0
        isTransitioning = false
        binding.layoutResult.visibility = View.GONE
        binding.layoutTask.visibility = View.VISIBLE
        binding.btnRetrySession.text = "Начать новую серию"
        showCurrentTask()
    }

    private fun showCurrentTask() {
        if (currentIndex >= tasks.size) {
            finishSession()
            return
        }

        val task = tasks[currentIndex]
        val maxErrors = prefs.maxAllowedErrors()

        binding.tvHeaderAge.text =
            "Уровень: ${prefs.childAge} лет (${TaskGenerator.swedishGradeLabel(prefs.childAge)}) • Время не ограничено"
        binding.tvProgress.text =
            "Задание ${currentIndex + 1} из ${tasks.size}  •  Ошибок: $errorCount из $maxErrors доп. (${prefs.maxErrorPercent}%)"
        binding.progressBar.max = tasks.size
        binding.progressBar.progress = currentIndex

        binding.tvCategory.text = task.categoryLabel
        binding.tvQuestion.text = task.question
        binding.tvFeedback.visibility = View.INVISIBLE

        if (task.options != null) {
            binding.layoutOptions.visibility = View.VISIBLE
            binding.layoutMathInput.visibility = View.GONE
            val optionButtons = listOf(
                binding.btnOption1,
                binding.btnOption2,
                binding.btnOption3,
                binding.btnOption4
            )
            optionButtons.forEachIndexed { idx, btn ->
                if (idx < task.options.size) {
                    btn.visibility = View.VISIBLE
                    btn.text = task.options[idx]
                    btn.isEnabled = true
                    btn.setOnClickListener {
                        handleAnswer(task.options[idx], task.correctAnswer)
                    }
                } else {
                    btn.visibility = View.GONE
                }
            }
        } else {
            binding.layoutOptions.visibility = View.GONE
            binding.layoutMathInput.visibility = View.VISIBLE
            binding.etMathAnswer.setText("")
            binding.etMathAnswer.isEnabled = true
            binding.btnSubmitAnswer.isEnabled = true
            binding.etMathAnswer.requestFocus()
        }
    }

    private fun submitMathAnswer() {
        if (isTransitioning || currentIndex >= tasks.size) return
        val answer = binding.etMathAnswer.text.toString().trim()
        if (answer.isEmpty()) {
            Toast.makeText(this, "Введите ответ", Toast.LENGTH_SHORT).show()
            return
        }
        handleAnswer(answer, tasks[currentIndex].correctAnswer)
    }

    private fun handleAnswer(given: String, correct: String) {
        if (isTransitioning) return
        isTransitioning = true

        setInputsEnabled(false)

        val isCorrect = given.equals(correct, ignoreCase = true)
        binding.tvFeedback.visibility = View.VISIBLE
        if (isCorrect) {
            binding.tvFeedback.text = "Верно!"
            binding.tvFeedback.setTextColor(Color.parseColor("#2E7D32"))
        } else {
            errorCount++
            binding.tvFeedback.text = "Неверно. Правильный ответ: $correct"
            binding.tvFeedback.setTextColor(Color.parseColor("#C62828"))
        }

        handler.postDelayed({
            currentIndex++
            isTransitioning = false
            showCurrentTask()
        }, 1100L)
    }

    private fun setInputsEnabled(enabled: Boolean) {
        listOf(
            binding.btnOption1,
            binding.btnOption2,
            binding.btnOption3,
            binding.btnOption4
        ).forEach { it.isEnabled = enabled }
        binding.etMathAnswer.isEnabled = enabled
        binding.btnSubmitAnswer.isEnabled = enabled
    }

    private fun finishSession() {
        val maxErrors = prefs.maxAllowedErrors()
        val total = tasks.size
        binding.progressBar.progress = total

        if (errorCount <= maxErrors) {
            val mins = prefs.unlockDurationMinutes
            prefs.grantUnlockTime(mins)
            MonitorService.start(this)
            Toast.makeText(
                this,
                "Отлично! Ошибок: $errorCount из $total. Телефон разблокирован на $mins мин.",
                Toast.LENGTH_LONG
            ).show()
            finish()
        } else {
            binding.layoutTask.visibility = View.GONE
            binding.layoutResult.visibility = View.VISIBLE
            val pct = (errorCount * 100) / total
            binding.tvResultTitle.text = "Слишком много ошибок ($pct%)"
            binding.tvResultMessage.text =
                "Допущено ошибок: $errorCount из $total.\nМаксимум допускается ${prefs.maxErrorPercent}% ($maxErrors из $total).\n\nПопробуйте новую серию заданий!"
        }
    }

    companion object {
        const val EXTRA_PIN_ONLY_BLOCK = "extra_pin_only_block"

        @Volatile
        var isVisible: Boolean = false

        private var instance: java.lang.ref.WeakReference<LockActivity>? = null

        fun finishIfRunning() {
            instance?.get()?.let { act ->
                act.runOnUiThread {
                    if (!act.isFinishing && !act.isDestroyed) {
                        act.finish()
                    }
                }
            }
        }
    }
}
