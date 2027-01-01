package com.wordguessing.game

import com.google.firebase.database.DataSnapshot

/**
 * Read-only client representation of /gameRoomViews/{gameCode}.
 *
 * This projection intentionally contains no secretWord, manualWord, password,
 * password verifier, or moderation-private fields. The answer is available only
 * through revealedWord after the server marks a round finished.
 */
data class GameRoomPlayer(
    val uid: String,
    val name: String,
    val isHost: Boolean,
    val isActive: Boolean,
    val joinedAt: Long
)

data class GameRoomBannedPlayer(
    val uid: String,
    val name: String,
    val bannedAt: Long
)

data class GameRoomView(
    val gameCode: String,
    val hostUid: String,
    val hostName: String,
    val roomType: String,
    val isPublic: Boolean,
    val maxPlayers: Int,
    val roomCapacity: Int,
    val currentPlayers: Int,
    val waitingPlayerGuesses: Int,
    val wordSelection: String,
    val category: String,
    val actualCategory: String,
    val secondsPerTurn: Int,
    val totalTurns: Int,
    val nextWordMaster: String,
    val status: String,
    val roundNumber: Int,
    val phase: String,
    val currentPlayerUid: String,
    val wordMasterUid: String,
    val turnEndsAt: Long,
    val completedTurns: Int,
    val roundWinnerUid: String,
    val roundWinnerName: String,
    val wordPattern: String,
    val revealedWord: String,
    val pendingNextWordMasterUid: String,
    val guessedLetters: Set<String>,
    val scores: Map<String, Int>,
    val missedTurns: Map<String, Int>,
    val eliminatedPlayers: Set<String>,
    val finalChallengePlayers: List<String>,
    val finalChallengeIndex: Int,
    val createdAt: Long,
    val revision: Long,
    val players: Map<String, GameRoomPlayer>,
    val bannedPlayers: Map<String, GameRoomBannedPlayer>
) {
    companion object {
        fun fromSnapshot(snapshot: DataSnapshot): GameRoomView? {
            if (!snapshot.exists()) return null
            val gameCode = snapshot.child("gameCode").getValue(String::class.java)
                ?: snapshot.key ?: return null

            val players = linkedMapOf<String, GameRoomPlayer>()
            snapshot.child("players").children.forEach { child ->
                val uid = child.key ?: return@forEach
                players[uid] = GameRoomPlayer(
                    uid = uid,
                    name = child.child("name").getValue(String::class.java) ?: "Player",
                    isHost = child.child("isHost").getValue(Boolean::class.java) ?: false,
                    isActive = child.child("isActive").getValue(Boolean::class.java) ?: false,
                    joinedAt = child.child("joinedAt").getValue(Long::class.java) ?: 0L
                )
            }

            val guessedLetters = snapshot.child("guessedLetters").children
                .mapNotNull { child ->
                    if (child.getValue(Boolean::class.java) == true) child.key else null
                }.toSet()
            val eliminatedPlayers = snapshot.child("eliminatedPlayers").children
                .mapNotNull { child ->
                    if (child.getValue(Boolean::class.java) == true) child.key else null
                }.toSet()
            val scores = snapshot.child("scores").children.mapNotNull { child ->
                val uid = child.key ?: return@mapNotNull null
                val score = child.getValue(Int::class.java) ?: return@mapNotNull null
                uid to score
            }.toMap()
            val missedTurns = snapshot.child("missedTurns").children.mapNotNull { child ->
                val uid = child.key ?: return@mapNotNull null
                val count = child.getValue(Int::class.java) ?: return@mapNotNull null
                uid to count
            }.toMap()

            val bannedPlayers = linkedMapOf<String, GameRoomBannedPlayer>()
            snapshot.child("bannedPlayers").children.forEach { child ->
                val uid = child.key ?: return@forEach
                bannedPlayers[uid] = GameRoomBannedPlayer(
                    uid = uid,
                    name = child.child("name").getValue(String::class.java) ?: "Former player",
                    bannedAt = child.child("bannedAt").getValue(Long::class.java) ?: 0L
                )
            }

            return GameRoomView(
                gameCode = gameCode,
                hostUid = snapshot.child("hostUid").getValue(String::class.java) ?: "",
                hostName = snapshot.child("hostName").getValue(String::class.java) ?: "",
                roomType = snapshot.child("roomType").getValue(String::class.java) ?: "private",
                isPublic = snapshot.child("isPublic").getValue(Boolean::class.java) ?: false,
                maxPlayers = snapshot.child("maxPlayers").getValue(Int::class.java) ?: 2,
                roomCapacity = snapshot.child("roomCapacity").getValue(Int::class.java) ?: 4,
                currentPlayers = snapshot.child("currentPlayers").getValue(Int::class.java) ?: players.size,
                waitingPlayerGuesses = snapshot.child("waitingPlayerGuesses").getValue(Int::class.java) ?: 2,
                wordSelection = snapshot.child("wordSelection").getValue(String::class.java) ?: "Random Word",
                category = snapshot.child("category").getValue(String::class.java) ?: "Random",
                actualCategory = snapshot.child("actualCategory").getValue(String::class.java)
                    ?: snapshot.child("category").getValue(String::class.java) ?: "Random",
                secondsPerTurn = snapshot.child("secondsPerTurn").getValue(Int::class.java) ?: 20,
                totalTurns = snapshot.child("totalTurns").getValue(Int::class.java) ?: 0,
                nextWordMaster = snapshot.child("nextWordMaster").getValue(String::class.java)
                    ?: "Winner becomes Word Master",
                status = snapshot.child("status").getValue(String::class.java) ?: "waiting",
                roundNumber = snapshot.child("roundNumber").getValue(Int::class.java) ?: 0,
                phase = snapshot.child("phase").getValue(String::class.java) ?: "normal",
                currentPlayerUid = snapshot.child("currentPlayerUid").getValue(String::class.java) ?: "",
                wordMasterUid = snapshot.child("wordMasterUid").getValue(String::class.java) ?: "",
                turnEndsAt = snapshot.child("turnEndsAt").getValue(Long::class.java) ?: 0L,
                completedTurns = snapshot.child("completedTurns").getValue(Int::class.java) ?: 0,
                roundWinnerUid = snapshot.child("roundWinnerUid").getValue(String::class.java) ?: "",
                roundWinnerName = snapshot.child("roundWinnerName").getValue(String::class.java) ?: "",
                wordPattern = snapshot.child("wordPattern").getValue(String::class.java) ?: "",
                revealedWord = snapshot.child("revealedWord").getValue(String::class.java) ?: "",
                pendingNextWordMasterUid = snapshot.child("pendingNextWordMasterUid")
                    .getValue(String::class.java) ?: "",
                guessedLetters = guessedLetters,
                scores = scores,
                missedTurns = missedTurns,
                eliminatedPlayers = eliminatedPlayers,
                finalChallengePlayers = snapshot.child("finalChallengePlayers").children
                    .mapNotNull { it.getValue(String::class.java) },
                finalChallengeIndex = snapshot.child("finalChallengeIndex").getValue(Int::class.java) ?: 0,
                createdAt = snapshot.child("createdAt").getValue(Long::class.java) ?: 0L,
                revision = snapshot.child("revision").getValue(Long::class.java) ?: 0L,
                players = players,
                bannedPlayers = bannedPlayers
            )
        }
    }
}
