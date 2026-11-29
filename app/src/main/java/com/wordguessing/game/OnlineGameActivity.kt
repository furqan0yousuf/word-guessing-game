package com.wordguessing.game

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

class OnlineGameActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ElegantUi.prepare(this)

        val (scrollView, content) = ElegantUi.page(this)
        content.addView(ElegantUi.header(this) { finish() })
        content.addView(ElegantUi.intro(
            this,
            "Play online.",
            "Bring everyone into the same room and enjoy a word challenge together."
        ))

        content.addView(actionCard("Create a game", "Set the rules and invite your friends.") {
            startActivity(Intent(this, CreateGameActivity::class.java))
        }, ElegantUi.params(this, 10))

        content.addView(actionCard("Join a game", "Enter a room code to join a friend.") {
            startActivity(Intent(this, JoinGameActivity::class.java))
        }, ElegantUi.params(this, 12))

        content.addView(actionCard("Game rules", "See how online multiplayer works.") {
            showRules()
        }, ElegantUi.params(this, 12))

        setContentView(scrollView)
    }

    private fun actionCard(title: String, description: String, onClick: () -> Unit): LinearLayout {
        val card = ElegantUi.card(this, 15).apply {
            isClickable = true
            isFocusable = true
        }
        card.addView(ElegantUi.text(this, title, 16f, ElegantUi.forest, android.graphics.Typeface.BOLD))
        card.addView(ElegantUi.text(this, description, 12f, ElegantUi.body).apply {
            setPadding(0, ElegantUi.dp(this@OnlineGameActivity, 5), 0, 0)
        })
        card.setOnClickListener { onClick() }
        return card
    }

    private fun showRules() {
        android.app.AlertDialog.Builder(this)
            .setTitle("Online Game Rules")
            .setMessage(
                """
                • 2 to 4 active players

                • The host creates the game and chooses the settings.

                • Players can join with a game code or browse public rooms.

                • Random Word: everyone plays.

                • Manual Word: the Word Master chooses the word and does not play that round.

                • The player who guesses the whole word wins the round.

                • The next Word Master is selected according to the game settings.
                """.trimIndent()
            )
            .setPositiveButton("Got it", null)
            .show().also { GameTheme.styleDialog(it) }
    }
}
