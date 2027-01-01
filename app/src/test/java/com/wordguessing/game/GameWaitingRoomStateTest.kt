package com.wordguessing.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GameWaitingRoomStateTest {
    private val hostUid = "host-uid"
    private val guestUid = "guest-uid"

    private fun room(status: String = "waiting"): GameRoomView {
        return GameRoomView.fromMap(
            mapOf(
                "gameCode" to "123456",
                "hostUid" to hostUid,
                "hostName" to "host",
                "roomType" to "private",
                "isPublic" to false,
                "maxPlayers" to 2,
                "roomCapacity" to 4,
                "currentPlayers" to 3,
                "status" to status,
                "players" to mapOf(
                    hostUid to mapOf(
                        "name" to "host", "isHost" to true,
                        "isActive" to true, "joinedAt" to 100L
                    ),
                    guestUid to mapOf(
                        "name" to "guest", "isHost" to false,
                        "isActive" to true, "joinedAt" to 200L
                    ),
                    "waiting-uid" to mapOf(
                        "name" to "waiting", "isHost" to false,
                        "isActive" to false, "joinedAt" to 300L
                    )
                ),
                "bannedPlayers" to mapOf(
                    "banned-uid" to mapOf("name" to "banned", "bannedAt" to 50L)
                )
            )
        )!!
    }

    private fun session(uid: String = hostUid, code: String = "123456") =
        GameRoomSession(
            gameCode = code,
            currentUid = uid,
            playerName = "session-name-is-not-authoritative",
            isHost = uid == hostUid,
            isActive = true,
            joinedAt = 100L,
            roomType = "private",
            initialRoomView = room(),
            manualWordForHost = null,
            warning = null
        )

    @Test
    fun buildsStateFromLiveRoomProjectionAndKeepsRosterOrder() {
        val state = GameWaitingRoomState.from(session(), room())

        assertNotNull(state)
        assertEquals(listOf(hostUid, guestUid, "waiting-uid"), state?.orderedPlayers?.map { it.uid })
        assertEquals(listOf(hostUid, guestUid), state?.activePlayers?.map { it.uid })
        assertEquals(listOf("waiting-uid"), state?.waitingPlayers?.map { it.uid })
        assertEquals("host", state?.currentPlayer?.name)
        assertTrue(state?.isHost == true)
        assertTrue(state?.canStart == true)
        assertTrue(state?.canLeave == true)
    }

    @Test
    fun rejectsRoomCodeMismatchAndMissingMembership() {
        assertNull(GameWaitingRoomState.from(session(), room().copy(gameCode = "654321")))
        assertNull(GameWaitingRoomState.from(session("not-a-member"), room()))
    }

    @Test
    fun startButtonEligibilityUsesLiveHostAndActiveRoster() {
        val guestState = GameWaitingRoomState.from(session(guestUid), room())
        assertFalse(guestState?.isHost == true)
        assertFalse(guestState?.canStart == true)

        val onlyOneActive = room().copy(
            players = room().players + (
                guestUid to room().players.getValue(guestUid).copy(isActive = false)
            )
        )
        val hostState = GameWaitingRoomState.from(session(), onlyOneActive)
        assertFalse(hostState?.canStart == true)

        val playingState = GameWaitingRoomState.from(session(), room("playing"))
        assertFalse(playingState?.canStart == true)
    }

    @Test
    fun moderationOptionsRequireHostAndNeverOfferSelfModeration() {
        val hostState = GameWaitingRoomState.from(session(), room())!!
        assertEquals(
            setOf(GameRoomModerationAction.BAN, GameRoomModerationAction.KICK),
            hostState.moderationActionsFor(guestUid)
        )
        assertEquals(
            setOf(GameRoomModerationAction.UNBAN),
            hostState.moderationActionsFor("banned-uid")
        )
        assertTrue(hostState.moderationActionsFor(hostUid).isEmpty())
        assertTrue(hostState.moderationActionsFor("missing-uid").isEmpty())

        val guestState = GameWaitingRoomState.from(session(guestUid), room())!!
        assertTrue(guestState.moderationActionsFor(hostUid).isEmpty())
    }

    @Test
    fun reportEligibilityExcludesSelfAndUnknownPlayers() {
        val state = GameWaitingRoomState.from(session(), room())!!
        assertTrue(state.canReport(guestUid))
        assertFalse(state.canReport(hostUid))
        assertFalse(state.canReport("missing-uid"))
    }

    @Test
    fun routesOnlyStartedRoomStatusesToOnlineGame() {
        assertFalse(GameWaitingRoomState.from(session(), room("waiting"))!!.shouldOpenOnlineGame)
        assertTrue(GameWaitingRoomState.from(session(), room("playing"))!!.shouldOpenOnlineGame)
        assertTrue(GameWaitingRoomState.from(session(), room("roundFinished"))!!.shouldOpenOnlineGame)
    }

    @Test
    fun mapsModerationActionsToCallablePayloadValues() {
        assertEquals("ban", GameRoomModerationAction.BAN.callableValue)
        assertEquals("kick", GameRoomModerationAction.KICK.callableValue)
        assertEquals("unban", GameRoomModerationAction.UNBAN.callableValue)
    }
}
