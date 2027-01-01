package com.wordguessing.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class GameRoomSessionHandoffTest {
    @Test
    fun handoffContainsOnlyMinimalNavigationIdentity() {
        val session = GameRoomSession(
            gameCode = "123456",
            currentUid = "authenticated-user",
            playerName = "player1",
            isHost = true,
            isActive = true,
            joinedAt = 123L,
            roomType = "private",
            initialRoomView = GameRoomView.fromMap(
                mapOf(
                    "gameCode" to "123456",
                    "roomType" to "private",
                    "isPublic" to false,
                    "hostUid" to "authenticated-user",
                    "players" to mapOf(
                        "authenticated-user" to mapOf(
                            "name" to "player1",
                            "isHost" to true,
                            "isActive" to true,
                            "joinedAt" to 123L
                        )
                    )
                )
            )!!,
            manualWordForHost = "HIDDEN",
            warning = mapOf("reason" to "private moderation detail")
        )

        val extras = GameRoomSessionHandoff.toExtras(session)

        assertEquals(
            setOf(
                GameRoomSessionHandoff.EXTRA_GAME_CODE,
                GameRoomSessionHandoff.EXTRA_CURRENT_UID,
                GameRoomSessionHandoff.EXTRA_PLAYER_NAME,
                GameRoomSessionHandoff.EXTRA_IS_HOST,
                GameRoomSessionHandoff.EXTRA_ROOM_TYPE
            ),
            extras.keys
        )
        assertEquals("123456", extras[GameRoomSessionHandoff.EXTRA_GAME_CODE])
        assertEquals("authenticated-user", extras[GameRoomSessionHandoff.EXTRA_CURRENT_UID])
        assertEquals(true, extras[GameRoomSessionHandoff.EXTRA_IS_HOST])
        assertFalse(extras.values.contains("HIDDEN"))
        assertFalse(extras.values.contains("private moderation detail"))
        assertFalse(extras.keys.any {
            it.contains("password", ignoreCase = true) ||
                it.contains("manualWord", ignoreCase = true) ||
                it.contains("membership", ignoreCase = true)
        })
    }
}
