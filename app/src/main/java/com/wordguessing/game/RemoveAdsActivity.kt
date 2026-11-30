package com.wordguessing.game

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

class RemoveAdsActivity : Activity() {

    companion object {
        private val BACKGROUND_COLOR = Color.rgb(247, 249, 245)
        private val FOREST_COLOR = Color.rgb(53, 75, 63)
        private val BODY_COLOR = Color.rgb(105, 119, 108)
        private val SAGE_COLOR = Color.rgb(226, 235, 224)
        private val BORDER_COLOR = Color.rgb(229, 235, 227)
    }

    private lateinit var priceText: TextView
    private lateinit var statusText: TextView
    private lateinit var buyButton: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = BACKGROUND_COLOR
        window.navigationBarColor = BACKGROUND_COLOR
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility =
            View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or
                View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR

        val scroll = ScrollView(this).apply {
            setBackgroundColor(BACKGROUND_COLOR)
            isFillViewport = true
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(22), dp(22), dp(28))
        }

        val back = textView("‹", 30f, FOREST_COLOR, Typeface.NORMAL).apply {
            gravity = Gravity.CENTER
            background = rounded(SAGE_COLOR, 14)
            isClickable = true
            isFocusable = true
            setOnClickListener { finish() }
        }
        content.addView(back, LinearLayout.LayoutParams(dp(46), dp(46)))

        content.addView(textView(
            "A little less interruption.",
            28f,
            FOREST_COLOR,
            Typeface.BOLD
        ).apply { setPadding(0, dp(34), 0, dp(8)) })

        content.addView(textView(
            "Enjoy Wordplay without banner or interstitial ads. One purchase removes ads permanently for your Google Play account.",
            15f,
            BODY_COLOR,
            Typeface.NORMAL
        ))

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = cardBackground()
            setPadding(dp(18), dp(20), dp(18), dp(20))
        }
        card.addView(textView("REMOVE ADS", 11f, BODY_COLOR, Typeface.BOLD).apply {
            letterSpacing = 0.14f
        })
        card.addView(textView(
            "One-time purchase",
            21f,
            FOREST_COLOR,
            Typeface.BOLD
        ).apply { setPadding(0, dp(10), 0, dp(5)) })
        priceText = textView(
            "Loading price from Google Play…",
            15f,
            BODY_COLOR,
            Typeface.NORMAL
        )
        card.addView(priceText)
        content.addView(card, spaced(28))

        buyButton = actionButton("Remove Ads")
        buyButton.setOnClickListener {
            if (AdsManager.areAdsRemoved(this)) {
                showStatus("Ads are already removed for this Google Play account.")
            } else {
                showStatus("Connecting to Google Play…")
                BillingManager.purchase(this)
            }
        }
        content.addView(buyButton, spaced(16))

        val restoreButton = actionButton("Restore Purchase", outlined = true)
        restoreButton.setOnClickListener {
            showStatus("Checking purchases with Google Play…")
            BillingManager.restorePurchases(this)
        }
        content.addView(restoreButton, spaced(10))

        statusText = textView("", 13f, BODY_COLOR, Typeface.NORMAL).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(16), 0, 0)
        }
        content.addView(statusText)

        content.addView(textView(
            "Your purchase is handled securely by Google Play. Restore it any time using the same Google account.",
            12f,
            BODY_COLOR,
            Typeface.NORMAL
        ).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(34), 0, 0)
        })

        scroll.addView(content)
        setContentView(scroll)

        BillingManager.start(this) { message -> runOnUiThread { showStatus(message) } }
        updatePurchaseState()
    }

    override fun onResume() {
        super.onResume()
        if (::statusText.isInitialized) {
            BillingManager.start(this) { message -> runOnUiThread { showStatus(message) } }
            updatePurchaseState()
        }
    }

    private fun updatePurchaseState() {
        if (AdsManager.areAdsRemoved(this)) {
            priceText.text = "Purchased"
            buyButton.text = "Ads Removed ✓"
            buyButton.isEnabled = false
            buyButton.alpha = 0.7f
        } else {
            BillingManager.getPrice()?.let { priceText.text = it }
        }
    }

    private fun showStatus(message: String) {
        if (!::statusText.isInitialized) return
        if (message == "PRICE_UPDATED") {
            BillingManager.getPrice()?.let { priceText.text = it }
            return
        }
        statusText.text = message
        BillingManager.getPrice()?.let { priceText.text = it }
        updatePurchaseState()
        if (message.contains("successful", true) || message.contains("restored", true)) {
            Toast.makeText(this, message, Toast.LENGTH_LONG).show()
        }
    }

    private fun actionButton(label: String, outlined: Boolean = false): Button {
        val button = Button(this).apply {
            text = label
            textSize = 15f
            setTextColor(if (outlined) FOREST_COLOR else Color.WHITE)
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            isAllCaps = false
            minHeight = 0
            minimumHeight = 0
            stateListAnimator = null
        }
        val buttonBackground = rounded(
            if (outlined) Color.WHITE else FOREST_COLOR,
            15
        )
        if (outlined) {
            buttonBackground.setStroke(dp(1), BORDER_COLOR)
        }
        button.gravity = Gravity.CENTER
        button.background = buttonBackground
        button.isClickable = true
        button.isFocusable = true
        button.setPadding(dp(16), dp(16), dp(16), dp(16))
        return button
    }

    private fun textView(value: String, size: Float, color: Int, style: Int): TextView {
        val view = TextView(this)
        view.text = value
        view.textSize = size
        view.setTextColor(color)
        view.typeface = Typeface.create("sans-serif", style)
        view.includeFontPadding = true
        return view
    }

    private fun rounded(color: Int, radius: Int): GradientDrawable {
        val drawable = GradientDrawable()
        drawable.setColor(color)
        drawable.cornerRadius = dp(radius).toFloat()
        return drawable
    }

    private fun cardBackground(): GradientDrawable {
        val drawable = rounded(Color.WHITE, 18)
        drawable.setStroke(dp(1), BORDER_COLOR)
        return drawable
    }

    private fun spaced(top: Int): LinearLayout.LayoutParams {
        val params = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
        params.topMargin = dp(top)
        return params
    }

    private fun dp(value: Int): Int {
        return (value * resources.displayMetrics.density).toInt()
    }
}
