package com.wordguessing.game

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.text.InputFilter
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

import android.app.AlertDialog

import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ServerValue
import com.google.firebase.database.MutableData
import com.google.firebase.database.Transaction
import com.google.firebase.database.ValueEventListener

class JoinGameActivity : Activity() {

    private val auth =
        FirebaseAuth.getInstance()

    private val database =
        FirebaseDatabase.getInstance()

    private lateinit var publicGamesContainer:
        LinearLayout

    private lateinit var refreshButton:
        Button

    private var gamesListener:
        ValueEventListener? = null

    private var authenticatingPublicGames = false

    override fun onCreate(
        savedInstanceState: Bundle?
    ) {
        super.onCreate(
            savedInstanceState
        )

        buildScreen()
    }

    override fun onResume() {
        super.onResume()
        listenToPublicGames()
    }

    override fun onPause() {
        super.onPause()
        removePublicGamesListener()
    }

    private fun buildScreen() {
        ElegantUi.prepare(this)
        val (scrollView, layout) = ElegantUi.page(this)

        layout.addView(ElegantUi.header(this) { finish() })
        layout.addView(ElegantUi.intro(
            this,
            "Find your game.",
            "Join a friend's room with a code or explore games waiting for players."
        ))

        layout.addView(ElegantUi.section(this, "01", "Join with a game code"), ElegantUi.params(this, 2))
        val codeCard = ElegantUi.card(this)
        codeCard.addView(ElegantUi.label(this, "GAME CODE"))
        val codeInput = EditText(this).apply {
            hint = "Enter 6-digit game code"
            textSize = 16f
            setSingleLine(true)
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
            filters = arrayOf(InputFilter.LengthFilter(6))
        }
        ElegantUi.styleInput(this, codeInput)
        codeCard.addView(codeInput)

        codeCard.addView(ElegantUi.label(this, "PASSWORD (IF REQUIRED)"))
        val passwordInput = EditText(this).apply {
            hint = "Enter password"
            setSingleLine(true)
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        ElegantUi.styleInput(this, passwordInput)
        codeCard.addView(passwordInput)

        codeCard.addView(ElegantUi.label(this, "YOUR NAME"))
        val nameInput = EditText(this).apply {
            hint = "Up to 7 letters or numbers"
            setSingleLine(true)
            filters = arrayOf(PlayerNameInputFilter())
        }
        ElegantUi.styleInput(this, nameInput)
        codeCard.addView(nameInput)

        val joinButton = Button(this).apply { text = "Join game  →" }
        ElegantUi.styleButton(this, joinButton, true)
        codeCard.addView(joinButton, ElegantUi.params(this, 18))
        joinButton.setOnClickListener {
            joinByCode(
                gameCode = codeInput.text.toString().trim(),
                enteredPassword = passwordInput.text.toString().trim(),
                playerName = nameInput.text.toString().trim(),
                joinButton = joinButton
            )
        }
        layout.addView(codeCard, ElegantUi.params(this, 10))

        layout.addView(ElegantUi.section(this, "02", "Public games"), ElegantUi.params(this, 26))
        val publicCard = ElegantUi.card(this)
        publicCard.addView(ElegantUi.text(
            this,
            "Browse rooms that are currently waiting for players.",
            13f,
            ElegantUi.body
        ))
        refreshButton = Button(this).apply { text = "Refresh public games" }
        ElegantUi.styleButton(this, refreshButton, false)
        publicCard.addView(refreshButton, ElegantUi.params(this, 14))
        refreshButton.setOnClickListener { listenToPublicGames() }

        publicGamesContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, ElegantUi.dp(this@JoinGameActivity, 8), 0, 0)
        }
        publicCard.addView(publicGamesContainer)
        layout.addView(publicCard, ElegantUi.params(this, 10))

        setContentView(scrollView)
    }

    private fun joinByCode(
        gameCode: String,
        enteredPassword: String,
        playerName: String,
        joinButton: Button
    ) {

        if (gameCode.isEmpty()) {
            Toast.makeText(
                this,
                "Please enter the game code.",
                Toast.LENGTH_SHORT
            ).show()
            return
        }

        if (
            gameCode.length != 6 ||
            !gameCode.all { it.isDigit() }
        ) {
            Toast.makeText(
                this,
                "Game code must be 6 digits.",
                Toast.LENGTH_SHORT
            ).show()
            return
        }

        if (playerName.isEmpty()) {
            Toast.makeText(
                this,
                "Please enter your name.",
                Toast.LENGTH_SHORT
            ).show()
            return
        }

        if (!WordSafety.isValidPlayerName(playerName)) {
            Toast.makeText(
                this,
                "Use 1–7 letters or numbers only, and choose an appropriate name.",
                Toast.LENGTH_SHORT
            ).show()
            return
        }

        joinButton.isEnabled = false

        authenticateAndJoin(
            gameCode = gameCode,
            playerName = playerName,
            enteredPassword = enteredPassword,
            joinButton = joinButton
        )
    }

    private fun authenticateAndJoin(
        gameCode: String,
        playerName: String,
        enteredPassword: String,
        joinButton: Button
    ) {

        val currentUser =
            auth.currentUser

        if (currentUser != null) {

            joinFirebaseGame(
                gameCode = gameCode,
                playerName = playerName,
                enteredPassword = enteredPassword,
                uid = currentUser.uid,
                joinButton = joinButton
            )

        } else {

            auth.signInAnonymously()
                .addOnSuccessListener { result ->

                    val uid =
                        result.user?.uid

                    if (uid == null) {
                        joinButton.isEnabled = true

                        Toast.makeText(
                            this,
                            "Firebase login failed.",
                            Toast.LENGTH_LONG
                        ).show()

                        return@addOnSuccessListener
                    }

                    joinFirebaseGame(
                        gameCode = gameCode,
                        playerName = playerName,
                        enteredPassword = enteredPassword,
                        uid = uid,
                        joinButton = joinButton
                    )
                }
                .addOnFailureListener {

                    joinButton.isEnabled = true

                    Toast.makeText(
                        this,
                        "Firebase login failed.",
                        Toast.LENGTH_LONG
                    ).show()
                }
        }
    }

    // PUBLIC GAME BROWSER
    private fun listenToPublicGames() {

        removePublicGamesListener()

        publicGamesContainer.removeAllViews()

        val loadingText =
            TextView(this)

        loadingText.text =
            "Loading public games..."

        loadingText.textSize =
            17f

        loadingText.gravity =
            Gravity.CENTER

        loadingText.setPadding(
            0,
            15,
            0,
            15
        )

        publicGamesContainer.addView(loadingText)

        
        // Ensure Firebase authentication before reading public games.
        if (auth.currentUser == null) {
            if (authenticatingPublicGames) {
                return
            }

            authenticatingPublicGames = true

            auth.signInAnonymously()
                .addOnSuccessListener {
                    authenticatingPublicGames = false

                    if (!isFinishing && !isDestroyed) {
                        listenToPublicGames()
                    }
                }
                .addOnFailureListener { error ->
                    authenticatingPublicGames = false

                    publicGamesContainer.removeAllViews()

                    val errorText =
                        TextView(this@JoinGameActivity)

                    errorText.text =
                        "Firebase sign-in failed: " +
                            (error.message ?: "Unknown error")

                    errorText.textSize = 17f
                    errorText.gravity = Gravity.CENTER

                    publicGamesContainer.addView(errorText)
                }

            return
        }

        val gamesReference =
            database.getReference("games")

        gamesListener =
            object : ValueEventListener {

                override fun onDataChange(
                    snapshot: DataSnapshot
                ) {

                    publicGamesContainer.removeAllViews()

                    var foundGames = 0

                    val gameList =
                        snapshot.children
                            .toList()
                            .sortedByDescending {
                                it.child("createdAt")
                                    .getValue(Long::class.java)
                                    ?: 0L
                            }

                    for (game in gameList) {

                        val status =
                            game.child("status")
                                .getValue(String::class.java)
                                ?: "waiting"

                        if (status != "waiting") {
                            continue
                        }

                        val isPublic =
                            game.child("isPublic")
                                .getValue(Boolean::class.java)
                                ?: (
                                    game.child("roomType")
                                        .getValue(String::class.java)
                                        ?.lowercase() == "public"
                                )

                        if (!isPublic) {
                            continue
                        }

// Hide abandoned public rooms and start the
// 10-minute grace period when needed.
val hostPlayersSnapshot = game.child("players")
val hostUid = game.child("hostUid")
    .getValue(String::class.java) ?: ""

val hostExists =
    if (hostUid.isNotBlank()) {
        hostPlayersSnapshot.child(hostUid).exists()
    } else {
        hostPlayersSnapshot.children.any {
            it.child("isHost")
                .getValue(Boolean::class.java) == true
        }
    }


if (!hostExists) {
    val gameCode = game.key ?: continue

    val disconnectedAt =
        game.child("hostDisconnectedAt")
            .getValue(Long::class.java)

    if (disconnectedAt == null) {
        database.getReference("games")
            .child(gameCode)
            .child("hostDisconnectedAt")
            .setValue(ServerValue.TIMESTAMP)
    } else if (
        System.currentTimeMillis() - disconnectedAt >=
        10 * 60 * 1000L
    ) {
        deleteAbandonedPublicGame(gameCode)
    }

    continue
}

                        val gameCode =
                            game.key ?: continue

                        val maxPlayers =
                            game.child("maxPlayers")
                                .getValue(Int::class.java)
                                ?: 2

                        val roomCapacity =
                            game.child("roomCapacity")
                                .getValue(Int::class.java)
                                ?: maxPlayers

                        val players =
                            game.child("players")

                        var totalPlayers = 0

                        for (ignored in players.children) {
                            totalPlayers++
                        }

                        if (totalPlayers >= roomCapacity) {
                            continue
                        }

                        foundGames++

                        addPublicGameCard(
                            game = game,
                            gameCode = gameCode,
                            totalPlayers = totalPlayers,
                            maxPlayers = maxPlayers,
                            roomCapacity = roomCapacity
                        )
                    }

                    if (foundGames == 0) {

                        val emptyText =
                            TextView(this@JoinGameActivity)

                        emptyText.text =
                            "No public games are currently available."

                        emptyText.textSize = 17f
                        emptyText.gravity = Gravity.CENTER

                        emptyText.setPadding(
                            0,
                            20,
                            0,
                            20
                        )

                        publicGamesContainer.addView(emptyText)
                    }
                }

                override fun onCancelled(
                    error: DatabaseError
                ) {

                    publicGamesContainer.removeAllViews()

                    val errorText =
                        TextView(this@JoinGameActivity)

                    errorText.text =
                        "Unable to load public games."

                    errorText.textSize = 17f
                    errorText.gravity = Gravity.CENTER

                    publicGamesContainer.addView(errorText)
                }
            }

        gamesReference.addValueEventListener(
            gamesListener!!
        )
    }

    private fun addPublicGameCard(
        game: DataSnapshot,
        gameCode: String,
        totalPlayers: Int,
        maxPlayers: Int,
        roomCapacity: Int
    ) {

        val card =
            LinearLayout(this)

        card.orientation =
            LinearLayout.VERTICAL

        card.setPadding(
            20,
            20,
            20,
            20
        )

        val background =
            android.graphics.drawable.GradientDrawable()

        background.setColor(
            Color.WHITE
        )

        background.setStroke(
            1,
            Color.rgb(221, 230, 220)
        )

        background.cornerRadius = 18f

        card.background = background

        val cardParams =
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )

        cardParams.setMargins(0, 0, 0, 18)

        publicGamesContainer.addView(
            card,
            cardParams
        )

        val hostName =
            game.child("hostName")
                .getValue(String::class.java)
                ?: "Unknown Host"

        val category =
            game.child("category")
                .getValue(String::class.java)
                ?: "Random"

        val wordSelection =
            game.child("wordSelection")
                .getValue(String::class.java)
                ?: "Random Word"

        val secondsPerTurn =
            game.child("secondsPerTurn")
                .getValue(Int::class.java)
                ?: 20

        val totalTurns =
            game.child("totalTurns")
                .getValue(Int::class.java)
                ?: 0

        /*
         * Avoid reading the private password merely to
         * decide whether a room requires one.
         */
        val hasPassword =
            game.child("roomType")
                .getValue(String::class.java)
                ?.lowercase() == "private" ||
            game.child("isPublic")
                .getValue(Boolean::class.java) == false

        val codeText =
            TextView(this)

        codeText.text =
            if (hasPassword) {
                "🎮 $gameCode   🔒"
            } else {
                "🎮 $gameCode"
            }

        codeText.textSize = 19f
        codeText.setTextColor(ElegantUi.forest)

        codeText.setTypeface(
            null,
            android.graphics.Typeface.BOLD
        )

        card.addView(codeText)

        val hostText =
            TextView(this)

        hostText.text = "Host: $hostName"
        hostText.textSize = 15f
        hostText.setTextColor(ElegantUi.forest)

        hostText.setPadding(0, 8, 0, 0)

        card.addView(hostText)

        val playersText =
            TextView(this)

        playersText.text =
            "Players: $totalPlayers / $roomCapacity " +
                "(Active limit: $maxPlayers)"

        playersText.textSize = 13f
        playersText.setTextColor(ElegantUi.body)
        playersText.setPadding(0, 5, 0, 0)

        card.addView(playersText)

        val categoryText =
            TextView(this)

        categoryText.text = "Category: $category"
        categoryText.textSize = 13f
        categoryText.setTextColor(ElegantUi.body)
        categoryText.setPadding(0, 5, 0, 0)

        card.addView(categoryText)

        val wordText =
            TextView(this)

        wordText.text =
            "Word Selection: $wordSelection"

        wordText.textSize = 13f
        wordText.setTextColor(ElegantUi.body)
        wordText.setPadding(0, 5, 0, 0)

        card.addView(wordText)

        val timeText =
            TextView(this)

        timeText.text =
            if (secondsPerTurn == 0) {
                "Time per Turn: Unlimited"
            } else {
                "Time per Turn: $secondsPerTurn seconds"
            }

        timeText.textSize = 13f
        timeText.setTextColor(ElegantUi.body)
        timeText.setPadding(0, 5, 0, 0)

        card.addView(timeText)

        val turnsText =
            TextView(this)

        turnsText.text =
            if (totalTurns == 0) {
                "Total Turns: Unlimited"
            } else {
                "Total Turns: $totalTurns"
            }

        turnsText.textSize = 13f
        turnsText.setTextColor(ElegantUi.body)
        turnsText.setPadding(0, 5, 0, 10)

        card.addView(turnsText)

        val joinButton =
            Button(this)

        joinButton.text =
            if (hasPassword) {
                "JOIN 🔒"
            } else {
                "JOIN GAME"
            }

        ElegantUi.styleButton(this, joinButton, true)

        card.addView(
            joinButton,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        )

joinButton.setOnClickListener {
    Toast.makeText(
        this@JoinGameActivity,
        "Join button tapped",
        Toast.LENGTH_LONG
    ).show()

    showPublicGameJoinDialog(
        gameCode = gameCode,
        requiresPassword = hasPassword
    )
}

        card.background = background
    }

    private fun showPublicGameJoinDialog(
        gameCode: String,
        requiresPassword: Boolean
    ) {

        val dialogLayout =
            LinearLayout(this)

        dialogLayout.orientation =
            LinearLayout.VERTICAL

        dialogLayout.setPadding(
            40,
            10,
            40,
            10
        )

        val nameInput =
            EditText(this)

        nameInput.hint =
            "Name (up to 7 letters or numbers)"

        nameInput.setSingleLine(true)

        nameInput.filters =
            arrayOf(PlayerNameInputFilter())

        dialogLayout.addView(nameInput)

        val passwordInput =
            EditText(this)

        passwordInput.hint =
            if (requiresPassword) {
                "Game password"
            } else {
                "Password not required"
            }

        passwordInput.setSingleLine(true)

        passwordInput.inputType =
            InputType.TYPE_CLASS_TEXT or
                InputType.TYPE_TEXT_VARIATION_PASSWORD

        passwordInput.isEnabled =
            requiresPassword

        val passwordParams =
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )

        passwordParams.setMargins(
            0,
            20,
            0,
            0
        )

        dialogLayout.addView(
            passwordInput,
            passwordParams
        )

        val dialog =
            AlertDialog.Builder(this)
                .setTitle("Join Public Game")
                .setView(dialogLayout)
                .setNegativeButton("CANCEL", null)
                .setPositiveButton("JOIN", null)
                .create()

        dialog.setOnShowListener {

            val positiveButton =
                dialog.getButton(
                    AlertDialog.BUTTON_POSITIVE
                )

            positiveButton.setOnClickListener {

                val playerName =
                    nameInput.text
                        .toString()
                        .trim()

                val enteredPassword =
                    passwordInput.text
                        .toString()
                        .trim()

                if (playerName.isEmpty()) {
                    nameInput.error = "Enter your name."
                    return@setOnClickListener
                }

                if (!WordSafety.isValidPlayerName(playerName)) {
                    nameInput.error = "Use 1–7 lowercase letters or numbers only."
                    return@setOnClickListener
                }

                if (
                    requiresPassword &&
                    enteredPassword.isEmpty()
                ) {
                    passwordInput.error =
                        "Enter the password."
                    return@setOnClickListener
                }

                positiveButton.isEnabled = false

                authenticateAndJoinPublicGame(
                    gameCode = gameCode,
                    playerName = playerName,
                    enteredPassword = enteredPassword,
                    positiveButton = positiveButton,
                    dialog = dialog
                )
            }
        }

        dialog.show()
        GameTheme.styleDialog(dialog)
    }

    private fun authenticateAndJoinPublicGame(
        gameCode: String,
        playerName: String,
        enteredPassword: String,
        positiveButton: Button,
        dialog: AlertDialog
    ) {

        val currentUser =
            auth.currentUser

        if (currentUser != null) {

            joinFirebaseGame(
                gameCode = gameCode,
                playerName = playerName,
                enteredPassword = enteredPassword,
                uid = currentUser.uid,
                joinButton = positiveButton,
                dialogToClose = dialog
            )

        } else {

            auth.signInAnonymously()
                .addOnSuccessListener { result ->

                    val uid =
                        result.user?.uid

                    if (uid == null) {
                        positiveButton.isEnabled = true

                        Toast.makeText(
                            this,
                            "Firebase login failed.",
                            Toast.LENGTH_LONG
                        ).show()

                        return@addOnSuccessListener
                    }

                    joinFirebaseGame(
                        gameCode = gameCode,
                        playerName = playerName,
                        enteredPassword = enteredPassword,
                        uid = uid,
                        joinButton = positiveButton,
                        dialogToClose = dialog
                    )
                }
                .addOnFailureListener {

                    positiveButton.isEnabled = true

                    Toast.makeText(
                        this,
                        "Firebase login failed.",
                        Toast.LENGTH_LONG
                    ).show()
                }
        }
    }

    // Check account-level moderation before allowing a room join.
    private fun joinFirebaseGame(
        gameCode: String,
        playerName: String,
        enteredPassword: String,
        uid: String,
        joinButton: Button,
        dialogToClose: AlertDialog? = null
    ) {
        database.getReference("playerModeration").child(uid).get()
            .addOnSuccessListener { moderation ->
                val action = moderation.child("action").getValue(String::class.java).orEmpty()
                val expiresAt = moderation.child("expiresAt").getValue(Long::class.java) ?: 0L
                val activeSuspension = action == "suspended" && (expiresAt == 0L || expiresAt > System.currentTimeMillis())
                val permanentlyBanned = action == "banned"
                if (action == "warning") {
                    val warningReason = moderation.child("reason")
                        .getValue(String::class.java).orEmpty()
                    val warningMessage = if (warningReason.isBlank()) {
                        "Your account has received a community-guidelines warning. Please follow the community guidelines when choosing a player name and playing."
                    } else {
                        "Community-guidelines warning: $warningReason"
                    }

                    AlertDialog.Builder(this@JoinGameActivity)
                        .setTitle("Community Guidelines Warning")
                        .setMessage(warningMessage)
                        .setCancelable(false)
                        .setPositiveButton("I understand — continue") { _, _ ->
                            joinFirebaseGameAfterModeration(
                                gameCode,
                                playerName,
                                enteredPassword,
                                uid,
                                joinButton,
                                dialogToClose
                            )
                        }
                        .show()
                    return@addOnSuccessListener
                }
                if (activeSuspension || permanentlyBanned) {
                    joinButton.isEnabled = true
                    val message = if (permanentlyBanned) {
                        "This account is not allowed to join online games."
                    } else {
                        "This account is temporarily suspended from online games."
                    }
                    Toast.makeText(this@JoinGameActivity, message, Toast.LENGTH_LONG).show()
                    return@addOnSuccessListener
                }
                joinFirebaseGameAfterModeration(gameCode, playerName, enteredPassword, uid, joinButton, dialogToClose)
            }
            .addOnFailureListener {
                joinButton.isEnabled = true
                Toast.makeText(this@JoinGameActivity, "Could not verify account status. Please try again.", Toast.LENGTH_LONG).show()
            }
    }

    // FIREBASE JOIN
    private fun joinFirebaseGameAfterModeration(
        gameCode: String,
        playerName: String,
        enteredPassword: String,
        uid: String,
        joinButton: Button,
        dialogToClose: AlertDialog? = null
    ) {

        val gameReference =
            database
                .getReference("games")
                .child(gameCode)

        gameReference.get()
            .addOnSuccessListener { snapshot ->

                if (!snapshot.exists()) {
                    joinButton.isEnabled = true

                    Toast.makeText(
                        this,
                        "Game not found.",
                        Toast.LENGTH_LONG
                    ).show()

                    return@addOnSuccessListener
                }

                val status =
                    snapshot.child("status")
                        .getValue(String::class.java)
                        ?: "waiting"

                // Public games can only be joined while waiting.
                // Private rooms also allow players to rejoin an ongoing game.
                val isPublic =
                    snapshot.child("isPublic")
                        .getValue(Boolean::class.java)
                        ?: (
                            snapshot.child("roomType")
                                .getValue(String::class.java)
                                ?.lowercase() == "public"
                        )

                val canJoinCurrentStatus =
                    status == "waiting" ||
                        (!isPublic && status in setOf("playing", "roundFinished"))

                if (!canJoinCurrentStatus) {
                    joinButton.isEnabled = true

                    Toast.makeText(
                        this,
                        "This game has already started.",
                        Toast.LENGTH_LONG
                    ).show()

                    return@addOnSuccessListener
                }

                // Prevent joining a public game without a host.

                if (isPublic) {
                    val hostUid =
                        snapshot.child("hostUid")
                            .getValue(String::class.java) ?: ""

                    val playersSnapshot =
                        snapshot.child("players")

                    val hostExists =
                        if (hostUid.isNotBlank()) {
                            playersSnapshot.child(hostUid).exists()
                        } else {
                            playersSnapshot.children.any {
                                it.child("isHost")
                                    .getValue(Boolean::class.java) == true
                            }
                        }

                    if (!hostExists) {
                        val disconnectedAt =
                            snapshot.child("hostDisconnectedAt")
                                .getValue(Long::class.java)

                        if (disconnectedAt == null) {
                            gameReference.child("hostDisconnectedAt")
                                .setValue(ServerValue.TIMESTAMP)
                        } else if (
                            System.currentTimeMillis() - disconnectedAt >=
                            10 * 60 * 1000L
                        ) {
                            deleteAbandonedPublicGame(gameCode)
                        }

                        joinButton.isEnabled = true

                        Toast.makeText(
                            this@JoinGameActivity,
                            "The host has left this game. Please join another game.",
                            Toast.LENGTH_LONG
                        ).show()

                        return@addOnSuccessListener
                    }
                }

                val gamePassword =
                    snapshot.child("password")
                        .getValue(String::class.java)
                        ?: ""

                if (
                    gamePassword.isNotEmpty() &&
                    enteredPassword != gamePassword
                ) {
                    joinButton.isEnabled = true

                    Toast.makeText(
                        this,
                        "Incorrect game password.",
                        Toast.LENGTH_LONG
                    ).show()

                    return@addOnSuccessListener
                }

                val maxPlayers =
                    snapshot.child("maxPlayers")
                        .getValue(Int::class.java)
                        ?: 2

                val roomCapacity =
                    snapshot.child("roomCapacity")
                        .getValue(Int::class.java)
                        ?: maxPlayers

                gameReference.runTransaction(
                    object : Transaction.Handler {

                        override fun doTransaction(
                            currentData: MutableData
                        ): Transaction.Result {

                            val statusNow =
                                currentData.child("status")
                                    .getValue(String::class.java)
                                    ?: "waiting"

                            val playersData = currentData.child("players")

                            // A room ban is checked inside the same transaction
                            // that adds the player, so a banned UID cannot race the check.
                            if (currentData.child("bannedPlayers").child(uid).value != null) {
                                return Transaction.abort()
                            }

                            val currentIsPublic =
                                currentData.child("isPublic")
                                    .getValue(Boolean::class.java)
                                    ?: (
                                        currentData.child("roomType")
                                            .getValue(String::class.java)
                                            ?.lowercase() == "public"
                                    )

                            // Keep public joining limited to waiting rooms.
                            // A player may rejoin a private room during an active
                            // game or between rounds, provided room capacity allows it.
                            val canJoinCurrentStatus =
                                statusNow == "waiting" ||
                                    (!currentIsPublic &&
                                        statusNow in setOf("playing", "roundFinished"))

                            if (!canJoinCurrentStatus) {
                                return Transaction.abort()
                            }

                            // Revalidate the host inside the transaction so a
                            // host departure between the initial read and join
                            // cannot admit players into an abandoned public room.
                            if (currentIsPublic) {
                                val currentHostUid = currentData.child("hostUid")
                                    .getValue(String::class.java).orEmpty()
                                val hostAvailable = if (currentHostUid.isNotBlank()) {
                                    playersData.child(currentHostUid).value != null
                                } else {
                                    playersData.children.any {
                                        it.child("isHost")
                                            .getValue(Boolean::class.java) == true
                                    }
                                }
                                if (!hostAvailable) {
                                    return Transaction.abort()
                                }
                            }

                            val currentPassword = currentData.child("password")
                                .getValue(String::class.java).orEmpty()
                            if (currentPassword != enteredPassword) {
                                return Transaction.abort()
                            }

                            val currentMaxPlayers = currentData.child("maxPlayers")
                                .getValue(Int::class.java) ?: maxPlayers
                            val currentRoomCapacity = currentData.child("roomCapacity")
                                .getValue(Int::class.java) ?: roomCapacity

                            val orderedPlayers = playersData.children
                                .filter { it.key != null }
                                .sortedBy {
                                    it.child("joinedAt").getValue(Long::class.java) ?: 0L
                                }

                            val existingPlayer = playersData.child(uid)
                            if (existingPlayer.value != null) {
                                val currentHostUid = currentData.child("hostUid")
                                    .getValue(String::class.java).orEmpty()
                                existingPlayer.child("name").value = playerName
                                existingPlayer.child("isHost").value =
                                    currentHostUid == uid
                                if (existingPlayer.child("isActive").value == null) {
                                    val existingIndex = orderedPlayers.indexOfFirst {
                                        it.key == uid
                                    }
                                    existingPlayer.child("isActive").value =
                                        existingIndex in 0 until currentMaxPlayers
                                }
                                return Transaction.success(currentData)
                            }

                            val totalPlayers = orderedPlayers.size
                            if (totalPlayers >= currentRoomCapacity) {
                                return Transaction.abort()
                            }

                            // Legacy player records without isActive are evaluated
                            // by join order, not Firebase's key iteration order.
                            var activePlayers = 0
                            for (player in orderedPlayers) {
                                val isActive = player.child("isActive")
                                    .getValue(Boolean::class.java)
                                    ?: (activePlayers < currentMaxPlayers)
                                if (isActive) activePlayers++
                            }

                            val shouldBeActive = activePlayers < currentMaxPlayers

                            val playerData =
                                hashMapOf<String, Any>(
                                    "uid" to uid,
                                    "name" to playerName,
                                    "isHost" to false,
                                    "isActive" to shouldBeActive,
                                    "joinedAt" to
                                        System.currentTimeMillis()
                                )

                            playersData.child(uid).value =
                                playerData

                            return Transaction.success(currentData)
                        }

                        override fun onComplete(
                            error: DatabaseError?,
                            committed: Boolean,
                            currentData: DataSnapshot?
                        ) {

                            if (error != null) {
                                joinButton.isEnabled = true

                                Toast.makeText(
                                    this@JoinGameActivity,
                                    "Could not join the game.",
                                    Toast.LENGTH_LONG
                                ).show()

                                return
                            }

                            if (!committed) {
                                joinButton.isEnabled = true

                                val isRoomBanned = currentData
                                    ?.child("bannedPlayers")
                                    ?.child(uid)
                                    ?.value != null
                                val message = if (isRoomBanned) {
                                    "The host has banned you from this room."
                                } else {
                                    "The game is full or has already started."
                                }

                                Toast.makeText(
                                    this@JoinGameActivity,
                                    message,
                                    Toast.LENGTH_LONG
                                ).show()

                                return
                            }

                            dialogToClose?.dismiss()

                            val gameSnapshot =
                                currentData ?: snapshot

                            // Keep the separate public summary in sync after
                            // a successful join. This remains best-effort
                            // until the new Firebase path rules are published.
                            val joinedIsPublic =
                                gameSnapshot.child("isPublic")
                                    .getValue(Boolean::class.java) == true ||
                                    gameSnapshot.child("roomType")
                                        .getValue(String::class.java)
                                        ?.equals("public", ignoreCase = true) == true
                            if (joinedIsPublic &&
                                gameSnapshot.child("status")
                                    .getValue(String::class.java) == "waiting"
                            ) {
                                val joinedPlayers = gameSnapshot.child("players")
                                    .children.count()
                                val listingCapacity = gameSnapshot.child("roomCapacity")
                                    .getValue(Int::class.java)
                                    ?: gameSnapshot.child("maxPlayers")
                                        .getValue(Int::class.java) ?: 2
                                if (joinedPlayers >= listingCapacity) {
                                    PublicGameListings.remove(database, gameCode)
                                } else {
                                    PublicGameListings.publishWaitingRoom(
                                        database = database,
                                        gameCode = gameCode,
                                        hostName = gameSnapshot.child("hostName")
                                            .getValue(String::class.java).orEmpty(),
                                        category = gameSnapshot.child("category")
                                            .getValue(String::class.java).orEmpty(),
                                        wordSelection = gameSnapshot.child("wordSelection")
                                            .getValue(String::class.java).orEmpty(),
                                        secondsPerTurn = gameSnapshot.child("secondsPerTurn")
                                            .getValue(Int::class.java) ?: 20,
                                        totalTurns = gameSnapshot.child("totalTurns")
                                            .getValue(Int::class.java) ?: 0,
                                        currentPlayers = joinedPlayers,
                                        roomCapacity = listingCapacity,
                                        maxPlayers = gameSnapshot.child("maxPlayers")
                                            .getValue(Int::class.java) ?: 2,
                                        createdAt = gameSnapshot.child("createdAt")
                                            .getValue(Long::class.java)
                                            ?: System.currentTimeMillis()
                                    )
                                }
                            }

                            val joinedPlayer = gameSnapshot.child("players").child(uid)
                            val joinedAt = joinedPlayer.child("joinedAt")
                                .getValue(Long::class.java) ?: System.currentTimeMillis()
                            val gameCreatedAt = gameSnapshot.child("createdAt")
                                .getValue(Long::class.java) ?: System.currentTimeMillis()
                            val roomType = gameSnapshot.child("roomType")
                                .getValue(String::class.java)
                                ?: if (gameSnapshot.child("isPublic").getValue(Boolean::class.java) == true) "public" else "private"
                            val nameHistory = mapOf<String, Any>(
                                "playerUid" to uid,
                                "playerName" to playerName,
                                "gameCode" to gameCode,
                                "gameCreatedAt" to gameCreatedAt,
                                "joinedAt" to joinedAt,
                                "roomType" to roomType
                            )
                            database.getReference("playerNameHistory")
                                .push()
                                .setValue(nameHistory)

val hostUid =
    gameSnapshot.child("hostUid")
        .getValue(String::class.java)

val isHost =
    if (hostUid != null) {
        hostUid == uid
    } else {
        gameSnapshot.child("players")
            .child(uid)
            .child("isHost")
            .getValue(Boolean::class.java)
            ?: false
    }

openWaitingRoom(
    gameSnapshot = gameSnapshot,
    gameCode = gameCode,
    playerName = playerName,
    enteredPassword = enteredPassword,
    isHost = isHost
)
                        }
                    }
                )
            }
            .addOnFailureListener {

                joinButton.isEnabled = true

                Toast.makeText(
                    this,
                    "Could not connect to Firebase.",
                    Toast.LENGTH_LONG
                ).show()
            }
    }

    // WAITING ROOM
    private fun openWaitingRoom(
        gameSnapshot: DataSnapshot,
        gameCode: String,
        playerName: String,
        enteredPassword: String,
isHost: Boolean
    ) {

        val playerCount =
            gameSnapshot.child("maxPlayers")
                .getValue(Int::class.java)
                ?: 2

        val roomCapacity =
            gameSnapshot.child("roomCapacity")
                .getValue(Int::class.java)
                ?: playerCount

        val waitingPlayerGuesses =
            gameSnapshot.child("waitingPlayerGuesses")
                .getValue(Int::class.java)
                ?: 2

        val wordSelection =
            gameSnapshot.child("wordSelection")
                .getValue(String::class.java)
                ?: "Random Word"

        val manualWord =
            gameSnapshot.child("manualWord")
                .getValue(String::class.java)
                ?: ""

        val category =
            gameSnapshot.child("category")
                .getValue(String::class.java)
                ?: "Random"

        val secondsPerTurn =
            gameSnapshot.child("secondsPerTurn")
                .getValue(Int::class.java)
                ?: 20

        val totalTurns =
            gameSnapshot.child("totalTurns")
                .getValue(Int::class.java)
                ?: 0

        val nextWordMaster =
            gameSnapshot.child("nextWordMaster")
                .getValue(String::class.java)
                ?: "Winner becomes Word Master"

        val destinationActivity =
            if (
                gameSnapshot.child("status")
                    .getValue(String::class.java) != "waiting"
            ) {
                OnlineGameRoundActivity::class.java
            } else {
                GameWaitingActivity::class.java
            }

        val intent =
            Intent(
                this,
                destinationActivity
            )

        intent.putExtra("gameCode", gameCode)
        intent.putExtra("playerCount", playerCount)
        intent.putExtra("roomCapacity", roomCapacity)
        intent.putExtra(
            "waitingPlayerGuesses",
            waitingPlayerGuesses
        )
        intent.putExtra("wordSelection", wordSelection)
        intent.putExtra("manualWord", manualWord)
        intent.putExtra("category", category)
        intent.putExtra("secondsPerTurn", secondsPerTurn)
        intent.putExtra("totalTurns", totalTurns)
        intent.putExtra("nextWordMaster", nextWordMaster)
        intent.putExtra("playerName", playerName)
        intent.putExtra("password", enteredPassword)
        intent.putExtra("isHost", isHost)

        startActivity(intent)
    }

private fun deleteAbandonedPublicGame(
    gameCode: String
) 
    {
    val gameReference =
        database.getReference("games")
            .child(gameCode)

    gameReference.runTransaction(
        object : Transaction.Handler {

            override fun doTransaction(
                currentData: MutableData
            ): Transaction.Result {

                if (currentData.value == null) {
    return Transaction.abort()

                }

                val status =
                    currentData.child("status")
                        .getValue(String::class.java)
                        ?: "waiting"

                if (status != "waiting") {
                    return Transaction.abort()
                }

                val isPublic =
                    currentData.child("isPublic")
                        .getValue(Boolean::class.java)
                        ?: (
                            currentData.child("roomType")
                                .getValue(String::class.java)
                                ?.lowercase() == "public"
                        )

                if (!isPublic) {
                    return Transaction.abort()
                }

                val players =
                    currentData.child("players")

                val hostUid =
                    currentData.child("hostUid")
                        .getValue(String::class.java)
                        ?: ""

                val hostExists =
                    if (hostUid.isNotBlank()) {
                        players.child(hostUid).value != null
                    } else {
                        players.children.any {
                            it.child("isHost")
                                .getValue(Boolean::class.java) == true
                        }
                    }

                if (hostExists) {
                    return Transaction.abort()
                }

                val disconnectedAt =
                    currentData.child("hostDisconnectedAt")
                        .getValue(Long::class.java)
                        ?: return Transaction.abort()

                if (
                    System.currentTimeMillis() - disconnectedAt <
                    10 * 60 * 1000L
                ) {
                    return Transaction.abort()
                }

                currentData.value = null
                return Transaction.success(currentData)
            }

            override fun onComplete(
                error: DatabaseError?,
                committed: Boolean,
                currentData: DataSnapshot?
            ) {
                if (error == null && committed &&
                    (currentData == null || !currentData.exists())
                ) {
                    PublicGameListings.remove(database, gameCode)
                }
            }
        }
    )
}

    // LISTENER CLEANUP
    private fun removePublicGamesListener() {

        val listener =
            gamesListener

        if (listener != null) {
            database
                .getReference("games")
                .removeEventListener(listener)

            gamesListener = null
        }
    }

    override fun onDestroy() {
        removePublicGamesListener()
        super.onDestroy()
    }
}
