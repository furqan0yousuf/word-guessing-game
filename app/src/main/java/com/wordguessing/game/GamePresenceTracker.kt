package com.wordguessing.game

import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.DatabaseReference
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ServerValue
import com.google.firebase.database.ValueEventListener

/**
 * Tracks this authenticated player's connection for one backend game session.
 *
 * Presence is a convenience signal only; it never grants room membership or
 * host authority. Call connect() after the server has created membership.
 * Call markDisconnected() before an intentional leave while membership still
 * exists. Firebase's onDisconnect operation handles unexpected network loss.
 * The .info/connected listener re-registers that operation after reconnects.
 */
class GamePresenceTracker(
    gameCode: String,
    private val uid: String,
    databaseRoot: DatabaseReference = FirebaseDatabase.getInstance().reference
) {
    private val presenceReference: DatabaseReference =
        databaseRoot.child("gamePresence").child(gameCode).child(uid)
    private val connectionReference: DatabaseReference =
        databaseRoot.child(".info/connected")

    @Volatile
    private var connectRequested = false
    private var registrationInFlight = false
    private var connectionListener: ValueEventListener? = null

    @Synchronized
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

        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                if (snapshot.getValue(Boolean::class.java) != true) {
                    synchronized(this@GamePresenceTracker) {
                        registrationInFlight = false
                    }
                    return
                }

                val shouldRegister = synchronized(this@GamePresenceTracker) {
                    if (!connectRequested || registrationInFlight) {
                        false
                    } else {
                        registrationInFlight = true
                        true
                    }
                }
                if (!shouldRegister) return

                // The disconnect write must be registered before "connected".
                presenceReference.onDisconnect()
                    .setValue(GamePresencePayload.disconnected())
                    .addOnSuccessListener {
                        synchronized(this@GamePresenceTracker) {
                            registrationInFlight = false
                        }
                        if (!connectRequested) return@addOnSuccessListener
                        presenceReference.setValue(GamePresencePayload.connected())
                            .addOnSuccessListener {
                                if (connectRequested) onConnected()
                            }
                            .addOnFailureListener { error ->
                                onFailure(error)
                            }
                    }
                    .addOnFailureListener { error ->
                        synchronized(this@GamePresenceTracker) {
                            registrationInFlight = false
                        }
                        if (connectRequested) onFailure(error)
                    }
            }

            override fun onCancelled(error: DatabaseError) {
                if (connectRequested) onFailure(error.toException())
            }
        }
        connectionListener = listener
        connectionReference.addValueEventListener(listener)
    }

    /**
     * Marks an intentional exit while membership still authorizes this player's
     * narrow presence write, then cancels the pending disconnect operation.
     */
    fun markDisconnected(
        onComplete: () -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        val oldListener = synchronized(this) {
            connectRequested = false
            registrationInFlight = false
            val current = connectionListener
            connectionListener = null
            current
        }
        oldListener?.let(connectionReference::removeEventListener)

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
