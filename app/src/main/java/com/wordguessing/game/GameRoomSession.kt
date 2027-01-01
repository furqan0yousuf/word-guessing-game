package com.wordguessing.game

/**
 * Authenticated client session returned by createGame/joinGame.
 *
 * Keep this object in the owning Activity/process flow; do not serialize the
 * manual answer or membership into Intent extras. Room state after entry must
 * come from GameRoomView updates, not from this initial snapshot.
 */
data class GameRoomSession(
    val gameCode: String,
    val currentUid: String,
    val playerName: String,
    val isHost: Boolean,
    val isActive: Boolean,
    val joinedAt: Long,
    val roomType: String,
    val initialRoom: Map<String, Any?>,
    val manualWordForHost: String?,
    val warning: Map<String, Any?>?
) {
    companion object {
        /**
         * Builds a session only when the callable response, authenticated UID,
         * membership and initial safe room roster agree with one another.
         */
        fun fromBackendResult(
            result: GameBackendRoomResult,
            currentUid: String
        ): GameRoomSession? {
            if (currentUid.isBlank()) return null
            if (!result.gameCode.matches(Regex("\\d{6}"))) return null
            if (result.membership["gameCode"] != result.gameCode) return null

            val name = result.membership["name"] as? String ?: return null
            if (name.isBlank()) return null
            val isHost = result.membership["isHost"] as? Boolean ?: return null
            val isActive = result.membership["isActive"] as? Boolean ?: return null
            val joinedAt = result.membership["joinedAt"].asLongOrNull() ?: return null
            val roomType = result.membership["roomType"] as? String ?: return null
            if (roomType != "public" && roomType != "private") return null

            if (result.room["gameCode"] != result.gameCode) return null
            if (result.room["roomType"] != roomType) return null
            val isPublic = result.room["isPublic"] as? Boolean ?: return null
            if (isPublic != (roomType == "public")) return null

            val hostUid = result.room["hostUid"] as? String ?: return null
            if (hostUid.isBlank()) return null
            val players = result.room["players"] as? Map<*, *> ?: return null
            val player = players[currentUid] as? Map<*, *> ?: return null
            if (player["name"] != name) return null
            if ((player["isHost"] as? Boolean) != isHost) return null
            if ((player["isActive"] as? Boolean) != isActive) return null
            if (player["joinedAt"].asLongOrNull() != joinedAt) return null
            if (isHost != (hostUid == currentUid)) return null

            return GameRoomSession(
                gameCode = result.gameCode,
                currentUid = currentUid,
                playerName = name,
                isHost = isHost,
                isActive = isActive,
                joinedAt = joinedAt,
                roomType = roomType,
                initialRoom = result.room,
                manualWordForHost = result.manualWord,
                warning = result.warning
            )
        }

        private fun Any?.asLongOrNull(): Long? = when (this) {
            is Long -> this
            is Int -> toLong()
            is Double -> if (isFinite() && this % 1.0 == 0.0) toLong() else null
            is Float -> if (isFinite() && this % 1.0f == 0.0f) toLong() else null
            else -> null
        }
    }
}
