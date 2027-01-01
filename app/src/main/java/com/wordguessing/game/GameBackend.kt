package com.wordguessing.game

import com.google.firebase.database.DatabaseReference
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.ValueEventListener
import com.google.firebase.functions.FirebaseFunctions
import com.google.firebase.functions.HttpsCallableResult

/**
 * Thin client for trusted server-side game operations.
 *
 * This helper deliberately does not replace the current room flow yet.
 * Call sites will be migrated in coordinated stages so the app never writes
 * rooms to the protected backend while still expecting to read /games.
 */
/**
 * Validated client-side settings sent to the trusted createGame callable.
 * The server remains authoritative and validates every field again.
 */
data class GameCreateRequest(
    val playerName: String,
    val roomType: String,
    val maxPlayers: Int,
    val roomCapacity: Int,
    val waitingPlayerGuesses: Int,
    val wordSelection: String,
    val manualWord: String,
    val category: String,
    val secondsPerTurn: Int,
    val totalTurns: Int,
    val nextWordMaster: String,
    val password: String
)

/** Validated identity and access details sent to the trusted joinGame callable. */
data class GameJoinRequest(
    val gameCode: String,
    val playerName: String,
    val password: String
)

object GameBackend {

    private val database: FirebaseDatabase by lazy { FirebaseDatabase.getInstance() }

    fun roomViewReference(gameCode: String): DatabaseReference =
        database.getReference("gameRoomViews").child(gameCode)

    fun publicListingsReference(): DatabaseReference =
        database.getReference("publicGameListings")

    /**
     * Observe the server-maintained, member-visible room projection.
     * The returned listener can be removed by the owning Activity in onStop/onDestroy.
     */
    fun observeRoomView(
        gameCode: String,
        onUpdate: (GameRoomView?) -> Unit,
        onCancelled: (DatabaseError) -> Unit
    ): ValueEventListener {
        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                onUpdate(GameRoomView.fromSnapshot(snapshot))
            }

            override fun onCancelled(error: DatabaseError) {
                onCancelled(error)
            }
        }
        roomViewReference(gameCode).addValueEventListener(listener)
        return listener
    }

    fun removeRoomViewListener(gameCode: String, listener: ValueEventListener) {
        roomViewReference(gameCode).removeEventListener(listener)
    }

    private val functions: FirebaseFunctions by lazy {
        FirebaseFunctions.getInstance("us-central1")
    }

    fun createGame(
        data: Map<String, Any?>,
        onSuccess: (Map<String, Any?>) -> Unit,
        onFailure: (Exception) -> Unit
    ) = call("createGame", data, onSuccess, onFailure)

    fun createGame(
        request: GameCreateRequest,
        onSuccess: (Map<String, Any?>) -> Unit,
        onFailure: (Exception) -> Unit
    ) = createGame(
        mapOf(
            "playerName" to request.playerName,
            "roomType" to request.roomType,
            "maxPlayers" to request.maxPlayers,
            "roomCapacity" to request.roomCapacity,
            "waitingPlayerGuesses" to request.waitingPlayerGuesses,
            "wordSelection" to request.wordSelection,
            "manualWord" to request.manualWord,
            "category" to request.category,
            "secondsPerTurn" to request.secondsPerTurn,
            "totalTurns" to request.totalTurns,
            "nextWordMaster" to request.nextWordMaster,
            "password" to request.password
        ),
        onSuccess,
        onFailure
    )

    fun joinGame(
        gameCode: String,
        playerName: String,
        password: String,
        onSuccess: (Map<String, Any?>) -> Unit,
        onFailure: (Exception) -> Unit
    ) = call(
        "joinGame",
        mapOf("gameCode" to gameCode, "playerName" to playerName, "password" to password),
        onSuccess,
        onFailure
    )

    fun joinGame(
        request: GameJoinRequest,
        onSuccess: (Map<String, Any?>) -> Unit,
        onFailure: (Exception) -> Unit
    ) = joinGame(
        request.gameCode,
        request.playerName,
        request.password,
        onSuccess,
        onFailure
    )

    fun chooseNextWordMaster(
        gameCode: String,
        targetUid: String,
        onSuccess: (Map<String, Any?>) -> Unit,
        onFailure: (Exception) -> Unit
    ) = call(
        "chooseNextWordMaster",
        mapOf("gameCode" to gameCode, "targetUid" to targetUid),
        onSuccess,
        onFailure
    )

    fun startNextRound(
        gameCode: String,
        manualWord: String? = null,
        onSuccess: (Map<String, Any?>) -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        val data = mutableMapOf<String, Any?>("gameCode" to gameCode)
        if (manualWord != null) data["manualWord"] = manualWord
        call("startNextRound", data, onSuccess, onFailure)
    }

    fun startGame(
        gameCode: String,
        onSuccess: (Map<String, Any?>) -> Unit,
        onFailure: (Exception) -> Unit
    ) = call("startGame", mapOf("gameCode" to gameCode), onSuccess, onFailure)

    fun submitLetterGuess(
        gameCode: String,
        letter: Char,
        onSuccess: (Map<String, Any?>) -> Unit,
        onFailure: (Exception) -> Unit
    ) = call(
        "submitLetterGuess",
        mapOf("gameCode" to gameCode, "letter" to letter.toString()),
        onSuccess,
        onFailure
    )

    fun submitWholeWordGuess(
        gameCode: String,
        guess: String,
        onSuccess: (Map<String, Any?>) -> Unit,
        onFailure: (Exception) -> Unit
    ) = call(
        "submitWholeWordGuess",
        mapOf("gameCode" to gameCode, "guess" to guess),
        onSuccess,
        onFailure
    )

    fun missedTurn(
        gameCode: String,
        onSuccess: (Map<String, Any?>) -> Unit,
        onFailure: (Exception) -> Unit
    ) = call("missedTurn", mapOf("gameCode" to gameCode), onSuccess, onFailure)

    fun leaveGame(
        gameCode: String,
        onSuccess: (Map<String, Any?>) -> Unit,
        onFailure: (Exception) -> Unit
    ) = call("leaveGame", mapOf("gameCode" to gameCode), onSuccess, onFailure)

    fun moderateRoomPlayer(
        gameCode: String,
        targetUid: String,
        action: String,
        onSuccess: (Map<String, Any?>) -> Unit,
        onFailure: (Exception) -> Unit
    ) = call(
        "moderateRoomPlayer",
        mapOf("gameCode" to gameCode, "targetUid" to targetUid, "action" to action),
        onSuccess,
        onFailure
    )

    fun call(
        functionName: String,
        data: Map<String, Any?>,
        onSuccess: (Map<String, Any?>) -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        functions.getHttpsCallable(functionName)
            .call(data)
            .addOnSuccessListener { result: HttpsCallableResult ->
                val response = result.data as? Map<*, *>
                if (response == null) {
                    onFailure(IllegalStateException("The game server returned an invalid response."))
                    return@addOnSuccessListener
                }

                val values = response.entries.associate { (key, value) ->
                    key.toString() to value
                }
                onSuccess(values)
            }
            .addOnFailureListener { error ->
                onFailure(error)
            }
    }
}
