package com.wordguessing.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GameRoomViewTest {

    private fun safeRoomMap(): Map<String, Any?> = mapOf(
        "gameCode" to "123456",
        "hostUid" to "host-uid",
        "hostName" to "host",
        "roomType" to "private",
        "isPublic" to false,
        "maxPlayers" to 2,
        "roomCapacity" to 4,
        "currentPlayers" to 2,
        "waitingPlayerGuesses" to 2,
        "wordSelection" to "Random Word",
        "category" to "Animals",
        "actualCategory" to "Animals",
        "secondsPerTurn" to 30,
        "totalTurns" to 10,
        "nextWordMaster" to "Winner becomes Word Master",
        "status" to "playing",
        "roundNumber" to 1,
        "phase" to "normal",
        "currentPlayerUid" to "host-uid",
        "wordMasterUid" to "host-uid",
        "turnEndsAt" to 123456789L,
        "completedTurns" to 0,
        "wordPattern" to "_ _ _",
        "revealedWord" to "",
        "guessedLetters" to mapOf("A" to true, "B" to false),
        "scores" to mapOf("host-uid" to 3),
        "missedTurns" to mapOf("guest-uid" to 1),
        "eliminatedPlayers" to mapOf("guest-uid" to false),
        "finalChallengePlayers" to listOf("host-uid"),
        "finalChallengeIndex" to 0,
        "createdAt" to 123L,
        "revision" to 4L,
        "players" to mapOf(
            "host-uid" to mapOf(
                "name" to "host",
                "isHost" to true,
                "isActive" to true,
                "joinedAt" to 123L
            ),
            "guest-uid" to mapOf(
                "name" to "guest",
                "isHost" to false,
                "isActive" to true,
                "joinedAt" to 124L
            )
        ),
        "bannedPlayers" to mapOf(
            "former-uid" to mapOf("name" to "former", "bannedAt" to 100L)
        ),
        // These must be ignored by the safe client model.
        "secretWord" to "SECRET",
        "manualWord" to "PRIVATE ANSWER",
        "password" to "private-password"
    )

    @Test
    fun parsesSafeInitialRoomMap() {
        val room = GameRoomView.fromMap(safeRoomMap())

        assertNotNull(room)
        assertEquals("123456", room?.gameCode)
        assertEquals("host-uid", room?.hostUid)
        assertEquals("Animals", room?.actualCategory)
        assertEquals(setOf("A"), room?.guessedLetters)
        assertEquals(3, room?.scores?.get("host-uid"))
        assertEquals("guest", room?.players?.get("guest-uid")?.name)
        assertEquals("former", room?.bannedPlayers?.get("former-uid")?.name)
        assertEquals("", room?.revealedWord)
    }

    @Test
    fun rejectsMalformedRoomCode() {
        val room = GameRoomView.fromMap(safeRoomMap() + ("gameCode" to "12345"))
        assertNull(room)
    }

    @Test
    fun rejectsUnsupportedRoomType() {
        val room = GameRoomView.fromMap(safeRoomMap() + ("roomType" to "unknown"))
        assertNull(room)
    }

    @Test
    fun doesNotExposeSecretOrPasswordFields() {
        val room = GameRoomView.fromMap(safeRoomMap())
        assertNotNull(room)
        assertTrue(room!!.javaClass.declaredFields.none {
            it.name in setOf("secretWord", "manualWord", "password")
        })
    }

    @Test
    fun separatesActiveAndWaitingPlayersInJoinOrder() {
        val values = safeRoomMap() + (
            "players" to mapOf(
                "host-uid" to mapOf(
                    "name" to "host", "isHost" to true, "isActive" to true, "joinedAt" to 123L
                ),
                "guest-uid" to mapOf(
                    "name" to "guest", "isHost" to false, "isActive" to false, "joinedAt" to 124L
                ),
                "late-uid" to mapOf(
                    "name" to "late", "isHost" to false, "isActive" to true, "joinedAt" to 125L
                )
            )
        )
        val room = GameRoomView.fromMap(values)!!

        assertEquals(listOf("host-uid", "guest-uid", "late-uid"), room.orderedPlayers.map { it.uid })
        assertEquals(listOf("host-uid", "late-uid"), room.activePlayers.map { it.uid })
        assertEquals(listOf("guest-uid"), room.waitingPlayers.map { it.uid })
        assertTrue(room.containsPlayer("guest-uid"))
        assertFalse(room.containsPlayer("missing-uid"))
    }

    @Test
    fun onlyCurrentHostCanSeeStartEligibilityHint() {
        val waitingRoom = GameRoomView.fromMap(safeRoomMap() + ("status" to "waiting"))!!

        assertTrue(waitingRoom.isCurrentHost("host-uid"))
        assertFalse(waitingRoom.isCurrentHost("guest-uid"))
        assertTrue(waitingRoom.canCurrentHostStart("host-uid"))
        assertFalse(waitingRoom.canCurrentHostStart("guest-uid"))
        assertFalse(waitingRoom.canCurrentHostStart("unknown-uid"))
    }

    @Test
    fun startEligibilityRequiresTwoActivePlayersAndWaitingStatus() {
        val oneActivePlayer = safeRoomMap() + (
            "players" to mapOf(
                "host-uid" to mapOf(
                    "name" to "host", "isHost" to true, "isActive" to true, "joinedAt" to 123L
                ),
                "guest-uid" to mapOf(
                    "name" to "guest", "isHost" to false, "isActive" to false, "joinedAt" to 124L
                )
            )
        )
        val oneActiveRoom = GameRoomView.fromMap(oneActivePlayer + ("status" to "waiting"))!!
        val playingRoom = GameRoomView.fromMap(safeRoomMap())!!

        assertFalse(oneActiveRoom.canCurrentHostStart("host-uid"))
        assertFalse(playingRoom.canCurrentHostStart("host-uid"))
    }
}
