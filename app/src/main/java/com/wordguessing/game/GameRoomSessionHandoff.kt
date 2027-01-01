package com.wordguessing.game

/**
 * Minimal, non-secret handoff for navigating between online-game screens.
 *
 * The receiving screen must re-observe GameRoomView and must never trust these
 * extras as authorization. In particular, password, membership records and
 * manual answers are intentionally excluded.
 */
object GameRoomSessionHandoff {
    const val EXTRA_GAME_CODE = "secureGameCode"
    const val EXTRA_CURRENT_UID = "secureCurrentUid"
    const val EXTRA_PLAYER_NAME = "securePlayerName"
    const val EXTRA_IS_HOST = "secureIsHost"
    const val EXTRA_ROOM_TYPE = "secureRoomType"

    fun toExtras(session: GameRoomSession): Map<String, Any> = mapOf(
        EXTRA_GAME_CODE to session.gameCode,
        EXTRA_CURRENT_UID to session.currentUid,
        EXTRA_PLAYER_NAME to session.playerName,
        EXTRA_IS_HOST to session.isHost,
        EXTRA_ROOM_TYPE to session.roomType
    )
}
