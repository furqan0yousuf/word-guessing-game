package com.wordguessing.game

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.os.CountDownTimer
import android.util.TypedValue
import android.view.Gravity
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

import com.google.firebase.database.ServerValue
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.MutableData
import com.google.firebase.database.Transaction
import com.google.firebase.database.ValueEventListener
import kotlin.random.Random

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ReplacementSpan

class OnlineGameRoundActivity : Activity() {

    private lateinit var timerText: TextView
    private lateinit var turnText: TextView
    private lateinit var playersContainer: LinearLayout
    private lateinit var wordText: TextView
    private lateinit var statusText: TextView
    private lateinit var wholeWordButton: Button
    private lateinit var categoryText: TextView
    private lateinit var letterBoard: LinearLayout
    private lateinit var wordMasterText: TextView

    private var timer: CountDownTimer? = null
    private var wholeWordTimer: CountDownTimer? = null

    private val database = FirebaseDatabase.getInstance()
    private val auth = FirebaseAuth.getInstance()

    private var gameListener: ValueEventListener? = null

    private var gameCode = "------"
    private var myUid = ""

    private var maxPlayers = 2
    private var roomCapacity = 4
    private var waitingPlayerGuesses = 2

    private var wordSelection = "Random Word"
    private var selectedCategory = "Random"
    private var secondsPerTurn = 20
    private var totalTurns = 0
    private var nextWordMaster = "Winner becomes Word Master"
    private var manualWord: String? = null

    private var status = "waiting"
    private var roundNumber = 0
    private var roundFinished = false
    private var phase = "normal"

    private var secretWord = ""
    private var actualCategory = "Random"
    private var currentPlayerUid = ""
    private var wordMasterUid = ""
    private var turnEndsAt = 0L
    private var completedTurns = 0

    private var roundWinnerUid = ""
    private var roundWinnerName = ""

    private var finalChallengeIndex = 0

    private val playerNames = mutableMapOf<String, String>()
    private val bannedPlayerNames = mutableMapOf<String, String>()
    private val playerOrder = mutableListOf<String>()

    /*
     * This is important.
     *
     * The previous version did not keep the Firebase isActive
     * value locally and instead guessed whether a player was
     * active based on their position in playerOrder.
     *
     * That could cause waiting players to be treated as active.
     */
    private val playerActiveStates =
        mutableMapOf<String, Boolean>()

    private val scores = mutableMapOf<String, Int>()
    private val missedTurns = mutableMapOf<String, Int>()
    private val eliminatedPlayers = mutableSetOf<String>()
    private val guessedLetters = mutableSetOf<Char>()

    private val letters =
        "ABCDEFGHIJKLMNOPQRSTUVWXYZ"

    private var wholeWordAttemptUsed = false

    private var lastShownRoundFinished = 0
    private var lastShownFinalIndex = -1

    private var knownHostUid = ""
    private var isCurrentUserHost = false

    private val lastKnownPlayerIds =
        mutableSetOf<String>()

    private val lastKnownPlayerNames =
        mutableMapOf<String, String>()

    private val notifiedDepartures =
        mutableSetOf<String>()

    private var playerChangeInitialized = false
    private var singlePlayerDialogShown = false
    private var leavingGame = false

    /*
     * Timer synchronization state.
     *
     * The old code cancelled and restarted the CountDownTimer
     * on every Firebase snapshot. Clicking a letter causes a
     * Firebase snapshot, so this made the screen appear to
     * refresh/flicker.
     *
     * We now restart the timer only when one of these values
     * actually changes.
     */
    private var timerStateUid = ""
    private var timerStateEndsAt = -1L
    private var timerStatePhase = ""
    private var timerStateRound = -1

    override fun onCreate(
        savedInstanceState: Bundle?
    ) {
        super.onCreate(savedInstanceState)

        gameCode =
            intent.getStringExtra("gameCode")
                ?: "------"

        maxPlayers =
            intent.getIntExtra(
                "maxPlayers",
                intent.getIntExtra(
                    "playerCount",
                    2
                )
            )

        roomCapacity =
            intent.getIntExtra(
                "roomCapacity",
                maxPlayers
            )

        waitingPlayerGuesses =
            intent.getIntExtra(
                "waitingPlayerGuesses",
                2
            )

        wordSelection =
            intent.getStringExtra(
                "wordSelection"
            )
                ?: "Random Word"

        selectedCategory =
            intent.getStringExtra(
                "category"
            )
                ?: "Random"

        secondsPerTurn =
            intent.getIntExtra(
                "secondsPerTurn",
                20
            )

        totalTurns =
            intent.getIntExtra(
                "totalTurns",
                0
            )

        nextWordMaster =
            intent.getStringExtra(
                "nextWordMaster"
            )
                ?: "Winner becomes Word Master"

        manualWord =
            intent.getStringExtra(
                "manualWord"
            )
                ?.trim()
                ?.uppercase()

        myUid =
            auth.currentUser?.uid
                ?: ""

        createInitialScreen()

        if (myUid.isEmpty()) {

            statusText.text =
                "Firebase login is not available."

            statusText.setTextColor(
                Color.RED
            )

            return
        }

        
// Remove this player if the Firebase connection is lost.
// The host disconnect timestamp is added after the host is identified.
gameReference()
    .onDisconnect()
    .updateChildren(
        mapOf<String, Any?>(
            "players/$myUid" to null
        )
    )

        startFirebaseListener()
    }

    private fun gameReference() =
        database.reference
            .child("games")
            .child(gameCode)

    private fun createInitialScreen() {
        ElegantUi.prepare(this)
        val (scrollView, layout) = ElegantUi.page(this)

        layout.addView(ElegantUi.header(this) { confirmLeaveGame() })
        NotificationBell.addToLayout(this, layout)
        layout.addView(ElegantUi.intro(
            this,
            "Game in progress.",
            "Take your turn, find the letters, and solve the word."
        ))

        val overviewCard = ElegantUi.card(this)
        categoryText = ElegantUi.text(this, "CATEGORY  ·  Waiting...", 12f, ElegantUi.forest, Typeface.BOLD).apply {
            letterSpacing = 0.08f
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, ElegantUi.dp(this@OnlineGameRoundActivity, 8))
        }
        overviewCard.addView(categoryText)

        val codeText = ElegantUi.text(this, "GAME CODE  ·  $gameCode", 11f, ElegantUi.body, Typeface.BOLD).apply {
            gravity = Gravity.CENTER
            letterSpacing = 0.08f
        }
        overviewCard.addView(codeText)

        val info = ElegantUi.text(
            this,
            """
            Active Players: $maxPlayers
            Room Capacity: $roomCapacity
            Waiting Player Guesses: $waitingPlayerGuesses

            Turn Time: ${if (secondsPerTurn <= 0) "Unlimited" else "$secondsPerTurn seconds"}
            Total Turns: ${if (totalTurns <= 0) "Unlimited" else "$totalTurns turns"}
            Next Word Master: $nextWordMaster
            """.trimIndent(),
            13f,
            ElegantUi.body
        ).apply {
            gravity = Gravity.CENTER
            setLineSpacing(ElegantUi.dp(this@OnlineGameRoundActivity, 3).toFloat(), 1f)
            setPadding(0, ElegantUi.dp(this@OnlineGameRoundActivity, 12), 0, 0)
        }
        overviewCard.addView(info)

        playersContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, ElegantUi.dp(this@OnlineGameRoundActivity, 12), 0, 0)
        }
        overviewCard.addView(playersContainer)

        wordMasterText = ElegantUi.text(
            this,
            "Word Master information will appear here.",
            13f,
            ElegantUi.body,
            Typeface.BOLD
        ).apply {
            gravity = Gravity.CENTER
            setPadding(0, ElegantUi.dp(this@OnlineGameRoundActivity, 8), 0, 0)
        }
        overviewCard.addView(wordMasterText)
        layout.addView(overviewCard, ElegantUi.params(this, 2))

        val playCard = ElegantUi.card(this, 14).apply {
            gravity = Gravity.CENTER_HORIZONTAL
        }
        wordText = ElegantUi.text(this, "Waiting for game...", 30f, ElegantUi.forest, Typeface.BOLD).apply {
            setAutoSizeTextTypeUniformWithConfiguration(12, 30, 1, TypedValue.COMPLEX_UNIT_SP)
            maxLines = 3
            isSingleLine = false
            ellipsize = null
            gravity = Gravity.CENTER
            setPadding(ElegantUi.dp(this@OnlineGameRoundActivity, 4), ElegantUi.dp(this@OnlineGameRoundActivity, 18), ElegantUi.dp(this@OnlineGameRoundActivity, 4), ElegantUi.dp(this@OnlineGameRoundActivity, 16))
        }
        playCard.addView(wordText, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ))

        turnText = ElegantUi.text(this, "Waiting...", 18f, ElegantUi.forest, Typeface.BOLD).apply {
            gravity = Gravity.CENTER
            setPadding(0, ElegantUi.dp(this@OnlineGameRoundActivity, 4), 0, ElegantUi.dp(this@OnlineGameRoundActivity, 4))
        }
        playCard.addView(turnText)

        timerText = ElegantUi.text(this, "Time: --", 22f, ElegantUi.forest, Typeface.BOLD).apply {
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, ElegantUi.dp(this@OnlineGameRoundActivity, 12))
        }
        playCard.addView(timerText)

        wholeWordButton = Button(this).apply {
            text = "Guess whole word"
            isEnabled = false
        }
        ElegantUi.styleButton(this, wholeWordButton, true)
        wholeWordButton.setOnClickListener {
            if (roundFinished || phase != "normal") return@setOnClickListener
            if (!isMyPlayerActive()) {
                showStatus("You are a waiting player. Active players take the turns.", Color.RED)
                return@setOnClickListener
            }
            if (currentPlayerUid != myUid) {
                showStatus("It is not your turn.", Color.RED)
                return@setOnClickListener
            }
            if (wholeWordAttemptUsed) {
                showStatus("You already used your whole-word guess this turn.", Color.RED)
                return@setOnClickListener
            }
            showWholeWordDialog()
        }
        playCard.addView(wholeWordButton, ElegantUi.params(this, 6))

        statusText = ElegantUi.text(this, "Connecting to game...", 13f, ElegantUi.body, Typeface.BOLD).apply {
            gravity = Gravity.CENTER
            setPadding(ElegantUi.dp(this@OnlineGameRoundActivity, 4), ElegantUi.dp(this@OnlineGameRoundActivity, 12), ElegantUi.dp(this@OnlineGameRoundActivity, 4), ElegantUi.dp(this@OnlineGameRoundActivity, 8))
        }
        playCard.addView(statusText)

        letterBoard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, ElegantUi.dp(this@OnlineGameRoundActivity, 8), 0, 0)
        }
        playCard.addView(letterBoard)
        layout.addView(playCard, ElegantUi.params(this, 14))

        val leaveButton = Button(this).apply { text = "Leave game" }
        ElegantUi.styleButton(this, leaveButton, false)
        layout.addView(leaveButton, ElegantUi.params(this, 14))
        leaveButton.setOnClickListener { confirmLeaveGame() }

        createLetterButtons()
        setContentView(scrollView)
    }

    private fun createLetterButtons() {

        letterBoard.removeAllViews()

        var currentRow =
            LinearLayout(this)

        currentRow.orientation =
            LinearLayout.HORIZONTAL

        currentRow.gravity =
            Gravity.CENTER

        letterBoard.addView(
            currentRow
        )

        for (i in letters.indices) {

            val letter =
                letters[i]

            val button =
                Button(this)

            button.text =
                letter.toString()

            button.textSize =
                13f

            button.setTextColor(
                Color.WHITE
            )

            button.background = ElegantUi.rounded(this, ElegantUi.sage, 9)
            button.setTextColor(ElegantUi.forest)
            button.minHeight = ElegantUi.dp(this, 42)
            button.setPadding(
                ElegantUi.dp(this, 5),
                ElegantUi.dp(this, 4),
                ElegantUi.dp(this, 5),
                ElegantUi.dp(this, 4)
            )

            button.tag =
                letter

            button.setOnClickListener {

                if (
                    roundFinished ||
                    phase != "normal"
                ) {
                    return@setOnClickListener
                }

                if (
                    !isMyPlayerActive()
                ) {

                    showStatus(
                        "You are a waiting player. Active players take the turns.",
                        Color.RED
                    )

                    return@setOnClickListener
                }

                if (
                    currentPlayerUid != myUid
                ) {

                    showStatus(
                        "It is not your turn.",
                        Color.RED
                    )

                    return@setOnClickListener
                }

                if (
                    guessedLetters.contains(
                        letter
                    )
                ) {

                    showStatus(
                        "Already guessed.",
                        Color.RED
                    )

                    return@setOnClickListener
                }

                processLetterGuess(
                    letter
                )
            }

            currentRow.addView(
                button,
                LinearLayout.LayoutParams(
                    0,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    1f
                )
            )

            if (
                (i + 1) % 6 == 0
            ) {

                currentRow =
                    LinearLayout(this)

                currentRow.orientation =
                    LinearLayout.HORIZONTAL

                currentRow.gravity =
                    Gravity.CENTER

                letterBoard.addView(
                    currentRow
                )
            }
        }
    }

    private fun startFirebaseListener() {

        val reference =
            gameReference()

        gameListener =
            object : ValueEventListener {

                override fun onDataChange(
                    snapshot: DataSnapshot
                ) {

                    if (leavingGame) {
                        return
                    }

                    if (!snapshot.exists()) {

                        stopTimers()

                        showStatus(
                            "Game no longer exists.",
                            Color.RED
                        )

                        return
                    }

                    readGameState(
                        snapshot
                    )
                }

                override fun onCancelled(
                    error: DatabaseError
                ) {

                    if (!leavingGame) {

                        showStatus(
                            "Firebase error: ${error.message}",
                            Color.RED
                        )
                    }
                }
            }

        reference.addValueEventListener(
            gameListener!!
        )
    }

    private fun readGameState(
        snapshot: DataSnapshot
    ) {

        val oldStatus =
            status

        val oldCurrentPlayer =
            currentPlayerUid

        val oldTurnEndsAt =
            turnEndsAt

        val oldPhase =
            phase

        val oldRoundNumber =
            roundNumber

        status =
            snapshot.child("status")
                .getValue(
                    String::class.java
                )
                ?: "waiting"

        wordSelection =
            snapshot.child("wordSelection")
                .getValue(
                    String::class.java
                )
                ?: wordSelection

        selectedCategory =
            snapshot.child("category")
                .getValue(
                    String::class.java
                )
                ?: selectedCategory

        secondsPerTurn =
            snapshot.child("secondsPerTurn")
                .getValue(
                    Int::class.java
                )
                ?: secondsPerTurn

        totalTurns =
            snapshot.child("totalTurns")
                .getValue(
                    Int::class.java
                )
                ?: totalTurns

        nextWordMaster =
            snapshot.child("nextWordMaster")
                .getValue(
                    String::class.java
                )
                ?: nextWordMaster

        roomCapacity =
            snapshot.child("roomCapacity")
                .getValue(
                    Int::class.java
                )
                ?: roomCapacity

        waitingPlayerGuesses =
            snapshot.child(
                "waitingPlayerGuesses"
            )
                .getValue(
                    Int::class.java
                )
                ?: waitingPlayerGuesses

        secretWord =
            snapshot.child("secretWord")
                .getValue(
                    String::class.java
                )
                ?: ""

        actualCategory =
            snapshot.child("actualCategory")
                .getValue(
                    String::class.java
                )
                ?: selectedCategory

        currentPlayerUid =
            snapshot.child(
                "currentPlayerUid"
            )
                .getValue(
                    String::class.java
                )
                ?: ""

        wordMasterUid =
            snapshot.child(
                "wordMasterUid"
            )
                .getValue(
                    String::class.java
                )
                ?: ""

        knownHostUid =
            snapshot.child("hostUid")
                .getValue(
                    String::class.java
                )
                ?: ""

        isCurrentUserHost = if (knownHostUid.isNotBlank()) {
            knownHostUid == myUid
        } else {
            snapshot.child("players")
                .child(myUid)
                .child("isHost")
                .getValue(Boolean::class.java) == true
        }

        bannedPlayerNames.clear()
        snapshot.child("bannedPlayers").children.forEach { banned ->
            val bannedUid = banned.key ?: return@forEach
            if (banned.child("bannedAt").value != null) {
                bannedPlayerNames[bannedUid] =
                    banned.child("name").getValue(String::class.java) ?: "Former player"
            }
        }

        val disconnectUpdates =
    mutableMapOf<String, Any?>()

disconnectUpdates["players/$myUid"] = null

if (knownHostUid == myUid) {

    if (
        snapshot.child("hostDisconnectedAt").exists()
    ) {
        gameReference()
            .child("hostDisconnectedAt")
            .removeValue()
    }

    disconnectUpdates["hostDisconnectedAt"] =
        ServerValue.TIMESTAMP
}

gameReference()
    .onDisconnect()
    .updateChildren(disconnectUpdates)

        turnEndsAt =
            snapshot.child("turnEndsAt")
                .getValue(
                    Long::class.java
                )
                ?: 0L

        completedTurns =
            snapshot.child(
                "completedTurns"
            )
                .getValue(
                    Int::class.java
                )
                ?: 0

        roundNumber =
            snapshot.child("roundNumber")
                .getValue(
                    Int::class.java
                )
                ?: 0

        roundWinnerUid =
            snapshot.child(
                "roundWinnerUid"
            )
                .getValue(
                    String::class.java
                )
                ?: ""

        roundWinnerName =
            snapshot.child(
                "roundWinnerName"
            )
                .getValue(
                    String::class.java
                )
                ?: ""

        phase =
            snapshot.child("phase")
                .getValue(
                    String::class.java
                )
                ?: "normal"

        finalChallengeIndex =
            snapshot.child(
                "finalChallengeIndex"
            )
                .getValue(
                    Int::class.java
                )
                ?: 0

        readPlayers(
            snapshot
        )

        if (!snapshot.child("players").child(myUid).exists()) {
            stopTimers()
            leavingGame = true
            Toast.makeText(
                this,
                "You were removed from this room by the host.",
                Toast.LENGTH_LONG
            ).show()
            finish()
            return
        }

        repairRoomAfterDeparture(snapshot)

        readGuessedLetters(
            snapshot
        )

        readScores(
            snapshot
        )

        readMissedTurns(
            snapshot
        )

        readEliminatedPlayers(
            snapshot
        )

        roundFinished =
            status == "roundFinished"

        /*
         * If Firebase tells us the turn changed, clear the
         * local whole-word attempt flag for the new turn.
         */
        if (
            oldCurrentPlayer != currentPlayerUid ||
            oldRoundNumber != roundNumber ||
            oldPhase != phase
        ) {

            wholeWordAttemptUsed =
                false
        }

        updateAllUI()

        if (
            status == "waiting" &&
            isHost(snapshot)
        ) {

            initializeFirstRound(
                snapshot
            )

            return
        }

        if (
            status == "roundFinished"
        ) {

            stopTimers()

            setWholeWordButtonEnabled(
                false
            )

            showRoundFinishedDialogIfNeeded()

            return
        }

        if (
            status == "playing"
        ) {

            val activePlayers =
                getActivePlayersFromSnapshot(
                    snapshot
                )

            if (
                activePlayers.size == 1
            ) {

                showSinglePlayerChoiceIfNeeded()
            }

            if (
                phase == "final"
            ) {

                handleFinalChallenge()

            } else {

                /*
                 * Do NOT blindly restart the timer here.
                 *
                 * This is the main fix for the visual refresh
                 * that happened after clicking letters.
                 */
                val stateChanged =
                    oldStatus != status ||
                        oldCurrentPlayer !=
                        currentPlayerUid ||
                        oldTurnEndsAt !=
                        turnEndsAt ||
                        oldPhase != phase ||
                        oldRoundNumber !=
                        roundNumber

                startSynchronizedTimer(
                    forceRestart = stateChanged
                )

                maybeStartNormalTurnUI()
            }
        }
    }

    private fun readPlayers(
        snapshot: DataSnapshot
    ) {

        val previousIds =
            lastKnownPlayerIds.toSet()

        val previousNames =
            lastKnownPlayerNames.toMap()

        playerNames.clear()
        playerOrder.clear()
        playerActiveStates.clear()

        maxPlayers =
            snapshot.child("maxPlayers")
                .getValue(Int::class.java)
                ?: maxPlayers

        val playersSnapshot =
            snapshot.child("players")

        val temp =
            mutableListOf<
                Triple<String, String, Long>
            >()

        for (
            child in playersSnapshot.children
        ) {

            val uid =
                child.key ?: continue

            val name =
                child.child("name")
                    .getValue(
                        String::class.java
                    )
                    ?: "Player"

            val joinedAt =
                child.child("joinedAt")
                    .getValue(
                        Long::class.java
                    )
                    ?: 0L

            playerNames[uid] =
                name

            temp.add(
                Triple(
                    uid,
                    name,
                    joinedAt
                )
            )
        }

        temp.sortBy {
            it.third
        }

        var activeCount = 0

        for (item in temp) {

            val uid = item.first
            val storedActive =
                playersSnapshot.child(uid)
                    .child("isActive")
                    .getValue(Boolean::class.java)

            val isActive =
                storedActive ?: (activeCount < maxPlayers)

            if (isActive) {
                activeCount++
            }

            playerOrder.add(uid)
            playerActiveStates[uid] = isActive
        }

        roomCapacity =
            snapshot.child("roomCapacity")
                .getValue(
                    Int::class.java
                )
                ?: roomCapacity

        waitingPlayerGuesses =
            snapshot.child(
                "waitingPlayerGuesses"
            )
                .getValue(
                    Int::class.java
                )
                ?: waitingPlayerGuesses

        val currentIds =
            playerOrder.toSet()

        if (
            playerChangeInitialized
        ) {

            val departed =
                previousIds.filter {
                    !currentIds.contains(it)
                }

            if (
                departed.isNotEmpty()
            ) {

                for (
                    uid in departed
                ) {

                    if (
                        !notifiedDepartures.contains(
                            uid
                        )
                    ) {

                        notifiedDepartures.add(
                            uid
                        )

                        val departedName =
                            previousNames[uid]
                                ?: "A player"

                        showPlayerLeftNotification(
                            departedName
                        )
                    }
                }
            }
        }

        lastKnownPlayerIds.clear()
        lastKnownPlayerIds.addAll(
            currentIds
        )

        lastKnownPlayerNames.clear()
        lastKnownPlayerNames.putAll(
            playerNames
        )

        playerChangeInitialized =
            true
    }


    private fun repairRoomAfterDeparture(
        snapshot: DataSnapshot
    ) {
        val players = snapshot.child("players")
        val playerIds = players.children.mapNotNull { it.key }
        val hostUid = snapshot.child("hostUid")
            .getValue(String::class.java).orEmpty()
        val currentUid = snapshot.child("currentPlayerUid")
            .getValue(String::class.java).orEmpty()
        val masterUid = snapshot.child("wordMasterUid")
            .getValue(String::class.java).orEmpty()
        val gameStatus = snapshot.child("status")
            .getValue(String::class.java).orEmpty()

        val hostFlagsNeedRepair = players.children.any { player ->
            val playerUid = player.key ?: return@any false
            val shouldBeHost = playerUid == hostUid
            (player.child("isHost").getValue(Boolean::class.java) ?: false) != shouldBeHost
        }

        val currentPlayerIsActive = currentUid.isNotEmpty() &&
            players.child(currentUid).exists() &&
            getActivePlayersFromSnapshot(snapshot).contains(currentUid)

        val needsRepair =
            playerIds.isEmpty() ||
                hostUid.isEmpty() ||
                !playerIds.contains(hostUid) ||
                hostFlagsNeedRepair ||
                (masterUid.isNotEmpty() && !playerIds.contains(masterUid)) ||
                (currentUid.isNotEmpty() && !currentPlayerIsActive) ||
                (gameStatus == "playing" && currentUid.isEmpty())

        if (!needsRepair) return

        gameReference().runTransaction(
            object : Transaction.Handler {
                override fun doTransaction(data: MutableData): Transaction.Result {
                    if (data.value == null) {
                        return Transaction.abort()
                    }

                    val playersNode = data.child("players")
                    val orderedPlayers = playersNode.children
                        .filter { it.key != null }
                        .sortedBy {
                            it.child("joinedAt").getValue(Long::class.java) ?: 0L
                        }

                    if (orderedPlayers.isEmpty()) {
                        data.value = null
                        return Transaction.success(data)
                    }

                    val remainingIds = orderedPlayers.mapNotNull { it.key }
                    val activeIds =
                        getActivePlayerIds(data)

                    val oldHost = data.child("hostUid")
                        .getValue(String::class.java).orEmpty()

                    val selectedHost = if (oldHost in remainingIds) {
                        oldHost
                    } else {
                        activeIds.firstOrNull() ?: remainingIds.first()
                    }

                    data.child("hostUid").value = selectedHost
                    data.child("hostName").value =
                        playersNode.child(selectedHost).child("name")
                            .getValue(String::class.java) ?: "Player"

                    // Keep the UID and per-player host flags consistent.
                    for (player in orderedPlayers) {
                        val playerUid = player.key ?: continue
                        playersNode.child(playerUid).child("isHost").value =
                            playerUid == selectedHost
                    }

                    // A previous host's disconnect marker must not survive host transfer.
                    data.child("hostDisconnectedAt").value = null

                    var masterUid = data.child("wordMasterUid")
                        .getValue(String::class.java).orEmpty()

                    if (masterUid.isNotEmpty() && masterUid !in remainingIds) {
                        masterUid = activeIds.firstOrNull().orEmpty()
                        data.child("wordMasterUid").value = masterUid
                    }

                    val currentStatus = data.child("status")
                        .getValue(String::class.java).orEmpty()
                    val currentUid = data.child("currentPlayerUid")
                        .getValue(String::class.java).orEmpty()
                    val currentIsActive = currentUid in activeIds

                    if (currentStatus == "playing" && !currentIsActive) {
                        val eliminated = data.child("eliminatedPlayers")
                        val eligible = activeIds.filter { candidateUid ->
                            candidateUid != masterUid &&
                                eliminated.child(candidateUid)
                                    .getValue(Boolean::class.java) != true
                        }
                        val nextPlayer = eligible.firstOrNull()
                            ?: activeIds.firstOrNull().orEmpty()

                        data.child("currentPlayerUid").value = nextPlayer
                        data.child("turnEndsAt").value =
                            if (nextPlayer.isEmpty() || secondsPerTurn <= 0) {
                                0L
                            } else {
                                System.currentTimeMillis() + secondsPerTurn * 1000L
                            }
                    }

                    return Transaction.success(data)
                }

                override fun onComplete(
                    error: DatabaseError?,
                    committed: Boolean,
                    currentData: DataSnapshot?
                ) {
                    // The Firebase value listener refreshes the game after repair.
                }
            }
        )
    }

    private fun isPlayerActive(
        data: MutableData,
        uid: String
    ): Boolean {

        return getActivePlayerIds(data).contains(uid)
    }

    private fun isMyPlayerActive(): Boolean {

        if (myUid.isEmpty()) {
            return false
        }

        return playerActiveStates[
            myUid
        ] ?: false
    }

    private fun getActivePlayersFromSnapshot(
        snapshot: DataSnapshot
    ): List<String> {

        val orderedPlayers =
            snapshot.child("players")
                .children
                .sortedBy { child ->
                    child.child("joinedAt")
                        .getValue(Long::class.java) ?: 0L
                }

        val active = mutableListOf<String>()
        var activeCount = 0
        val activeLimit =
            snapshot.child("maxPlayers")
                .getValue(Int::class.java)
                ?: maxPlayers

        for (child in orderedPlayers) {
            val uid = child.key ?: continue
            val storedActive =
                child.child("isActive")
                    .getValue(Boolean::class.java)
            val isActive =
                storedActive ?: (activeCount < activeLimit)

            if (isActive) {
                active.add(uid)
                activeCount++
            }
        }

        return active
    }

    private fun getActivePlayerIds(
        data: MutableData
    ): List<String> {

        val orderedPlayers =
            data.child("players")
                .children
                .sortedBy { child ->
                    child.child("joinedAt")
                        .getValue(Long::class.java) ?: 0L
                }

        val active = mutableListOf<String>()
        var activeCount = 0
        val activeLimit =
            data.child("maxPlayers")
                .getValue(Int::class.java)
                ?: maxPlayers

        for (child in orderedPlayers) {
            val uid = child.key ?: continue
            val storedActive =
                child.child("isActive")
                    .getValue(Boolean::class.java)
            val isActive =
                storedActive ?: (activeCount < activeLimit)

            if (isActive) {
                active.add(uid)
                activeCount++
            }
        }

        return active
    }

    private fun showPlayerLeftNotification(
        departedName: String
    ) {

        if (leavingGame) {
            return
        }

        Toast.makeText(
            this,
            "$departedName left the game.",
            Toast.LENGTH_LONG
        ).show()

        val activeCount =
            getCurrentActivePlayerCount()

        if (
            activeCount == 1
        ) {

            showStatus(
                "$departedName left. There is now only one active player.",
                GameTheme.forest
            )

        } else {

            showStatus(
                "$departedName left the game. $activeCount active players remain.",
                GameTheme.forest
            )
        }
    }

    private fun getCurrentActivePlayerCount():
        Int {

        return playerActiveStates.values.count {
            it
        }
    }

    private fun showSinglePlayerChoiceIfNeeded() {

        if (
            singlePlayerDialogShown ||
            roundFinished ||
            myUid.isEmpty()
        ) {
            return
        }

        val activeCount =
            getCurrentActivePlayerCount()

        if (
            activeCount != 1
        ) {
            return
        }

        if (
            !isMyPlayerActive()
        ) {
            return
        }

        if (
            currentPlayerUid != myUid
        ) {
            return
        }

        singlePlayerDialogShown =
            true

        AlertDialog.Builder(this)
            .setTitle(
                "You are now the only active player"
            )
            .setMessage(
                "The other active player left the game.\n\n" +
                    "You can continue guessing by yourself, " +
                    "or leave the game."
            )
            .setPositiveButton(
                "Continue Playing"
            ) { dialog, _ ->

                dialog.dismiss()

                showStatus(
                    "You are now playing alone. Continue guessing!",
                    GameTheme.accent
                )
            }
            .setNegativeButton(
                "Leave Game"
            ) { _, _ ->

                leaveGame()
            }
            .setCancelable(false)
            .show().also { GameTheme.styleDialog(it) }
    }

    private fun readGuessedLetters(
        snapshot: DataSnapshot
    ) {

        guessedLetters.clear()

        val guessed =
            snapshot.child(
                "guessedLetters"
            )

        for (
            child in guessed.children
        ) {

            val value =
                child.getValue(
                    Boolean::class.java
                ) ?: false

            if (value) {

                val letter =
                    child.key?.firstOrNull()

                if (letter != null) {
                    guessedLetters.add(letter)
                }
            }
        }
    }

    private fun readScores(
        snapshot: DataSnapshot
    ) {

        scores.clear()

        val scoreSnapshot =
            snapshot.child("scores")

        for (
            child in scoreSnapshot.children
        ) {

            val uid =
                child.key ?: continue

            scores[uid] =
                child.getValue(
                    Int::class.java
                ) ?: 0
        }
    }

    private fun readMissedTurns(
        snapshot: DataSnapshot
    ) {

        missedTurns.clear()

        val missSnapshot =
            snapshot.child(
                "missedTurns"
            )

        for (
            child in missSnapshot.children
        ) {

            val uid =
                child.key ?: continue

            missedTurns[uid] =
                child.getValue(
                    Int::class.java
                ) ?: 0
        }
    }

    private fun readEliminatedPlayers(
        snapshot: DataSnapshot
    ) {

        eliminatedPlayers.clear()

        val eliminated =
            snapshot.child(
                "eliminatedPlayers"
            )

        for (
            child in eliminated.children
        ) {

            val value =
                child.getValue(
                    Boolean::class.java
                ) ?: false

            if (value) {

                child.key?.let {
                    eliminatedPlayers.add(it)
                }
            }
        }
    }

    private fun isHost(
        snapshot: DataSnapshot
    ): Boolean {

        val hostUid =
            snapshot.child("hostUid")
                .getValue(
                    String::class.java
                )

        return hostUid == myUid
    }

    private fun initializeFirstRound(
        snapshot: DataSnapshot
    ) {

        val currentStatus =
            snapshot.child("status")
                .getValue(
                    String::class.java
                )

        if (
            currentStatus != "waiting"
        ) {
            return
        }

        val activePlayers =
            getActivePlayersFromSnapshot(
                snapshot
            )

        if (
            activePlayers.size < 2
        ) {

            showStatus(
                "Waiting for at least 2 active players.",
                Color.DKGRAY
            )

            return
        }

        val selected =
            chooseOnlineWord()

        val firstPlayerUid =
            chooseFirstPlayer(
                snapshot,
                activePlayers
            )

        if (
            firstPlayerUid.isEmpty()
        ) {
            return
        }

        val updates =
            hashMapOf<String, Any>(
                "status" to
                    "playing",

                "roundNumber" to
                    1,

                "phase" to
                    "normal",

                "secretWord" to
                    selected.first,

                "actualCategory" to
                    selected.second,

                "currentPlayerUid" to
                    firstPlayerUid,

                "completedTurns" to
                    0,

                "roundWinnerUid" to
                    "",

                "roundWinnerName" to
                    "",

                "wordMasterUid" to
                    getInitialWordMasterUid(
                        snapshot
                    ),

                "turnEndsAt" to
                    getNewTurnEndTime(),

                "guessedLetters" to
                    emptyMap<String, Any>(),

                "scores" to
                    createInitialScores(
                        activePlayers
                    ),

                "missedTurns" to
                    createInitialMisses(
                        activePlayers
                    ),

                "eliminatedPlayers" to
                    emptyMap<String, Any>(),

                "finalChallengePlayers" to
                    emptyList<String>(),

                "finalChallengeIndex" to
                    0
            )

        gameReference()
            .updateChildren(
                updates
            )
            .addOnSuccessListener {
                // A room stops being publicly discoverable as soon as
                // its first round starts.
                PublicGameListings.remove(database, gameCode)
            }
    }

    private fun chooseOnlineWord():
        Pair<String, String> {

        if (
            wordSelection != "Random Word"
        ) {

            val word =
                manualWord
                    ?.trim()
                    ?.uppercase()
                    ?: "APPLE"

            val category =
                if (
                    selectedCategory ==
                    "Random"
                ) {
                    "Random"
                } else {
                    selectedCategory
                }

            return Pair(
                word,
                category
            )
        }

        val categoryNames =
            if (
                selectedCategory ==
                "Random"
            ) {

                WordBank.categories.keys
                    .toList()

            } else {

                listOf(
                    selectedCategory
                )
            }

        if (
            categoryNames.isEmpty()
        ) {

            return Pair(
                "APPLE",
                "Random"
            )
        }

        val category =
            categoryNames[
                Random.nextInt(
                    categoryNames.size
                )
            ]

        val words =
            WordBank.categories[
                category
            ]
                ?: listOf(
                    "APPLE"
                )

        val word =
            words[
                Random.nextInt(
                    words.size
                )
            ]

        return Pair(
            word,
            category
        )
    }

    private fun chooseFirstPlayer(
        snapshot: DataSnapshot,
        activePlayers: List<String>
    ): String {

        if (
            wordSelection !=
            "Random Word"
        ) {

            val master =
                activePlayers.firstOrNull {
                    snapshot.child("players")
                        .child(it)
                        .child("isHost")
                        .getValue(
                            Boolean::class.java
                        ) == true
                }

            if (
                master != null
            ) {

                val nonMaster =
                    activePlayers.firstOrNull {
                        it != master
                    }

                if (
                    nonMaster != null
                ) {
                    return nonMaster
                }
            }
        }

        return activePlayers.firstOrNull()
            ?: ""
    }

    private fun getInitialWordMasterUid(
        snapshot: DataSnapshot
    ): String {

        if (
            wordSelection ==
            "Random Word"
        ) {
            return ""
        }

        return snapshot.child("hostUid")
            .getValue(
                String::class.java
            )
            ?: ""
    }

    private fun createInitialScores(
        activePlayers: List<String>
    ): Map<String, Any> {

        val map =
            mutableMapOf<String, Any>()

        for (
            uid in activePlayers
        ) {

            map[uid] = 0
        }

        return map
    }

    private fun createInitialMisses(
        activePlayers: List<String>
    ): Map<String, Any> {

        val map =
            mutableMapOf<String, Any>()

        for (
            uid in activePlayers
        ) {

            map[uid] = 0
        }

        return map
    }

    private fun getNewTurnEndTime(): Long {

        if (
            secondsPerTurn <= 0
        ) {
            return 0L
        }

        return System.currentTimeMillis() +
            secondsPerTurn * 1000L
    }

    private fun moderatePlayerDuringGame(targetUid: String, targetName: String, ban: Boolean) {
        if (!isCurrentUserHost || targetUid == myUid) return

        gameReference().runTransaction(object : Transaction.Handler {
            override fun doTransaction(data: MutableData): Transaction.Result {
                if (data.value == null) return Transaction.abort()
                val storedHostUid = data.child("hostUid").getValue(String::class.java).orEmpty()
                val hostAuthorized = if (storedHostUid.isNotBlank()) {
                    storedHostUid == myUid
                } else {
                    data.child("players").child(myUid).child("isHost").getValue(Boolean::class.java) == true
                }
                if (!hostAuthorized || data.child("players").child(targetUid).value == null) {
                    return Transaction.abort()
                }

                if (ban) {
                    data.child("bannedPlayers").child(targetUid).value = mapOf(
                        "bannedAt" to System.currentTimeMillis(),
                        "name" to targetName
                    )
                }
                data.child("players").child(targetUid).value = null
                return Transaction.success(data)
            }

            override fun onComplete(error: DatabaseError?, committed: Boolean, currentData: DataSnapshot?) {
                if (isFinishing || isDestroyed) return
                val message = when {
                    error != null -> "Could not update this player."
                    !committed -> "The player could not be managed. Please refresh and try again."
                    ban -> "$targetName was banned from this room."
                    else -> "$targetName was kicked from this room."
                }
                Toast.makeText(this@OnlineGameRoundActivity, message, Toast.LENGTH_LONG).show()
            }
        }, false)
    }

    private fun showBannedPlayerOptionsDuringGame(targetUid: String, targetName: String) {
        if (!isCurrentUserHost) return
        AlertDialog.Builder(this)
            .setTitle(targetName)
            .setItems(arrayOf("Unban")) { _, _ ->
                unbanPlayerDuringGame(targetUid, targetName)
            }
            .setNegativeButton("Cancel", null)
            .show().also { GameTheme.styleDialog(it) }
    }

    private fun unbanPlayerDuringGame(targetUid: String, targetName: String) {
        if (!isCurrentUserHost || targetUid.isBlank()) return

        gameReference().runTransaction(object : Transaction.Handler {
            override fun doTransaction(data: MutableData): Transaction.Result {
                if (data.value == null) return Transaction.abort()
                val storedHostUid = data.child("hostUid").getValue(String::class.java).orEmpty()
                val hostAuthorized = if (storedHostUid.isNotBlank()) {
                    storedHostUid == myUid
                } else {
                    data.child("players").child(myUid).child("isHost").getValue(Boolean::class.java) == true
                }
                if (!hostAuthorized) return Transaction.abort()
                data.child("bannedPlayers").child(targetUid).value = null
                return Transaction.success(data)
            }

            override fun onComplete(error: DatabaseError?, committed: Boolean, currentData: DataSnapshot?) {
                if (isFinishing || isDestroyed) return
                val message = if (error == null && committed) {
                    "$targetName has been unbanned and may rejoin this room."
                } else {
                    "Could not unban this player."
                }
                Toast.makeText(this@OnlineGameRoundActivity, message, Toast.LENGTH_LONG).show()
            }
        }, false)
    }

    private fun updateAllUI() {

        val categoryDisplay =
            if (
                selectedCategory ==
                "Random" &&
                wordSelection ==
                "Random Word"
            ) {

                "Random: $actualCategory"

            } else {

                actualCategory
            }

        categoryText.text =
            "CATEGORY: $categoryDisplay"

        updatePlayerList()
        updateWordMasterDisplay()
        updateWordDisplay()
        updateLetterButtons()
        updateTurnDisplay()

        if (
            phase == "final"
        ) {

            wholeWordButton.isEnabled =
                false
        }
    }

    private fun updateWordMasterDisplay() {

        if (
            wordSelection ==
            "Random Word"
        ) {

            wordMasterText.text =
                "Random Word — no Word Master"

            wordMasterText.setTextColor(
                GameTheme.forest
            )

            return
        }

        if (
            wordMasterUid.isEmpty()
        ) {

            wordMasterText.text =
                "Word Master: Waiting..."

            wordMasterText.setTextColor(
                Color.DKGRAY
            )

            return
        }

        val name =
            playerNames[
                wordMasterUid
            ] ?: "Player"

        wordMasterText.text =
            "WORD MASTER: $name"

        wordMasterText.setTextColor(
            GameTheme.forest
        )
    }

    private fun updatePlayerList() {
        playersContainer.removeAllViews()
        val activeCount = getLocalActivePlayerCount()
        val waitingCount = (playerOrder.size - activeCount).coerceAtLeast(0)
        playersContainer.addView(ElegantUi.text(
            this, "Active: $activeCount / $maxPlayers    ·    Waiting: $waitingCount",
            13f, ElegantUi.body, Typeface.BOLD
        ))

        for (uid in playerOrder) {
            val name = playerNames[uid] ?: "Player"
            val active = isPlayerCurrentlyActive(uid)
            val details = StringBuilder()
            details.append(if (active) "🟢 " else "🟡 ")
            details.append(name)
            details.append(" — Score: \${scores[uid] ?: 0}")
            if (!active) details.append(" — WAITING")
            else if (eliminatedPlayers.contains(uid)) details.append(" — ELIMINATED")
            else if (uid == currentPlayerUid) details.append(" — CURRENT TURN")
            if (uid == wordMasterUid) details.append(" — WORD MASTER")
            if (active && activeCount >= 3) details.append(" — Misses: \${missedTurns[uid] ?: 0}/3")

            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val nameLabel = ElegantUi.text(this, details.toString(), 13f, ElegantUi.forest, Typeface.BOLD)
            row.addView(nameLabel, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            if (uid != myUid) {
                val gearButton = Button(this).apply {
                    text = "⚙"
                    textSize = 17f
                    minWidth = ElegantUi.dp(this@OnlineGameRoundActivity, 42)
                    contentDescription = "Options for $name"
                }
                ElegantUi.styleButton(this, gearButton, false)
                gearButton.setOnClickListener { showPlayerOptions(uid, name) }
                row.addView(gearButton)
            }
            playersContainer.addView(row, ElegantUi.params(this, 4))
        }

        if (isCurrentUserHost && bannedPlayerNames.isNotEmpty()) {
            playersContainer.addView(
                ElegantUi.label(this, "BANNED FROM THIS ROOM"),
                ElegantUi.params(this, 10)
            )
            for ((bannedUid, bannedName) in bannedPlayerNames) {
                val bannedRow = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                }
                bannedRow.addView(
                    ElegantUi.text(this, bannedName, 13f, ElegantUi.body),
                    LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                )
                val gearButton = Button(this).apply {
                    text = "⚙"
                    textSize = 17f
                    minWidth = ElegantUi.dp(this@OnlineGameRoundActivity, 42)
                    contentDescription = "Unban options for $bannedName"
                }
                ElegantUi.styleButton(this, gearButton, false)
                gearButton.setOnClickListener { showBannedPlayerOptionsDuringGame(bannedUid, bannedName) }
                bannedRow.addView(gearButton)
                playersContainer.addView(bannedRow, ElegantUi.params(this, 4))
            }
        }

        if (currentPlayerUid == myUid && !roundFinished) turnText.setTextColor(GameTheme.accent)
    }

    private fun showPlayerOptions(targetUid: String, targetName: String) {
        if (targetUid == myUid || leavingGame) return
        gameReference().child("bannedPlayers").child(targetUid).get()
            .addOnSuccessListener { bannedSnapshot ->
                if (isFinishing || isDestroyed) return@addOnSuccessListener
                val banned = bannedSnapshot.child("bannedAt").value != null
                val options = if (isCurrentUserHost) {
                    if (banned) arrayOf("Unban", "Report") else arrayOf("Ban", "Report")
                } else arrayOf("Report")
                AlertDialog.Builder(this)
                    .setTitle(targetName)
                    .setItems(options) { _, which ->
                        when (options[which]) {
                            "Ban" -> confirmBanDuringGame(targetUid, targetName)
                            "Unban" -> unbanPlayerDuringGame(targetUid, targetName)
                            "Report" -> showReportDialog(targetUid, targetName)
                        }
                    }
                    .setNegativeButton("Cancel", null)
                    .show().also { GameTheme.styleDialog(it) }
            }
            .addOnFailureListener {
                if (!isFinishing && !isDestroyed) Toast.makeText(this, "Could not load player options.", Toast.LENGTH_SHORT).show()
            }
    }

    private fun confirmBanDuringGame(targetUid: String, targetName: String) {
        if (!isCurrentUserHost || targetUid == myUid) return
        AlertDialog.Builder(this)
            .setTitle("Ban $targetName?")
            .setMessage("This removes the player from the room and prevents this account from rejoining until you unban them.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Ban") { _, _ -> moderatePlayerDuringGame(targetUid, targetName, ban = true) }
            .show().also { GameTheme.styleDialog(it) }
    }

    private fun showReportDialog(targetUid: String, targetName: String) {
        if (targetUid == myUid || auth.currentUser == null) return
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
                val report = mapOf(
                    "reporterUid" to myUid,
                    "reporterName" to (playerNames[myUid] ?: "Player"),
                    "targetUid" to targetUid,
                    "targetName" to targetName,
                    "reason" to reasons[which],
                    "reportedAt" to ServerValue.TIMESTAMP,
                    "status" to "pending"
                )
                database.reference.child("playerReports").push().setValue(
                    report + mapOf("gameCode" to gameCode)
                )
                    .addOnSuccessListener {
                        if (!isFinishing && !isDestroyed) Toast.makeText(this, "Report submitted. Thank you for helping keep the game safe.", Toast.LENGTH_LONG).show()
                    }
                    .addOnFailureListener {
                        if (!isFinishing && !isDestroyed) Toast.makeText(this, "Could not submit report. Please try again.", Toast.LENGTH_LONG).show()
                    }
            }
            .setNegativeButton("Cancel", null)
            .show().also { GameTheme.styleDialog(it) }
    }

    private fun getLocalActivePlayerCount():
        Int {

        return playerActiveStates.values.count {
            it
        }
    }

    private fun isPlayerCurrentlyActive(
        uid: String
    ): Boolean {

        return playerActiveStates[
            uid
        ] ?: false
    }


private fun updateWordDisplay() {

    if (secretWord.isEmpty()) {
        wordText.text = "Waiting for word..."
        return
    }

    val displayText = if (roundFinished) {
        secretWord.uppercase()
    } else {
        secretWord.uppercase()
            .split(' ')
            .joinToString(" ") { word ->
                word.map { letter ->
                    if (
                        guessedLetters.contains(letter) ||
                        !letter.isLetter()
                    ) {
                        letter.toString()
                    } else {
                        "-"
                    }
                }.joinToString("")
            }
    }

    setWordDisplayText(displayText)
}

private fun setWordDisplayText(displayText: String) {

    val formatted = SpannableStringBuilder()

    val words = displayText
        .trim()
        .split(Regex("\\s+"))
        .filter { it.isNotEmpty() }

    words.forEachIndexed { index, word ->

        if (index > 0) {
            formatted.append(" ")
        }

        val start = formatted.length
        formatted.append(word)
        val end = formatted.length

        val boxColor = if (index % 2 == 0) {
            GameTheme.sage
        } else {
            GameTheme.paleSage
        }

        formatted.setSpan(
            WordBoxSpan(boxColor),
            start,
            end,
            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
        )
    }

    wordText.text = formatted
}

    
    private fun updateLetterButtons() {

        val canPlay =
            !roundFinished &&
            phase == "normal" &&
            currentPlayerUid == myUid &&
            isMyPlayerActive()

        for (
            i in 0 until letterBoard.childCount
        ) {
            val row =
                letterBoard.getChildAt(i)
                    as? LinearLayout
                    ?: continue

            for (
                j in 0 until row.childCount
            ) {
                val button =
                    row.getChildAt(j)
                        as? Button
                        ?: continue

                val letter =
                    button.tag as? Char
                        ?: continue

                val isGuessed =
                    guessedLetters.contains(letter)

                // Reapply the full style on every refresh so letters
                // that remain unguessed do not keep the older round's
                // initial light-sage background.
                GameTheme.styleLetterButton(button, isGuessed)
                button.isSelected = isGuessed

                val shouldEnable =
                    canPlay && !isGuessed

                if (button.isEnabled != shouldEnable) {
                    button.isEnabled = shouldEnable
                }
            }
        }
    }

    private fun updateTurnDisplay() {

        if (
            currentPlayerUid.isEmpty()
        ) {

            turnText.text =
                "Waiting..."

            return
        }

        val currentName =
            playerNames[
                currentPlayerUid
            ] ?: "Player"

        if (
            phase == "final"
        ) {

            turnText.text =
                "FINAL CHALLENGE: $currentName"

            turnText.setTextColor(
                GameTheme.forest
            )

        } else {

            turnText.text =
                if (
                    currentPlayerUid ==
                    myUid
                ) {

                    "YOUR TURN"

                } else {

                    "$currentName'S TURN"
                }

            turnText.setTextColor(
                GameTheme.accent
            )
        }
    }

    private fun processLetterGuess(
        letter: Char
    ) {

        /*
         * Disable the clicked letter immediately.
         * Firebase remains authoritative, so this is only
         * a visual protection against double tapping.
         */
        setLetterEnabled(
            letter,
            false
        )

        gameReference().runTransaction(
            object : Transaction.Handler {

                override fun doTransaction(
                    currentData: MutableData
                ): Transaction.Result {

                    val currentUid =
                        currentData
                            .child(
                                "currentPlayerUid"
                            )
                            .getValue(
                                String::class.java
                            )
                            ?: ""

                    if (
                        currentUid != myUid
                    ) {

                        return Transaction.abort()
                    }

                    if (
                        !isPlayerActive(
                            currentData,
                            myUid
                        )
                    ) {

                        return Transaction.abort()
                    }

                    val currentStatus =
                        currentData
                            .child("status")
                            .getValue(
                                String::class.java
                            )
                            ?: "waiting"

                    if (
                        currentStatus !=
                        "playing"
                    ) {

                        return Transaction.abort()
                    }

                    val currentPhase =
                        currentData
                            .child("phase")
                            .getValue(
                                String::class.java
                            )
                            ?: "normal"

                    if (
                        currentPhase !=
                        "normal"
                    ) {

                        return Transaction.abort()
                    }

                    /*
                     * Reject a letter that arrives after the
                     * Firebase turn deadline.
                     */
                    val firebaseTurnEndsAt =
                        currentData
                            .child("turnEndsAt")
                            .getValue(
                                Long::class.java
                            )
                            ?: 0L

                    if (
                        secondsPerTurn > 0 &&
                        firebaseTurnEndsAt > 0 &&
                        firebaseTurnEndsAt <=
                        System.currentTimeMillis()
                    ) {

                        return Transaction.abort()
                    }

                    val guessed =
                        currentData.child(
                            "guessedLetters"
                        )

                    if (
                        guessed
                            .child(
                                letter.toString()
                            )
                            .value != null
                    ) {

                        return Transaction.abort()
                    }

                    guessed
                        .child(
                            letter.toString()
                        )
                        .value = true

                    val word =
                        currentData
                            .child("secretWord")
                            .getValue(
                                String::class.java
                            )
                            ?: ""

                    if (
                        word.contains(letter)
                    ) {

                        val occurrences =
                            word.count {
                                it == letter
                            }

                        val score =
                            currentData
                                .child("scores")
                                .child(myUid)
                                .getValue(
                                    Int::class.java
                                )
                                ?: 0

                        currentData
                            .child("scores")
                            .child(myUid)
                            .value =
                            score + occurrences

                        var complete =
                            true

                        for (
                            c in word
                        ) {

                            if (
                                c != ' ' &&
                                guessed
                                    .child(
                                        c.toString()
                                    )
                                    .value == null
                            ) {

                                complete =
                                    false

                                break
                            }
                        }

                        if (complete) {

                            currentData
                                .child("status")
                                .value =
                                "roundFinished"

                            currentData
                                .child(
                                    "roundWinnerUid"
                                )
                                .value =
                                myUid

                            currentData
                                .child(
                                    "roundWinnerName"
                                )
                                .value =
                                playerNames[
                                    myUid
                                ] ?: "Player"

                            currentData
                                .child(
                                    "turnEndsAt"
                                )
                                .value =
                                0L

                            return Transaction.success(
                                currentData
                            )
                        }

                        currentData
                            .child(
                                "turnEndsAt"
                            )
                            .value =
                            if (
                                secondsPerTurn <= 0
                            ) {

                                0L

                            } else {

                                System.currentTimeMillis() +
                                    secondsPerTurn *
                                    1000L
                            }

                    } else {

                        advanceTurnInsideTransaction(
                            currentData
                        )
                    }

                    return Transaction.success(
                        currentData
                    )
                }

                override fun onComplete(
                    error: DatabaseError?,
                    committed: Boolean,
                    currentData: DataSnapshot?
                ) {

                    if (error != null) {

                        showStatus(
                            "Could not submit letter.",
                            Color.RED
                        )

                        updateLetterButtons()

                        return
                    }

                    if (!committed) {

                        showStatus(
                            "That move is no longer available.",
                            Color.RED
                        )

                        updateLetterButtons()

                        return
                    }

                    if (
                        secretWord.contains(
                            letter
                        )
                    ) {

                        val occurrences =
                            secretWord.count {
                                it == letter
                            }

                        wholeWordAttemptUsed =
                            false

                        showStatus(
                            "Correct! You earned $occurrences point(s). Timer reset.",
                            GameTheme.accent
                        )

                    } else {

                        wholeWordAttemptUsed =
                            false

                        showStatus(
                            "Wrong letter. Next player's turn.",
                            Color.RED
                        )
                    }

                    /*
                     * Do not manually restart the timer here.
                     *
                     * Firebase will deliver the authoritative
                     * new turnEndsAt/currentPlayerUid and the
                     * listener will restart it exactly once.
                     */
                }
            }
        )
    }

    private fun setLetterEnabled(
        letter: Char,
        enabled: Boolean
    ) {

        for (
            i in 0 until
                letterBoard.childCount
        ) {

            val row =
                letterBoard.getChildAt(i)
                    as? LinearLayout
                    ?: continue

            for (
                j in 0 until
                    row.childCount
            ) {

                val button =
                    row.getChildAt(j)
                        as? Button
                        ?: continue

                val buttonLetter =
                    button.tag as? Char
                        ?: continue

                if (
                    buttonLetter == letter
                ) {

                    button.isEnabled =
                        enabled

                    return
                }
            }
        }
    }

    private fun advanceTurnInsideTransaction(
        data: MutableData
    ) {

        val players =
            getActivePlayerIds(
                data
            )

        if (
            players.isEmpty()
        ) {
            return
        }

        val currentUid =
            data.child(
                "currentPlayerUid"
            )
                .getValue(
                    String::class.java
                )
                ?: ""

        val eliminated =
            data.child(
                "eliminatedPlayers"
            )

        val masterUid =
            data.child(
                "wordMasterUid"
            )
                .getValue(
                    String::class.java
                )
                ?: ""

        var index =
            players.indexOf(
                currentUid
            )

        if (
            index < 0
        ) {
            index = 0
        }

        var nextUid =
            ""

        for (
            step in 1..players.size
        ) {

            val nextIndex =
                (
                    index + step
                ) % players.size

            val candidate =
                players[nextIndex]

            if (
                eliminated
                    .child(candidate)
                    .getValue(
                        Boolean::class.java
                    ) != true &&
                candidate != masterUid
            ) {

                nextUid =
                    candidate

                break
            }
        }

        if (
            nextUid.isEmpty()
        ) {

            data.child(
                "status"
            ).value =
                "roundFinished"

            data.child(
                "turnEndsAt"
            ).value =
                0L

            return
        }

        data.child(
            "currentPlayerUid"
        ).value =
            nextUid

        val completed =
            data.child(
                "completedTurns"
            )
                .getValue(
                    Int::class.java
                )
                ?: 0

        val newCompleted =
            completed + 1

        data.child(
            "completedTurns"
        ).value =
            newCompleted

        val configuredTotal =
            data.child(
                "totalTurns"
            )
                .getValue(
                    Int::class.java
                )
                ?: 0

        if (
            configuredTotal > 0 &&
            newCompleted >= configuredTotal
        ) {

            startFinalChallengeInsideTransaction(
                data,
                players
            )

            return
        }

        data.child(
            "turnEndsAt"
        ).value =
            if (
                secondsPerTurn <= 0
            ) {

                0L

            } else {

                System.currentTimeMillis() +
                    secondsPerTurn *
                    1000L
            }
    }

    private fun startFinalChallengeInsideTransaction(
        data: MutableData,
        players: List<String>
    ) {

        val order =
            mutableListOf<String>()

        val eliminated =
            data.child(
                "eliminatedPlayers"
            )

        val masterUid =
            data.child(
                "wordMasterUid"
            )
                .getValue(
                    String::class.java
                )
                ?: ""

        for (
            uid in players
        ) {

            if (
                eliminated
                    .child(uid)
                    .getValue(
                        Boolean::class.java
                    ) == true
            ) {
                continue
            }

            if (
                uid == masterUid
            ) {
                continue
            }

            order.add(uid)
        }

        data.child(
            "phase"
        ).value =
            "final"

        data.child(
            "finalChallengeIndex"
        ).value =
            0

        data.child(
            "finalChallengePlayers"
        ).value =
            order

        if (
            order.isEmpty()
        ) {

            data.child(
                "status"
            ).value =
                "roundFinished"

            data.child(
                "turnEndsAt"
            ).value =
                0L

            return
        }

        data.child(
            "currentPlayerUid"
        ).value =
            order.first()

        data.child(
            "turnEndsAt"
        ).value =
            System.currentTimeMillis() +
                20000L
    }

    private fun handleMissedTurn() {

        if (
            roundFinished
        ) {
            return
        }

        if (
            currentPlayerUid != myUid
        ) {
            return
        }

        gameReference().runTransaction(
            object : Transaction.Handler {

                override fun doTransaction(
                    currentData: MutableData
                ): Transaction.Result {

                    val currentUid =
                        currentData
                            .child(
                                "currentPlayerUid"
                            )
                            .getValue(
                                String::class.java
                            )
                            ?: ""

                    if (
                        currentUid != myUid
                    ) {
                        return Transaction.abort()
                    }

                    if (
                        !isPlayerActive(
                            currentData,
                            myUid
                        )
                    ) {
                        return Transaction.abort()
                    }

                    val currentPhase =
                        currentData
                            .child("phase")
                            .getValue(
                                String::class.java
                            )
                            ?: "normal"

                    if (
                        currentPhase != "normal"
                    ) {
                        return Transaction.abort()
                    }

                    val firebaseTurnEndsAt =
                        currentData
                            .child("turnEndsAt")
                            .getValue(
                                Long::class.java
                            )
                            ?: 0L

                    /*
                     * Another action may have already reset
                     * the timer. Do not process this old timer.
                     */
                    if (
                        secondsPerTurn > 0 &&
                        firebaseTurnEndsAt > 0 &&
                        firebaseTurnEndsAt >
                        System.currentTimeMillis()
                    ) {

                        return Transaction.abort()
                    }

                    val misses =
                        currentData
                            .child(
                                "missedTurns"
                            )
                            .child(myUid)
                            .getValue(
                                Int::class.java
                            )
                            ?: 0

                    val newMisses =
                        misses + 1

                    currentData
                        .child(
                            "missedTurns"
                        )
                        .child(myUid)
                        .value =
                        newMisses

                    val activePlayers =
                        getActivePlayerIds(
                            currentData
                        )

                    if (
                        activePlayers.size >= 3 &&
                        newMisses >= 3
                    ) {

                        currentData
                            .child(
                                "eliminatedPlayers"
                            )
                            .child(myUid)
                            .value =
                            true
                    }

                    advanceTurnInsideTransaction(
                        currentData
                    )

                    return Transaction.success(
                        currentData
                    )
                }

                override fun onComplete(
                    error: DatabaseError?,
                    committed: Boolean,
                    currentData: DataSnapshot?
                ) {

                    if (committed) {

                        wholeWordAttemptUsed =
                            false

                        showStatus(
                            "Time is up.",
                            Color.RED
                        )
                    }
                }
            }
        )
    }

    private fun startSynchronizedTimer(
        forceRestart: Boolean = false
    ) {

        if (
            roundFinished ||
            phase != "normal" ||
            status != "playing"
        ) {

            if (
                timer != null
            ) {
                timer?.cancel()
                timer = null
            }

            timerStateUid = ""
            timerStateEndsAt = -1L
            timerStatePhase = ""
            timerStateRound = -1

            return
        }

        /*
         * The local active state is now authoritative from the
         * latest Firebase snapshot.
         */
        if (
            !isMyPlayerActive()
        ) {

            setWholeWordButtonEnabled(
                false
            )

        } else if (
            currentPlayerUid != myUid
        ) {

            setWholeWordButtonEnabled(
                false
            )

        } else {

            setWholeWordButtonEnabled(
                !wholeWordAttemptUsed
            )
        }

        val sameTimerState =
            timerStateUid ==
                currentPlayerUid &&
                timerStateEndsAt ==
                turnEndsAt &&
                timerStatePhase ==
                phase &&
                timerStateRound ==
                roundNumber

        if (
            !forceRestart &&
            sameTimerState &&
            timer != null
        ) {

            return
        }

        timer?.cancel()
        timer = null

        timerStateUid =
            currentPlayerUid

        timerStateEndsAt =
            turnEndsAt

        timerStatePhase =
            phase

        timerStateRound =
            roundNumber

        if (
            secondsPerTurn <= 0
        ) {

            timerText.text =
                "Time: Unlimited"

            timerText.setTextColor(
                GameTheme.accent
            )

            return
        }

        if (
            turnEndsAt <= 0
        ) {

            timerText.text =
                "Time: --"

            return
        }

        val timerUid =
            currentPlayerUid

        val timerEndsAt =
            turnEndsAt

        val timerRound =
            roundNumber

        val remaining =
            (
                timerEndsAt -
                    System.currentTimeMillis()
            ).coerceAtLeast(
                0L
            )

        if (
            remaining <= 0L
        ) {

            if (
                timerUid == myUid &&
                isMyPlayerActive() &&
                currentPlayerUid ==
                timerUid &&
                roundNumber ==
                timerRound
            ) {

                handleMissedTurn()
            }

            return
        }

        timer =
            object : CountDownTimer(
                remaining,
                250L
            ) {

                override fun onTick(
                    millisUntilFinished: Long
                ) {

                    /*
                     * If Firebase already changed the turn,
                     * this old timer should no longer update
                     * the screen.
                     */
                    if (
                        currentPlayerUid !=
                        timerUid ||
                        turnEndsAt !=
                        timerEndsAt ||
                        roundNumber !=
                        timerRound ||
                        phase !=
                        "normal" ||
                        roundFinished
                    ) {

                        cancel()

                        return
                    }

                    val seconds =
                        (
                            (
                                millisUntilFinished +
                                    999L
                            ) / 1000L
                        ).toInt()

                    timerText.text =
                        "Time: $seconds"

                    timerText.setTextColor(
                        if (
                            seconds <= 3
                        ) {
                            Color.RED
                        } else {
                            Color.BLACK
                        }
                    )
                }

                override fun onFinish() {

                    timerText.text =
                        "Time: 0"

                    timerText.setTextColor(
                        Color.RED
                    )

                    /*
                     * Only the phone whose turn expired can
                     * submit the timeout.
                     *
                     * Also verify the state has not changed
                     * since this timer was created.
                     */
                    if (
                        currentPlayerUid ==
                        timerUid &&
                        turnEndsAt ==
                        timerEndsAt &&
                        roundNumber ==
                        timerRound &&
                        phase ==
                        "normal" &&
                        !roundFinished &&
                        timerUid == myUid &&
                        isMyPlayerActive()
                    ) {

                        handleMissedTurn()
                    }
                }
            }.start()
    }

    private fun maybeStartNormalTurnUI() {

        if (
            !isMyPlayerActive()
        ) {

            statusText.text =
                "You are waiting for an active player to finish the round."

            statusText.setTextColor(
                GameTheme.forest
            )

            setWholeWordButtonEnabled(
                false
            )

            return
        }

        if (
            currentPlayerUid ==
            myUid
        ) {

            statusText.text =
                "Choose a letter or guess the whole word."

            statusText.setTextColor(
                GameTheme.accent
            )

        } else {

            statusText.text =
                "Waiting for ${
                    playerNames[
                        currentPlayerUid
                    ] ?: "player"
                }..."

            statusText.setTextColor(
                Color.DKGRAY
            )
        }

        setWholeWordButtonEnabled(
            currentPlayerUid ==
                myUid &&
                !wholeWordAttemptUsed &&
                phase ==
                "normal" &&
                !roundFinished
        )
    }

    private fun setWholeWordButtonEnabled(
        enabled: Boolean
    ) {

        wholeWordButton.isEnabled =
            enabled

        GameTheme.styleActionButton(wholeWordButton, enabled)
    }

    private fun showStatus(
        message: String,
        color: Int
    ) {

        statusText.text =
            message

        statusText.setTextColor(
            color
        )

        statusText.setTypeface(
            null,
            Typeface.BOLD
        )
    }

    private fun showWholeWordDialog() {

        wholeWordAttemptUsed =
            true

        setWholeWordButtonEnabled(
            false
        )

        timer?.cancel()
        timer = null

        val input =
            EditText(this)

        input.hint =
            "Enter your word"

        input.setSingleLine(
            true
        )

        input.textSize =
            18f

        val validateEnteredWord = {
            val enteredWord = input.text.toString().trim()
            if (enteredWord.isEmpty()) {
                input.error = null
                true
            } else if (!WordSafety.isAllowedWord(enteredWord)) {
                input.error = "This word is inappropriate. Please choose another word."
                false
            } else if (!EnglishDictionary.isValidWord(this, enteredWord)) {
                input.error = "This word was not found in the English dictionary. Check the spelling."
                false
            } else {
                input.error = null
                true
            }
        }

        input.setOnFocusChangeListener { _, hasFocus ->
            if (!hasFocus) validateEnteredWord()
        }
        input.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == android.view.inputmethod.EditorInfo.IME_ACTION_DONE) {
                validateEnteredWord()
            }
            false
        }
        input.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                input.error = null
            }
            override fun afterTextChanged(s: android.text.Editable?) {}
        })

        val timerDisplay =
            TextView(this)

        timerDisplay.text =
            "Time: 20"

        timerDisplay.textSize =
            22f

        timerDisplay.gravity =
            Gravity.CENTER

        timerDisplay.setTypeface(
            null,
            Typeface.BOLD
        )

        val dialogLayout =
            LinearLayout(this)

        dialogLayout.orientation =
            LinearLayout.VERTICAL

        dialogLayout.setPadding(
            30,
            10,
            30,
            5
        )

        dialogLayout.addView(
            input
        )

        dialogLayout.addView(
            timerDisplay
        )

        val dialog =
            AlertDialog.Builder(this)
                .setTitle(
                    "Guess Whole Word"
                )
                .setView(
                    dialogLayout
                )
                .setNegativeButton(
                    "Cancel",
                    null
                )
                .setPositiveButton(
                    "Guess",
                    null
                )
                .create()

        dialog.setOnShowListener {

            val cancelButton =
                dialog.getButton(
                    AlertDialog.BUTTON_NEGATIVE
                )

            cancelButton.setOnClickListener {

                wholeWordTimer?.cancel()

                dialog.dismiss()

                resumeNormalTimer()
            }

            val guessButton =
                dialog.getButton(
                    AlertDialog.BUTTON_POSITIVE
                )

            guessButton.setOnClickListener {

                val guess =
                    input.text
                        .toString()
                        .trim()
                        .uppercase()

                if (
                    guess.isEmpty()
                ) {

                    input.error =
                        "Enter a word."

                    return@setOnClickListener
                }

                wholeWordTimer?.cancel()

                dialog.dismiss()

                submitWholeWordGuess(
                    guess
                )
            }

            wholeWordTimer =
                object : CountDownTimer(
                    20000L,
                    250L
                ) {

                    override fun onTick(
                        millisUntilFinished: Long
                    ) {

                        val seconds =
                            (
                                (
                                    millisUntilFinished +
                                        999L
                                ) / 1000L
                            ).toInt()

                        timerDisplay.text =
                            "Time: $seconds"

                        timerDisplay.setTextColor(
                            if (
                                seconds <= 3
                            ) {
                                Color.RED
                            } else {
                                Color.BLACK
                            }
                        )
                    }

                    override fun onFinish() {

                        timerDisplay.text =
                            "Time: 0"

                        dialog.dismiss()

                        submitWholeWordGuess(
                            ""
                        )
                    }
                }.start()
        }

        dialog.setOnCancelListener {

            wholeWordTimer?.cancel()

            resumeNormalTimer()
        }

        dialog.show()
        GameTheme.styleDialog(dialog)
    }

    private fun resumeNormalTimer() {

        if (
            roundFinished ||
            phase != "normal"
        ) {
            return
        }

        val remaining =
            if (
                secondsPerTurn <= 0
            ) {

                0

            } else {

                (
                    (
                        turnEndsAt -
                            System.currentTimeMillis()
                    ) / 1000L
                ).toInt()
                    .coerceAtLeast(0)
            }

        if (
            secondsPerTurn > 0 &&
            remaining <= 0
        ) {

            handleMissedTurn()

            return
        }

        /*
         * Force restart because the original normal timer was
         * deliberately cancelled while the dialog was open.
         */
        startSynchronizedTimer(
            forceRestart = true
        )
    }

    private fun submitWholeWordGuess(
        guess: String
    ) {

        gameReference().runTransaction(
            object : Transaction.Handler {

                override fun doTransaction(
                    currentData: MutableData
                ): Transaction.Result {

                    val currentUid =
                        currentData
                            .child(
                                "currentPlayerUid"
                            )
                            .getValue(
                                String::class.java
                            )
                            ?: ""

                    if (
                        currentUid != myUid
                    ) {

                        return Transaction.abort()
                    }

                    if (
                        !isPlayerActive(
                            currentData,
                            myUid
                        )
                    ) {

                        return Transaction.abort()
                    }

                    if (
                        currentData
                            .child("status")
                            .getValue(
                                String::class.java
                            ) != "playing"
                    ) {

                        return Transaction.abort()
                    }

                    if (
                        currentData
                            .child("phase")
                            .getValue(
                                String::class.java
                            ) != "normal"
                    ) {

                        return Transaction.abort()
                    }

                    val firebaseTurnEndsAt =
                        currentData
                            .child("turnEndsAt")
                            .getValue(
                                Long::class.java
                            )
                            ?: 0L

                    if (
                        secondsPerTurn > 0 &&
                        firebaseTurnEndsAt > 0 &&
                        firebaseTurnEndsAt <=
                        System.currentTimeMillis()
                    ) {

                        return Transaction.abort()
                    }

                    val word =
                        currentData
                            .child("secretWord")
                            .getValue(
                                String::class.java
                            )
                            ?: ""

                    if (
                        guess.isNotEmpty() &&
                        guess ==
                        word.trim().uppercase()
                    ) {

                        currentData
                            .child("status")
                            .value =
                            "roundFinished"

                        currentData
                            .child(
                                "roundWinnerUid"
                            )
                            .value =
                            myUid

                        currentData
                            .child(
                                "roundWinnerName"
                            )
                            .value =
                            playerNames[
                                myUid
                            ] ?: "Player"

                        currentData
                            .child(
                                "turnEndsAt"
                            )
                            .value =
                            0L

                    } else {

                        advanceTurnInsideTransaction(
                            currentData
                        )
                    }

                    return Transaction.success(
                        currentData
                    )
                }

                override fun onComplete(
                    error: DatabaseError?,
                    committed: Boolean,
                    currentData: DataSnapshot?
                ) {

                    if (!committed) {

                        wholeWordAttemptUsed =
                            false

                        showStatus(
                            "That guess could not be submitted. The turn may have changed.",
                            Color.RED
                        )

                        return
                    }

                    if (
                        guess.isEmpty()
                    ) {

                        showStatus(
                            "Whole-word time is up.",
                            Color.RED
                        )

                    } else {

                        val winner =
                            currentData
                                ?.child(
                                    "roundWinnerUid"
                                )
                                ?.getValue(
                                    String::class.java
                                )

                        if (
                            winner == myUid
                        ) {

                            showStatus(
                                "Correct! You win the round!",
                                GameTheme.accent
                            )

                        } else {

                            wholeWordAttemptUsed =
                                false

                            showStatus(
                                "Wrong whole-word guess.",
                                Color.RED
                            )
                        }
                    }
                }
            }
        )
    }

    private fun handleFinalChallenge() {

        timer?.cancel()
        timer = null

        setWholeWordButtonEnabled(
            false
        )

        val finalPlayers =
            getFinalPlayers()

        if (
            finalPlayers.isEmpty()
        ) {
            return
        }

        if (
            finalChallengeIndex >=
            finalPlayers.size
        ) {

            if (
                isHostFromCurrentData()
            ) {

                finishWithoutWinner()
            }

            return
        }

        val currentFinalUid =
            finalPlayers[
                finalChallengeIndex
            ]

        if (
            currentPlayerUid !=
            currentFinalUid
        ) {
            return
        }

        if (
            currentFinalUid !=
            myUid
        ) {
            return
        }

        if (
            lastShownFinalIndex ==
            finalChallengeIndex
        ) {
            return
        }

        lastShownFinalIndex =
            finalChallengeIndex

        showFinalWholeWordDialog(
            currentFinalUid
        )
    }

    private fun getFinalPlayers():
        List<String> {

        return playerOrder.filter {
            isPlayerCurrentlyActive(it) &&
                !eliminatedPlayers.contains(it) &&
                it != wordMasterUid
        }
    }

    private fun showFinalWholeWordDialog(
        uid: String
    ) {

        val playerName =
            playerNames[uid]
                ?: "Player"

        val input =
            EditText(this)

        input.hint =
            "Type the entire word"

        input.setSingleLine(
            true
        )

        input.textSize =
            18f

        val timerDisplay =
            TextView(this)

        timerDisplay.text =
            "Time: 20"

        timerDisplay.textSize =
            22f

        timerDisplay.gravity =
            Gravity.CENTER

        timerDisplay.setTypeface(
            null,
            Typeface.BOLD
        )

        val layout =
            LinearLayout(this)

        layout.orientation =
            LinearLayout.VERTICAL

        layout.setPadding(
            30,
            10,
            30,
            5
        )

        layout.addView(input)
        layout.addView(timerDisplay)

        val dialog =
            AlertDialog.Builder(this)
                .setTitle(
                    "$playerName — FINAL WHOLE-WORD GUESS"
                )
                .setMessage(
                    "Type the entire word and press Guess."
                )
                .setView(layout)
                .setNegativeButton(
                    "Skip",
                    null
                )
                .setPositiveButton(
                    "Guess",
                    null
                )
                .setCancelable(false)
                .create()

        dialog.setOnShowListener {

            dialog.getButton(
                AlertDialog.BUTTON_NEGATIVE
            ).setOnClickListener {

                wholeWordTimer?.cancel()

                dialog.dismiss()

                submitFinalGuess(
                    ""
                )
            }

            dialog.getButton(
                AlertDialog.BUTTON_POSITIVE
            ).setOnClickListener {

                val guess =
                    input.text
                        .toString()
                        .trim()
                        .uppercase()

                if (
                    guess.isEmpty()
                ) {

                    input.error =
                        "Enter the entire word."

                    return@setOnClickListener
                }

                wholeWordTimer?.cancel()

                dialog.dismiss()

                submitFinalGuess(
                    guess
                )
            }

            wholeWordTimer =
                object : CountDownTimer(
                    20000L,
                    250L
                ) {

                    override fun onTick(
                        millisUntilFinished: Long
                    ) {

                        val seconds =
                            (
                                (
                                    millisUntilFinished +
                                        999L
                                ) / 1000L
                            ).toInt()

                        timerDisplay.text =
                            "Time: $seconds"

                        timerDisplay.setTextColor(
                            if (
                                seconds <= 3
                            ) {
                                Color.RED
                            } else {
                                Color.BLACK
                            }
                        )
                    }

                    override fun onFinish() {

                        dialog.dismiss()

                        submitFinalGuess(
                            ""
                        )
                    }
                }.start()
        }

        dialog.show()
        GameTheme.styleDialog(dialog)
    }

    private fun submitFinalGuess(
        guess: String
    ) {

        gameReference().runTransaction(
            object : Transaction.Handler {

                override fun doTransaction(
                    data: MutableData
                ): Transaction.Result {

                    val currentUid =
                        data.child(
                            "currentPlayerUid"
                        )
                            .getValue(
                                String::class.java
                            )
                            ?: ""

                    if (
                        currentUid != myUid
                    ) {

                        return Transaction.abort()
                    }

                    if (
                        !isPlayerActive(
                            data,
                            myUid
                        )
                    ) {

                        return Transaction.abort()
                    }

                    if (
                        data.child("phase")
                            .getValue(
                                String::class.java
                            )
                            != "final"
                    ) {

                        return Transaction.abort()
                    }

                    val word =
                        data.child(
                            "secretWord"
                        )
                            .getValue(
                                String::class.java
                            )
                            ?: ""

                    if (
                        guess.isNotEmpty() &&
                        guess ==
                        word.trim().uppercase()
                    ) {

                        data.child(
                            "status"
                        ).value =
                            "roundFinished"

                        data.child(
                            "roundWinnerUid"
                        ).value =
                            myUid

                        data.child(
                            "roundWinnerName"
                        ).value =
                            playerNames[
                                myUid
                            ] ?: "Player"

                        data.child(
                            "turnEndsAt"
                        ).value =
                            0L

                        return Transaction.success(
                            data
                        )
                    }

                    val index =
                        data.child(
                            "finalChallengeIndex"
                        )
                            .getValue(
                                Int::class.java
                            )
                            ?: 0

                    val newIndex =
                        index + 1

                    val finalPlayers =
                        mutableListOf<String>()

                    val finalData =
                        data.child(
                            "finalChallengePlayers"
                        )

                    for (
                        child in finalData.children
                    ) {

                        child.getValue(
                            String::class.java
                        )?.let {
                            finalPlayers.add(it)
                        }
                    }

                    if (
                        newIndex >=
                        finalPlayers.size
                    ) {

                        data.child(
                            "status"
                        ).value =
                            "roundFinished"

                        data.child(
                            "roundWinnerUid"
                        ).value =
                            ""

                        data.child(
                            "roundWinnerName"
                        ).value =
                            ""

                        data.child(
                            "turnEndsAt"
                        ).value =
                            0L

                    } else {

                        data.child(
                            "finalChallengeIndex"
                        ).value =
                            newIndex

                        data.child(
                            "currentPlayerUid"
                        ).value =
                            finalPlayers[
                                newIndex
                            ]

                        data.child(
                            "turnEndsAt"
                        ).value =
                            System.currentTimeMillis() +
                                20000L
                    }

                    return Transaction.success(
                        data
                    )
                }

                override fun onComplete(
                    error: DatabaseError?,
                    committed: Boolean,
                    currentData: DataSnapshot?
                ) {

                    if (!committed) {

                        showStatus(
                            "Final guess could not be submitted.",
                            Color.RED
                        )
                    }
                }
            }
        )
    }

    private fun showRoundFinishedDialogIfNeeded() {

        if (
            roundNumber <= 0 ||
            lastShownRoundFinished ==
            roundNumber
        ) {
            return
        }

        AdsManager.recordOnlineCompletedWordOnce(
            this,
            gameCode,
            roundNumber
        )

        lastShownRoundFinished =
            roundNumber

        val winnerMessage =
            if (
                roundWinnerUid.isNotEmpty()
            ) {

                "$roundWinnerName wins the round!"

            } else {

                "Nobody guessed the whole word."
            }

        val fullMessage =
            "$winnerMessage\n\nThe word was:\n$secretWord"

        val dialog =
            AlertDialog.Builder(this)
                .setTitle(
                    "🏆 ROUND OVER"
                )
                .setMessage(
                    fullMessage
                )
                .setPositiveButton(
                    "Continue Playing",
                    null
                )
                .setNegativeButton(
                    "Leave Game",
                    null
                )
                .setCancelable(false)
                .create()

        dialog.setOnShowListener {

            val continueButton =
                dialog.getButton(
                    AlertDialog.BUTTON_POSITIVE
                )

            continueButton.isEnabled =
                true

            continueButton.setOnClickListener {

                dialog.dismiss()

                requestContinueGame()
            }

            dialog.getButton(
                AlertDialog.BUTTON_NEGATIVE
            ).setOnClickListener {

                dialog.dismiss()

                AdsManager.showIfDue(this) {
                    if (!isFinishing && !isDestroyed) {
                        leaveGame()
                    }
                }
            }
        }

        dialog.show()
        GameTheme.styleDialog(dialog)
    }

    private fun requestContinueGame() {

        if (
            wordSelection ==
            "Random Word"
        ) {

            startNextRandomRound()

        } else {

            showNextManualWordDialog()
        }
    }

    private fun startNextRandomRound() {

        gameReference().runTransaction(
            object : Transaction.Handler {

                override fun doTransaction(
                    data: MutableData
                ): Transaction.Result {

                    val currentStatus =
                        data.child(
                            "status"
                        )
                            .getValue(
                                String::class.java
                            )
                            ?: ""

                    if (
                        currentStatus !=
                        "roundFinished"
                    ) {

                        return Transaction.abort()
                    }

                    val selected =
                        chooseOnlineWord()

                    val activePlayers =
                        getActivePlayerIds(
                            data
                        ).filter { uid ->

                            data.child(
                                "eliminatedPlayers"
                            )
                                .child(uid)
                                .getValue(
                                    Boolean::class.java
                                ) != true
                        }

                    if (
                        activePlayers.isEmpty()
                    ) {

                        return Transaction.abort()
                    }

                    val startingPlayer =
                        activePlayers.first()

                    data.child(
                        "status"
                    ).value =
                        "playing"

                    val oldRound =
                        data.child(
                            "roundNumber"
                        )
                            .getValue(
                                Int::class.java
                            )
                            ?: 0

                    data.child(
                        "roundNumber"
                    ).value =
                        oldRound + 1

                    data.child(
                        "phase"
                    ).value =
                        "normal"

                    data.child(
                        "secretWord"
                    ).value =
                        selected.first

                    data.child(
                        "actualCategory"
                    ).value =
                        selected.second

                    data.child(
                        "currentPlayerUid"
                    ).value =
                        startingPlayer

                    data.child(
                        "completedTurns"
                    ).value =
                        0

                    data.child(
                        "roundWinnerUid"
                    ).value =
                        ""

                    data.child(
                        "roundWinnerName"
                    ).value =
                        ""

                    data.child(
                        "wordMasterUid"
                    ).value =
                        ""

                    data.child(
                        "turnEndsAt"
                    ).value =
                        if (
                            secondsPerTurn <= 0
                        ) {

                            0L

                        } else {

                            System.currentTimeMillis() +
                                secondsPerTurn *
                                1000L
                        }

                    data.child(
                        "guessedLetters"
                    ).value =
                        emptyMap<String, Any>()

                    data.child(
                        "missedTurns"
                    ).value =
                        createPlayerMapFromIds(
                            activePlayers
                        )

                    data.child(
                        "eliminatedPlayers"
                    ).value =
                        emptyMap<String, Any>()

                    data.child(
                        "finalChallengePlayers"
                    ).value =
                        emptyList<String>()

                    data.child(
                        "finalChallengeIndex"
                    ).value =
                        0

                    return Transaction.success(
                        data
                    )
                }

                override fun onComplete(
                    error: DatabaseError?,
                    committed: Boolean,
                    currentData: DataSnapshot?
                ) {

                    if (!committed) {

                        showStatus(
                            "Another player already started the next round.",
                            Color.DKGRAY
                        )

                        return
                    }

                    wholeWordAttemptUsed =
                        false

                    singlePlayerDialogShown =
                        false

                    lastShownFinalIndex =
                        -1

                    showStatus(
                        "New round started!",
                        GameTheme.accent
                    )
                }
            }
        )
    }

    private fun createPlayerMapFromIds(
        ids: List<String>
    ): Map<String, Any> {

        val map =
            mutableMapOf<String, Any>()

        for (
            uid in ids
        ) {

            map[uid] = 0
        }

        return map
    }

    private fun getHostUid(): String {
        return knownHostUid
    }

    private fun isHostFromCurrentData():
        Boolean {

        return myUid.isNotEmpty() &&
            knownHostUid == myUid
    }

    private fun finishWithoutWinner() {

        gameReference().updateChildren(
            mapOf(
                "status" to
                    "roundFinished",

                "roundWinnerUid" to
                    "",

                "roundWinnerName" to
                    "",

                "turnEndsAt" to
                    0L
            )
        )
    }

    private fun startNextRoundAsHost() {

        if (
            !isActuallyHost()
        ) {
            return
        }

        if (
            wordSelection ==
            "Random Word"
        ) {

            startNextRandomRound()

        } else {

            showNextManualWordDialog()
        }
    }

    private fun createEmptyPlayerMap():
        Map<String, Any> {

        val map =
            mutableMapOf<String, Any>()

        for (
            uid in playerOrder
        ) {

            map[uid] = 0
        }

        return map
    }

    private fun chooseNextStartingPlayer():
        String {

        val active =
            playerOrder.filter {
                isPlayerCurrentlyActive(it) &&
                    !eliminatedPlayers.contains(it) &&
                    it != wordMasterUid
            }

        return active.firstOrNull()
            ?: playerOrder.firstOrNull()
            ?: ""
    }

    private fun showNextManualWordDialog() {

        if (
            nextWordMaster ==
            "Winner chooses"
        ) {

            showWinnerChoosesWordMaster()

            return
        }

        val newMaster =
            chooseNextWordMaster()

        if (
            newMaster.isEmpty()
        ) {

            showStatus(
                "Could not determine the next Word Master.",
                Color.RED
            )

            return
        }

        wordMasterUid =
            newMaster

        showNewWordEntryForMaster(
            newMaster
        )
    }

    private fun showWinnerChoosesWordMaster() {

        val winnerUid =
            roundWinnerUid

        if (
            winnerUid.isEmpty()
        ) {

            showStatus(
                "There was no winner to choose the next Word Master.",
                Color.RED
            )

            return
        }

        if (
            winnerUid != myUid
        ) {

            val winnerName =
                playerNames[
                    winnerUid
                ] ?: "Winner"

            AlertDialog.Builder(this)
                .setTitle(
                    "Next Word Master"
                )
                .setMessage(
                    "$winnerName will choose the next Word Master."
                )
                .setPositiveButton(
                    "Waiting",
                    null
                )
                .show().also { GameTheme.styleDialog(it) }

            return
        }

        val activePlayers =
            playerOrder.filter {
                isPlayerCurrentlyActive(it) &&
                    !eliminatedPlayers.contains(it)
            }

        if (
            activePlayers.isEmpty()
        ) {

            showStatus(
                "No active players are available.",
                Color.RED
            )

            return
        }

        val names =
            activePlayers.map {
                playerNames[
                    it
                ] ?: "Player"
            }.toTypedArray()

        var selectedIndex =
            -1

        val dialog =
            AlertDialog.Builder(this)
                .setTitle(
                    "Choose the Next Word Master"
                )
                .setSingleChoiceItems(
                    names,
                    -1
                ) { _, which ->

                    selectedIndex =
                        which
                }
                .setNegativeButton(
                    "Cancel"
                ) { _, _ ->
                    finish()
                }
                .setPositiveButton(
                    "Continue",
                    null
                )
                .setCancelable(false)
                .create()

        dialog.setOnShowListener {

            val continueButton =
                dialog.getButton(
                    AlertDialog.BUTTON_POSITIVE
                )

            continueButton.setOnClickListener {

                if (
                    selectedIndex < 0
                ) {

                    Toast.makeText(
                        this,
                        "Choose a Word Master first.",
                        Toast.LENGTH_SHORT
                    ).show()

                    return@setOnClickListener
                }

                val selectedUid =
                    activePlayers[
                        selectedIndex
                    ]

                dialog.dismiss()

                wordMasterUid =
                    selectedUid

                showNewWordEntryForMaster(
                    selectedUid
                )
            }
        }

        dialog.show()
        GameTheme.styleDialog(dialog)
    }

    private fun showNewWordEntryForMaster(
        newMaster: String
    ) {

        val masterName =
            playerNames[
                newMaster
            ] ?: "Player"

        val input =
            EditText(this)

        input.hint =
            "Enter the new word"

        input.setSingleLine(
            true
        )

        input.textSize =
            18f

        val dialog =
            AlertDialog.Builder(this)
                .setTitle(
                    "$masterName — New Word"
                )
                .setMessage(
                    "The selected Word Master must enter the word."
                )
                .setView(
                    input
                )
                .setCancelable(false)
                .setNegativeButton(
                    "Cancel"
                ) { _, _ ->
                    finish()
                }
                .setPositiveButton(
                    "Start Round",
                    null
                )
                .create()

        dialog.setOnShowListener {

            val startButton =
                dialog.getButton(
                    AlertDialog.BUTTON_POSITIVE
                )

            if (
                newMaster != myUid
            ) {

                startButton.isEnabled =
                    false

                startButton.text =
                    "Waiting for $masterName"

                return@setOnShowListener
            }

            startButton.setOnClickListener {

                val word =
                    input.text
                        .toString()
                        .trim()
                        .uppercase()

                if (
                    word.isEmpty()
                ) {

                    input.error =
                        "Enter a word."

                    return@setOnClickListener
                }

                if (!WordSafety.isAllowedWord(word)) {
                    input.error =
                        "Please choose an appropriate word."

                    return@setOnClickListener
                }

                if (!EnglishDictionary.isValidWord(this@OnlineGameRoundActivity, word)) {
                    input.error =
                        "Please check the spelling of this English word."

                    Toast.makeText(
                        this@OnlineGameRoundActivity,
                        "That word was not found in the English dictionary.",
                        Toast.LENGTH_LONG
                    ).show()

                    return@setOnClickListener
                }

                dialog.dismiss()

                startManualRound(
                    word,
                    newMaster
                )
            }
        }

        dialog.show()
        GameTheme.styleDialog(dialog)
    }

    private fun chooseNextWordMaster():
        String {

        val winner =
            roundWinnerUid

        val activePlayers =
            playerOrder.filter {
                isPlayerCurrentlyActive(it) &&
                    !eliminatedPlayers.contains(it)
            }

        if (
            activePlayers.isEmpty()
        ) {
            return ""
        }

        return when {

            nextWordMaster ==
                "Same" -> {

                if (
                    activePlayers.contains(
                        wordMasterUid
                    )
                ) {

                    wordMasterUid

                } else {

                    activePlayers.first()
                }
            }

            nextWordMaster ==
                "Winner" ||
                nextWordMaster ==
                "Winner becomes Word Master" -> {

                if (
                    activePlayers.contains(
                        winner
                    )
                ) {

                    winner

                } else {

                    activePlayers.first()
                }
            }

            nextWordMaster.contains(
                "Winner"
            ) &&
                nextWordMaster !=
                "Winner chooses" -> {

                if (
                    activePlayers.contains(
                        winner
                    )
                ) {

                    winner

                } else {

                    activePlayers.first()
                }
            }

            else -> {

                if (
                    activePlayers.contains(
                        knownHostUid
                    )
                ) {

                    knownHostUid

                } else {

                    activePlayers.first()
                }
            }
        }
    }

    private fun startManualRound(
        word: String,
        newMasterUid: String
    ) {

        if (
            newMasterUid != myUid
        ) {
            return
        }

        // Defense in depth: validate again immediately before writing to Firebase.
        if (!WordSafety.isAllowedWord(word)) {
            showStatus(
                "Please choose an appropriate word.",
                Color.RED
            )
            return
        }

        if (!EnglishDictionary.isValidWord(this, word)) {
            showStatus(
                "That word was not found in the English dictionary. Please check the spelling.",
                Color.RED
            )
            return
        }

        if (
            !isMyPlayerActive()
        ) {

            showStatus(
                "You are no longer an active player.",
                Color.RED
            )

            return
        }

        /*
         * Use the currently known active state rather than
         * guessing from player position.
         */
        val startingPlayer =
            playerOrder.firstOrNull {
                isPlayerCurrentlyActive(it) &&
                    it != newMasterUid &&
                    !eliminatedPlayers.contains(it)
            } ?: ""

        if (
            startingPlayer.isEmpty()
        ) {

            showStatus(
                "There is no active player available to start the round.",
                Color.RED
            )

            return
        }

        val updates =
            hashMapOf<String, Any>(
                "status" to
                    "playing",

                "roundNumber" to
                    roundNumber + 1,

                "phase" to
                    "normal",

                "secretWord" to
                    word,

                "actualCategory" to
                    selectedCategory,

                "wordMasterUid" to
                    newMasterUid,

                "currentPlayerUid" to
                    startingPlayer,

                "completedTurns" to
                    0,

                "roundWinnerUid" to
                    "",

                "roundWinnerName" to
                    "",

                "turnEndsAt" to
                    getNewTurnEndTime(),

                "guessedLetters" to
                    emptyMap<String, Any>(),

                "scores" to
                    scores,

                "missedTurns" to
                    createEmptyPlayerMap(),

                "eliminatedPlayers" to
                    emptyMap<String, Any>(),

                "finalChallengePlayers" to
                    emptyList<String>(),

                "finalChallengeIndex" to
                    0
            )

        gameReference()
            .updateChildren(
                updates
            )
            .addOnSuccessListener {
                // A room stops being publicly discoverable as soon as
                // its first round starts.
                PublicGameListings.remove(database, gameCode)
            }
    }

    private fun isActuallyHost():
        Boolean {

        return auth.currentUser?.uid ==
            getKnownHostUid()
    }

    private fun getKnownHostUid():
        String {

        return knownHostUid
    }

    private fun confirmLeaveGame() {

        if (
            leavingGame
        ) {
            return
        }

        AlertDialog.Builder(this)
            .setTitle(
                "Leave Game?"
            )
            .setMessage(
                "Are you sure you want to leave this game?"
            )
            .setNegativeButton(
                "Cancel",
                null
            )
            .setPositiveButton(
                "Leave"
            ) { _, _ ->
                if (status == "roundFinished") {
                    AdsManager.showIfDue(this) {
                        if (!isFinishing && !isDestroyed) {
                            leaveGame()
                        }
                    }
                } else {
                    leaveGame()
                }
            }
            .show().also { GameTheme.styleDialog(it) }
    }

    private fun leaveGame() {

        if (
            leavingGame
        ) {
            return
        }

        leavingGame =
            true

        stopTimers()

        val uid =
            auth.currentUser?.uid

        if (
            uid == null
        ) {

            removeFirebaseListener()

            finish()

            return
        }

        showStatus(
            "Leaving game...",
            Color.DKGRAY
        )

        gameReference().runTransaction(
            object : Transaction.Handler {

                override fun doTransaction(
                    data: MutableData
                ): Transaction.Result {

                    val playersNode = data.child("players")

                    if (playersNode.child(uid).value == null) {
                        return Transaction.success(data)
                    }

                    // Preserve the original join order before removing this player.
                    val originalOrder = playersNode.children
                        .filter { it.key != null }
                        .sortedBy {
                            it.child("joinedAt").getValue(Long::class.java) ?: 0L
                        }
                        .mapNotNull { it.key }

                    playersNode.child(uid).value = null

                    val remaining = playersNode.children
                        .filter { it.key != null }
                        .sortedBy {
                            it.child("joinedAt").getValue(Long::class.java) ?: 0L
                        }
                        .mapNotNull { it.key }

if (remaining.isEmpty()) {
    // Nobody remains: delete the entire room.
    data.value = null

    return Transaction.success(data)        
                    }

                    val activeRemaining =
                        getActivePlayerIds(
                            data
                        ).filter {
                            remaining.contains(it)
                        }

                    val currentUid =
                        data.child(
                            "currentPlayerUid"
                        )
                            .getValue(
                                String::class.java
                            )
                            ?: ""

                    val oldMaster =
                        data.child(
                            "wordMasterUid"
                        )
                            .getValue(
                                String::class.java
                            )
                            ?: ""

                    val oldHost =
                        data.child(
                            "hostUid"
                        )
                            .getValue(
                                String::class.java
                            )
                            ?: ""

                    /*
                     * Transfer host if the host left.
                     *
                     * Prefer an active remaining player, but if
                     * there are only waiting players, use the first
                     * remaining player so the room does not lose
                     * its host.
                     */
                    if (oldHost == uid || oldHost !in remaining) {
                        val newHost = activeRemaining.firstOrNull() ?: remaining.first()
                        data.child("hostUid").value = newHost
                        data.child("hostName").value =
                            playersNode.child(newHost).child("name")
                                .getValue(String::class.java) ?: "Player"

                        for (playerUid in remaining) {
                            playersNode.child(playerUid).child("isHost").value =
                                playerUid == newHost
                        }

                        data.child("hostDisconnectedAt").value = null
                    }

                    /*
                     * If the Word Master left, transfer the role
                     * to a remaining active player when possible.
                     */
                    if (
                        oldMaster == uid
                    ) {

                        val newMaster =
                            activeRemaining.firstOrNull()

                        data.child(
                            "wordMasterUid"
                        ).value =
                            newMaster ?: ""
                    }

                    /*
                     * If the current player left, choose the next
                     * active non-eliminated player.
                     */
                    if (
                        currentUid == uid
                    ) {

                        val candidates =
                            activeRemaining.filter {
                                data.child(
                                    "eliminatedPlayers"
                                )
                                    .child(it)
                                    .getValue(
                                        Boolean::class.java
                                    ) != true &&
                                    it !=
                                    data.child(
                                        "wordMasterUid"
                                    )
                                        .getValue(
                                            String::class.java
                                        )
                            }

                        if (
                            candidates.isNotEmpty()
                        ) {

                            val oldIndex = originalOrder.indexOf(uid)
                            val orderedCandidates = if (oldIndex >= 0) {
                                (1..originalOrder.size)
                                    .map { step ->
                                        originalOrder[
                                            (oldIndex + step) % originalOrder.size
                                        ]
                                    }
                                    .filter { it in candidates }
                            } else {
                                candidates
                            }

                            val chosen = orderedCandidates.firstOrNull()
                                ?: candidates.first()

                            data.child(
                                "currentPlayerUid"
                            ).value =
                                chosen

                            data.child(
                                "turnEndsAt"
                            ).value =
                                if (
                                    secondsPerTurn <= 0
                                ) {

                                    0L

                                } else {

                                    System.currentTimeMillis() +
                                        secondsPerTurn *
                                        1000L
                                }

                        } else if (
                            activeRemaining.isNotEmpty()
                        ) {

                            data.child(
                                "currentPlayerUid"
                            ).value =
                                activeRemaining.first()

                            data.child(
                                "turnEndsAt"
                            ).value =
                                if (
                                    secondsPerTurn <= 0
                                ) {

                                    0L

                                } else {

                                    System.currentTimeMillis() +
                                        secondsPerTurn *
                                        1000L
                                }

                        } else {

                            data.child(
                                "currentPlayerUid"
                            ).value =
                                ""

                            data.child(
                                "turnEndsAt"
                            ).value =
                                0L
                        }
                    }

                    /*
                     * If exactly one active player remains,
                     * make sure that player is the current player.
                     * This lets the remaining player continue
                     * rather than getting stuck on a departed UID.
                     */
                    if (
                        activeRemaining.size == 1
                    ) {

                        val onlyPlayer =
                            activeRemaining.first()

                        data.child(
                            "currentPlayerUid"
                        ).value =
                            onlyPlayer

                        /*
                         * Once only one active player remains,
                         * there should not be a separate Word Master
                         * blocking that player's turn.
                         */
                        data.child(
                            "wordMasterUid"
                        ).value =
                            ""

                        data.child(
                            "phase"
                        ).value =
                            "normal"

                        data.child(
                            "turnEndsAt"
                        ).value =
                            if (
                                secondsPerTurn <= 0
                            ) {

                                0L

                            } else {

                                System.currentTimeMillis() +
                                    secondsPerTurn *
                                    1000L
                            }
                    }

                    return Transaction.success(
                        data
                    )
                }

                override fun onComplete(
                    error: DatabaseError?,
                    committed: Boolean,
                    currentData: DataSnapshot?
                ) {

                    if (
                        error != null ||
                        !committed
                    ) {

                        leavingGame =
                            false

                        Toast.makeText(
                            this@OnlineGameRoundActivity,
                            "Could not leave the game. Please try again.",
                            Toast.LENGTH_LONG
                        ).show()

                        return
                    }

                    removeFirebaseListener()

                    Toast.makeText(
                        this@OnlineGameRoundActivity,
                        "You left the game.",
                        Toast.LENGTH_SHORT
                    ).show()

                    finish()
                }
            }
        )
    }

    private fun stopTimers() {

        timer?.cancel()
        wholeWordTimer?.cancel()

        timer = null
        wholeWordTimer = null

        timerStateUid = ""
        timerStateEndsAt = -1L
        timerStatePhase = ""
        timerStateRound = -1
    }

    private fun removeFirebaseListener() {

        gameListener?.let {

            gameReference()
                .removeEventListener(
                    it
                )
        }

        gameListener =
            null
    }

    
private inner class WordBoxSpan(
    private val boxColor: Int
) : ReplacementSpan() {

    private val density =
        resources.displayMetrics.density

    private val horizontalPadding = 4f * density
    private val verticalPadding = 3f * density
    private val cornerRadius = 6f * density

    private val backgroundPaint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = boxColor
            style = Paint.Style.FILL
        }

    override fun getSize(
        paint: Paint,
        text: CharSequence,
        start: Int,
        end: Int,
        fm: Paint.FontMetricsInt?
    ): Int {

        val word =
            text.subSequence(start, end).toString()

        if (fm != null) {
            val metrics = paint.fontMetricsInt
            fm.ascent = metrics.ascent
            fm.descent = metrics.descent
            fm.top = metrics.top
            fm.bottom = metrics.bottom
        }

        return (
            paint.measureText(word) +
                horizontalPadding * 2
        ).toInt()
    }

    override fun draw(
        canvas: Canvas,
        text: CharSequence,
        start: Int,
        end: Int,
        x: Float,
        top: Int,
        y: Int,
        bottom: Int,
        paint: Paint
    ) {

        val word =
            text.subSequence(start, end).toString()

        val textWidth = paint.measureText(word)
        val metrics = paint.fontMetrics

        val box = RectF(
            x,
            y + metrics.ascent - verticalPadding,
            x + textWidth + horizontalPadding * 2,
            y + metrics.descent + verticalPadding
        )

        canvas.drawRoundRect(
            box,
            cornerRadius,
            cornerRadius,
            backgroundPaint
        )

        val originalColor = paint.color
        val originalStyle = paint.style

        paint.color = GameTheme.forest
        paint.style = Paint.Style.FILL

        canvas.drawText(
            word,
            x + horizontalPadding,
            y.toFloat(),
            paint
        )

        paint.color = originalColor
        paint.style = originalStyle
    }
}

    override fun onBackPressed() {
        confirmLeaveGame()
    }
    
    override fun onDestroy() {

        NotificationBell.detach(this)
        stopTimers()

        removeFirebaseListener()

        super.onDestroy()
    }
}
