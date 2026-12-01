package com.wordguessing.game

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

object CommunityGuidelines {
    const val PREFERENCES = "community_guidelines"
    const val ACCEPTED_VERSION_KEY = "accepted_version"
    const val CURRENT_VERSION = 1
}

class CommunityGuidelinesActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ElegantUi.prepare(this)

        val (scrollView, layout) = ElegantUi.page(this)
        layout.addView(ElegantUi.header(this) { decline() })
        layout.addView(ElegantUi.intro(
            this,
            "Good words.\nGreat company.",
            "A few simple rules help make Wordplay welcoming and enjoyable for everyone."
        ))

        val rulesCard = ElegantUi.card(this, 17)
        addRule(rulesCard, "1. Be respectful", "Treat every player kindly. No bullying, harassment, threats, or personal attacks.")
        addRule(rulesCard, "2. Choose appropriate words and names", "Keep player names and game words family-friendly. Do not use profanity, slurs, sexual content, or hateful language.")
        addRule(rulesCard, "3. Protect personal information", "Do not share phone numbers, addresses, passwords, school details, or other private information.")
        addRule(rulesCard, "4. Play fairly", "Do not cheat, disrupt games, impersonate others, or deliberately spoil another player's experience.")
        addRule(rulesCard, "5. Help keep rooms safe", "Room hosts may remove or ban players who break these rules. Serious or repeated violations may lead to restrictions on online play.")
        layout.addView(rulesCard, ElegantUi.params(this, 4))

        layout.addView(ElegantUi.text(
            this,
            "By continuing to online multiplayer, you confirm that you have read and agree to follow these guidelines.",
            13f,
            ElegantUi.body
        ).apply {
            setPadding(ElegantUi.dp(this@CommunityGuidelinesActivity, 2), ElegantUi.dp(this@CommunityGuidelinesActivity, 18), ElegantUi.dp(this@CommunityGuidelinesActivity, 2), 0)
        }, ElegantUi.params(this, 8))

        val acceptButton = Button(this).apply { text = "I Agree & Continue" }
        ElegantUi.styleButton(this, acceptButton, true)
        acceptButton.setOnClickListener {
            getSharedPreferences(CommunityGuidelines.PREFERENCES, MODE_PRIVATE)
                .edit()
                .putInt(CommunityGuidelines.ACCEPTED_VERSION_KEY, CommunityGuidelines.CURRENT_VERSION)
                .apply()
            setResult(RESULT_OK)
            finish()
        }
        layout.addView(acceptButton, ElegantUi.params(this, 22))

        val declineButton = Button(this).apply { text = "Not now" }
        ElegantUi.styleButton(this, declineButton, false)
        declineButton.setOnClickListener { decline() }
        layout.addView(declineButton, ElegantUi.params(this, 10))

        setContentView(scrollView)
    }

    private fun addRule(container: LinearLayout, title: String, description: String) {
        container.addView(ElegantUi.text(this, title, 15f, ElegantUi.forest, android.graphics.Typeface.BOLD))
        container.addView(ElegantUi.text(this, description, 13f, ElegantUi.body).apply {
            setPadding(0, ElegantUi.dp(this@CommunityGuidelinesActivity, 5), 0, ElegantUi.dp(this@CommunityGuidelinesActivity, 17))
        })
    }

    private fun decline() {
        setResult(RESULT_CANCELED, Intent())
        finish()
    }
}
