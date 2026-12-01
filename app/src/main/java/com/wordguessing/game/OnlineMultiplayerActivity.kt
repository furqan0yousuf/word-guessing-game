package com.wordguessing.game

import android.app.Activity
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

class OnlineMultiplayerActivity : Activity() {

    private val guidelinesRequestCode = 4101

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (hasAcceptedCommunityGuidelines()) {
            createScreen()
        } else {
            startActivityForResult(
                Intent(this, CommunityGuidelinesActivity::class.java),
                guidelinesRequestCode
            )
        }
    }

    @Deprecated("Deprecated in Android; retained for compatibility with the current Activity-based app.")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == guidelinesRequestCode) {
            if (resultCode == RESULT_OK && hasAcceptedCommunityGuidelines()) {
                createScreen()
            } else {
                finish()
            }
        }
    }

    private fun hasAcceptedCommunityGuidelines(): Boolean {
        return getSharedPreferences(CommunityGuidelines.PREFERENCES, MODE_PRIVATE)
            .getInt(CommunityGuidelines.ACCEPTED_VERSION_KEY, 0) >= CommunityGuidelines.CURRENT_VERSION
    }

    private fun createScreen() {
        ElegantUi.prepare(this)
        val (scrollView, content) = ElegantUi.page(this)

        content.addView(ElegantUi.header(this) { finish() })

        content.addView(ElegantUi.intro(
            this,
            "Play together,\nwherever you are.",
            "Create a room, join friends, or find a public game."
        ))

        content.addView(ElegantUi.section(this, "01", "Choose how to play"), ElegantUi.params(this, 2))

        content.addView(actionCard(
            "01",
            "Create a game",
            "Set up a room and invite other players.",
            ElegantUi.sage
        ) {
            startActivity(Intent(this, CreateGameActivity::class.java))
        }, ElegantUi.params(this, 12))

        content.addView(actionCard(
            "02",
            "Join with a code",
            "Enter a game code to join a friend's room.",
            android.graphics.Color.rgb(238, 240, 229)
        ) {
            startActivity(Intent(this, JoinGameActivity::class.java))
        }, ElegantUi.params(this, 12))

        content.addView(actionCard(
            "03",
            "Browse public games",
            "Find an open room and jump into the game.",
            android.graphics.Color.rgb(230, 239, 233)
        ) {
            startActivity(Intent(this, JoinGameActivity::class.java))
        }, ElegantUi.params(this, 12))

        content.addView(ElegantUi.text(
            this,
            "GOOD WORDS. GREAT COMPANY.",
            10f,
            ElegantUi.body,
            Typeface.BOLD
        ).apply {
            letterSpacing = 0.13f
            gravity = Gravity.CENTER
            setPadding(0, ElegantUi.dp(this@OnlineMultiplayerActivity, 34), 0, 0)
        })

        setContentView(scrollView)
    }

    private fun actionCard(
        number: String,
        title: String,
        description: String,
        iconColor: Int,
        onClick: () -> Unit
    ): LinearLayout {
        val card = ElegantUi.card(this, 15).apply {
            isClickable = true
            isFocusable = true
        }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val icon = ElegantUi.text(this, number, 14f, ElegantUi.forest, Typeface.BOLD).apply {
            gravity = Gravity.CENTER
            background = ElegantUi.rounded(this@OnlineMultiplayerActivity, iconColor, 13)
        }
        row.addView(icon, LinearLayout.LayoutParams(
            ElegantUi.dp(this, 48),
            ElegantUi.dp(this, 48)
        ))

        val labels = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ElegantUi.dp(this@OnlineMultiplayerActivity, 13), 0, ElegantUi.dp(this@OnlineMultiplayerActivity, 6), 0)
        }
        labels.addView(ElegantUi.text(this, title, 16f, ElegantUi.forest, Typeface.BOLD))
        labels.addView(ElegantUi.text(this, description, 12f, ElegantUi.body).apply {
            setPadding(0, ElegantUi.dp(this@OnlineMultiplayerActivity, 5), 0, 0)
        })
        row.addView(labels, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(ElegantUi.text(this, "›", 28f, ElegantUi.body).apply {
            gravity = Gravity.CENTER
        })
        card.addView(row)
        card.setOnClickListener { onClick() }
        return card
    }
}
