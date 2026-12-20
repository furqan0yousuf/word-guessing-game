package com.wordguessing.game

import android.app.Activity
import android.content.ClipData
import android.app.AlertDialog
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Color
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
import com.google.firebase.database.ValueEventListener

class GameWaitingActivity : Activity() {

    private val database = FirebaseDatabase.getInstance()
    private val auth = FirebaseAuth.getInstance()

    private var gameCode = "------"

    // Maximum active players.
    private var playerCount = 2

    // Maximum total people in the room.
    private var roomCapacity = 2

    // Whole-word guesses for waiting players.
    private var waitingPlayerGuesses = 2

    private var wordSelection = "Random Word"
    private var manualWord = ""
    private var category = "Random"
    private var secondsPerTurn = 20
    private var totalTurns = 0

    private var nextWordMaster =
        "Winner becomes Word Master"

    private var playerName = "Player 1"
    private var password = ""
    private var isHost = true

    private lateinit var playersText: TextView
    private lateinit var moderationContainer: LinearLayout
    private lateinit var joinedTitle: TextView
    private lateinit var activeTitle: TextView
    private lateinit var waitingTitle: TextView
    private lateinit var statusText: TextView
    private lateinit var startButton: Button

    private var gameListener: ValueEventListener? = null

    // Prevent duplicate navigation to the game screen.
    private var openingOnlineGame = false

    // Prevent repeated start requests while Firebase is checked.
    private var checkingStart = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        readIntentData()
        buildScreen()
        registerDisconnectCleanup()
        listenToGame()
    }

    private fun registerDisconnectCleanup() {
        val uid = auth.currentUser?.uid ?: return

        database.getReference("games")
            .child(gameCode)
            .child("players")
            .child(uid)
            .onDisconnect()
            .removeValue()
    }

    /**
     * If the host disappears because of a lost connection, transfer
     * ownership to the earliest remaining player. If nobody remains,
     * remove the abandoned waiting room.
     */
    private fun repairWaitingRoomHost(snapshot: DataSnapshot) {
        if (!snapshot.exists()) return

        val currentStatus = snapshot.child("status")
            .getValue(String::class.java) ?: "waiting"

        if (currentStatus != "waiting") return

        val hostUid = snapshot.child("hostUid")
            .getValue(String::class.java).orEmpty()

        val playersSnapshot = snapshot.child("players")
        val hostStillPresent = if (hostUid.isNotBlank()) {
            playersSnapshot.child(hostUid).exists()
        } else {
            playersSnapshot.children.any {
                it.child("isHost")
                    .getValue(Boolean::class.java) == true
            }
        }

        if (hostStillPresent) return

        database.getReference("games")
            .child(gameCode)
            .runTransaction(
                object : com.google.firebase.database.Transaction.Handler {

                    override fun doTransaction(
                        data: com.google.firebase.database.MutableData
                    ): com.google.firebase.database.Transaction.Result {
                        if (
                            data.child("status")
                                .getValue(String::class.java) != "waiting"
                        ) {
                            return com.google.firebase.database.Transaction.abort()
                        }

                        val players = data.child("players")
                        val storedHostUid = data.child("hostUid")
                            .getValue(String::class.java).orEmpty()

                        val storedHostPresent = if (storedHostUid.isNotBlank()) {
                            players.child(storedHostUid).value != null
                        } else {
                            players.children.any {
                                it.child("isHost")
                                    .getValue(Boolean::class.java) == true
                            }
                        }

                        if (storedHostPresent) {
                            return com.google.firebase.database.Transaction.abort()
                        }

                        val remaining = players.children
                            .sortedBy {
                                it.child("joinedAt")
                                    .getValue(Long::class.java) ?: 0L
                            }

                        if (remaining.isEmpty()) {
                            data.value = null
                            return com.google.firebase.database.Transaction.success(data)
                        }

                        val newHost = remaining.first()
                        val newHostUid = newHost.key
                            ?: return com.google.firebase.database.Transaction.abort()

                        val newHostName = newHost.child("name")
                            .getValue(String::class.java) ?: "Player"

                        data.child("hostUid").value = newHostUid
                        data.child("hostName").value = newHostName

                        for (player in remaining) {
                            player.child("isHost").value =
                                player.key == newHostUid
                        }

                        data.child("hostDisconnectedAt").value = null

                        return com.google.firebase.database.Transaction.success(data)
                    }

                    override fun onComplete(
                        error: com.google.firebase.database.DatabaseError?,
                        committed: Boolean,
                        currentData: DataSnapshot?
                    ) {
                        // The new host refreshes the public listing from the
                        // committed room state; an empty room removes its listing.
                        if (committed && error == null) {
                            if (currentData == null || !currentData.exists()) {
                                PublicGameListings.remove(database, gameCode)
                            } else {
                                PublicGameListings.syncWaitingRoom(
                                    database, gameCode, currentData
                                )
                            }
                        }
                    }
                },
                false
            )
    }

    private fun readIntentData() {
        gameCode = intent.getStringExtra("gameCode") ?: "------"

        playerCount = intent.getIntExtra("playerCount", 2)

        roomCapacity = intent.getIntExtra(
            "roomCapacity",
            playerCount
        )

        waitingPlayerGuesses = intent.getIntExtra(
            "waitingPlayerGuesses",
            2
        )

        wordSelection =
            intent.getStringExtra("wordSelection") ?: "Random Word"

        manualWord =
            intent.getStringExtra("manualWord") ?: ""

        category =
            intent.getStringExtra("category") ?: "Random"

        secondsPerTurn =
            intent.getIntExtra("secondsPerTurn", 20)

        totalTurns =
            intent.getIntExtra("totalTurns", 0)

        nextWordMaster =
            intent.getStringExtra("nextWordMaster")
                ?: "Winner becomes Word Master"

        playerName =
            intent.getStringExtra("playerName") ?: "Player 1"

        password =
            intent.getStringExtra("password") ?: ""

        isHost =
            intent.getBooleanExtra("isHost", true)
    }

    private fun buildScreen() {
        ElegantUi.prepare(this)
        val (scrollView, layout) = ElegantUi.page(this)

        layout.addView(ElegantUi.header(this) { confirmLeaveGame() })
        NotificationBell.addToLayout(this, layout)
        layout.addView(ElegantUi.intro(
            this,
            "Your room is ready.",
            "Share the code with friends and get everyone together."
        ))

        layout.addView(ElegantUi.section(this, "01", "Invite players"), ElegantUi.params(this, 2))
        val inviteCard = ElegantUi.card(this)
        inviteCard.addView(ElegantUi.label(this, "GAME CODE"))
        val codeText = ElegantUi.text(this, gameCode, 30f, ElegantUi.forest, android.graphics.Typeface.BOLD).apply {
            gravity = android.view.Gravity.CENTER
            letterSpacing = 0.16f
            setPadding(0, ElegantUi.dp(this@GameWaitingActivity, 8), 0, ElegantUi.dp(this@GameWaitingActivity, 10))
        }
        inviteCard.addView(codeText)
        val copyButton = Button(this).apply { text = "Copy game code" }
        ElegantUi.styleButton(this, copyButton, false)
        inviteCard.addView(copyButton)
        copyButton.setOnClickListener {
            val clipboard = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText("Game Code", gameCode))
            Toast.makeText(this, "Game code copied.", Toast.LENGTH_SHORT).show()
        }
        layout.addView(inviteCard, ElegantUi.params(this, 10))

        layout.addView(ElegantUi.section(this, "02", "Room status"), ElegantUi.params(this, 24))
        val roomCard = ElegantUi.card(this)
        joinedTitle = ElegantUi.text(this, "", 16f, ElegantUi.forest, android.graphics.Typeface.BOLD)
        roomCard.addView(joinedTitle)
        activeTitle = ElegantUi.text(this, "", 14f, ElegantUi.body).apply {
            setPadding(0, ElegantUi.dp(this@GameWaitingActivity, 7), 0, 0)
        }
        roomCard.addView(activeTitle)
        waitingTitle = ElegantUi.text(this, "", 14f, ElegantUi.body).apply {
            setPadding(0, ElegantUi.dp(this@GameWaitingActivity, 4), 0, 0)
        }
        roomCard.addView(waitingTitle)
        roomCard.addView(ElegantUi.label(this, "PLAYERS"))
        playersText = ElegantUi.text(this, "", 15f, ElegantUi.forest)
        roomCard.addView(playersText)
        moderationContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, ElegantUi.dp(this@GameWaitingActivity, 10), 0, 0)
        }
        roomCard.addView(moderationContainer)
        layout.addView(roomCard, ElegantUi.params(this, 10))

        layout.addView(ElegantUi.section(this, "03", "Game settings"), ElegantUi.params(this, 24))
        val settingsCard = ElegantUi.card(this)
        val settingsText = ElegantUi.text(this, buildSettingsText(), 14f, ElegantUi.body)
        settingsText.setLineSpacing(ElegantUi.dp(this, 4).toFloat(), 1f)
        settingsCard.addView(settingsText)
        val ruleText = ElegantUi.text(
            this,
            "Players marked Active participate in the current game. Players marked Waiting are in the room and can participate in future rounds.",
            12f,
            ElegantUi.body
        ).apply {
            setPadding(0, ElegantUi.dp(this@GameWaitingActivity, 14), 0, 0)
        }
        settingsCard.addView(ruleText)
        layout.addView(settingsCard, ElegantUi.params(this, 10))

        statusText = ElegantUi.text(this, "", 14f, ElegantUi.forest, android.graphics.Typeface.BOLD).apply {
            gravity = android.view.Gravity.CENTER
            setPadding(ElegantUi.dp(this@GameWaitingActivity, 8), ElegantUi.dp(this@GameWaitingActivity, 14), ElegantUi.dp(this@GameWaitingActivity, 8), ElegantUi.dp(this@GameWaitingActivity, 14))
        }
        layout.addView(statusText, ElegantUi.params(this, 12))

        startButton = Button(this).apply {
            text = "Start game  →"
            visibility = if (isHost) View.VISIBLE else View.GONE
        }
        ElegantUi.styleButton(this, startButton, true)
        layout.addView(startButton, ElegantUi.params(this, 8))
        startButton.setOnClickListener { startGame() }

        val leaveButton = Button(this).apply { text = "Leave game" }
        ElegantUi.styleButton(this, leaveButton, false)
        layout.addView(leaveButton, ElegantUi.params(this, 10))
        leaveButton.setOnClickListener { confirmLeaveGame() }

        setContentView(scrollView)
    }

    private fun buildSettingsText(): String {
        val timeText =
            if (secondsPerTurn == 0) {
                "Unlimited"
            } else {
                "$secondsPerTurn seconds"
            }

        val turnsText =
            if (totalTurns == 0) {
                "Unlimited"
            } else {
                "$totalTurns turns"
            }

        return """
            Maximum Active Players: $playerCount
            Maximum Room Players: $roomCapacity
            Waiting Player Guesses: $waitingPlayerGuesses
            Word Selection: $wordSelection
            Category: $category
            Time per Turn: $timeText
            Total Turns: $turnsText
            Next Word Master: $nextWordMaster
        """.trimIndent()
    }

    private fun listenToGame() {
        val gameReference = database
            .getReference("games")
            .child(gameCode)

        gameListener = object : ValueEventListener {

            override fun onDataChange(snapshot: DataSnapshot) {
                // Ignore callbacks after navigation has started.
                if (
                    openingOnlineGame ||
                    isFinishing ||
                    isDestroyed
                ) {
                    return
                }

                if (!snapshot.exists()) {
                    Toast.makeText(
                        this@GameWaitingActivity,
                        "Game no longer exists.",
                        Toast.LENGTH_LONG
                    ).show()

                    finish()
                    return
                }

                val currentUid = auth.currentUser?.uid.orEmpty()
                if (currentUid.isNotBlank() && !snapshot.child("players").child(currentUid).exists()) {
                    Toast.makeText(
                        this@GameWaitingActivity,
                        "You were removed from this room by the host.",
                        Toast.LENGTH_LONG
                    ).show()
                    finish()
                    return
                }

                val status = snapshot
                    .child("status")
                    .getValue(String::class.java)
                    ?: "waiting"

                if (status == "playing") {
                    openOnlineGame(snapshot)
                    return
                }

                // Refresh settings from Firebase.
                playerCount = snapshot
                    .child("maxPlayers")
                    .getValue(Int::class.java)
                    ?: playerCount

                roomCapacity = snapshot
                    .child("roomCapacity")
                    .getValue(Int::class.java)
                    ?: playerCount

                waitingPlayerGuesses = snapshot
                    .child("waitingPlayerGuesses")
                    .getValue(Int::class.java)
                    ?: 2

                updateStatus(snapshot)
                updatePlayerDisplay(snapshot)
                PublicGameListings.syncWaitingRoom(database, gameCode, snapshot)
                repairWaitingRoomHost(snapshot)
            }

            override fun onCancelled(error: DatabaseError) {
                if (!openingOnlineGame && !isFinishing) {
                    statusText.text = "Unable to read game room."
                }
            }
        }

        gameReference.addValueEventListener(gameListener!!)
    }

    private fun updatePlayerDisplay(snapshot: DataSnapshot) {
        val players = snapshot.child("players")

        var totalPlayers = 0
        var activePlayers = 0
        var waitingPlayers = 0

        val text = StringBuilder()

        // Sort players by joinedAt so the display follows join order.
        val playerList = players.children
            .toList()
            .sortedBy {
                it.child("joinedAt")
                    .getValue(Long::class.java) ?: 0L
            }

        for (player in playerList) {
            totalPlayers++

            val name = player
                .child("name")
                .getValue(String::class.java)
                ?: "Player"

            val playerIsHost = player
                .child("isHost")
                .getValue(Boolean::class.java)
                ?: false

            val isActive = player
                .child("isActive")
                .getValue(Boolean::class.java)
                ?: (activePlayers < playerCount)

            if (isActive) {
                activePlayers++

                text.append("🟢 ")
                text.append(name)

                if (playerIsHost) {
                    text.append(" (Host)")
                }

                text.append(" — Active")
            } else {
                waitingPlayers++

                text.append("🟡 ")
                text.append(name)

                if (playerIsHost) {
                    text.append(" (Host)")
                }

                text.append(" — Waiting")
            }

            text.append("\n")
        }

        joinedTitle.text =
            "Total Joined: $totalPlayers / $roomCapacity"

        activeTitle.text =
            "Active Players: $activePlayers / $playerCount"

        waitingTitle.text =
            "Waiting Players: $waitingPlayers / " +
            "${roomCapacity - playerCount}"

        playersText.text =
            if (text.isEmpty()) {
                "No players yet."
            } else {
                text.toString().trim()
            }

        // Host-only room moderation controls.
        moderationContainer.removeAllViews()
        for (player in playerList) {
            val targetUid = player.key ?: continue
            if (targetUid == auth.currentUser?.uid) continue
            val targetName = player.child("name").getValue(String::class.java) ?: "Player"
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val nameLabel = ElegantUi.text(this, targetName, 14f, ElegantUi.forest)
            row.addView(nameLabel, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            val optionsButton = Button(this).apply {
                setText("⚙")
                textSize = 17f
                minWidth = ElegantUi.dp(this@GameWaitingActivity, 42)
                contentDescription = "Options for $targetName"
            }
            ElegantUi.styleButton(this, optionsButton, false)
            optionsButton.setOnClickListener { showPlayerOptions(targetUid, targetName) }
            row.addView(optionsButton)
            moderationContainer.addView(row, ElegantUi.params(this, 5))
        }

        if (isHost) {
            val bannedPlayers = snapshot.child("bannedPlayers").children.toList()
                .filter { it.child("bannedAt").value != null }
            if (bannedPlayers.isNotEmpty()) {
                moderationContainer.addView(
                    ElegantUi.label(this, "BANNED FROM THIS ROOM"),
                    ElegantUi.params(this, 12)
                )
                for (bannedPlayer in bannedPlayers) {
                    val bannedUid = bannedPlayer.key ?: continue
                    val bannedName = bannedPlayer.child("name").getValue(String::class.java) ?: "Former player"
                    val row = LinearLayout(this).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                    }
                    val nameLabel = ElegantUi.text(this, bannedName, 14f, ElegantUi.body)
                    row.addView(nameLabel, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                    val optionsButton = Button(this).apply {
                        setText("⚙")
                        textSize = 17f
                        minWidth = ElegantUi.dp(this@GameWaitingActivity, 42)
                        contentDescription = "Options for banned player $bannedName"
                    }
                    ElegantUi.styleButton(this, optionsButton, false)
                    optionsButton.setOnClickListener { showBannedPlayerOptions(bannedUid, bannedName) }
                    row.addView(optionsButton)
                    moderationContainer.addView(row, ElegantUi.params(this, 5))
                }
            }
        }

        // Refresh displayed settings.
        findSettingsTextView()?.text = buildSettingsText()
    }

    private fun showPlayerOptions(targetUid: String, targetName: String) {
        val currentUid = auth.currentUser?.uid.orEmpty()
        if (currentUid.isBlank() || targetUid == currentUid) return
        database.getReference("games").child(gameCode).child("bannedPlayers").child(targetUid).get()
            .addOnSuccessListener { bannedSnapshot ->
                if (isFinishing || isDestroyed) return@addOnSuccessListener
                val banned = bannedSnapshot.child("bannedAt").value != null
                val options = if (isHost) {
                    if (banned) arrayOf("Unban", "Report") else arrayOf("Ban", "Report")
                } else arrayOf("Report")
                AlertDialog.Builder(this)
                    .setTitle(targetName)
                    .setItems(options) { _, which ->
                        when (options[which]) {
                            "Ban" -> showPlayerModerationDialog(targetUid, targetName)
                            "Unban" -> unbanPlayer(targetUid, targetName)
                            "Report" -> showReportDialog(targetUid, targetName)
                        }
                    }
                    .setNegativeButton("Cancel", null)
                    .show().also { GameTheme.styleDialog(it) }
            }
    }

    private fun showBannedPlayerOptions(targetUid: String, targetName: String) {
        if (!isHost) return
        AlertDialog.Builder(this)
            .setTitle(targetName)
            .setItems(arrayOf("Unban")) { _, _ -> unbanPlayer(targetUid, targetName) }
            .setNegativeButton("Cancel", null)
            .show().also { GameTheme.styleDialog(it) }
    }

    private fun showPlayerModerationDialog(targetUid: String, targetName: String) {
        if (!isHost || targetUid == auth.currentUser?.uid) return
        AlertDialog.Builder(this)
            .setTitle("Ban $targetName?")
            .setMessage("This player will be removed and will not be able to rejoin this room unless you unban them.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Ban") { _, _ -> moderatePlayer(targetUid, targetName, ban = true) }
            .show().also { GameTheme.styleDialog(it) }
    }

    private fun showReportDialog(targetUid: String, targetName: String) {
        val reporterUid = auth.currentUser?.uid.orEmpty()
        if (reporterUid.isBlank() || targetUid == reporterUid) return
        val reasons = arrayOf(
            "Inappropriate player name",
            "Offensive or hateful language",
            "Bullying or harassment",
            "Sharing personal information",
            "Cheating or disruptive behavior",
            "Other"
        )
        AlertDialog.Builder(this)
            .setTitle("Report $targetName")
            .setItems(reasons) { _, which ->
                val reporterName = database.getReference("games").child(gameCode)
                    .child("players").child(reporterUid).child("name")
                reporterName.get().addOnSuccessListener { nameSnapshot ->
                    val report = mapOf(
                        "reporterUid" to reporterUid,
                        "reporterName" to (nameSnapshot.getValue(String::class.java) ?: "Player"),
                        "targetUid" to targetUid,
                        "targetName" to targetName,
                        "reason" to reasons[which],
                        "reportedAt" to com.google.firebase.database.ServerValue.TIMESTAMP,
                        "status" to "pending"
                    )
                    database.reference.child("playerReports").push().setValue(
                        report + mapOf("gameCode" to gameCode)
                    )
                        .addOnSuccessListener {
                            if (!isFinishing && !isDestroyed) Toast.makeText(this, "Report submitted. Thank you.", Toast.LENGTH_LONG).show()
                        }
                        .addOnFailureListener {
                            if (!isFinishing && !isDestroyed) Toast.makeText(this, "Could not submit report. Please try again.", Toast.LENGTH_LONG).show()
                        }
                }
            }
            .setNegativeButton("Cancel", null)
            .show().also { GameTheme.styleDialog(it) }
    }

    private fun moderatePlayer(targetUid: String, targetName: String, ban: Boolean) {
        val currentUid = auth.currentUser?.uid.orEmpty()
        if (!isHost || currentUid.isBlank() || targetUid == currentUid) return

        val reference = database.getReference("games").child(gameCode)
        reference.runTransaction(object : com.google.firebase.database.Transaction.Handler {
            override fun doTransaction(data: com.google.firebase.database.MutableData): com.google.firebase.database.Transaction.Result {
                val storedHostUid = data.child("hostUid").getValue(String::class.java).orEmpty()
                val isStoredHost = if (storedHostUid.isNotBlank()) {
                    storedHostUid == currentUid
                } else {
                    data.child("players").child(currentUid).child("isHost").getValue(Boolean::class.java) == true
                }
                if (!isStoredHost || data.child("players").child(targetUid).value == null) {
                    return com.google.firebase.database.Transaction.abort()
                }
                if (ban) {
                    data.child("bannedPlayers").child(targetUid).value = mapOf(
                        "bannedAt" to System.currentTimeMillis(),
                        "name" to targetName
                    )
                }
                data.child("players").child(targetUid).value = null
                return com.google.firebase.database.Transaction.success(data)
            }

            override fun onComplete(error: com.google.firebase.database.DatabaseError?, committed: Boolean, currentData: DataSnapshot?) {
                if (isFinishing || isDestroyed) return
                val message = when {
                    error != null -> "Could not update this player. Please try again."
                    !committed -> "Only the current host can manage players."
                    ban -> "$targetName was banned from this room."
                    else -> "$targetName was removed from this room."
                }
                Toast.makeText(this@GameWaitingActivity, message, Toast.LENGTH_LONG).show()
                if (error == null && committed && ban) {
                    val notificationId = database.getReference("playerNotifications").child(targetUid).push().key
                    if (notificationId != null) {
                        database.getReference("playerNotifications").child(targetUid).child(notificationId).setValue(
                            mapOf<String, Any>(
                                "title" to "Banned from a game room",
                                "message" to "The host banned you from room $gameCode. You can still view this notice in your FySi notifications.",
                                "type" to "room_ban",
                                "gameCode" to gameCode,
                                "createdAt" to com.google.firebase.database.ServerValue.TIMESTAMP,
                                "read" to false
                            )
                        )
                    }
                }
            }
        }, false)
    }

    private fun unbanPlayer(targetUid: String, targetName: String) {
        val currentUid = auth.currentUser?.uid.orEmpty()
        if (!isHost || currentUid.isBlank()) return

        database.getReference("games").child(gameCode).runTransaction(
            object : com.google.firebase.database.Transaction.Handler {
                override fun doTransaction(data: com.google.firebase.database.MutableData): com.google.firebase.database.Transaction.Result {
                    val storedHostUid = data.child("hostUid").getValue(String::class.java).orEmpty()
                    val isStoredHost = if (storedHostUid.isNotBlank()) {
                        storedHostUid == currentUid
                    } else {
                        data.child("players").child(currentUid).child("isHost").getValue(Boolean::class.java) == true
                    }
                    if (!isStoredHost) return com.google.firebase.database.Transaction.abort()
                    data.child("bannedPlayers").child(targetUid).value = null
                    return com.google.firebase.database.Transaction.success(data)
                }

                override fun onComplete(error: com.google.firebase.database.DatabaseError?, committed: Boolean, currentData: DataSnapshot?) {
                    if (isFinishing || isDestroyed) return
                    val message = if (error == null && committed) {
                        "$targetName can join this room again."
                    } else {
                        "Could not unban this player."
                    }
                    Toast.makeText(this@GameWaitingActivity, message, Toast.LENGTH_LONG).show()
                }
            },
            false
        )
    }

    private fun findSettingsTextView(): TextView? {
        val root = window.decorView
            .findViewById<android.view.ViewGroup>(
                android.R.id.content
            )

        return findTextViewContaining(
            root,
            "Maximum Active Players:"
        )
    }

    private fun findTextViewContaining(
        parent: android.view.ViewGroup,
        textStart: String
    ): TextView? {
        for (i in 0 until parent.childCount) {
            val child = parent.getChildAt(i)

            if (
                child is TextView &&
                child.text.toString().startsWith(textStart)
            ) {
                return child
            }

            if (child is android.view.ViewGroup) {
                val result = findTextViewContaining(
                    child,
                    textStart
                )

                if (result != null) {
                    return result
                }
            }
        }

        return null
    }

    private fun getActivePlayerCount(snapshot: DataSnapshot): Int {
        var activeCount = 0

        val orderedPlayers = snapshot.child("players")
            .children
            .toList()
            .sortedBy {
                it.child("joinedAt").getValue(Long::class.java) ?: 0L
            }

        for (player in orderedPlayers) {
            val isActive = player.child("isActive")
                .getValue(Boolean::class.java)
                ?: (activeCount < playerCount)

            if (isActive) {
                activeCount++
            }
        }

        return activeCount
    }

    private fun updateStatus(snapshot: DataSnapshot) {
        val currentUid = auth.currentUser?.uid.orEmpty()
        val hostUid = snapshot.child("hostUid")
            .getValue(String::class.java).orEmpty()

        // The host UID in Firebase is authoritative. Fall back to the
        // legacy player flag only for rooms created before hostUid existed.
        isHost = if (hostUid.isNotBlank()) {
            hostUid == currentUid
        } else {
            snapshot.child("players")
                .child(currentUid)
                .child("isHost")
                .getValue(Boolean::class.java) ?: false
        }

        val activeCount = getActivePlayerCount(snapshot)

        startButton.visibility =
            if (isHost) View.VISIBLE else View.GONE

        if (isHost) {
            startButton.isEnabled =
                activeCount >= 2 &&
                !openingOnlineGame &&
                !checkingStart

            statusText.text =
                if (activeCount >= 2) {
                    "You can start the game."
                } else {
                    "Waiting for at least 2 active players..."
                }
        } else {
            startButton.isEnabled = false
            statusText.text =
                "Waiting for the host to start the game..."
        }
    }

    private fun startGame() {
        if (
            !isHost ||
            openingOnlineGame ||
            checkingStart ||
            isFinishing ||
            isDestroyed
        ) {
            return
        }

        checkingStart = true
        startButton.isEnabled = false

        val gameReference = database
            .getReference("games")
            .child(gameCode)

        gameReference.get()
            .addOnSuccessListener { snapshot ->

                if (
                    openingOnlineGame ||
                    isFinishing ||
                    isDestroyed
                ) {
                    return@addOnSuccessListener
                }

                if (!snapshot.exists()) {
                    checkingStart = false
                    startButton.isEnabled = true

                    Toast.makeText(
                        this,
                        "Game no longer exists.",
                        Toast.LENGTH_LONG
                    ).show()

                    return@addOnSuccessListener
                }

                val currentUid = auth.currentUser?.uid.orEmpty()
                val hostUid = snapshot.child("hostUid")
                    .getValue(String::class.java).orEmpty()

                if (hostUid.isNotBlank() && hostUid != currentUid) {
                    checkingStart = false
                    updateStatus(snapshot)

                    Toast.makeText(
                        this,
                        "You are no longer the host.",
                        Toast.LENGTH_LONG
                    ).show()

                    return@addOnSuccessListener
                }

                val activeCount = getActivePlayerCount(snapshot)

                if (activeCount < 2) {
                    checkingStart = false
                    updateStatus(snapshot)

                    Toast.makeText(
                        this,
                        "At least 2 active players are required.",
                        Toast.LENGTH_SHORT
                    ).show()

                    return@addOnSuccessListener
                }

                /*
                 * Do not change status here.
                 * OnlineGameRoundActivity initializes
                 * the first round.
                 */
                openOnlineGame(snapshot)
            }
            .addOnFailureListener {
                if (
                    !isFinishing &&
                    !isDestroyed &&
                    !openingOnlineGame
                ) {
                    checkingStart = false
                    startButton.isEnabled = true

                    Toast.makeText(
                        this,
                        "Could not start the game.",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
    }

    private fun openOnlineGame(snapshot: DataSnapshot) {
        if (
            openingOnlineGame ||
            isFinishing ||
            isDestroyed
        ) {
            return
        }

        // Set the guard before any navigation work.
        openingOnlineGame = true
        checkingStart = false
        startButton.isEnabled = false

        // Detach Firebase listener before navigating.
        val listener = gameListener

        if (listener != null) {
            database
                .getReference("games")
                .child(gameCode)
                .removeEventListener(listener)

            gameListener = null
        }

        val gameIntent = Intent(
            this,
            OnlineGameRoundActivity::class.java
        )

        gameIntent.putExtra("gameCode", gameCode)
        gameIntent.putExtra("playerCount", playerCount)
        gameIntent.putExtra("roomCapacity", roomCapacity)

        gameIntent.putExtra(
            "waitingPlayerGuesses",
            waitingPlayerGuesses
        )

        gameIntent.putExtra(
            "wordSelection",
            snapshot.child("wordSelection")
                .getValue(String::class.java)
                ?: wordSelection
        )

        gameIntent.putExtra(
            "manualWord",
            snapshot.child("manualWord")
                .getValue(String::class.java)
                ?: manualWord
        )

        gameIntent.putExtra(
            "category",
            snapshot.child("category")
                .getValue(String::class.java)
                ?: category
        )

        gameIntent.putExtra(
            "secondsPerTurn",
            snapshot.child("secondsPerTurn")
                .getValue(Int::class.java)
                ?: secondsPerTurn
        )

        gameIntent.putExtra(
            "totalTurns",
            snapshot.child("totalTurns")
                .getValue(Int::class.java)
                ?: totalTurns
        )

        gameIntent.putExtra(
            "nextWordMaster",
            snapshot.child("nextWordMaster")
                .getValue(String::class.java)
                ?: nextWordMaster
        )

        gameIntent.putExtra("playerName", playerName)
        gameIntent.putExtra("password", password)
        gameIntent.putExtra("isHost", isHost)

        startActivity(gameIntent)

        // Close the waiting room after navigation.
        finish()
    }

private fun confirmLeaveGame() {
    if (leavingGame || isFinishing || isDestroyed) return

    database.getReference("games")
        .child(gameCode)
        .get()
        .addOnSuccessListener { snapshot ->
            if (isFinishing || isDestroyed) return@addOnSuccessListener

            val playerCount = snapshot.child("players").children.count()

            val message = if (playerCount <= 1) {
                "You are the only player. Leaving will delete this game. Do you want to continue?"
            } else {
                "Are you sure you want to leave this game?"
            }

            AlertDialog.Builder(this)
                .setTitle("Leave Game?")
                .setMessage(message)
                .setNegativeButton("Stay", null)
                .setPositiveButton("Leave") { _, _ ->
                    leaveGame()
                }
                .show().also { GameTheme.styleDialog(it) }
        }
        .addOnFailureListener {
            Toast.makeText(
                this,
                "Could not check the game. Please try again.",
                Toast.LENGTH_LONG
            ).show()
        }
}
    
private var leavingGame = false

private fun leaveGame() {
    if (leavingGame || isFinishing || isDestroyed) return

    val currentUser = com.google.firebase.auth.FirebaseAuth
        .getInstance()
        .currentUser

    if (currentUser == null) {
        finish()
        return
    }

    leavingGame = true

    val uid = currentUser.uid
    val gameReference = database
        .getReference("games")
        .child(gameCode)

    gameReference.runTransaction(
        object : com.google.firebase.database.Transaction.Handler {

            override fun doTransaction(
                currentData: com.google.firebase.database.MutableData
            ): com.google.firebase.database.Transaction.Result {

                if (currentData.value == null) {
                    return com.google.firebase.database.Transaction.success(
                        currentData
                    )
                }

                val players = currentData.child("players")
                val hostUid = currentData
                    .child("hostUid")
                    .getValue(String::class.java)

                // Remove the departing player.
                players.child(uid).value = null

                val remainingPlayers = players.children
                    .toList()
                    .sortedBy {
                        it.child("joinedAt")
                            .getValue(Long::class.java) ?: 0L
                    }

                if (remainingPlayers.isEmpty()) {
                    // Nobody remains: delete the entire game record.
                    currentData.value = null

                    return com.google.firebase.database.Transaction.success(
                        currentData
                    )
                }

                // If the host left, transfer hosting to the
                // earliest remaining player.
                if (hostUid == uid) {
                    val newHost = remainingPlayers.first()
                    val newHostUid = newHost.key
                        ?: return com.google.firebase.database.Transaction.abort()

                    val newHostName = newHost
                        .child("name")
                        .getValue(String::class.java)
                        ?: "Player"

                    currentData.child("hostUid").value = newHostUid
                    currentData.child("hostName").value = newHostName

                    for (player in remainingPlayers) {
                        player.child("isHost").value =
                            player.key == newHostUid
                    }
                }

                return com.google.firebase.database.Transaction.success(
                    currentData
                )
            }

            override fun onComplete(
                error: com.google.firebase.database.DatabaseError?,
                committed: Boolean,
                currentData: com.google.firebase.database.DataSnapshot?
            ) {
                if (error != null || !committed) {
                    leavingGame = false

                    if (!isFinishing && !isDestroyed) {
                        Toast.makeText(
                            this@GameWaitingActivity,
                            "Could not leave the game. Please try again.",
                            Toast.LENGTH_LONG
                        ).show()
                    }

                    return
                }

                if (currentData == null || !currentData.exists()) {
                    PublicGameListings.remove(database, gameCode)
                }
                finish()
            }
        },
        false
    )
}

override fun onBackPressed() {
    confirmLeaveGame()
}
    
    override fun onDestroy() {
        NotificationBell.detach(this)
        val listener = gameListener

        if (listener != null) {
            database
                .getReference("games")
                .child(gameCode)
                .removeEventListener(listener)

            gameListener = null
        }

        super.onDestroy()
    }
}
