package com.studylock.parental

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity

class LockActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        MonitorService.start(this)
        MonitorService.activeInstance?.triggerImmediateCheck()
        finish()
    }

    companion object {
        const val EXTRA_PIN_ONLY_BLOCK = "extra_pin_only_block"

        @Volatile
        var isVisible: Boolean = false

        fun finishIfRunning() {
            // Lock UI is now rendered via OverlayLockManager in MonitorService
        }
    }
}
