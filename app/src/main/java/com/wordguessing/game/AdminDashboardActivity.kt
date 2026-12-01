package com.wordguessing.game

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ServerValue
import com.google.firebase.database.ValueEventListener

class AdminDashboardActivity : Activity() {
    private val auth by lazy { FirebaseAuth.getInstance() }
    private val database by lazy { FirebaseDatabase.getInstance().reference }
    private lateinit var reportsContainer: LinearLayout
    private lateinit var emptyText: TextView
    private var reportsListener: ValueEventListener? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (auth.currentUser?.uid != AdminLoginActivity.ADMIN_UID) {
            finish()
            return
        }
        buildScreen()
        listenForReports()
    }

    override fun onDestroy() {
        reportsListener?.let { database.child("playerReports").removeEventListener(it) }
        super.onDestroy()
    }

    private fun buildScreen() {
        val scroll = ScrollView(this).apply { setBackgroundColor(Color.rgb(247, 249, 245)) }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(24), dp(20), dp(28))
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val title = TextView(this).apply {
            text = "Admin Dashboard"
            textSize = 24f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.rgb(53, 75, 63))
        }
        header.addView(title, LinearLayout.LayoutParams(0, -2, 1f))
        val logout = Button(this).apply { text = "Sign out" }
        header.addView(logout)
        logout.setOnClickListener {
            reportsListener?.let { database.child("playerReports").removeEventListener(it) }
            auth.signOut()
            finish()
        }
        content.addView(header)
        content.addView(TextView(this).apply {
            text = "Review player reports and apply account-level moderation."
            textSize = 14f
            setTextColor(Color.rgb(105, 119, 108))
            setPadding(0, dp(8), 0, dp(20))
        })
        content.addView(TextView(this).apply {
            text = "PLAYER REPORTS"
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            letterSpacing = 0.12f
            setTextColor(Color.rgb(105, 119, 108))
        })
        emptyText = TextView(this).apply {
            text = "Loading reports..."
            textSize = 14f
            setTextColor(Color.rgb(105, 119, 108))
            setPadding(0, dp(18), 0, dp(18))
        }
        content.addView(emptyText)
        reportsContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(reportsContainer)
        scroll.addView(content)
        setContentView(scroll)
    }

    private fun listenForReports() {
        reportsListener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                if (isFinishing || isDestroyed) return
                reportsContainer.removeAllViews()
                val reports = snapshot.children.sortedByDescending {
                    it.child("reportedAt").getValue(Long::class.java) ?: 0L
                }
                emptyText.visibility = if (reports.isEmpty()) View.VISIBLE else View.GONE
                emptyText.text = if (reports.isEmpty()) "No reports have been submitted yet." else ""
                reports.forEach { report ->
                    val id = report.key ?: return@forEach
                    addReportCard(
                        id = id,
                        reporterName = report.child("reporterName").getValue(String::class.java) ?: "Player",
                        reporterUid = report.child("reporterUid").getValue(String::class.java).orEmpty(),
                        targetName = report.child("targetName").getValue(String::class.java) ?: "Player",
                        targetUid = report.child("targetUid").getValue(String::class.java).orEmpty(),
                        reason = report.child("reason").getValue(String::class.java) ?: "Not specified",
                        gameCode = report.child("gameCode").getValue(String::class.java) ?: "—",
                        status = report.child("status").getValue(String::class.java) ?: "pending",
                        reportedAt = report.child("reportedAt").getValue(Long::class.java) ?: 0L
                    )
                }
            }

            override fun onCancelled(error: DatabaseError) {
                if (!isFinishing && !isDestroyed) {
                    emptyText.visibility = View.VISIBLE
                    emptyText.text = "Could not load reports. Check the Firebase Realtime Database security rules."
                    Toast.makeText(this@AdminDashboardActivity, error.message, Toast.LENGTH_LONG).show()
                }
            }
        }
        database.child("playerReports").addValueEventListener(reportsListener!!)
    }

    private fun addReportCard(
        id: String,
        reporterName: String,
        reporterUid: String,
        targetName: String,
        targetUid: String,
        reason: String,
        gameCode: String,
        status: String,
        reportedAt: Long
    ) {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(15), dp(14), dp(15), dp(14))
            setBackgroundColor(Color.WHITE)
        }
        fun line(value: String, bold: Boolean = false) {
            card.addView(TextView(this).apply {
                text = value
                textSize = 14f
                setTextColor(Color.rgb(53, 75, 63))
                if (bold) typeface = Typeface.DEFAULT_BOLD
                setPadding(0, dp(3), 0, dp(3))
            })
        }
        line("$targetName  ·  ${status.uppercase()}", true)
        line("Reason: $reason")
        line("Reported by: $reporterName")
        line("Game code: $gameCode")
        line("Player UID: $targetUid")
        if (reportedAt > 0L) line("Reported: ${java.text.DateFormat.getDateTimeInstance().format(java.util.Date(reportedAt))}")
        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val review = Button(this).apply { text = "Mark reviewed" }
        actions.addView(review, LinearLayout.LayoutParams(0, -2, 1f))
        review.setOnClickListener { updateReportStatus(id, "reviewed") }
        val moderate = Button(this).apply { text = "Moderate" }
        actions.addView(moderate, LinearLayout.LayoutParams(0, -2, 1f))
        moderate.setOnClickListener { showModerationOptions(id, targetUid, targetName) }
        card.addView(actions)
        reportsContainer.addView(card, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) })
    }

    private fun updateReportStatus(reportId: String, status: String) {
        val updates = mapOf<String, Any>(
            "status" to status,
            "reviewedAt" to ServerValue.TIMESTAMP,
            "reviewedBy" to AdminLoginActivity.ADMIN_UID
        )
        database.child("playerReports").child(reportId).updateChildren(updates)
            .addOnFailureListener { Toast.makeText(this, "Could not update report.", Toast.LENGTH_SHORT).show() }
    }

    private fun showModerationOptions(reportId: String, targetUid: String, targetName: String) {
        if (targetUid.isBlank() || targetUid == AdminLoginActivity.ADMIN_UID) return
        val choices = arrayOf("Send warning", "Suspend for 24 hours", "Permanently ban")
        AlertDialog.Builder(this)
            .setTitle("Moderate $targetName")
            .setItems(choices) { _, index ->
                val action = when (index) {
                    0 -> "warning"
                    1 -> "suspended"
                    else -> "banned"
                }
                val expiresAt = if (action == "suspended") System.currentTimeMillis() + 24L * 60L * 60L * 1000L else 0L
                AlertDialog.Builder(this)
                    .setTitle(choices[index])
                    .setMessage("Apply this action to $targetName's account?")
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Confirm") { _, _ ->
                        val record = mapOf<String, Any>(
                            "uid" to targetUid,
                            "name" to targetName,
                            "action" to action,
                            "reason" to "Action taken after reviewing player report $reportId",
                            "updatedAt" to ServerValue.TIMESTAMP,
                            "updatedBy" to AdminLoginActivity.ADMIN_UID,
                            "expiresAt" to expiresAt
                        )
                        database.child("playerModeration").child(targetUid).setValue(record)
                            .addOnSuccessListener {
                                updateReportStatus(reportId, "action_taken")
                                Toast.makeText(this, "Moderation action saved.", Toast.LENGTH_LONG).show()
                            }
                            .addOnFailureListener {
                                Toast.makeText(this, "Could not save moderation action. Check database rules.", Toast.LENGTH_LONG).show()
                            }
                    }
                    .show()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
}
