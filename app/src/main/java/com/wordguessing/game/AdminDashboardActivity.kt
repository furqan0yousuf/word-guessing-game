package com.wordguessing.game

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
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
    private lateinit var bulkActionsContainer: LinearLayout
    private lateinit var nameHistoryContainer: LinearLayout
    private lateinit var nameHistoryEmptyText: TextView
    private lateinit var nameHistoryActionsContainer: LinearLayout
    private lateinit var activeModerationContainer: LinearLayout
    private lateinit var activeModerationEmptyText: TextView
    private var reportsListener: ValueEventListener? = null
    private var nameHistoryListener: ValueEventListener? = null
    private var moderationListener: ValueEventListener? = null
    private var reportSnapshots: List<DataSnapshot> = emptyList()
    private var nameHistorySnapshots: List<DataSnapshot> = emptyList()
    private var moderationSnapshots: List<DataSnapshot> = emptyList()
    private var selectedFilter = FILTER_ALL
    private val selectedReportIds = linkedSetOf<String>()
    private var deletingReports = false
    private val selectedNameHistoryIds = linkedSetOf<String>()
    private var deletingNameHistory = false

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
        listenForPlayerNameHistory()
        listenForPlayerModeration()
    }

    override fun onDestroy() {
        reportsListener?.let { database.child("playerReports").removeEventListener(it) }
        nameHistoryListener?.let { database.child("playerNameHistory").removeEventListener(it) }
        moderationListener?.let { database.child("playerModeration").removeEventListener(it) }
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
            nameHistoryListener?.let { database.child("playerNameHistory").removeEventListener(it) }
            moderationListener?.let { database.child("playerModeration").removeEventListener(it) }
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

        content.addView(sectionTitle("Active account bans", dp(18)))
        activeModerationEmptyText = TextView(this).apply {
            text = "Loading active bans..."
            textSize = 13f
            setTextColor(Color.rgb(105, 119, 108))
            setPadding(0, dp(4), 0, dp(8))
        }
        content.addView(activeModerationEmptyText)
        activeModerationContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        content.addView(activeModerationContainer)

        content.addView(sectionTitle("Player reports", dp(18)))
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
        val bulkToggle = Button(this).apply {
            text = "Manage report deletions"
            isAllCaps = false
        }
        content.addView(bulkToggle, matchWrap())
        bulkActionsContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(4), 0, dp(6))
            visibility = View.GONE
        }
        content.addView(bulkActionsContainer, matchWrap())
        bulkToggle.setOnClickListener {
            val show = bulkActionsContainer.visibility != View.VISIBLE
            bulkActionsContainer.visibility = if (show) View.VISIBLE else View.GONE
            bulkToggle.text = if (show) "Hide report deletion tools" else "Manage report deletions"
        }

        emptyText = TextView(this).apply {
            text = "Loading reports..."
            textSize = 14f
            setTextColor(Color.rgb(105, 119, 108))
            setPadding(0, dp(18), 0, dp(18))
        }
        content.addView(emptyText)
        reportsContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(reportsContainer)

        content.addView(sectionTitle("Player Name Review", dp(18)))
        val nameHistoryToggle = Button(this).apply {
            text = "Show player name history"
            isAllCaps = false
        }
        content.addView(nameHistoryToggle, matchWrap())
        val nameHistoryDescription = TextView(this).apply {
            text = "Review the display names used in every recorded game, including games that have ended. Expand an entry to see its game details."
            textSize = 13f
            setTextColor(Color.rgb(105, 119, 108))
            setPadding(0, 0, 0, dp(10))
        }.also { it.visibility = View.GONE }
        nameHistoryDescription.also { content.addView(it, matchWrap()) }
        nameHistoryEmptyText = TextView(this).apply {
            text = "Loading player name history..."
            textSize = 14f
            setTextColor(Color.rgb(105, 119, 108))
            setPadding(0, dp(12), 0, dp(12))
        }
        val nameHistoryActions = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(nameHistoryActions, matchWrap())
        nameHistoryActionsContainer = nameHistoryActions
        content.addView(nameHistoryEmptyText)
        nameHistoryContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        content.addView(nameHistoryContainer)
        nameHistoryActions.visibility = View.GONE
        nameHistoryEmptyText.visibility = View.GONE
        nameHistoryContainer.visibility = View.GONE
        nameHistoryToggle.setOnClickListener {
            val show = nameHistoryContainer.visibility != View.VISIBLE
            val visibility = if (show) View.VISIBLE else View.GONE
            nameHistoryDescription.visibility = visibility
            nameHistoryActions.visibility = visibility
            nameHistoryEmptyText.visibility = visibility
            nameHistoryContainer.visibility = visibility
            nameHistoryToggle.text = if (show) "Hide player name history" else "Show player name history"
        }

        scroll.addView(content)
        setContentView(scroll)
        renderFilters()
        renderBulkActions()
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
                renderBulkActions()
            }
        }
    }

    private fun renderBulkActions() {
        if (!::bulkActionsContainer.isInitialized) return
        bulkActionsContainer.removeAllViews()
        val shownIds = (if (selectedFilter == FILTER_ALL) reportSnapshots else reportSnapshots.filter { reportStatus(it) == selectedFilter }).mapNotNull { it.key }
        val row1 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val selectAll = Button(this).apply { text = "Select all shown"; isAllCaps = false }
        val clear = Button(this).apply { text = "Clear selection"; isAllCaps = false }
        row1.addView(selectAll, LinearLayout.LayoutParams(0, -2, 1f))
        row1.addView(clear, LinearLayout.LayoutParams(0, -2, 1f))
        bulkActionsContainer.addView(row1, matchWrap())
        selectAll.setOnClickListener { selectedReportIds.addAll(shownIds); renderReports(); renderBulkActions() }
        clear.setOnClickListener { selectedReportIds.clear(); renderReports(); renderBulkActions() }
        val row2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val deleteSelected = Button(this).apply { text = "Delete selected (${selectedReportIds.size})"; isAllCaps = false; isEnabled = selectedReportIds.isNotEmpty() && !deletingReports }
        val deleteAll = Button(this).apply { text = "Delete ALL reports"; isAllCaps = false; isEnabled = reportSnapshots.isNotEmpty() && !deletingReports }
        row2.addView(deleteSelected, LinearLayout.LayoutParams(0, -2, 1f))
        row2.addView(deleteAll, LinearLayout.LayoutParams(0, -2, 1f))
        bulkActionsContainer.addView(row2, matchWrap())
        deleteSelected.setOnClickListener { confirmDeleteReports(selectedReportIds.toList(), "selected reports") }
        deleteAll.setOnClickListener { confirmDeleteReports(reportSnapshots.mapNotNull { it.key }, "ALL ${reportSnapshots.size} reports") }
        bulkActionsContainer.addView(TextView(this).apply { text = "Selected: ${selectedReportIds.size}. Delete all removes every report, even outside the current filter."; textSize = 11f; setTextColor(Color.rgb(125, 75, 55)); setPadding(dp(3), dp(4), dp(3), dp(4)) })
    }

    private fun confirmDeleteReports(ids: List<String>, description: String) {
        val uniqueIds = ids.distinct().filter { it.isNotBlank() }
        if (uniqueIds.isEmpty() || deletingReports) return
        AlertDialog.Builder(this).setTitle("Permanently delete reports?")
            .setMessage("Permanently delete ${uniqueIds.size} $description? This cannot be undone. Player moderation records will not be deleted.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Delete") { _, _ -> deleteReports(uniqueIds) }
            .show()
    }

    private fun deleteReports(ids: List<String>) {
        if (deletingReports || ids.isEmpty()) return
        deletingReports = true
        renderBulkActions()
        var remaining = ids.size
        var deleted = 0
        val failures = mutableListOf<String>()
        ids.forEach { id ->
            database.child("playerReports").child(id).removeValue()
                .addOnSuccessListener { deleted++; remaining--; finishReportDeletion(remaining, deleted, failures) }
                .addOnFailureListener { error -> failures.add(id); remaining--; finishReportDeletion(remaining, deleted, failures); Toast.makeText(this, "Could not delete a report: ${error.localizedMessage ?: "Check Firebase rules."}", Toast.LENGTH_LONG).show() }
        }
    }

    private fun finishReportDeletion(remaining: Int, deleted: Int, failures: List<String>) {
        if (remaining != 0 || isFinishing || isDestroyed) return
        deletingReports = false
        selectedReportIds.clear()
        renderBulkActions()
        val message = if (failures.isEmpty()) "$deleted report(s) deleted." else "$deleted deleted; ${failures.size} could not be deleted. Please retry."
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }

    private fun listenForReports() {
        reportsListener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                if (isFinishing || isDestroyed) return
                reportSnapshots = snapshot.children.sortedByDescending {
                    it.child("reportedAt").getValue(Long::class.java) ?: 0L
                }
                selectedReportIds.retainAll(reportSnapshots.mapNotNull { it.key }.toSet())
                updateOverview()
                renderReports()
                renderBulkActions()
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

        val select = CheckBox(this).apply {
            text = "Select this report"
            textSize = 12f
            isChecked = selectedReportIds.contains(id)
            setOnCheckedChangeListener { _, checked ->
                if (checked) selectedReportIds.add(id) else selectedReportIds.remove(id)
                renderBulkActions()
            }
        }
        card.addView(select)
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
                requestModerationReason(targetName, choices[index]) { reason ->
                    val record = mapOf<String, Any>(
                        "uid" to targetUid,
                        "name" to targetName,
                        "action" to action,
                        "reason" to reason,
                        "updatedAt" to ServerValue.TIMESTAMP,
                        "updatedBy" to AdminLoginActivity.ADMIN_UID,
                        "expiresAt" to expiresAt
                    )
                    database.child("playerModeration").child(targetUid).setValue(record)
                        .addOnSuccessListener {
                            createPlayerNotification(targetUid, targetName, action, reason)
                            updateReportStatus(reportId, FILTER_ACTION_TAKEN)
                            Toast.makeText(this, "${choices[index]} saved for $targetName.", Toast.LENGTH_LONG).show()
                        }
                        .addOnFailureListener {
                            Toast.makeText(this, "Could not save moderation action: ${it.localizedMessage ?: "Check database rules."}", Toast.LENGTH_LONG).show()
                        }
                }
            }
            .setNegativeButton("Close", null)
            .show()
    }



    private fun requestModerationReason(
        playerName: String,
        actionLabel: String,
        onConfirm: (String) -> Unit
    ) {
        val input = EditText(this).apply {
            hint = "Explain the reason for this action"
            minLines = 3
            maxLines = 5
            inputType = android.text.InputType.TYPE_CLASS_TEXT or
                android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or
                android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle("$actionLabel — $playerName")
            .setMessage("Enter a clear reason. The player will see this explanation before acknowledging the notice.")
            .setView(input)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Continue", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val reason = input.text.toString().trim()
                if (reason.isBlank()) {
                    input.error = "Please enter a reason."
                } else {
                    dialog.dismiss()
                    onConfirm(reason)
                }
            }
        }
        dialog.show()
    }

    private fun createPlayerNotification(uid: String, playerName: String, action: String, reason: String) {
        if (uid.isBlank()) return
        val notificationId = database.child("playerNotifications").child(uid).push().key ?: return
        val title = when (action) {
            "warning" -> "Community Guidelines Warning"
            "suspended" -> "Account suspended"
            "banned" -> "Account banned"
            else -> "FySi moderation notice"
        }
        val message = when (action) {
            "warning" -> "You received a warning. $reason"
            "suspended" -> "Your account has been suspended for 24 hours. $reason"
            "banned" -> "Your account has been permanently banned from FySi. $reason"
            else -> reason
        }
        val data = mapOf<String, Any>(
            "title" to title,
            "message" to message,
            "type" to action,
            "createdAt" to ServerValue.TIMESTAMP,
            "read" to false
        )
        database.child("playerNotifications").child(uid).child(notificationId).setValue(data)
            .addOnFailureListener {
                Toast.makeText(this, "Moderation was saved, but the player notification could not be delivered. Check Firebase rules.", Toast.LENGTH_LONG).show()
            }
    }

    private fun listenForPlayerModeration() {
        moderationListener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                if (isFinishing || isDestroyed) return
                moderationSnapshots = snapshot.children
                    .filter { entry ->
                        val action = entry.child("action").getValue(String::class.java)
                        val expiresAt = entry.child("expiresAt").getValue(Long::class.java) ?: 0L
                        action == "banned" || (action == "suspended" && (expiresAt == 0L || expiresAt > System.currentTimeMillis()))
                    }
                    .sortedByDescending { it.child("updatedAt").getValue(Long::class.java) ?: 0L }
                renderActiveModeration()
            }

            override fun onCancelled(error: DatabaseError) {
                if (!isFinishing && !isDestroyed) {
                    activeModerationEmptyText.text = "Could not load active bans. Check playerModeration Firebase rules."
                    Toast.makeText(this@AdminDashboardActivity, error.message, Toast.LENGTH_LONG).show()
                }
            }
        }
        database.child("playerModeration").addValueEventListener(moderationListener!!)
    }

    private fun renderActiveModeration() {
        if (!::activeModerationContainer.isInitialized) return
        activeModerationContainer.removeAllViews()
        activeModerationEmptyText.visibility = if (moderationSnapshots.isEmpty()) View.VISIBLE else View.GONE
        activeModerationEmptyText.text = if (moderationSnapshots.isEmpty()) {
            "No active account suspensions or permanent bans."
        } else {
            ""
        }

        moderationSnapshots.forEach { entry ->
            val uid = entry.key ?: return@forEach
            val name = entry.child("name").getValue(String::class.java) ?: "Unknown player"
            val action = entry.child("action").getValue(String::class.java) ?: return@forEach
            val reason = entry.child("reason").getValue(String::class.java).orEmpty()
            val expiresAt = entry.child("expiresAt").getValue(Long::class.java) ?: 0L
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12), dp(9), dp(12), dp(9))
                setBackgroundColor(Color.WHITE)
            }
            card.addView(TextView(this).apply {
                text = "$name — " + if (action == "banned") "Permanently banned" else "Suspended for 24 hours"
                textSize = 14f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.rgb(53, 75, 63))
            })
            if (action == "suspended" && expiresAt > 0L) {
                card.addView(TextView(this).apply {
                    text = "Ends: ${formatDate(expiresAt)}"
                    textSize = 12f
                    setTextColor(Color.rgb(105, 119, 108))
                })
            }
            if (reason.isNotBlank()) {
                card.addView(TextView(this).apply {
                    text = "Reason: $reason"
                    textSize = 12f
                    setTextColor(Color.rgb(105, 119, 108))
                })
            }
            val unban = Button(this).apply {
                text = "Unban player"
                isAllCaps = false
            }
            card.addView(unban, matchWrap())
            unban.setOnClickListener { confirmUnbanPlayer(uid, name) }
            activeModerationContainer.addView(card, LinearLayout.LayoutParams(-1, -2).apply {
                bottomMargin = dp(8)
            })
        }
    }

    private fun confirmUnbanPlayer(uid: String, playerName: String) {
        AlertDialog.Builder(this)
            .setTitle("Unban $playerName?")
            .setMessage("This will remove the account suspension or permanent ban. No warning will be sent.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Unban") { _, _ ->
                database.child("playerModeration").child(uid).removeValue()
                    .addOnSuccessListener {
                        Toast.makeText(this, "$playerName has been unbanned and can join online games again.", Toast.LENGTH_LONG).show()
                    }
                    .addOnFailureListener {
                        Toast.makeText(this, "Could not unban player: ${it.localizedMessage ?: "Check Firebase rules."}", Toast.LENGTH_LONG).show()
                    }
            }
            .show()
    }

    private fun renderNameHistoryActions() {
        if (!::nameHistoryActionsContainer.isInitialized) return
        nameHistoryActionsContainer.removeAllViews()
        val ids = nameHistorySnapshots.mapNotNull { it.key }
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val selectAll = Button(this).apply { text = "Select all"; isAllCaps = false }
        val clear = Button(this).apply { text = "Clear selection"; isAllCaps = false }
        row.addView(selectAll, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(clear, LinearLayout.LayoutParams(0, -2, 1f))
        nameHistoryActionsContainer.addView(row, matchWrap())
        selectAll.setOnClickListener { selectedNameHistoryIds.addAll(ids); renderPlayerNameHistory() }
        clear.setOnClickListener { selectedNameHistoryIds.clear(); renderPlayerNameHistory() }
        val row2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val deleteSelected = Button(this).apply {
            text = "Delete selected (${selectedNameHistoryIds.size})"; isAllCaps = false
            isEnabled = selectedNameHistoryIds.isNotEmpty() && !deletingNameHistory
        }
        val deleteAll = Button(this).apply {
            text = "Delete all reviews"; isAllCaps = false
            isEnabled = ids.isNotEmpty() && !deletingNameHistory
        }
        row2.addView(deleteSelected, LinearLayout.LayoutParams(0, -2, 1f))
        row2.addView(deleteAll, LinearLayout.LayoutParams(0, -2, 1f))
        nameHistoryActionsContainer.addView(row2, matchWrap())
        deleteSelected.setOnClickListener { confirmDeleteNameHistory(selectedNameHistoryIds.toList(), "selected reviews") }
        deleteAll.setOnClickListener { confirmDeleteNameHistory(ids, "all ${ids.size} reviews") }
    }

    private fun confirmDeleteNameHistory(ids: List<String>, description: String) {
        val valid = ids.distinct().filter { it.isNotBlank() }
        if (valid.isEmpty() || deletingNameHistory) return
        AlertDialog.Builder(this)
            .setTitle("Permanently delete name reviews?")
            .setMessage("Delete ${valid.size} $description? This removes only the history entries. It does not delete player accounts, reports, or moderation records.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Delete") { _, _ -> deleteNameHistory(valid) }
            .show()
    }

    private fun deleteNameHistory(ids: List<String>) {
        if (deletingNameHistory || ids.isEmpty()) return
        deletingNameHistory = true
        renderNameHistoryActions()
        var remaining = ids.size
        var deleted = 0
        var failed = 0
        ids.forEach { id ->
            database.child("playerNameHistory").child(id).removeValue()
                .addOnSuccessListener { deleted++; remaining--; finishNameHistoryDelete(remaining, deleted, failed) }
                .addOnFailureListener { failed++; remaining--; finishNameHistoryDelete(remaining, deleted, failed) }
        }
    }

    private fun finishNameHistoryDelete(remaining: Int, deleted: Int, failed: Int) {
        if (remaining != 0 || isFinishing || isDestroyed) return
        deletingNameHistory = false
        selectedNameHistoryIds.clear()
        renderPlayerNameHistory()
        Toast.makeText(this, "$deleted review(s) deleted; $failed failed.", Toast.LENGTH_LONG).show()
    }

    private fun listenForPlayerNameHistory() {
        nameHistoryListener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                if (isFinishing || isDestroyed) return
                nameHistorySnapshots = snapshot.children.sortedByDescending {
                    it.child("joinedAt").getValue(Long::class.java) ?: 0L
                }
                renderPlayerNameHistory()
                renderNameHistoryActions()
            }

            override fun onCancelled(error: DatabaseError) {
                if (!isFinishing && !isDestroyed) {
                    nameHistoryEmptyText.visibility = View.VISIBLE
                    nameHistoryEmptyText.text =
                        "Could not load player name history. Check the playerNameHistory Firebase rules."
                    Toast.makeText(
                        this@AdminDashboardActivity,
                        error.message,
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
        database.child("playerNameHistory").addValueEventListener(nameHistoryListener!!)
    }

    private fun renderPlayerNameHistory() {
        if (!::nameHistoryContainer.isInitialized) return
        nameHistoryContainer.removeAllViews()
        nameHistoryEmptyText.visibility =
            if (nameHistorySnapshots.isEmpty()) View.VISIBLE else View.GONE
        nameHistoryEmptyText.text =
            if (nameHistorySnapshots.isEmpty()) {
                "No player name history yet. New games will appear here."
            } else {
                ""
            }

        renderNameHistoryActions()
        nameHistorySnapshots.forEach { entry ->
            val playerUid = entry.child("playerUid").getValue(String::class.java).orEmpty()
            val playerName = entry.child("playerName").getValue(String::class.java) ?: "Unknown player"
            val gameCode = entry.child("gameCode").getValue(String::class.java) ?: "—"
            val gameCreatedAt = entry.child("gameCreatedAt").getValue(Long::class.java) ?: 0L
            val joinedAt = entry.child("joinedAt").getValue(Long::class.java) ?: 0L
            val roomType = entry.child("roomType").getValue(String::class.java) ?: "unknown"

            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(14), dp(12), dp(14), dp(12))
                setBackgroundColor(Color.WHITE)
            }
            fun addLine(parent: LinearLayout, value: String, bold: Boolean = false) {
                parent.addView(TextView(this).apply {
                    text = value
                    textSize = 13f
                    setTextColor(Color.rgb(53, 75, 63))
                    if (bold) typeface = Typeface.DEFAULT_BOLD
                    setPadding(0, dp(3), 0, dp(3))
                })
            }

            val entryId = entry.key ?: return@forEach
            val select = CheckBox(this).apply {
                text = "Select this review"
                isChecked = selectedNameHistoryIds.contains(entryId)
                setOnCheckedChangeListener { _, checked ->
                    if (checked) selectedNameHistoryIds.add(entryId) else selectedNameHistoryIds.remove(entryId)
                    renderNameHistoryActions()
                }
            }
            card.addView(select)
            addLine(card, playerName, true)
            addLine(card, "Game: ${formatDate(gameCreatedAt)}")
            addLine(card, "Joined: ${formatDate(joinedAt)}")

            val details = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                visibility = View.GONE
                setPadding(dp(8), dp(7), dp(8), dp(7))
                setBackgroundColor(Color.rgb(246, 248, 245))
            }
            addLine(details, "PLAYER & GAME DETAILS", true)
            addLine(details, "Player name: $playerName")
            addLine(details, "Player UID: ${playerUid.ifBlank { "Unavailable" }}")
            addLine(details, "Game code: $gameCode")
            addLine(details, "Room type: ${roomType.replaceFirstChar { it.uppercase() }}")
            addLine(details, "Game created: ${formatDate(gameCreatedAt)}")
            addLine(details, "Player joined: ${formatDate(joinedAt)}")
            card.addView(details)

            val expand = Button(this).apply {
                text = "Show details"
                isAllCaps = false
            }
            card.addView(expand, matchWrap())
            expand.setOnClickListener {
                val show = details.visibility != View.VISIBLE
                details.visibility = if (show) View.VISIBLE else View.GONE
                expand.text = if (show) "Hide details" else "Show details"
            }

            val moderate = Button(this).apply {
                text = "Warn / suspend / ban"
                isAllCaps = false
            }
            card.addView(moderate, matchWrap())
            moderate.setOnClickListener {
                showNameHistoryModerationOptions(playerUid, playerName)
            }

            nameHistoryContainer.addView(card, LinearLayout.LayoutParams(-1, -2).apply {
                bottomMargin = dp(10)
            })
        }
    }

    private fun showNameHistoryModerationOptions(playerUid: String, playerName: String) {
        if (playerUid.isBlank() || playerUid == AdminLoginActivity.ADMIN_UID) {
            Toast.makeText(this, "This player cannot be moderated.", Toast.LENGTH_LONG).show()
            return
        }
        val choices = arrayOf("Send warning", "Suspend for 24 hours", "Permanently ban")
        AlertDialog.Builder(this)
            .setTitle("Moderate $playerName")
            .setItems(choices) { _, index ->
                val action = when (index) {
                    0 -> "warning"
                    1 -> "suspended"
                    else -> "banned"
                }
                val expiresAt = if (action == "suspended") {
                    System.currentTimeMillis() + 24L * 60L * 60L * 1000L
                } else 0L
                requestModerationReason(playerName, choices[index]) { reason ->
                    val record = mapOf<String, Any>(
                        "uid" to playerUid,
                        "name" to playerName,
                        "action" to action,
                        "reason" to reason,
                        "updatedAt" to ServerValue.TIMESTAMP,
                        "updatedBy" to AdminLoginActivity.ADMIN_UID,
                        "expiresAt" to expiresAt
                    )
                    database.child("playerModeration").child(playerUid).setValue(record)
                        .addOnSuccessListener {
                            createPlayerNotification(playerUid, playerName, action, reason)
                            Toast.makeText(
                                this,
                                "${choices[index]} saved for $playerName.",
                                Toast.LENGTH_LONG
                            ).show()
                        }
                        .addOnFailureListener {
                            Toast.makeText(
                                this,
                                "Could not save moderation action: ${it.localizedMessage ?: "Check database rules."}",
                                Toast.LENGTH_LONG
                            ).show()
                        }
                }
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
