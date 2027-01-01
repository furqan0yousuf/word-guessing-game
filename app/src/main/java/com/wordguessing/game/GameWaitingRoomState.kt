package com.wordguessing.game

/**
 * Immutable, presentation-safe state for the secure waiting-room screen.
 *
 * This is derived only from the authenticated session identity and the
 * server-maintained GameRoomView. It never authorizes an operation: callable
 * functions remain responsible for checking membership, host role and room
 * status on the server.
 */
data class GameWaitingRoomState private constructor(
    val gameCode: String,
    val currentUid: String,
    val room: GameRoomView,
    val currentPlayer: GameRoomPlayer
) {
    val orderedPlayers: List<GameRoomPlayer>
        get() = room.orderedPlayers

    val activePlayers: List<GameRoomPlayer>
        get() = room.activePlayers

    val waitingPlayers: List<GameRoomPlayer>
        get() = room.waitingPlayers

    val bannedPlayers: List<GameRoomBannedPlayer>
        get() = room.bannedPlayers.values.sortedBy { it.bannedAt }

    val isHost: Boolean
        get() = room.isCurrentHost(currentUid)

    val isWaiting: Boolean
        get() = room.status == "waiting"

    val canStart: Boolean
        get() = room.canCurrentHostStart(currentUid)

    val canLeave: Boolean
        get() = room.containsPlayer(currentUid)

    val shouldOpenOnlineGame: Boolean
        get() = room.status == "playing" || room.status == "roundFinished"

    /**
     * Returns only the UI options appropriate for this current projection.
     * The backend must still validate every action when it is submitted.
     */
    fun moderationActionsFor(targetUid: String): Set<GameRoomModerationAction> {
        if (!isHost || targetUid.isBlank() || targetUid == currentUid) return emptySet()
        return if (room.bannedPlayers.containsKey(targetUid)) {
            setOf(GameRoomModerationAction.UNBAN)
        } else if (room.players.containsKey(targetUid)) {
            setOf(GameRoomModerationAction.BAN, GameRoomModerationAction.KICK)
        } else {
            emptySet()
        }
    }

    fun canReport(targetUid: String): Boolean =
        canLeave && targetUid.isNotBlank() &&
            targetUid != currentUid && room.players.containsKey(targetUid)

    companion object {
        /**
         * Rejects stale, mismatched or non-member room projections. Session
         * role/name/settings are not trusted after entry; the live projection
         * supplies current player and host state.
         */
        fun from(
            session: GameRoomSession,
            room: GameRoomView
        ): GameWaitingRoomState? {
            if (session.gameCode != room.gameCode) return null
            if (session.currentUid.isBlank()) return null
            val player = room.players[session.currentUid] ?: return null
            return GameWaitingRoomState(
                gameCode = room.gameCode,
                currentUid = session.currentUid,
                room = room,
                currentPlayer = player
            )
        }
    }
}

enum class GameRoomModerationAction(val callableValue: String) {
    BAN("ban"),
    KICK("kick"),
    UNBAN("unban")
}
