package com.wordguessing.game

import android.util.Log
import com.google.firebase.database.FirebaseDatabase

/**
 * Public, non-sensitive summary records used only for public-room discovery.
 *
 * This is a dual-write migration step. The existing /games browser remains
 * active until the listing lifecycle and Firebase rules have been migrated
 * and tested. Never put passwords, UIDs, manual words, secret words, or
 * internal game state in this node.
 */
object PublicGameListings {

    private const val TAG = "PublicGameListings"

    fun publishWaitingRoom(
        database: FirebaseDatabase,
        gameCode: String,
        hostName: String,
        category: String,
        wordSelection: String,
        secondsPerTurn: Int,
        totalTurns: Int,
        currentPlayers: Int,
        roomCapacity: Int,
        maxPlayers: Int,
        createdAt: Long
    ) {
        val listing = mapOf<String, Any>(
            "gameCode" to gameCode,
            "hostName" to hostName,
            "category" to category,
            "wordSelection" to wordSelection,
            "secondsPerTurn" to secondsPerTurn,
            "totalTurns" to totalTurns,
            "currentPlayers" to currentPlayers,
            "roomCapacity" to roomCapacity,
            "maxPlayers" to maxPlayers,
            "createdAt" to createdAt,
            "status" to "waiting",
            "isPublic" to true
        )

        database.getReference("publicGameListings")
            .child(gameCode)
            .setValue(listing)
            .addOnFailureListener { error ->
                // Listing writes are intentionally best-effort during the
                // migration; room creation must continue to work with the
                // currently published Firebase rules.
                Log.w(TAG, "Could not publish public room listing.", error)
            }
    }

    fun remove(database: FirebaseDatabase, gameCode: String) {
        database.getReference("publicGameListings")
            .child(gameCode)
            .removeValue()
            .addOnFailureListener { error ->
                Log.w(TAG, "Could not remove public room listing.", error)
            }
    }
}
