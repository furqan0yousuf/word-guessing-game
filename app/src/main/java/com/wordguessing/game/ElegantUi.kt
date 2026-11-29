package com.wordguessing.game

import android.app.Activity
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView

object ElegantUi {
    val background = Color.rgb(247, 249, 245)
    val forest = Color.rgb(53, 75, 63)
    val body = Color.rgb(105, 119, 108)
    val sage = Color.rgb(226, 235, 224)
    val border = Color.rgb(229, 235, 227)
    val white = Color.WHITE

    fun prepare(activity: Activity) {
        activity.window.statusBarColor = background
        activity.window.navigationBarColor = background
        @Suppress("DEPRECATION")
        activity.window.decorView.systemUiVisibility =
            View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or
                View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
    }

    fun page(context: Context): Pair<ScrollView, LinearLayout> {
        val scroll = ScrollView(context).apply {
            setBackgroundColor(ElegantUi.background)
            isFillViewport = true
            clipToPadding = false
        }
        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(context, 22), dp(context, 22), dp(context, 22), dp(context, 30))
        }
        scroll.addView(content)
        return scroll to content
    }

    fun header(context: Context, onBack: () -> Unit): LinearLayout {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val back = TextView(context).apply {
            text = "‹"
            textSize = 30f
            typeface = Typeface.create("sans-serif", Typeface.NORMAL)
            setTextColor(forest)
            gravity = Gravity.CENTER
            this.background = rounded(context, sage, 14)
            isClickable = true
            isFocusable = true
            setOnClickListener { onBack() }
        }
        row.addView(back, LinearLayout.LayoutParams(dp(context, 46), dp(context, 46)))
        val brand = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(context, 12), 0, 0, 0)
        }
        brand.addView(text(context, "WORDPLAY", 11f, forest, Typeface.BOLD).apply { letterSpacing = 0.16f })
        brand.addView(text(context, "WORD GUESSING GAME", 9f, body).apply {
            letterSpacing = 0.10f
            setPadding(0, dp(context, 3), 0, 0)
        })
        row.addView(brand, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        return row
    }

    fun intro(context: Context, title: String, subtitle: String): LinearLayout =
        LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(context, 32), 0, dp(context, 24))
            addView(text(context, title, 29f, forest, Typeface.BOLD))
            addView(text(context, subtitle, 14f, body).apply {
                setPadding(0, dp(context, 9), 0, 0)
            })
        }

    fun section(context: Context, number: String, title: String): LinearLayout =
        LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            val numberText = text(context, number, 11f, forest, Typeface.BOLD).apply {
                gravity = Gravity.CENTER
                background = rounded(context, sage, 8)
            }
            addView(numberText, LinearLayout.LayoutParams(dp(context, 28), dp(context, 26)))
            addView(text(context, title.uppercase(), 11f, body, Typeface.BOLD).apply {
                letterSpacing = 0.12f
                setPadding(dp(context, 10), 0, 0, 0)
            })
        }

    fun card(context: Context, padding: Int = 15): LinearLayout =
        LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(white)
                cornerRadius = dp(context, 18).toFloat()
                setStroke(dp(context, 1), border)
            }
            setPadding(dp(context, padding), dp(context, padding), dp(context, padding), dp(context, padding))
        }

    fun text(context: Context, value: String, size: Float, color: Int = forest, style: Int = Typeface.NORMAL): TextView =
        TextView(context).apply {
            text = value
            textSize = size
            setTextColor(color)
            typeface = Typeface.create("sans-serif", style)
            includeFontPadding = true
        }

    fun label(context: Context, value: String): TextView =
        text(context, value, 12f, forest, Typeface.BOLD).apply {
            letterSpacing = 0.02f
            setPadding(0, dp(context, 12), 0, dp(context, 6))
        }

    fun styleInput(context: Context, input: EditText) {
        input.textSize = 16f
        input.setTextColor(forest)
        input.setHintTextColor(body)
        input.setPadding(dp(context, 13), dp(context, 12), dp(context, 13), dp(context, 12))
        input.background = GradientDrawable().apply {
            setColor(background)
            cornerRadius = dp(context, 12).toFloat()
            setStroke(dp(context, 1), border)
        }
    }

    fun styleSpinner(context: Context, spinner: Spinner) {
        spinner.backgroundTintList = ColorStateList.valueOf(body)
        spinner.setPadding(dp(context, 10), dp(context, 8), dp(context, 10), dp(context, 8))
    }

    fun styleButton(context: Context, button: Button, primary: Boolean = true) {
        button.textSize = 15f
        button.typeface = Typeface.create("sans-serif", Typeface.BOLD)
        button.isAllCaps = false
        button.setTextColor(if (primary) white else forest)
        button.background = GradientDrawable().apply {
            setColor(if (primary) forest else white)
            cornerRadius = dp(context, 15).toFloat()
            setStroke(dp(context, 1), if (primary) forest else border)
        }
        button.setPadding(dp(context, 16), dp(context, 13), dp(context, 16), dp(context, 13))
        button.minHeight = dp(context, 50)
    }

    fun params(context: Context, top: Int = 0): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(context, top)
        }

    fun rounded(context: Context, color: Int, radius: Int): GradientDrawable =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(context, radius).toFloat()
        }

    fun dp(context: Context, value: Int): Int =
        (value * context.resources.displayMetrics.density + 0.5f).toInt()
}
