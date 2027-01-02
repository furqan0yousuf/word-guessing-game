package com.wordguessing.game

import com.google.firebase.auth.FirebaseAuth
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

/** Normalized result returned by the trusted createGame/joinGame callables. */
data class GameBackendRoomResult(
    val gameCode: String,
    val room: Map<String, Any?>,
    val membership: Map<String, Any?>,
    val manualWord: String? = null,
    val warning: Map<String, Any?>? = null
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

    /**
     * Authenticates the navigation identity before attaching a room listener.
     *
     * The expected UID is only a hint carried across the Activity boundary;
     * FirebaseAuth remains authoritative. Database rules still enforce actual
     * membership on every read. A null return means no listener was attached.
     */
    fun observeRoomViewForAuthenticatedUser(
        gameCode: String,
        expectedUid: String,
        onUpdate: (GameRoomView?) -> Unit,
        onFailure: (Exception) -> Unit
    ): ValueEventListener? {
        val authenticatedUid = FirebaseAuth.getInstance().currentUser?.uid
        if (authenticatedUid.isNullOrBlank()) {
            onFailure(IllegalStateException("Please sign in to access this game."))
            return null
        }
        if (expectedUid.isBlank() || expectedUid != authenticatedUid) {
            onFailure(IllegalStateException("The game session does not match the signed-in account."))
            return null
        }
        if (!gameCode.matches(Regex("\\d{6}"))) {
            onFailure(IllegalArgumentException("The game code is invalid."))
            return null
        }
        return observeRoomView(
            gameCode = gameCode,
            onUpdate = onUpdate,
            onCancelled = { error -> onFailure(error.toException()) }
        )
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

    /**
     * Typed create response helper. Rejects incomplete server responses before
     * a screen attempts navigation or attaches a room listener.
     */
    fun createGameResult(
        request: GameCreateRequest,
        onSuccess: (GameBackendRoomResult) -> Unit,
        onFailure: (Exception) -> Unit
    ) = createGame(request, { response ->
        parseRoomResult(response)?.let(onSuccess)
            ?: onFailure(IllegalStateException("The game server returned incomplete room details."))
    }, onFailure)

    /** Typed join response helper with the same response validation as creation. */
    fun joinGameResult(
        request: GameJoinRequest,
        onSuccess: (GameBackendRoomResult) -> Unit,
        onFailure: (Exception) -> Unit
    ) = joinGame(request, { response ->
        parseRoomResult(response)?.let(onSuccess)
            ?: onFailure(IllegalStateException("The game server returned incomplete room details."))
    }, onFailure)

    /**
     * Creates a room and returns a session bound to the currently authenticated
     * Firebase UID. Screens should navigate only after this validation succeeds.
     */
    fun createGameSession(
        request: GameCreateRequest,
        onSuccess: (GameRoomSession) -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        val uid = FirebaseAuth.getInstance().currentUser?.uid
        if (uid.isNullOrBlank()) {
            onFailure(IllegalStateException("Please sign in before creating a game."))
            return
        }
        createGameResult(request, { result ->
            val session = GameRoomSession.fromBackendResult(result, uid)
            if (session == null) {
                onFailure(IllegalStateException("The game server returned an invalid player session."))
            } else {
                onSuccess(session)
            }
        }, onFailure)
    }

    /**
     * Joins a room and returns a session bound to the currently authenticated
     * Firebase UID. A warning is retained in the session for acknowledgement UI.
     */
    fun joinGameSession(
        request: GameJoinRequest,
        onSuccess: (GameRoomSession) -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        val uid = FirebaseAuth.getInstance().currentUser?.uid
        if (uid.isNullOrBlank()) {
            onFailure(IllegalStateException("Please sign in before joining a game."))
            return
        }
        joinGameResult(request, { result ->
            val session = GameRoomSession.fromBackendResult(result, uid)
            if (session == null) {
                onFailure(IllegalStateException("The game server returned an invalid player session."))
            } else {
                onSuccess(session)
            }
        }, onFailure)
    }

    /**
     * Restores a previously joined room using only its code. The callable
     * verifies the authenticated UID against both server membership and roster.
     */
    fun restoreGameSession(
        gameCode: String,
        onSuccess: (GameRoomSession) -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        val uid = FirebaseAuth.getInstance().currentUser?.uid
        if (uid.isNullOrBlank()) {
            onFailure(IllegalStateException("Please sign in to restore this game."))
            return
        }
        if (!gameCode.matches(Regex("\\d{6}"))) {
            onFailure(IllegalArgumentException("The game code is invalid."))
            return
        }
        call("getGameSession", mapOf("gameCode" to gameCode), { response ->
            val result = parseRoomResult(response)
            if (result == null) {
                onFailure(IllegalStateException("The game server returned incomplete session details."))
                return@call
            }
            val session = GameRoomSession.fromBackendResult(result, uid)
            if (session == null) {
                onFailure(IllegalStateException("Your game membership could not be verified."))
            } else {
                onSuccess(session)
            }
        }, onFailure)
    }

    /**
     * Restores a session from the minimal, untrusted navigation handoff.
     * The UID in the extras is checked against FirebaseAuth before the server
     * is asked to revalidate membership and return a fresh room snapshot.
     */
    fun restoreGameSessionFromHandoff(
        extras: Map<String, Any?>,
        onSuccess: (GameRoomSession) -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        val authenticatedUid = FirebaseAuth.getInstance().currentUser?.uid
        if (authenticatedUid.isNullOrBlank()) {
            onFailure(IllegalStateException("Please sign in to restore this game."))
            return
        }
        val identity = GameRoomSessionHandoff.fromExtras(extras, authenticatedUid)
        if (identity == null) {
            onFailure(IllegalArgumentException("The saved game session is invalid for this account."))
            return
        }
        restoreGameSession(identity.gameCode, onSuccess, onFailure)
    }

    private fun parseRoomResult(response: Map<String, Any?>): GameBackendRoomResult? {
        val gameCode = response["gameCode"] as? String ?: return null
        if (!gameCode.matches(Regex("\\d{6}"))) return null
        val room = response["room"] as? Map<*, *> ?: return null
        val membership = response["membership"] as? Map<*, *> ?: return null
        val normalizedRoom = room.entries.associate { it.key.toString() to it.value }
        val normalizedMembership = membership.entries.associate { it.key.toString() to it.value }
        val warning = (response["warning"] as? Map<*, *>)?.entries
            ?.associate { it.key.toString() to it.value }
        return GameBackendRoomResult(
            gameCode = gameCode,
            room = normalizedRoom,
            membership = normalizedMembership,
            manualWord = response["manualWord"] as? String,
            warning = warning
        )
    }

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
