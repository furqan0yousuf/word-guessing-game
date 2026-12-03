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
    private lateinit var countsText: TextView
    private lateinit var filterContainer: LinearLayout
    private var reportsListener: ValueEventListener? = null
    private var reportSnapshots: List<DataSnapshot> = emptyList()
    private var selectedFilter = FILTER_ALL

    companion object {
        private const val FILTER_ALL = "all"
        private const val FILTER_PENDING = "pending"
        private const val FILTER_REVIEWED = "reviewed"
        private const val FILTER_ACTION_TAKEN = "action_taken"
    }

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
        val scroll = ScrollView(this).apply { setBackgroundColor(Color.rgb(245, 248, 243)) }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(22), dp(18), dp(28))
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(TextView(this).apply {
            text = "Admin Dashboard"
            textSize = 25f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.rgb(43, 68, 53))
        }, LinearLayout.LayoutParams(0, -2, 1f))
        val logout = Button(this).apply { text = "Sign out" }
        header.addView(logout)
        logout.setOnClickListener {
            reportsListener?.let { database.child("playerReports").removeEventListener(it) }
            auth.signOut()
            finish()
        }
        content.addView(header)

        content.addView(TextView(this).apply {
            text = "PLAYER SAFETY & MODERATION"
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            letterSpacing = 0.12f
            setTextColor(Color.rgb(105, 119, 108))
            setPadding(0, dp(7), 0, dp(18))
        })

        content.addView(sectionTitle("Report overview"))
        countsText = TextView(this).apply {
            text = "Loading report totals..."
            textSize = 14f
            setTextColor(Color.rgb(53, 75, 63))
            setPadding(dp(14), dp(13), dp(14), dp(13))
            setBackgroundColor(Color.WHITE)
        }
        content.addView(countsText, matchWrap())

        content.addView(sectionTitle("Player reports", dp(22)))
        content.addView(TextView(this).apply {
            text = "Choose a filter, then expand a report to review the player and game details."
            textSize = 13f
            setTextColor(Color.rgb(105, 119, 108))
            setPadding(0, 0, 0, dp(10))
        })

        filterContainer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        content.addView(filterContainer, matchWrap())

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
        renderFilters()
    }

    private fun sectionTitle(value: String, top: Int = 0) = TextView(this).apply {
        text = value
        textSize = 17f
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(Color.rgb(43, 68, 53))
        setPadding(0, top, 0, dp(9))
    }

    private fun renderFilters() {
        filterContainer.removeAllViews()
        val filters = listOf(
            "All" to FILTER_ALL,
            "Pending" to FILTER_PENDING,
            "Reviewed" to FILTER_REVIEWED,
            "Action taken" to FILTER_ACTION_TAKEN
        )
        filters.forEach { (label, value) ->
            val button = Button(this).apply {
                text = label
                textSize = 11f
                isAllCaps = false
                setPadding(dp(5), 0, dp(5), 0)
                alpha = if (selectedFilter == value) 1f else 0.68f
                setTypeface(null, if (selectedFilter == value) Typeface.BOLD else Typeface.NORMAL)
            }
            filterContainer.addView(button, LinearLayout.LayoutParams(0, dp(44), 1f).apply {
                marginEnd = dp(3)
            })
            button.setOnClickListener {
                selectedFilter = value
                renderFilters()
                renderReports()
            }
        }
    }

    private fun listenForReports() {
        reportsListener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                if (isFinishing || isDestroyed) return
                reportSnapshots = snapshot.children.sortedByDescending {
                    it.child("reportedAt").getValue(Long::class.java) ?: 0L
                }
                updateOverview()
                renderReports()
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

    private fun updateOverview() {
        val pending = reportSnapshots.count { reportStatus(it) == FILTER_PENDING }
        val reviewed = reportSnapshots.count { reportStatus(it) == FILTER_REVIEWED }
        val actionTaken = reportSnapshots.count { reportStatus(it) == FILTER_ACTION_TAKEN }
        countsText.text = "Total reports: ${reportSnapshots.size}\nNeeds review: $pending\nReviewed: $reviewed\nAction taken: $actionTaken"
    }

    private fun reportStatus(report: DataSnapshot): String =
        report.child("status").getValue(String::class.java)?.lowercase() ?: FILTER_PENDING

    private fun renderReports() {
        if (!::reportsContainer.isInitialized) return
        reportsContainer.removeAllViews()
        val filtered = if (selectedFilter == FILTER_ALL) reportSnapshots
        else reportSnapshots.filter { reportStatus(it) == selectedFilter }

        emptyText.visibility = if (filtered.isEmpty()) View.VISIBLE else View.GONE
        emptyText.text = when {
            filtered.isNotEmpty() -> ""
            reportSnapshots.isEmpty() -> "No reports have been submitted yet."
            selectedFilter == FILTER_PENDING -> "No pending reports. Great!"
            selectedFilter == FILTER_REVIEWED -> "No reviewed reports yet."
            selectedFilter == FILTER_ACTION_TAKEN -> "No reports with action taken yet."
            else -> "No reports found."
        }

        filtered.forEach { report ->
            val id = report.key ?: return@forEach
            addReportCard(
                id = id,
                reporterName = report.child("reporterName").getValue(String::class.java) ?: "Player",
                reporterUid = report.child("reporterUid").getValue(String::class.java).orEmpty(),
                targetName = report.child("targetName").getValue(String::class.java) ?: "Player",
                targetUid = report.child("targetUid").getValue(String::class.java).orEmpty(),
                reason = report.child("reason").getValue(String::class.java) ?: "Not specified",
                gameCode = report.child("gameCode").getValue(String::class.java) ?: "—",
                status = reportStatus(report),
                reportedAt = report.child("reportedAt").getValue(Long::class.java) ?: 0L,
                reviewedAt = report.child("reviewedAt").getValue(Long::class.java) ?: 0L,
                reviewedBy = report.child("reviewedBy").getValue(String::class.java).orEmpty()
            )
        }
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
        reportedAt: Long,
        reviewedAt: Long,
        reviewedBy: String
    ) {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(13), dp(14), dp(13))
            setBackgroundColor(Color.WHITE)
        }

        fun line(parent: LinearLayout, value: String, bold: Boolean = false, color: Int = Color.rgb(53, 75, 63)) {
            parent.addView(TextView(this).apply {
                text = value
                textSize = 13f
                setTextColor(color)
                if (bold) typeface = Typeface.DEFAULT_BOLD
                setPadding(0, dp(3), 0, dp(3))
            })
        }

        line(card, targetName, true)
        line(card, "Reported by $reporterName")
        line(card, "Status: ${status.replace('_', ' ').uppercase()}", true)
        line(card, "Reason: $reason")

        val details = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setPadding(dp(8), dp(7), dp(8), dp(7))
            setBackgroundColor(Color.rgb(246, 248, 245))
        }
        line(details, "REVIEW DETAILS", true, Color.rgb(105, 119, 108))
        line(details, "Reported player: $targetName")
        line(details, "Reported player UID: ${targetUid.ifBlank { "Unavailable" }}")
        line(details, "Reporting player: $reporterName")
        line(details, "Reporter UID: ${reporterUid.ifBlank { "Unavailable" }}")
        line(details, "Game code: $gameCode")
        line(details, "Report ID: $id")
        line(details, "Reported: ${formatDate(reportedAt)}")
        if (reviewedAt > 0L) line(details, "Reviewed: ${formatDate(reviewedAt)}")
        if (reviewedBy.isNotBlank()) line(details, "Reviewed by admin UID: $reviewedBy")
        card.addView(details)

        val expand = Button(this).apply {
            text = "Show report details"
            isAllCaps = false
        }
        card.addView(expand, matchWrap())
        expand.setOnClickListener {
            val show = details.visibility != View.VISIBLE
            details.visibility = if (show) View.VISIBLE else View.GONE
            expand.text = if (show) "Hide report details" else "Show report details"
        }

        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        if (status == FILTER_PENDING) {
            val review = Button(this).apply {
                text = "Mark reviewed"
                isAllCaps = false
            }
            actions.addView(review, LinearLayout.LayoutParams(0, -2, 1f))
            review.setOnClickListener { updateReportStatus(id, FILTER_REVIEWED) }
        }
        val moderate = Button(this).apply {
            text = "Moderate player"
            isAllCaps = false
        }
        actions.addView(moderate, LinearLayout.LayoutParams(0, -2, 1f))
        moderate.setOnClickListener { showModerationOptions(id, targetUid, targetName) }
        card.addView(actions, matchWrap())

        reportsContainer.addView(card, LinearLayout.LayoutParams(-1, -2).apply {
            bottomMargin = dp(12)
        })
    }

    private fun updateReportStatus(reportId: String, status: String) {
        val updates = mapOf<String, Any>(
            "status" to status,
            "reviewedAt" to ServerValue.TIMESTAMP,
            "reviewedBy" to AdminLoginActivity.ADMIN_UID
        )
        database.child("playerReports").child(reportId).updateChildren(updates)
            .addOnSuccessListener {
                Toast.makeText(this, "Report marked as reviewed.", Toast.LENGTH_SHORT).show()
            }
            .addOnFailureListener {
                Toast.makeText(this, "Could not update report: ${it.localizedMessage ?: "Check database rules."}", Toast.LENGTH_LONG).show()
            }
    }

    private fun showModerationOptions(reportId: String, targetUid: String, targetName: String) {
        if (targetUid.isBlank() || targetUid == AdminLoginActivity.ADMIN_UID) {
            Toast.makeText(this, "This player cannot be moderated from this report.", Toast.LENGTH_LONG).show()
            return
        }
        val choices = arrayOf("Send warning", "Suspend for 24 hours", "Permanently ban")
        AlertDialog.Builder(this)
            .setTitle("Moderate $targetName")
            .setItems(choices) { _, index ->
                val action = when (index) {
                    0 -> "warning"
                    1 -> "suspended"
                    else -> "banned"
                }
                val expiresAt = if (action == "suspended") {
                    System.currentTimeMillis() + 24L * 60L * 60L * 1000L
                } else 0L
                AlertDialog.Builder(this)
                    .setTitle(choices[index])
                    .setMessage("Apply this action to $targetName? Please make sure you have reviewed the report details.")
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
                                updateReportStatus(reportId, FILTER_ACTION_TAKEN)
                                Toast.makeText(this, "${choices[index]} saved for $targetName.", Toast.LENGTH_LONG).show()
                            }
                            .addOnFailureListener {
                                Toast.makeText(this, "Could not save moderation action: ${it.localizedMessage ?: "Check database rules."}", Toast.LENGTH_LONG).show()
                            }
                    }
                    .show()
            }
            .setNegativeButton("Close", null)
            .show()
    }

    private fun formatDate(timestamp: Long): String {
        if (timestamp <= 0L) return "Unavailable"
        return java.text.DateFormat.getDateTimeInstance().format(java.util.Date(timestamp))
    }

    private fun matchWrap() = LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.MATCH_PARENT,
        LinearLayout.LayoutParams.WRAP_CONTENT
    )

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
}
