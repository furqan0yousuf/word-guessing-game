package com.wordguessing.game

import com.google.firebase.database.DatabaseReference
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ServerValue

/**
 * Tracks this authenticated player's connection for one backend game session.
 *
 * Presence is a convenience signal only; it never grants room membership or
 * host authority. Call connect() after the server has created membership.
 * Call markDisconnected() before an intentional leave while membership still
 * exists. Unexpected network loss is handled by Firebase onDisconnect.
 */
class GamePresenceTracker(
    gameCode: String,
    private val uid: String,
    databaseRoot: DatabaseReference = FirebaseDatabase.getInstance().reference
) {
    private val presenceReference: DatabaseReference =
        databaseRoot.child("gamePresence").child(gameCode).child(uid)

    @Volatile
    private var connectRequested = false

    fun connect(
        onConnected: () -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        if (uid.isBlank()) {
            onFailure(IllegalArgumentException("A signed-in player is required for presence."))
            return
        }
        if (connectRequested) return
        connectRequested = true

        // Register the disconnect write before publishing the connected state.
        presenceReference.onDisconnect()
            .setValue(GamePresencePayload.disconnected())
            .addOnSuccessListener {
                if (!connectRequested) return@addOnSuccessListener
                presenceReference.setValue(GamePresencePayload.connected())
                    .addOnSuccessListener {
                        if (connectRequested) onConnected()
                    }
                    .addOnFailureListener { error ->
                        connectRequested = false
                        onFailure(error)
                    }
            }
            .addOnFailureListener { error ->
                connectRequested = false
                onFailure(error)
            }
    }

    /**
     * Marks an intentional exit while the membership record still authorizes
     * this player's narrow presence write, then cancels the pending disconnect.
     */
    fun markDisconnected(
        onComplete: () -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        connectRequested = false
        presenceReference.setValue(GamePresencePayload.disconnected())
            .addOnSuccessListener {
                presenceReference.onDisconnect()
                    .cancel()
                    .addOnSuccessListener { onComplete() }
                    .addOnFailureListener(onFailure)
            }
            .addOnFailureListener(onFailure)
    }
}

internal object GamePresencePayload {
    fun connected(): Map<String, Any> = mapOf(
        "connected" to true,
        "updatedAt" to ServerValue.TIMESTAMP
    )

    fun disconnected(): Map<String, Any> = mapOf(
        "connected" to false,
        "updatedAt" to ServerValue.TIMESTAMP
    )
}
