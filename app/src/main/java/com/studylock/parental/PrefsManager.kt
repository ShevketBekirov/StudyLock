package com.studylock.parental

import android.content.Context
import android.content.SharedPreferences

class PrefsManager(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    var childAge: Int
        get() = prefs.getInt(KEY_CHILD_AGE, DEFAULT_AGE).coerceIn(6, 18)
        set(value) = prefs.edit().putInt(KEY_CHILD_AGE, value.coerceIn(6, 18)).apply()

    var pinCode: String
        get() = prefs.getString(KEY_PIN_CODE, DEFAULT_PIN) ?: DEFAULT_PIN
        set(value) = prefs.edit().putString(KEY_PIN_CODE, value).apply()

    var unlockDurationMinutes: Int
        get() = prefs.getInt(KEY_UNLOCK_MINUTES, DEFAULT_UNLOCK_MINUTES).coerceIn(1, 360)
        set(value) = prefs.edit().putInt(KEY_UNLOCK_MINUTES, value.coerceIn(1, 360)).apply()

    var tasksPerSession: Int
        get() = prefs.getInt(KEY_TASKS_PER_SESSION, DEFAULT_TASKS_PER_SESSION).coerceIn(5, 20)
        set(value) = prefs.edit().putInt(KEY_TASKS_PER_SESSION, value.coerceIn(5, 20)).apply()

    var maxErrorPercent: Int
        get() = prefs.getInt(KEY_MAX_ERROR_PERCENT, DEFAULT_MAX_ERROR_PERCENT).coerceIn(0, 50)
        set(value) = prefs.edit().putInt(KEY_MAX_ERROR_PERCENT, value.coerceIn(0, 50)).apply()

    var isControlEnabled: Boolean
        get() = prefs.getBoolean(KEY_CONTROL_ENABLED, false)
        set(value) {
            prefs.edit().putBoolean(KEY_CONTROL_ENABLED, value).commit()
        }

    var isSettingsProtected: Boolean
        get() = prefs.getBoolean(KEY_SETTINGS_PROTECTED, false)
        set(value) {
            prefs.edit().putBoolean(KEY_SETTINGS_PROTECTED, value).commit()
        }

    var unlockUntilTimestamp: Long
        get() = prefs.getLong(KEY_UNLOCK_UNTIL, 0L)
        set(value) {
            prefs.edit().putLong(KEY_UNLOCK_UNTIL, value).commit()
        }

    var enableSwedish: Boolean
        get() = prefs.getBoolean(KEY_ENABLE_SWEDISH, true)
        set(value) = prefs.edit().putBoolean(KEY_ENABLE_SWEDISH, value).apply()

    var enableAddition: Boolean
        get() = prefs.getBoolean(KEY_ENABLE_ADDITION, true)
        set(value) = prefs.edit().putBoolean(KEY_ENABLE_ADDITION, value).apply()

    var enableMultiplication: Boolean
        get() = prefs.getBoolean(KEY_ENABLE_MULTIPLICATION, true)
        set(value) = prefs.edit().putBoolean(KEY_ENABLE_MULTIPLICATION, value).apply()

    var enableEquations: Boolean
        get() = prefs.getBoolean(KEY_ENABLE_EQUATIONS, true)
        set(value) = prefs.edit().putBoolean(KEY_ENABLE_EQUATIONS, value).apply()

    fun isLockedNow(): Boolean {
        if (!isControlEnabled) return false
        val now = System.currentTimeMillis()
        // Also guard against child shifting clock backwards by more than unlockDurationMinutes + 5 min
        val maxFuture = now + (unlockDurationMinutes + 5) * 60_000L
        if (unlockUntilTimestamp > maxFuture) {
            unlockUntilTimestamp = 0L
            return true
        }
        return now >= unlockUntilTimestamp
    }

    fun shouldProtectSettingsAndUninstall(): Boolean {
        return isControlEnabled || isSettingsProtected
    }

    fun getRemainingUnlockMillis(): Long {
        val diff = unlockUntilTimestamp - System.currentTimeMillis()
        return if (diff > 0) diff else 0L
    }

    fun grantUnlockTime(minutes: Int = unlockDurationMinutes) {
        val until = System.currentTimeMillis() + minutes * 60_000L
        prefs.edit()
            .putBoolean(KEY_CONTROL_ENABLED, true)
            .putBoolean(KEY_SETTINGS_PROTECTED, true)
            .putLong(KEY_UNLOCK_UNTIL, until)
            .commit()
    }

    fun lockNow() {
        prefs.edit()
            .putBoolean(KEY_CONTROL_ENABLED, true)
            .putBoolean(KEY_SETTINGS_PROTECTED, true)
            .putLong(KEY_UNLOCK_UNTIL, 0L)
            .commit()
    }

    fun maxAllowedErrors(): Int {
        return (tasksPerSession * maxErrorPercent) / 100
    }

    companion object {
        private const val PREFS_NAME = "studylock_prefs"
        private const val KEY_CHILD_AGE = "child_age"
        private const val KEY_PIN_CODE = "pin_code"
        private const val KEY_UNLOCK_MINUTES = "unlock_minutes"
        private const val KEY_TASKS_PER_SESSION = "tasks_per_session"
        private const val KEY_MAX_ERROR_PERCENT = "max_error_percent"
        private const val KEY_CONTROL_ENABLED = "control_enabled"
        private const val KEY_SETTINGS_PROTECTED = "settings_protected"
        private const val KEY_UNLOCK_UNTIL = "unlock_until"
        private const val KEY_ENABLE_SWEDISH = "enable_swedish"
        private const val KEY_ENABLE_ADDITION = "enable_addition"
        private const val KEY_ENABLE_MULTIPLICATION = "enable_multiplication"
        private const val KEY_ENABLE_EQUATIONS = "enable_equations"

        const val DEFAULT_AGE = 14
        const val DEFAULT_PIN = "7139"
        const val DEFAULT_UNLOCK_MINUTES = 60
        const val DEFAULT_TASKS_PER_SESSION = 5
        const val DEFAULT_MAX_ERROR_PERCENT = 20
    }
}
