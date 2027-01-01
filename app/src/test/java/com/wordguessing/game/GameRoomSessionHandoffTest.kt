package com.wordguessing.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertNotNull
import org.junit.Test

class GameRoomSessionHandoffTest {
    private fun validSession(): GameRoomSession = GameRoomSession(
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

    @Test
    fun handoffContainsOnlyRoomCodeAndUid() {
        val extras = GameRoomSessionHandoff.toExtras(validSession())

        assertEquals(
            setOf(
                GameRoomSessionHandoff.EXTRA_GAME_CODE,
                GameRoomSessionHandoff.EXTRA_CURRENT_UID
            ),
            extras.keys
        )
        assertEquals("123456", extras[GameRoomSessionHandoff.EXTRA_GAME_CODE])
        assertEquals("authenticated-user", extras[GameRoomSessionHandoff.EXTRA_CURRENT_UID])
        assertFalse(extras.values.contains("HIDDEN"))
        assertFalse(extras.values.contains("private moderation detail"))
    }

    @Test
    fun receiverAcceptsHandoffOnlyForMatchingAuthenticatedUid() {
        val extras = GameRoomSessionHandoff.toExtras(validSession())

        val identity = GameRoomSessionHandoff.fromExtras(extras, "authenticated-user")

        assertNotNull(identity)
        assertEquals("123456", identity?.gameCode)
        assertEquals("authenticated-user", identity?.currentUid)
    }

    @Test
    fun receiverRejectsUidMismatchAndMalformedRoomCode() {
        val extras = GameRoomSessionHandoff.toExtras(validSession())

        assertNull(GameRoomSessionHandoff.fromExtras(extras, "different-user"))
        assertNull(
            GameRoomSessionHandoff.fromExtras(
                extras + (GameRoomSessionHandoff.EXTRA_GAME_CODE to "not-a-code"),
                "authenticated-user"
            )
        )
        assertNull(GameRoomSessionHandoff.fromExtras(extras, ""))
    }
}
