package com.wordguessing.game

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.google.firebase.auth.FirebaseAuth

class AdminLoginActivity : Activity() {
    companion object {
        const val ADMIN_UID = "pav6JsW342N51OzklpYAHHJ6D3R2"
        private const val ADMIN_EMAIL = "tobacshop94@gmail.com"
    }

    private val auth by lazy { FirebaseAuth.getInstance() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (auth.currentUser?.uid == ADMIN_UID) {
            openDashboard()
            return
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(24), dp(32), dp(24), dp(32))
            setBackgroundColor(Color.rgb(247, 249, 245))
        }
        root.addView(TextView(this).apply {
            text = "Administrator sign-in"
            textSize = 25f
            setTextColor(Color.rgb(53, 75, 63))
            gravity = Gravity.CENTER
        })
        root.addView(TextView(this).apply {
            text = "This area is restricted to the game administrator."
            textSize = 14f
            setTextColor(Color.rgb(105, 119, 108))
            gravity = Gravity.CENTER
            setPadding(0, dp(10), 0, dp(24))
        })

        val email = EditText(this).apply {
            setSingleLine(true)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
            setText(ADMIN_EMAIL)
            hint = "Administrator email"
        }
        root.addView(email, params())
        val password = EditText(this).apply {
            setSingleLine(true)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            hint = "Password"
        }
        root.addView(password, params(12))

        val signIn = Button(this).apply { text = "Sign in" }
        root.addView(signIn, params(20))
        signIn.setOnClickListener {
            val enteredEmail = email.text.toString().trim()
            val enteredPassword = password.text.toString()
            if (enteredEmail.isBlank() || enteredPassword.isBlank()) {
                Toast.makeText(this, "Enter your email and password.", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            signIn.isEnabled = false
            auth.signInWithEmailAndPassword(enteredEmail, enteredPassword)
                .addOnSuccessListener {
                    if (it.user?.uid == ADMIN_UID) {
                        openDashboard()
                    } else {
                        auth.signOut()
                        signIn.isEnabled = true
                        Toast.makeText(this, "This account is not authorized as administrator.", Toast.LENGTH_LONG).show()
                    }
                }
                .addOnFailureListener { error ->
                    signIn.isEnabled = true
                    Toast.makeText(this, "Sign-in failed: ${error.localizedMessage ?: "Please try again."}", Toast.LENGTH_LONG).show()
                }
        }
        val cancel = Button(this).apply { text = "Back" }
        root.addView(cancel, params(8))
        cancel.setOnClickListener { finish() }
        setContentView(root)
    }

    private fun openDashboard() {
        startActivity(Intent(this, AdminDashboardActivity::class.java))
        finish()
    }

    private fun params(top: Int = 0) = LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.MATCH_PARENT,
        LinearLayout.LayoutParams.WRAP_CONTENT
    ).apply { topMargin = dp(top) }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
}
