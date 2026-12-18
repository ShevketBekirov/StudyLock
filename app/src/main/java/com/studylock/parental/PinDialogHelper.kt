package com.studylock.parental

import android.content.Context
import android.text.InputType
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast
import com.google.android.material.dialog.MaterialAlertDialogBuilder

object PinDialogHelper {

    fun showPinPrompt(
        context: Context,
        title: String = "Введите ПИН-код родителя",
        onSuccess: () -> Unit
    ) {
        val prefs = PrefsManager(context)
        val input = EditText(context).apply {
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
            hint = "ПИН-код"
            textSize = 20f
            setPadding(48, 32, 48, 32)
        }

        val container = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 16, 32, 0)
            addView(input)
        }

        MaterialAlertDialogBuilder(context)
            .setTitle(title)
            .setMessage("Доступ только для родителей")
            .setView(container)
            .setPositiveButton("Войти") { _, _ ->
                val entered = input.text.toString().trim()
                if (entered == prefs.pinCode) {
                    onSuccess()
                } else {
                    Toast.makeText(context, "Неверный ПИН-код", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("Отмена", null)
            .show()
    }
}
