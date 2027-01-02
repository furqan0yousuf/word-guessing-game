package com.wordguessing.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GameRoundSecretTest {
    private fun room(round: Int, master: String): GameRoomView =
        requireNotNull(GameRoomView.fromMap(mapOf(
            "gameCode" to "123456",
            "roomType" to "private",
            "roundNumber" to round,
            "wordMasterUid" to master,
            "players" to mapOf(
                "host" to mapOf("name" to "Host", "isHost" to true, "isActive" to true, "joinedAt" to 1L)
            )
        )))

    @Test fun firstRoundSecretUsesWordMasterUidKey() {
        assertEquals("host", GameRoundSecret.secretId(room(1, "host"), "host"))
    }

    @Test fun laterRoundSecretUsesRoundNumberKey() {
        assertEquals("3", GameRoundSecret.secretId(room(3, "host"), "host"))
    }

    @Test fun nonWordMasterCannotRequestSecretKey() {
        assertNull(GameRoundSecret.secretId(room(1, "host"), "guest"))
        assertNull(GameRoundSecret.secretId(room(3, ""), "host"))
    }

    @Test fun parsesOnlySecretMatchingCurrentWordMasterAndRound() {
        val valid = mapOf<String, Any?>(
            "word" to "orchard", "category" to "Nature",
            "roundNumber" to 3, "authorizedWordMasterUid" to "host"
        )
        val secret = GameRoundSecret.fromMap(valid, "host", 3)
        assertEquals("ORCHARD", secret?.word)
        assertEquals("Nature", secret?.category)
        assertNull(GameRoundSecret.fromMap(valid, "guest", 3))
        assertNull(GameRoundSecret.fromMap(valid, "host", 2))
    }

    @Test fun rejectsIncompleteOrEmptySecret() {
        assertNull(GameRoundSecret.fromMap(emptyMap(), "host", 1))
        assertNull(GameRoundSecret.fromMap(
            mapOf("word" to " ", "category" to "Nature", "roundNumber" to 1, "authorizedWordMasterUid" to "host"),
            "host", 1
        ))
    }
}
