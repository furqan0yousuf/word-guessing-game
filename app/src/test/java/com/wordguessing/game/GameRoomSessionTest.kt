package com.wordguessing.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class GameRoomSessionTest {
    private fun validResult(): GameBackendRoomResult {
        val uid = "authenticated-user"
        val player = mapOf<String, Any?>(
            "name" to "player1", "isHost" to true, "isActive" to true, "joinedAt" to 123L
        )
        return GameBackendRoomResult(
            gameCode = "123456",
            room = mapOf(
                "gameCode" to "123456", "roomType" to "private", "isPublic" to false,
                "hostUid" to uid, "players" to mapOf(uid to player)
            ),
            membership = mapOf(
                "gameCode" to "123456", "name" to "player1", "isHost" to true,
                "isActive" to true, "joinedAt" to 123L, "roomType" to "private"
            )
        )
    }

    @Test
    fun acceptsConsistentAuthenticatedHostSessionWithTypedInitialRoom() {
        val session = GameRoomSession.fromBackendResult(validResult(), "authenticated-user")
        assertNotNull(session)
        assertEquals("123456", session?.initialRoomView?.gameCode)
        assertEquals("authenticated-user", session?.initialRoomView?.hostUid)
        assertEquals("player1", session?.initialRoomView?.players?.get("authenticated-user")?.name)
    }

    @Test
    fun ignoresUnexpectedSecretFieldsInInitialRoomResponse() {
        val safeResult = validResult()
        val responseWithUnexpectedFields = safeResult.copy(
            room = safeResult.room + mapOf(
                "secretWord" to "HIDDEN",
                "manualWord" to "HIDDEN",
                "password" to "should-not-be-retained"
            )
        )

        val session = GameRoomSession.fromBackendResult(
            responseWithUnexpectedFields,
            "authenticated-user"
        )

        assertNotNull(session)
        assertEquals("123456", session?.initialRoomView?.gameCode)
        assertEquals("player1", session?.initialRoomView?.players?.get("authenticated-user")?.name)
    }

    @Test
    fun rejectsBlankAuthenticatedUid() {
        assertNull(GameRoomSession.fromBackendResult(validResult(), ""))
    }

    @Test
    fun rejectsMalformedGameCode() {
        val result = validResult().copy(gameCode = "12345")
        assertNull(GameRoomSession.fromBackendResult(result, "authenticated-user"))
    }

    @Test
    fun rejectsMembershipForDifferentGame() {
        val result = validResult().copy(
            membership = validResult().membership + ("gameCode" to "654321")
        )
        assertNull(GameRoomSession.fromBackendResult(result, "authenticated-user"))
    }

    @Test
    fun rejectsPlayerNameMismatch() {
        val result = validResult().copy(
            room = validResult().room + (
                "players" to mapOf(
                    "authenticated-user" to mapOf(
                        "name" to "different", "isHost" to true,
                        "isActive" to true, "joinedAt" to 123L
                    )
                )
            )
        )
        assertNull(GameRoomSession.fromBackendResult(result, "authenticated-user"))
    }

    @Test
    fun rejectsHostIdentityMismatch() {
        val result = validResult().copy(
            room = validResult().room + ("hostUid" to "another-user")
        )
        assertNull(GameRoomSession.fromBackendResult(result, "authenticated-user"))
    }

    @Test
    fun rejectsRoomTypeAndVisibilityMismatch() {
        val wrongRoomType = validResult().copy(
            room = validResult().room + ("roomType" to "public")
        )
        assertNull(GameRoomSession.fromBackendResult(wrongRoomType, "authenticated-user"))

        val wrongVisibility = validResult().copy(
            room = validResult().room + ("isPublic" to true)
        )
        assertNull(GameRoomSession.fromBackendResult(wrongVisibility, "authenticated-user"))
    }

    @Test
    fun rejectsFractionalMembershipTimestamp() {
        val result = validResult().copy(
            membership = validResult().membership + ("joinedAt" to 123.5)
        )
        assertNull(GameRoomSession.fromBackendResult(result, "authenticated-user"))
    }

    @Test
    fun rejectsRoomProjectionWithMalformedCode() {
        val result = validResult().copy(
            room = validResult().room + ("gameCode" to "not-six-digits")
        )
        assertNull(GameRoomSession.fromBackendResult(result, "authenticated-user"))
    }

    @Test
    fun acceptsConsistentPublicGuestSession() {
        val guestUid = "guest-user"
        val hostUid = "host-user"
        val guest = mapOf<String, Any?>(
            "name" to "guest1", "isHost" to false, "isActive" to true, "joinedAt" to 456L
        )
        val host = mapOf<String, Any?>(
            "name" to "host1", "isHost" to true, "isActive" to true, "joinedAt" to 123L
        )
        val result = GameBackendRoomResult(
            gameCode = "654321",
            room = mapOf(
                "gameCode" to "654321", "roomType" to "public", "isPublic" to true,
                "hostUid" to hostUid, "players" to mapOf(hostUid to host, guestUid to guest)
            ),
            membership = mapOf(
                "gameCode" to "654321", "name" to "guest1", "isHost" to false,
                "isActive" to true, "joinedAt" to 456L, "roomType" to "public"
            ),
            manualWord = "UNEXPECTED-SECRET"
        )

        val session = GameRoomSession.fromBackendResult(result, guestUid)
        assertNotNull(session)
        assertEquals(false, session?.isHost)
        assertEquals("host-user", session?.initialRoomView?.hostUid)
        assertEquals("guest1", session?.initialRoomView?.players?.get(guestUid)?.name)
        assertNull(session?.manualWordForHost)
    }

    @Test
    fun privateHostCanRetainServerProvidedManualWord() {
        val result = validResult().copy(manualWord = "ORCHARD")
        val session = GameRoomSession.fromBackendResult(result, "authenticated-user")

        assertNotNull(session)
        assertEquals("ORCHARD", session?.manualWordForHost)
    }

    @Test
    fun publicHostDoesNotRetainUnexpectedManualWord() {
        val hostUid = "public-host"
        val host = mapOf<String, Any?>(
            "name" to "host1", "isHost" to true, "isActive" to true, "joinedAt" to 123L
        )
        val result = GameBackendRoomResult(
            gameCode = "654321",
            room = mapOf(
                "gameCode" to "654321", "roomType" to "public", "isPublic" to true,
                "hostUid" to hostUid, "players" to mapOf(hostUid to host)
            ),
            membership = mapOf(
                "gameCode" to "654321", "name" to "host1", "isHost" to true,
                "isActive" to true, "joinedAt" to 123L, "roomType" to "public"
            ),
            manualWord = "UNEXPECTED-SECRET"
        )

        val session = GameRoomSession.fromBackendResult(result, hostUid)
        assertNotNull(session)
        assertNull(session?.manualWordForHost)
    }

    @Test
    fun rejectsMembershipWhenActiveStatusDiffersFromRoomRoster() {
        val result = validResult().copy(
            membership = validResult().membership + ("isActive" to false)
        )
        assertNull(GameRoomSession.fromBackendResult(result, "authenticated-user"))
    }

    @Test
    fun rejectsSessionWhenAuthenticatedPlayerIsMissingFromRoster() {
        val result = validResult().copy(
            room = validResult().room + ("players" to emptyMap<String, Any?>())
        )
        assertNull(GameRoomSession.fromBackendResult(result, "authenticated-user"))
    }

}
