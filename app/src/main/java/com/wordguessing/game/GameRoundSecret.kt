package com.wordguessing.game

import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.DatabaseReference
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ValueEventListener

/** A secret answer delivered only to its currently authorized Word Master. */
data class GameRoundSecret(
    val word: String,
    val category: String,
    val roundNumber: Int,
    val authorizedWordMasterUid: String
) {
    companion object {
        fun fromMap(
            values: Map<String, Any?>,
            expectedUid: String,
            expectedRound: Int
        ): GameRoundSecret? {
            if (expectedUid.isBlank() || expectedRound < 1) return null
            val word = (values["word"] as? String)?.trim()?.uppercase().orEmpty()
            val category = values["category"] as? String ?: return null
            val round = (values["roundNumber"] as? Number)?.toInt() ?: return null
            val authorizedUid = values["authorizedWordMasterUid"] as? String ?: return null
            if (word.isBlank() || round != expectedRound || authorizedUid != expectedUid) return null
            return GameRoundSecret(word, category, round, authorizedUid)
        }

        internal fun secretId(room: GameRoomView, uid: String): String? {
            if (uid.isBlank() || room.wordMasterUid != uid || room.roundNumber < 1) return null
            // The first round uses the original Word Master's UID as its key.
            // Every subsequent round uses its numeric round number.
            return if (room.roundNumber == 1) uid else room.roundNumber.toString()
        }
    }
}

/**
 * Attaches a listener only when the signed-in account is the current Word Master.
 * Firebase database rules independently enforce the same authorization.
 */
object GameRoundSecretSource {
    fun observeForCurrentWordMaster(
        room: GameRoomView,
        expectedUid: String,
        onUpdate: (GameRoundSecret?) -> Unit,
        onFailure: (Exception) -> Unit
    ): ValueEventListener? {
        val authenticatedUid = FirebaseAuth.getInstance().currentUser?.uid
        if (authenticatedUid.isNullOrBlank() || authenticatedUid != expectedUid) {
            onFailure(IllegalStateException("The signed-in account does not match this game session."))
            return null
        }
        val id = GameRoundSecret.secretId(room, expectedUid)
        if (id == null) {
            onUpdate(null)
            return null
        }

        val reference: DatabaseReference = FirebaseDatabase.getInstance()
            .getReference("gameSecrets")
            .child(room.gameCode)
            .child(id)
        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val values = snapshot.value as? Map<*, *>
                if (values == null) {
                    onUpdate(null)
                    return
                }
                val normalized = values.entries.mapNotNull { (key, value) ->
                    (key as? String)?.let { it to value }
                }.toMap()
                onUpdate(GameRoundSecret.fromMap(normalized, expectedUid, room.roundNumber))
            }

            override fun onCancelled(error: DatabaseError) {
                onFailure(error.toException())
            }
        }
        reference.addValueEventListener(listener)
        return listener
    }

    fun removeListener(room: GameRoomView, listener: ValueEventListener, expectedUid: String) {
        val id = GameRoundSecret.secretId(room, expectedUid) ?: return
        FirebaseDatabase.getInstance().getReference("gameSecrets")
            .child(room.gameCode).child(id).removeEventListener(listener)
    }
}
