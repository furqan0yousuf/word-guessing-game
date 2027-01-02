package com.wordguessing.game

/**
 * Read-only, authenticated gameplay state derived from the safe room projection.
 *
 * The answer is accepted only for the current Word Master. Other players render
 * the server-provided masked pattern and the revealed answer only after the
 * server marks the round finished. This model is presentation state, never
 * authorization; gameplay callables enforce every action on the server.
 */
data class GameRoundState(
    val gameCode: String,
    val currentUid: String,
    val status: String,
    val roundNumber: Int,
    val phase: String,
    val category: String,
    val wordPattern: String,
    val revealedWord: String,
    val secretWordForWordMaster: String?,
    val currentPlayerUid: String,
    val wordMasterUid: String,
    val turnEndsAt: Long,
    val completedTurns: Int,
    val roundWinnerUid: String,
    val roundWinnerName: String,
    val finalChallengeIndex: Int,
    val finalChallengePlayers: List<String>,
    val guessedLetters: Set<String>,
    val scores: Map<String, Int>,
    val missedTurns: Map<String, Int>,
    val eliminatedPlayers: Set<String>,
    val players: List<GameRoomPlayer>,
    val bannedPlayers: List<GameRoomBannedPlayer>,
    val maxPlayers: Int,
    val roomCapacity: Int,
    val waitingPlayerGuesses: Int,
    val secondsPerTurn: Int,
    val totalTurns: Int,
    val wordSelection: String,
    val nextWordMaster: String
) {
    val isRoundFinished: Boolean get() = status == "roundFinished"
    val isFinalChallenge: Boolean get() = phase == "final"
    val isCurrentWordMaster: Boolean get() = wordMasterUid == currentUid && currentUid.isNotBlank()

    /** Text safe to show to this player; the secret is never used for other players. */
    val displayWord: String
        get() = when {
            isRoundFinished && revealedWord.isNotBlank() -> revealedWord
            isCurrentWordMaster && !secretWordForWordMaster.isNullOrBlank() -> secretWordForWordMaster
            else -> wordPattern
        }

    val activePlayers: List<GameRoomPlayer> get() = players.filter { it.isActive }
    val waitingPlayers: List<GameRoomPlayer> get() = players.filterNot { it.isActive }

    fun isCurrentPlayer(uid: String): Boolean =
        uid.isNotBlank() && currentPlayerUid == uid && players.any { it.uid == uid && it.isActive }

    fun canSubmitTurn(uid: String): Boolean =
        status == "playing" && phase == "normal" && !isRoundFinished && isCurrentPlayer(uid)

    companion object {
        fun fromRoom(
            room: GameRoomView,
            currentUid: String,
            secretWordForWordMaster: String? = null
        ): GameRoundState? {
            if (currentUid.isBlank() || !room.containsPlayer(currentUid)) return null
            val isWordMaster = room.wordMasterUid == currentUid
            val safeSecret = secretWordForWordMaster
                ?.trim()
                ?.uppercase()
                ?.takeIf { isWordMaster && it.isNotBlank() }

            return GameRoundState(
                gameCode = room.gameCode,
                currentUid = currentUid,
                status = room.status,
                roundNumber = room.roundNumber,
                phase = room.phase,
                category = room.actualCategory,
                wordPattern = room.wordPattern,
                revealedWord = room.revealedWord,
                secretWordForWordMaster = safeSecret,
                currentPlayerUid = room.currentPlayerUid,
                wordMasterUid = room.wordMasterUid,
                turnEndsAt = room.turnEndsAt,
                completedTurns = room.completedTurns,
                roundWinnerUid = room.roundWinnerUid,
                roundWinnerName = room.roundWinnerName,
                finalChallengeIndex = room.finalChallengeIndex,
                finalChallengePlayers = room.finalChallengePlayers,
                guessedLetters = room.guessedLetters,
                scores = room.scores,
                missedTurns = room.missedTurns,
                eliminatedPlayers = room.eliminatedPlayers,
                players = room.orderedPlayers,
                bannedPlayers = room.bannedPlayers.values.sortedBy { it.bannedAt },
                maxPlayers = room.maxPlayers,
                roomCapacity = room.roomCapacity,
                waitingPlayerGuesses = room.waitingPlayerGuesses,
                secondsPerTurn = room.secondsPerTurn,
                totalTurns = room.totalTurns,
                wordSelection = room.wordSelection,
                nextWordMaster = room.nextWordMaster
            )
        }
    }
}
