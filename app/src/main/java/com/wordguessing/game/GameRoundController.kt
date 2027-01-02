package com.wordguessing.game

import com.google.firebase.database.ValueEventListener

/**
 * Coordinates the authenticated gameplay projection, Word-Master-only secret,
 * and callable game actions without reading or writing the legacy /games path.
 *
 * This controller is intentionally not wired into OnlineGameRoundActivity yet.
 * It is the isolated backend adapter for the coordinated screen migration.
 */
class GameRoundController(
    private val gameCode: String,
    private val currentUid: String,
    private val callbacks: Callbacks
) {
    interface Callbacks {
        fun onStateChanged(state: GameRoundState)
        fun onFailure(error: Exception)
        fun onActionCompleted(action: String, result: Map<String, Any?>)
    }

    private var roomListener: ValueEventListener? = null
    private var secretListener: ValueEventListener? = null
    private var secretRoom: GameRoomView? = null
    private var currentRoom: GameRoomView? = null
    private var secretWord: String? = null
    private var started = false

    /**
     * Starts the member-only projection listener. Repeated starts are ignored.
     * The Firebase rules remain the final authority for membership.
     */
    fun start() {
        if (started) return
        started = true
        roomListener = GameBackend.observeRoomViewForAuthenticatedUser(
            gameCode = gameCode,
            expectedUid = currentUid,
            onUpdate = ::handleRoomUpdate,
            onFailure = { error ->
                if (started) callbacks.onFailure(error)
            }
        )
        if (roomListener == null) started = false
    }

    /**
     * Removes both listeners. Call from the Activity/owner lifecycle when the
     * gameplay screen no longer needs live updates.
     */
    fun stop() {
        started = false
        // Remove the secret listener using the exact room snapshot that was
        // used when it was attached. currentRoom may already represent a later
        // round, which can point to a different secret database key.
        val oldSecretRoom = secretRoom
        val oldSecretListener = secretListener
        if (oldSecretRoom != null && oldSecretListener != null) {
            GameRoundSecretSource.removeListener(oldSecretRoom, oldSecretListener, currentUid)
        }
        secretListener = null
        secretRoom = null
        secretWord = null
        currentRoom = null

        roomListener?.let { GameBackend.removeRoomViewListener(gameCode, it) }
        roomListener = null
    }

    private fun handleRoomUpdate(room: GameRoomView?) {
        if (!started) return
        if (room == null) {
            callbacks.onFailure(IllegalStateException("This game room is no longer available."))
            return
        }
        if (room.gameCode != gameCode || !room.containsPlayer(currentUid)) {
            callbacks.onFailure(IllegalStateException("Your account is no longer a member of this game."))
            stop()
            return
        }

        currentRoom = room
        synchronizeSecretListener(room)
        publishState(room)
    }

    /**
     * Secret subscriptions are keyed by the room's current round and Word
     * Master. The previous listener is removed using the exact old room snapshot
     * so a round transition cannot leave a listener attached to an old secret.
     */
    private fun synchronizeSecretListener(room: GameRoomView) {
        val desiredSecretId = GameRoundSecret.secretId(room, currentUid)
        val existingSecretId = secretRoom?.let { GameRoundSecret.secretId(it, currentUid) }

        if (desiredSecretId == existingSecretId && secretListener != null) return
        if (desiredSecretId == null && secretListener == null) {
            secretWord = null
            return
        }

        val oldRoom = secretRoom
        val oldListener = secretListener
        if (oldRoom != null && oldListener != null) {
            GameRoundSecretSource.removeListener(oldRoom, oldListener, currentUid)
        }
        secretRoom = null
        secretListener = null
        secretWord = null

        if (desiredSecretId == null) return

        val listener = GameRoundSecretSource.observeForCurrentWordMaster(
            room = room,
            expectedUid = currentUid,
            onUpdate = { secret ->
                if (!started) return@observeForCurrentWordMaster
                val latestRoom = currentRoom ?: return@observeForCurrentWordMaster
                if (latestRoom.roundNumber != room.roundNumber ||
                    latestRoom.wordMasterUid != currentUid
                ) return@observeForCurrentWordMaster
                secretWord = secret?.word
                publishState(latestRoom)
            },
            onFailure = { error ->
                if (started) callbacks.onFailure(error)
            }
        )
        if (listener != null) {
            secretRoom = room
            secretListener = listener
        }
    }

    private fun publishState(room: GameRoomView) {
        val state = GameRoundState.fromRoom(room, currentUid, secretWord) ?: run {
            callbacks.onFailure(IllegalStateException("The gameplay state could not be validated."))
            return
        }
        callbacks.onStateChanged(state)
    }

    fun submitLetter(letter: Char) = runAction("submitLetterGuess") { success, failure ->
        GameBackend.submitLetterGuess(gameCode, letter, success, failure)
    }

    fun submitWholeWord(guess: String) {
        val normalized = guess.trim()
        if (normalized.isEmpty()) {
            callbacks.onFailure(IllegalArgumentException("Enter a word before submitting."))
            return
        }
        runAction("submitWholeWordGuess") { success, failure ->
            GameBackend.submitWholeWordGuess(gameCode, normalized, success, failure)
        }
    }

    fun reportMissedTurn() = runAction("missedTurn") { success, failure ->
        GameBackend.missedTurn(gameCode, success, failure)
    }

    fun chooseNextWordMaster(targetUid: String) {
        if (targetUid.isBlank()) {
            callbacks.onFailure(IllegalArgumentException("Choose a valid player."))
            return
        }
        runAction("chooseNextWordMaster") { success, failure ->
            GameBackend.chooseNextWordMaster(gameCode, targetUid, success, failure)
        }
    }

    fun startNextRound(manualWord: String? = null) = runAction("startNextRound") { success, failure ->
        GameBackend.startNextRound(gameCode, manualWord?.trim()?.takeIf { it.isNotEmpty() }, success, failure)
    }

    fun leaveGame() = runAction("leaveGame") { success, failure ->
        GameBackend.leaveGame(gameCode, success, failure)
    }

    fun moderatePlayer(targetUid: String, action: String) {
        val allowed = setOf("kick", "ban", "unban")
        if (targetUid.isBlank() || action !in allowed) {
            callbacks.onFailure(IllegalArgumentException("The moderation request is invalid."))
            return
        }
        runAction("moderateRoomPlayer") { success, failure ->
            GameBackend.moderateRoomPlayer(gameCode, targetUid, action, success, failure)
        }
    }

    private fun runAction(
        action: String,
        invoke: (
            onSuccess: (Map<String, Any?>) -> Unit,
            onFailure: (Exception) -> Unit
        ) -> Unit
    ) {
        if (!started) {
            callbacks.onFailure(IllegalStateException("The gameplay connection is not active."))
            return
        }
        if (currentRoom == null || !currentRoom!!.containsPlayer(currentUid)) {
            callbacks.onFailure(IllegalStateException("Your game membership could not be verified."))
            return
        }
        invoke(
            { result -> callbacks.onActionCompleted(action, result) },
            { error -> callbacks.onFailure(error) }
        )
    }
}