package com.wordguessing.game

/**
 * Minimal, non-secret handoff for navigating between online-game screens.
 *
 * Only the room code and the UID claimed by the sending screen cross the
 * navigation boundary. The receiver must compare that UID with FirebaseAuth
 * and re-observe GameRoomView before rendering or authorizing any action.
 * Player name, host role, room settings, membership, passwords, warnings and
 * manual answers are deliberately not copied into Intent extras.
 */
object GameRoomSessionHandoff {
    const val EXTRA_GAME_CODE = "secureGameCode"
    const val EXTRA_CURRENT_UID = "secureCurrentUid"

    data class Identity(
        val gameCode: String,
        val currentUid: String
    )

    fun toExtras(session: GameRoomSession): Map<String, String> = mapOf(
        EXTRA_GAME_CODE to session.gameCode,
        EXTRA_CURRENT_UID to session.currentUid
    )

    /**
     * Treat extras as untrusted navigation hints. A valid handoff is accepted
     * only when its UID matches the receiver's currently authenticated UID.
     */
    fun fromExtras(
        extras: Map<String, Any?>,
        authenticatedUid: String
    ): Identity? {
        if (authenticatedUid.isBlank()) return null
        val gameCode = extras[EXTRA_GAME_CODE] as? String ?: return null
        val claimedUid = extras[EXTRA_CURRENT_UID] as? String ?: return null
        if (!gameCode.matches(Regex("\\d{6}"))) return null
        if (claimedUid.isBlank() || claimedUid != authenticatedUid) return null
        return Identity(gameCode, authenticatedUid)
    }
}
