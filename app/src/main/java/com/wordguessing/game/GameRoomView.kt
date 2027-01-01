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
    /** Stable join order for rendering the room roster. */
    val orderedPlayers: List<GameRoomPlayer>
        get() = players.values.sortedBy { it.joinedAt }

    val activePlayers: List<GameRoomPlayer>
        get() = orderedPlayers.filter { it.isActive }

    val waitingPlayers: List<GameRoomPlayer>
        get() = orderedPlayers.filterNot { it.isActive }

    fun containsPlayer(uid: String): Boolean = uid.isNotBlank() && players.containsKey(uid)

    /**
     * UI hint only. The callable backend independently verifies host authority
     * before every start or moderation operation.
     */
    fun isCurrentHost(uid: String): Boolean =
        uid.isNotBlank() && hostUid == uid && players[uid]?.isHost == true

    /** UI hint only; startGame performs the authoritative server-side check. */
    fun canCurrentHostStart(uid: String): Boolean =
        status == "waiting" && isCurrentHost(uid) && activePlayers.size >= 2

    companion object {
        fun fromSnapshot(snapshot: DataSnapshot): GameRoomView? {
            if (!snapshot.exists()) return null
            val values = snapshot.value as? Map<*, *> ?: return null
            val normalized = values.entries.associate { it.key.toString() to it.value }
            val code = normalized["gameCode"] as? String ?: snapshot.key ?: return null
            return fromMap(normalized, code)
        }

        /**
         * Parses the safe room map returned by createGame/joinGame. Only known
         * projection fields are read; secret answers, passwords and other
         * unrecognized fields are deliberately ignored.
         */
        fun fromMap(values: Map<String, Any?>, fallbackGameCode: String? = null): GameRoomView? {
            val gameCode = (values["gameCode"] as? String) ?: fallbackGameCode ?: return null
            if (!gameCode.matches(Regex("\\d{6}"))) return null

            val roomType = values.string("roomType", "private")
            if (roomType != "public" && roomType != "private") return null

            val players = linkedMapOf<String, GameRoomPlayer>()
            values.mapValue("players").forEach { (uid, raw) ->
                val player = raw as? Map<*, *> ?: return@forEach
                players[uid] = GameRoomPlayer(
                    uid = uid,
                    name = player["name"] as? String ?: "Player",
                    isHost = player["isHost"] as? Boolean ?: false,
                    isActive = player["isActive"] as? Boolean ?: false,
                    joinedAt = player["joinedAt"].asLongOrDefault(0L)
                )
            }

            val bannedPlayers = linkedMapOf<String, GameRoomBannedPlayer>()
            values.mapValue("bannedPlayers").forEach { (uid, raw) ->
                val player = raw as? Map<*, *> ?: return@forEach
                bannedPlayers[uid] = GameRoomBannedPlayer(
                    uid = uid,
                    name = player["name"] as? String ?: "Former player",
                    bannedAt = player["bannedAt"].asLongOrDefault(0L)
                )
            }

            return GameRoomView(
                gameCode = gameCode,
                hostUid = values.string("hostUid"),
                hostName = values.string("hostName"),
                roomType = roomType,
                isPublic = values["isPublic"] as? Boolean ?: (roomType == "public"),
                maxPlayers = values.int("maxPlayers", 2),
                roomCapacity = values.int("roomCapacity", 4),
                currentPlayers = values.int("currentPlayers", players.size),
                waitingPlayerGuesses = values.int("waitingPlayerGuesses", 2),
                wordSelection = values.string("wordSelection", "Random Word"),
                category = values.string("category", "Random"),
                actualCategory = values.string("actualCategory", values.string("category", "Random")),
                secondsPerTurn = values.int("secondsPerTurn", 20),
                totalTurns = values.int("totalTurns", 0),
                nextWordMaster = values.string("nextWordMaster", "Winner becomes Word Master"),
                status = values.string("status", "waiting"),
                roundNumber = values.int("roundNumber", 0),
                phase = values.string("phase", "normal"),
                currentPlayerUid = values.string("currentPlayerUid"),
                wordMasterUid = values.string("wordMasterUid"),
                turnEndsAt = values.long("turnEndsAt", 0L),
                completedTurns = values.int("completedTurns", 0),
                roundWinnerUid = values.string("roundWinnerUid"),
                roundWinnerName = values.string("roundWinnerName"),
                wordPattern = values.string("wordPattern"),
                revealedWord = values.string("revealedWord"),
                pendingNextWordMasterUid = values.string("pendingNextWordMasterUid"),
                guessedLetters = values.booleanKeys("guessedLetters"),
                scores = values.intMap("scores"),
                missedTurns = values.intMap("missedTurns"),
                eliminatedPlayers = values.booleanKeys("eliminatedPlayers"),
                finalChallengePlayers = values.list("finalChallengePlayers"),
                finalChallengeIndex = values.int("finalChallengeIndex", 0),
                createdAt = values.long("createdAt", 0L),
                revision = values.long("revision", 0L),
                players = players,
                bannedPlayers = bannedPlayers
            )
        }

        private fun Map<String, Any?>.string(key: String, default: String = ""): String =
            this[key] as? String ?: default

        private fun Map<String, Any?>.int(key: String, default: Int): Int =
            (this[key] as? Number)?.toInt() ?: default

        private fun Map<String, Any?>.long(key: String, default: Long): Long =
            this[key].asLongOrDefault(default)

        private fun Map<String, Any?>.mapValue(key: String): Map<String, Any?> {
            val raw = this[key] as? Map<*, *> ?: return emptyMap()
            return raw.entries.mapNotNull { entry ->
                val name = entry.key as? String ?: return@mapNotNull null
                name to entry.value
            }.toMap()
        }

        private fun Map<String, Any?>.booleanKeys(key: String): Set<String> =
            mapValue(key).filterValues { it == true }.keys

        private fun Map<String, Any?>.intMap(key: String): Map<String, Int> =
            mapValue(key).mapNotNull { (name, value) ->
                (value as? Number)?.let { name to it.toInt() }
            }.toMap()

        private fun Map<String, Any?>.list(key: String): List<String> =
            (this[key] as? List<*>)?.mapNotNull { it as? String } ?: emptyList()

        private fun Any?.asLongOrDefault(default: Long): Long = when (this) {
            is Long -> this
            is Int -> toLong()
            is Double -> if (isFinite() && this % 1.0 == 0.0) toLong() else default
            is Float -> if (isFinite() && this % 1.0f == 0.0f) toLong() else default
            else -> default
        }
    }
}
