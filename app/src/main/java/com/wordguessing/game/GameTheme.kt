package com.wordguessing.game

import android.app.AlertDialog
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.RadioButton
import android.widget.Spinner
import android.widget.TextView

/**
 * Shared visual styling for online multiplayer screens.
 * This helper changes presentation only; it does not touch game state or Firebase.
 */
object GameTheme {
    val ivory = Color.rgb(247, 249, 245)
    val forest = Color.rgb(53, 75, 63)
    val muted = Color.rgb(105, 119, 108)
    val sage = Color.rgb(226, 235, 224)
    val paleSage = Color.rgb(241, 245, 239)
    val border = Color.rgb(221, 230, 220)
    val accent = Color.rgb(111, 138, 116)
    val softRed = Color.rgb(181, 104, 104)

    fun apply(root: View) {
        root.setBackgroundColor(ivory)
        styleTree(root)
    }

    private fun styleTree(view: View) {
        when (view) {
            is RadioButton -> {
                view.setTextColor(forest)
                view.buttonTintList = ColorStateList.valueOf(accent)
            }
            is Button -> styleButton(view)
            is EditText -> {
                view.setTextColor(forest)
                view.setHintTextColor(muted)
                view.backgroundTintList = ColorStateList.valueOf(accent)
                view.setPadding(dp(view, 12), dp(view, 10), dp(view, 12), dp(view, 10))
            }
            is Spinner -> {
                view.backgroundTintList = ColorStateList.valueOf(accent)
            }
            is TextView -> {
                view.setTextColor(if (view.textSize >= 17f * view.resources.displayMetrics.scaledDensity) forest else muted)
            }
        }

        if (view is ViewGroup) {
            for (index in 0 until view.childCount) {
                styleTree(view.getChildAt(index))
            }
        }
    }

    fun styleButton(button: Button) {
        val label = button.text?.toString()?.trim()?.uppercase().orEmpty()
        val secondary = label == "BACK" ||
            label == "LEAVE GAME" ||
            label == "LEAVE" ||
            label == "REFRESH PUBLIC GAMES" ||
            label == "USE DEFAULT SETTINGS"

        val fill = if (secondary) sage else forest
        val text = if (secondary) forest else Color.WHITE
        setRoundedButton(button, fill, text, 14, 12)
        button.isAllCaps = false
        button.minHeight = dp(button, 48)
    }

    fun styleActionButton(button: Button, enabled: Boolean) {
        setRoundedButton(
            button,
            if (enabled) forest else sage,
            if (enabled) Color.WHITE else muted,
            14,
            12
        )
    }

    fun styleLetterButton(button: Button, guessed: Boolean) {
        setRoundedButton(
            button,
            if (guessed) softRed else accent,
            Color.WHITE,
            10,
            5
        )
    }

    private fun setRoundedButton(
        button: Button,
        fill: Int,
        text: Int,
        radius: Int,
        verticalPadding: Int
    ) {
        button.background = GradientDrawable().apply {
            setColor(fill)
            setCornerRadius(dp(button, radius).toFloat())
            setStroke(dp(button, 1), border)
        }
        button.setTextColor(text)
        button.setPadding(dp(button, 8), dp(button, verticalPadding), dp(button, 8), dp(button, verticalPadding))
    }

    fun styleDialog(dialog: AlertDialog) {
        dialog.window?.setBackgroundDrawable(
            GradientDrawable().apply {
                setColor(ElegantUi.background)
                setCornerRadius(dp(dialog.context, 20).toFloat())
                setStroke(dp(dialog.context, 1), ElegantUi.border)
            }
        )
        dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.let {
            ElegantUi.styleButton(dialog.context, it, true)
        }
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE)?.let {
            ElegantUi.styleButton(dialog.context, it, false)
        }
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL)?.let {
            ElegantUi.styleButton(dialog.context, it, false)
        }
    }

    private fun dp(view: View, value: Int): Int =
        (value * view.resources.displayMetrics.density + 0.5f).toInt()

    private fun dp(context: android.content.Context, value: Int): Int =
        (value * context.resources.displayMetrics.density + 0.5f).toInt()
}
