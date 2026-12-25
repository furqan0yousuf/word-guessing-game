package com.wordguessing.game

import android.app.Activity
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.text.InputFilter
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.FirebaseDatabase

class CreateGameActivity : Activity() {

    private val auth = FirebaseAuth.getInstance()
    private val database = FirebaseDatabase.getInstance()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ElegantUi.prepare(this)
        val (scrollView, layout) = ElegantUi.page(this)

        layout.addView(ElegantUi.header(this) { finish() })
        layout.addView(ElegantUi.intro(
            this,
            "Set up your room.",
            "Choose who can join and how your game will be played."
        ))

        layout.addView(ElegantUi.section(this, "01", "Host & room access"), ElegantUi.params(this, 2))
        val hostCard = ElegantUi.card(this)
        hostCard.addView(ElegantUi.label(this, "YOUR NAME"))
        val nameInput = EditText(this).apply {
            hint = "Name (up to 7 letters or numbers)"
            setSingleLine(true)
            filters = arrayOf(PlayerNameInputFilter())
        }
        ElegantUi.styleInput(this, nameInput)
        hostCard.addView(nameInput)

        hostCard.addView(ElegantUi.label(this, "GAME VISIBILITY"))
        val roomTypeGroup = RadioGroup(this).apply { orientation = RadioGroup.VERTICAL }
        val publicRadio = RadioButton(this).apply {
            text = "Public game"
            textSize = 14f
            id = View.generateViewId()
            setTextColor(ElegantUi.forest)
            buttonTintList = android.content.res.ColorStateList.valueOf(ElegantUi.forest)
        }
        val privateRadio = RadioButton(this).apply {
            text = "Private game"
            textSize = 14f
            id = View.generateViewId()
            setTextColor(ElegantUi.forest)
            buttonTintList = android.content.res.ColorStateList.valueOf(ElegantUi.forest)
        }
        roomTypeGroup.addView(publicRadio)
        roomTypeGroup.addView(privateRadio)
        publicRadio.isChecked = true
        hostCard.addView(roomTypeGroup)

        val passwordLayout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE }
        passwordLayout.addView(ElegantUi.label(this, "PRIVATE GAME PASSWORD"))
        val passwordInput = EditText(this).apply {
            hint = "Enter a password"
            setSingleLine(true)
        }
        ElegantUi.styleInput(this, passwordInput)
        passwordLayout.addView(passwordInput)
        hostCard.addView(passwordLayout)
        roomTypeGroup.setOnCheckedChangeListener { _, checkedId ->
            passwordLayout.visibility = if (checkedId == privateRadio.id) View.VISIBLE else View.GONE
        }
        layout.addView(hostCard, ElegantUi.params(this, 10))

        layout.addView(ElegantUi.section(this, "02", "Room capacity"), ElegantUi.params(this, 24))
        val capacityCard = ElegantUi.card(this)
        val playersTitle = ElegantUi.label(this, "MAXIMUM ACTIVE PLAYERS")
        capacityCard.addView(playersTitle)
        val playersSpinner = Spinner(this)
        val playerOptions = arrayOf("2 Players", "3 Players", "4 Players")
        playersSpinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, playerOptions)
        capacityCard.addView(playersSpinner)

        capacityCard.addView(ElegantUi.label(this, "MAXIMUM ROOM PLAYERS"))
        val roomCapacitySpinner = Spinner(this)
        val roomCapacityOptions = arrayOf("4 People", "5 People", "6 People", "7 People", "8 People", "9 People", "10 People")
        roomCapacitySpinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, roomCapacityOptions)
        roomCapacitySpinner.setSelection(0)
        capacityCard.addView(roomCapacitySpinner)

        capacityCard.addView(ElegantUi.label(this, "WAITING PLAYER WHOLE-WORD GUESSES"))
        val waitingGuessesSpinner = Spinner(this)
        val waitingGuessOptions = arrayOf("1 Guess", "2 Guesses", "3 Guesses", "4 Guesses", "5 Guesses")
        waitingGuessesSpinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, waitingGuessOptions)
        waitingGuessesSpinner.setSelection(1)
        capacityCard.addView(waitingGuessesSpinner)
        layout.addView(capacityCard, ElegantUi.params(this, 10))

        layout.addView(ElegantUi.section(this, "03", "Word & category"), ElegantUi.params(this, 24))
        val wordCard = ElegantUi.card(this)
        wordCard.addView(ElegantUi.label(this, "WORD SELECTION"))
        val wordSelectionSpinner = Spinner(this)
        val wordSelectionOptions = arrayOf("Random Word", "Manual Word")
        wordSelectionSpinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, wordSelectionOptions)
        wordCard.addView(wordSelectionSpinner)

        val manualWordInput = EditText(this).apply {
            hint = "Enter the word"
            setSingleLine(true)
            visibility = View.GONE
        }
        ElegantUi.styleInput(this, manualWordInput)

        val validateManualWordInput = {
            val enteredWord = manualWordInput.text.toString().trim()
            if (enteredWord.isEmpty()) {
                manualWordInput.error = null
                true
            } else if (!WordSafety.isAllowedWord(enteredWord)) {
                manualWordInput.error = "This word is inappropriate. Please choose another word."
                false
            } else if (!EnglishDictionary.isValidWord(this, enteredWord)) {
                manualWordInput.error = "This word was not found in the English dictionary. Check the spelling."
                false
            } else {
                manualWordInput.error = null
                true
            }
        }

        manualWordInput.setOnFocusChangeListener { _, hasFocus ->
            if (!hasFocus) validateManualWordInput()
        }
        manualWordInput.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                validateManualWordInput()
            }
            false
        }
        manualWordInput.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                manualWordInput.error = null
            }
            override fun afterTextChanged(s: android.text.Editable?) {}
        })

        wordCard.addView(manualWordInput)
        wordSelectionSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                manualWordInput.visibility = if (position == 1) View.VISIBLE else View.GONE
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }

        // Public rooms use approved random words only. Manual words are private-room only.
        wordSelectionSpinner.isEnabled = false
        roomTypeGroup.setOnCheckedChangeListener { _, checkedId ->
            val isPrivate = checkedId == privateRadio.id
            passwordLayout.visibility = if (isPrivate) View.VISIBLE else View.GONE
            wordSelectionSpinner.isEnabled = isPrivate
            if (!isPrivate) {
                wordSelectionSpinner.setSelection(0)
                manualWordInput.text.clear()
            }
        }

        wordCard.addView(ElegantUi.label(this, "CATEGORY"))
        val categorySpinner = Spinner(this)
        val categoryOptions = arrayOf("Random", "Animals", "Food", "Places", "Sports", "Movies", "Things")
        categorySpinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, categoryOptions)
        wordCard.addView(categorySpinner)
        layout.addView(wordCard, ElegantUi.params(this, 10))

        layout.addView(ElegantUi.section(this, "04", "Advanced settings"), ElegantUi.params(this, 24))
        val advancedCard = ElegantUi.card(this)
        val advancedButton = Button(this).apply { text = "Show advanced settings" }
        ElegantUi.styleButton(this, advancedButton, false)
        advancedCard.addView(advancedButton)
        val advancedLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setPadding(0, ElegantUi.dp(this@CreateGameActivity, 8), 0, 0)
        }
        advancedCard.addView(advancedLayout)

        advancedLayout.addView(ElegantUi.label(this, "TIME PER TURN"))
        val timeSpinner = Spinner(this)
        val timeOptions = arrayOf("20 Seconds", "30 Seconds", "45 Seconds", "60 Seconds", "Unlimited")
        timeSpinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, timeOptions)
        advancedLayout.addView(timeSpinner)

        advancedLayout.addView(ElegantUi.label(this, "TOTAL TURNS"))
        val turnsSpinner = Spinner(this)
        val turnsOptions = arrayOf("Unlimited", "5 Turns", "10 Turns", "15 Turns", "20 Turns", "30 Turns")
        turnsSpinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, turnsOptions)
        advancedLayout.addView(turnsSpinner)

        advancedLayout.addView(ElegantUi.label(this, "NEXT WORD MASTER"))
        val nextMasterSpinner = Spinner(this)
        val nextMasterOptions = arrayOf(
            "Same Word Master",
            "Winner becomes Word Master",
            "Host chooses Word Master",
            "Winner chooses Word Master"
        )
        ElegantUi.styleSpinner(this, turnsSpinner)
        ElegantUi.styleSpinner(this, timeSpinner)
        ElegantUi.styleSpinner(this, categorySpinner)
        ElegantUi.styleSpinner(this, wordSelectionSpinner)
        ElegantUi.styleSpinner(this, waitingGuessesSpinner)
        ElegantUi.styleSpinner(this, roomCapacitySpinner)
        ElegantUi.styleSpinner(this, playersSpinner)
        nextMasterSpinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, nextMasterOptions)
        ElegantUi.styleSpinner(this, nextMasterSpinner)
        advancedLayout.addView(nextMasterSpinner)

        val defaultButton = Button(this).apply { text = "Use default settings" }
        ElegantUi.styleButton(this, defaultButton, false)
        advancedLayout.addView(defaultButton, ElegantUi.params(this, 14))
        advancedButton.setOnClickListener {
            val showing = advancedLayout.visibility == View.VISIBLE
            advancedLayout.visibility = if (showing) View.GONE else View.VISIBLE
            advancedButton.text = if (showing) "Show advanced settings" else "Hide advanced settings"
        }
        defaultButton.setOnClickListener {
            timeSpinner.setSelection(0)
            turnsSpinner.setSelection(0)
            nextMasterSpinner.setSelection(1)
            Toast.makeText(this, "Default settings restored.", Toast.LENGTH_SHORT).show()
        }
        layout.addView(advancedCard, ElegantUi.params(this, 10))

        val createButton = Button(this).apply { text = "Create game & join  →" }
        ElegantUi.styleButton(this, createButton, true)
        layout.addView(createButton, ElegantUi.params(this, 26))

        val backButton = Button(this).apply { text = "Back" }
        ElegantUi.styleButton(this, backButton, false)
        layout.addView(backButton, ElegantUi.params(this, 10))
        backButton.setOnClickListener { finish() }

        createButton.setOnClickListener {

            val playerName = nameInput.text
                .toString()
                .trim()

            if (playerName.isEmpty()) {
                Toast.makeText(
                    this,
                    "Please enter your name.",
                    Toast.LENGTH_SHORT
                ).show()
                return@setOnClickListener
            }

            if (!WordSafety.isValidPlayerName(playerName)) {
                nameInput.error = "Use 1–7 lowercase letters or numbers only."
                Toast.makeText(
                    this,
                    "Use 1–7 letters or numbers only, and choose an appropriate name.",
                    Toast.LENGTH_SHORT
                ).show()
                return@setOnClickListener
            }

            // Determine whether this is a public or private room.
            val isPublic = publicRadio.isChecked

            val roomType = if (isPublic) {
                "public"
            } else {
                "private"
            }

            val password = if (isPublic) {
                ""
            } else {
                passwordInput.text.toString().trim()
            }

            if (!isPublic && password.isEmpty()) {
                Toast.makeText(
                    this,
                    "Please enter a password for the private game.",
                    Toast.LENGTH_SHORT
                ).show()
                return@setOnClickListener
            }

            val playerCount =
                playersSpinner.selectedItemPosition + 2

            val roomCapacity =
                roomCapacitySpinner.selectedItemPosition + 4

            if (roomCapacity < playerCount) {
                Toast.makeText(
                    this,
                    "Room capacity cannot be less than active players.",
                    Toast.LENGTH_LONG
                ).show()
                return@setOnClickListener
            }

            val waitingPlayerGuesses =
                waitingGuessesSpinner.selectedItemPosition + 1

            // Never allow a public room to be created with manual words.
            val selectedWordSelection = if (isPublic) {
                "Random Word"
            } else {
                wordSelectionSpinner.selectedItem.toString()
            }

            val manualWord = manualWordInput.text
                .toString()
                .trim()
                .uppercase()

            if (
                selectedWordSelection == "Manual Word" &&
                manualWord.isEmpty()
            ) {
                Toast.makeText(
                    this,
                    "Please enter the word.",
                    Toast.LENGTH_SHORT
                ).show()
                return@setOnClickListener
            }

            if (
                selectedWordSelection == "Manual Word" &&
                !WordSafety.isAllowedWord(manualWord)
            ) {
                Toast.makeText(
                    this,
                    "Please choose an appropriate word.",
                    Toast.LENGTH_SHORT
                ).show()
                return@setOnClickListener
            }

            if (
                selectedWordSelection == "Manual Word" &&
                !EnglishDictionary.isValidWord(this, manualWord)
            ) {
                manualWordInput.error = "Please enter a correctly spelled English word."
                Toast.makeText(
                    this,
                    "That word was not found in the English dictionary. Please check the spelling.",
                    Toast.LENGTH_LONG
                ).show()
                return@setOnClickListener
            }

            val selectedCategory =
                categorySpinner.selectedItem.toString()

            val selectedTime = when (
                timeSpinner.selectedItem.toString()
            ) {
                "20 Seconds" -> 20
                "30 Seconds" -> 30
                "45 Seconds" -> 45
                "60 Seconds" -> 60
                else -> 0
            }

            val selectedTotalTurns = when (
                turnsSpinner.selectedItem.toString()
            ) {
                "5 Turns" -> 5
                "10 Turns" -> 10
                "15 Turns" -> 15
                "20 Turns" -> 20
                "30 Turns" -> 30
                else -> 0
            }

            val selectedNextMaster =
                nextMasterSpinner.selectedItem.toString()

            createButton.isEnabled = false

            val currentUser = auth.currentUser

            if (currentUser != null) {
                createFirebaseGame(
                    uid = currentUser.uid,
                    playerName = playerName,
                    playerCount = playerCount,
                    roomCapacity = roomCapacity,
                    waitingPlayerGuesses = waitingPlayerGuesses,
                    selectedWordSelection = selectedWordSelection,
                    manualWord = manualWord,
                    selectedCategory = selectedCategory,
                    selectedTime = selectedTime,
                    selectedTotalTurns = selectedTotalTurns,
                    selectedNextMaster = selectedNextMaster,
                    password = password,
                    roomType = roomType,
                    isPublic = isPublic,
                    createButton = createButton
                )
            } else {
                auth.signInAnonymously()
                    .addOnSuccessListener { result ->

                        val uid = result.user?.uid

                        if (uid == null) {
                            createButton.isEnabled = true
                            Toast.makeText(
                                this,
                                "Firebase login failed.",
                                Toast.LENGTH_LONG
                            ).show()
                            return@addOnSuccessListener
                        }

                        createFirebaseGame(
                            uid = uid,
                            playerName = playerName,
                            playerCount = playerCount,
                            roomCapacity = roomCapacity,
                            waitingPlayerGuesses = waitingPlayerGuesses,
                            selectedWordSelection = selectedWordSelection,
                            manualWord = manualWord,
                            selectedCategory = selectedCategory,
                            selectedTime = selectedTime,
                            selectedTotalTurns = selectedTotalTurns,
                            selectedNextMaster = selectedNextMaster,
                            password = password,
                            roomType = roomType,
                            isPublic = isPublic,
                            createButton = createButton
                        )
                    }
                    .addOnFailureListener {
                        createButton.isEnabled = true
                        Toast.makeText(
                            this,
                            "Firebase login failed.",
                            Toast.LENGTH_LONG
                        ).show()
                    }
            }
        }

        setContentView(scrollView)
    }

    private fun createFirebaseGame(
        uid: String,
        playerName: String,
        playerCount: Int,
        roomCapacity: Int,
        waitingPlayerGuesses: Int,
        selectedWordSelection: String,
        manualWord: String,
        selectedCategory: String,
        selectedTime: Int,
        selectedTotalTurns: Int,
        selectedNextMaster: String,
        password: String,
        roomType: String,
        isPublic: Boolean,
        createButton: Button
    ) {
        // Final validation at the database-write boundary. This is deliberately
        // repeated here so no caller can create a room with an unchecked word.
        if (!isPublic && selectedWordSelection == "Manual Word") {
            if (manualWord.isBlank()) {
                createButton.isEnabled = true
                Toast.makeText(this, "Please enter the word.", Toast.LENGTH_SHORT).show()
                return
            }
            if (!WordSafety.isAllowedWord(manualWord)) {
                createButton.isEnabled = true
                Toast.makeText(this, "Please choose an appropriate word.", Toast.LENGTH_LONG).show()
                return
            }
            if (!manualWord.matches(Regex("[A-Za-z]+")) ||
                !EnglishDictionary.isValidWord(this, manualWord)
            ) {
                createButton.isEnabled = true
                Toast.makeText(
                    this,
                    "That word was not found in the English dictionary. Please check the spelling.",
                    Toast.LENGTH_LONG
                ).show()
                return
            }
        }

        // Public rooms must never persist a manually typed word.
        val wordToSave = if (!isPublic && selectedWordSelection == "Manual Word") {
            manualWord
        } else {
            ""
        }

        val gamesReference = database.getReference("games")

        findAvailableGameCode(
            gamesReference = gamesReference,
            uid = uid,
            playerName = playerName,
            playerCount = playerCount,
            roomCapacity = roomCapacity,
            waitingPlayerGuesses = waitingPlayerGuesses,
            selectedWordSelection = selectedWordSelection,
            manualWord = wordToSave,
            selectedCategory = selectedCategory,
            selectedTime = selectedTime,
            selectedTotalTurns = selectedTotalTurns,
            selectedNextMaster = selectedNextMaster,
            password = password,
            roomType = roomType,
            isPublic = isPublic,
            createButton = createButton
        )
    }

    private fun findAvailableGameCode(
        gamesReference: com.google.firebase.database.DatabaseReference,
        uid: String,
        playerName: String,
        playerCount: Int,
        roomCapacity: Int,
        waitingPlayerGuesses: Int,
        selectedWordSelection: String,
        manualWord: String,
        selectedCategory: String,
        selectedTime: Int,
        selectedTotalTurns: Int,
        selectedNextMaster: String,
        password: String,
        roomType: String,
        isPublic: Boolean,
        createButton: Button
    ) {
        val gameCode = (100000..999999).random().toString()
        val gameReference = gamesReference.child(gameCode)

        gameReference.get()
            .addOnSuccessListener { snapshot ->

                if (snapshot.exists()) {
                    findAvailableGameCode(
                        gamesReference = gamesReference,
                        uid = uid,
                        playerName = playerName,
                        playerCount = playerCount,
                        roomCapacity = roomCapacity,
                        waitingPlayerGuesses = waitingPlayerGuesses,
                        selectedWordSelection = selectedWordSelection,
                        manualWord = manualWord,
                        selectedCategory = selectedCategory,
                        selectedTime = selectedTime,
                        selectedTotalTurns = selectedTotalTurns,
                        selectedNextMaster = selectedNextMaster,
                        password = password,
                        roomType = roomType,
                        isPublic = isPublic,
                        createButton = createButton
                    )
                    return@addOnSuccessListener
                }

                val currentTime = System.currentTimeMillis()

                val hostPlayer = hashMapOf<String, Any>(
                    "uid" to uid,
                    "name" to playerName,
                    "isHost" to true,
                    "isActive" to true,
                    "joinedAt" to currentTime
                )

                val gameData = hashMapOf<String, Any>(
                    "gameCode" to gameCode,
                    "hostUid" to uid,
                    "hostName" to playerName,
                    "roomType" to roomType,
                    "isPublic" to isPublic,
                    "maxPlayers" to playerCount,
                    "roomCapacity" to roomCapacity,
                    "waitingPlayerGuesses" to waitingPlayerGuesses,
                    "wordSelection" to selectedWordSelection,
                    "manualWord" to manualWord,
                    "category" to selectedCategory,
                    "secondsPerTurn" to selectedTime,
                    "totalTurns" to selectedTotalTurns,
                    "nextWordMaster" to selectedNextMaster,
                    "password" to password,
                    "status" to "waiting",
                    "createdAt" to currentTime,
                    "lastPlayedAt" to currentTime,
                    "players" to mapOf(uid to hostPlayer)
                )

                gameReference.setValue(gameData)
                    .addOnSuccessListener {

                        // Publish only the separate, non-sensitive discovery
                        // summary. The room record remains the gameplay source
                        // until the broader room-data migration is completed.
                        if (isPublic) {
                            PublicGameListings.publishWaitingRoom(
                                database = database,
                                gameCode = gameCode,
                                hostUid = uid,
                                hostName = playerName,
                                category = selectedCategory,
                                wordSelection = selectedWordSelection,
                                secondsPerTurn = selectedTime,
                                totalTurns = selectedTotalTurns,
                                currentPlayers = 1,
                                roomCapacity = roomCapacity,
                                maxPlayers = playerCount,
                                createdAt = currentTime
                            )
                        }

                        val nameHistory = mapOf<String, Any>(
                            "playerUid" to uid,
                            "playerName" to playerName,
                            "gameCode" to gameCode,
                            "gameCreatedAt" to currentTime,
                            "joinedAt" to currentTime,
                            "roomType" to roomType
                        )
                        database.getReference("playerNameHistory")
                            .push()
                            .setValue(nameHistory)

                        val intent = Intent(
                            this,
                            GameWaitingActivity::class.java
                        )

                        intent.putExtra("gameCode", gameCode)
                        intent.putExtra("playerCount", playerCount)
                        intent.putExtra("roomCapacity", roomCapacity)
                        intent.putExtra(
                            "waitingPlayerGuesses",
                            waitingPlayerGuesses
                        )
                        intent.putExtra(
                            "wordSelection",
                            selectedWordSelection
                        )
                        intent.putExtra("manualWord", manualWord)
                        intent.putExtra("category", selectedCategory)
                        intent.putExtra("secondsPerTurn", selectedTime)
                        intent.putExtra("totalTurns", selectedTotalTurns)
                        intent.putExtra(
                            "nextWordMaster",
                            selectedNextMaster
                        )
                        intent.putExtra("password", password)
                        intent.putExtra("roomType", roomType)
                        intent.putExtra("isPublic", isPublic)
                        intent.putExtra("playerName", playerName)
                        intent.putExtra("isHost", true)

                        startActivity(intent)
                        finish()
                    }
                    .addOnFailureListener {
                        createButton.isEnabled = true
                        Toast.makeText(
                            this,
                            "Could not create game.",
                            Toast.LENGTH_LONG
                        ).show()
                    }
            }
            .addOnFailureListener {
                createButton.isEnabled = true
                Toast.makeText(
                    this,
                    "Could not connect to Firebase.",
                    Toast.LENGTH_LONG
                ).show()
            }
    }
}
