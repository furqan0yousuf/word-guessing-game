package com.wordguessing.game

import com.google.firebase.database.ServerValue
import org.junit.Assert.assertEquals
import org.junit.Test

class GamePresencePayloadTest {

    @Test
    fun connectedPayloadContainsOnlyAllowedPresenceFields() {
        val payload = GamePresencePayload.connected()

        assertEquals(setOf("connected", "updatedAt"), payload.keys)
        assertEquals(true, payload["connected"])
        assertEquals(ServerValue.TIMESTAMP, payload["updatedAt"])
    }

    @Test
    fun disconnectedPayloadContainsOnlyAllowedPresenceFields() {
        val payload = GamePresencePayload.disconnected()

        assertEquals(setOf("connected", "updatedAt"), payload.keys)
        assertEquals(false, payload["connected"])
        assertEquals(ServerValue.TIMESTAMP, payload["updatedAt"])
    }
}
