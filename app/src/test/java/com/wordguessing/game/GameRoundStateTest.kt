package com.wordguessing.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GameRoundStateTest {

    private fun room(status: String = "playing", wordMasterUid: String = "master"): GameRoomView {
        val values = mapOf<String, Any?>(
            "gameCode" to "654321",
            "hostUid" to "master",
            "roomType" to "private",
            "status" to status,
            "roundNumber" to 2,
            "phase" to "normal",
            "actualCategory" to "Nature",
            "wordPattern" to "_ _ _ _ _",
            "revealedWord" to if (status == "roundFinished") "APPLE" else "",
            "currentPlayerUid" to "guest",
            "wordMasterUid" to wordMasterUid,
            "turnEndsAt" to 9000L,
            "completedTurns" to 3,
            "roundWinnerUid" to if (status == "roundFinished") "guest" else "",
            "roundWinnerName" to if (status == "roundFinished") "Guest" else "",
            "finalChallengeIndex" to 0,
            "finalChallengePlayers" to listOf("guest"),
            "guessedLetters" to mapOf("A" to true),
            "scores" to mapOf("guest" to 4),
            "missedTurns" to mapOf("guest" to 1),
            "eliminatedPlayers" to emptyMap<String, Boolean>(),
            "maxPlayers" to 2,
            "roomCapacity" to 4,
            "waitingPlayerGuesses" to 2,
            "secondsPerTurn" to 30,
            "totalTurns" to 10,
            "wordSelection" to "Manual Word",
            "nextWordMaster" to "Winner becomes Word Master",
            "players" to mapOf(
                "master" to mapOf("name" to "Master", "isHost" to true, "isActive" to true, "joinedAt" to 1L),
                "guest" to mapOf("name" to "Guest", "isHost" to false, "isActive" to true, "joinedAt" to 2L),
                "waiting" to mapOf("name" to "Waiting", "isHost" to false, "isActive" to false, "joinedAt" to 3L)
            )
        )
        return requireNotNull(GameRoomView.fromMap(values))
    }

    @Test
    fun onlyWordMasterCanReceiveAndDisplayAuthorizedSecret() {
        val master = GameRoundState.fromRoom(room(), "master", "orchard")
        val guest = GameRoundState.fromRoom(room(), "guest", "orchard")

        assertEquals("ORCHARD", master?.secretWordForWordMaster)
        assertEquals("ORCHARD", master?.displayWord)
        assertNull(guest?.secretWordForWordMaster)
        assertEquals("_ _ _ _ _", guest?.displayWord)
    }

    @Test
    fun completedRoundShowsServerRevealedAnswerToEveryMember() {
        val master = GameRoundState.fromRoom(room(status = "roundFinished"), "master", "orchard")
        val guest = GameRoundState.fromRoom(room(status = "roundFinished"), "guest", "orchard")

        assertEquals("APPLE", master?.displayWord)
        assertEquals("APPLE", guest?.displayWord)
        assertTrue(guest?.isRoundFinished == true)
    }

    @Test
    fun rejectsUsersWhoAreNotInTheRoom() {
        assertNull(GameRoundState.fromRoom(room(), "outsider"))
        assertNull(GameRoundState.fromRoom(room(), ""))
    }

    @Test
    fun turnEligibilityRequiresActiveCurrentPlayerAndNormalPlayingPhase() {
        val state = GameRoundState.fromRoom(room(), "guest")!!
        assertTrue(state.canSubmitTurn("guest"))
        assertFalse(state.canSubmitTurn("master"))

        val finalRoom = GameRoomView.fromMap(
            mapOf(
                "gameCode" to "654321",
                "roomType" to "private",
                "status" to "playing",
                "phase" to "final",
                "currentPlayerUid" to "guest",
                "wordMasterUid" to "master",
                "players" to mapOf(
                    "master" to mapOf("name" to "Master", "isHost" to true, "isActive" to true, "joinedAt" to 1L),
                    "guest" to mapOf("name" to "Guest", "isHost" to false, "isActive" to true, "joinedAt" to 2L)
                )
            )
        )!!
        val finalState = GameRoundState.fromRoom(finalRoom, "guest")!!
        assertFalse(finalState.canSubmitTurn("guest"))
    }

    @Test
    fun preservesRosterAndGameplayProjection() {
        val state = GameRoundState.fromRoom(room(), "guest")!!

        assertEquals(listOf("master", "guest", "waiting"), state.players.map { it.uid })
        assertEquals(listOf("master", "guest"), state.activePlayers.map { it.uid })
        assertEquals(listOf("waiting"), state.waitingPlayers.map { it.uid })
        assertEquals(4, state.scores["guest"])
        assertEquals(setOf("A"), state.guessedLetters)
        assertEquals(3, state.completedTurns)
    }
}
