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
        hostUid: String,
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
            "hostUid" to hostUid,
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


    /**
     * Rebuild a listing from the authoritative room snapshot. Only the
     * current host should call this method. Non-waiting, private, full, or
     * deleted rooms must not remain discoverable.
     */
    fun syncWaitingRoom(
        database: FirebaseDatabase,
        gameCode: String,
        snapshot: com.google.firebase.database.DataSnapshot
    ) {
        if (!snapshot.exists()) {
            remove(database, gameCode)
            return
        }

        val status = snapshot.child("status")
            .getValue(String::class.java) ?: "waiting"
        val isPublic =
            snapshot.child("isPublic").getValue(Boolean::class.java)
                ?: (snapshot.child("roomType").getValue(String::class.java)
                    ?.equals("public", ignoreCase = true) == true)

        if (status != "waiting" || !isPublic) {
            remove(database, gameCode)
            return
        }

        val hostUid = snapshot.child("hostUid")
            .getValue(String::class.java).orEmpty()
        val currentUid = com.google.firebase.auth.FirebaseAuth
            .getInstance().currentUser?.uid.orEmpty()
        val hostIsCurrentUser = if (hostUid.isNotBlank()) {
            hostUid == currentUid
        } else {
            snapshot.child("players").child(currentUid)
                .child("isHost").getValue(Boolean::class.java) == true
        }
        if (!hostIsCurrentUser) return

        val players = snapshot.child("players").children.count()
        val capacity = snapshot.child("roomCapacity")
            .getValue(Int::class.java)
            ?: snapshot.child("maxPlayers").getValue(Int::class.java) ?: 2

        if (players >= capacity) {
            remove(database, gameCode)
            return
        }

        val listingHostUid = hostUid.ifBlank { currentUid }
        if (listingHostUid.isBlank()) return

        publishWaitingRoom(
            database = database,
            gameCode = gameCode,
            hostUid = listingHostUid,
            hostName = snapshot.child("hostName")
                .getValue(String::class.java).orEmpty(),
            category = snapshot.child("category")
                .getValue(String::class.java).orEmpty(),
            wordSelection = snapshot.child("wordSelection")
                .getValue(String::class.java).orEmpty(),
            secondsPerTurn = snapshot.child("secondsPerTurn")
                .getValue(Int::class.java) ?: 20,
            totalTurns = snapshot.child("totalTurns")
                .getValue(Int::class.java) ?: 0,
            currentPlayers = players,
            roomCapacity = capacity,
            maxPlayers = snapshot.child("maxPlayers")
                .getValue(Int::class.java) ?: 2,
            createdAt = snapshot.child("createdAt")
                .getValue(Long::class.java) ?: System.currentTimeMillis()
        )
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
