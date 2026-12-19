package com.example.inchat.data.repository

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import android.util.Log
import com.example.inchat.data.model.User
import com.example.inchat.ui.profile.ProfilePhotoCache
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseReference
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.MutableData
import com.google.firebase.database.ServerValue
import com.google.firebase.database.Transaction
import com.google.firebase.database.ValueEventListener
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.tasks.await
import java.io.ByteArrayOutputStream
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.max

class UsernameAlreadyTakenException :
    IllegalStateException(
        "That username is already taken"
    )

class UsernameChangeCooldownException(
    val remainingMs: Long,
    message: String
) : IllegalStateException(message)

data class UsernameChangeRateLimitStatus(
    val canChange: Boolean,
    val remainingChangesInWindow: Int,
    val nextChangeAtMs: Long?,
    val remainingMs: Long
)

class UserRepository {

    companion object {

        private const val PROFILE_PHOTO_MAX_BYTES =
            200 * 1024

        private const val PROFILE_PHOTO_PREFIX =
            "data:image/jpeg;base64,"

        private const val PROFILE_PHOTO_MAX_DIMENSION =
            512

        private const val PROFILE_PHOTO_INITIAL_QUALITY =
            80

        private const val PROFILE_PHOTO_MIN_QUALITY =
            45

        /*
         * Short-lived in-memory profile cache used by Home, Chat and
         * search. Firebase disk persistence remains the offline source
         * of truth; this cache prevents repeated identical reads while
         * several Compose screens are alive.
         */
        private const val USER_CACHE_TTL_MS =
            5 * 60_000L

        const val USERNAME_CHANGE_COOLDOWN_MS =
            7L * 24L * 60L * 60L * 1000L

        const val USERNAME_CHANGE_MAX_PER_WINDOW = 2

        private val userCache =
            ConcurrentHashMap<String, CachedUser>()

        // Home preloading and visible rows can request the same profile at
        // nearly the same time. Share one in-flight Firebase read per UID.
        private val inFlightUserLookups =
            ConcurrentHashMap<String, CompletableDeferred<User?>>()
    }

    private val database =
        FirebaseDatabase.getInstance()

    private val auth =
        FirebaseAuth.getInstance()

    private data class CachedUser(
        val user: User,
        val cachedAt: Long
    )


    private fun usernameKey(
        username: String
    ): String {

        return username
            .trim()
            .lowercase(
                Locale.ROOT
            )
    }

    /*
     * =========================================================
     * USERNAME AVAILABILITY
     * =========================================================
     */

    suspend fun isUsernameAvailable(
        username: String
    ): Boolean {

        val key =
            usernameKey(
                username
            )

        if (
            key.isBlank()
        ) {

            return false
        }

        val snapshot =
            database
                .getReference(
                    "usernames"
                )
                .child(
                    key
                )
                .get()
                .await()

        return !snapshot.exists()
    }

    /*
     * =========================================================
     * CLAIM USERNAME
     * =========================================================
     */

    suspend fun claimUsername(
        username: String,
        uid: String
    ): Result<Unit> {
        val key = usernameKey(username)
        if (!key.matches(Regex("[a-z0-9_.]{3,20}"))) {
            return Result.failure(IllegalArgumentException("Username is invalid."))
        }
        if (uid.isBlank()) {
            return Result.failure(IllegalArgumentException("UID cannot be blank"))
        }

        val firebaseUser = auth.currentUser
        if (firebaseUser == null || firebaseUser.uid != uid) {
            return Result.failure(
                IllegalStateException("Authenticated user does not match username owner.")
            )
        }

        return try {
            val ownerClaimRef = database.getReference("usernameClaims").child(uid)
            val existingOwnerClaim = ownerClaimRef.get().await()
                .getValue(String::class.java)

            if (existingOwnerClaim != null && existingOwnerClaim != key) {
                return Result.failure(
                    IllegalStateException("This account already has a different username reservation.")
                )
            }

            val usernameRef = database.getReference("usernames").child(key)
            val currentUsernameOwner = usernameRef.get().await()
                .getValue(String::class.java)
            if (currentUsernameOwner != null && currentUsernameOwner != uid) {
                return Result.failure(UsernameAlreadyTakenException())
            }

            val ownerClaimCommitted = runStringClaimTransaction(ownerClaimRef, key)
            if (!ownerClaimCommitted) {
                return Result.failure(
                    IllegalStateException("This account already has a different username reservation.")
                )
            }

            val usernameCommitted = try {
                runStringClaimTransaction(usernameRef, uid)
            } catch (error: Exception) {
                if (existingOwnerClaim == null) {
                    runCatching { releaseUncommittedUsernameClaim(uid, key) }
                }
                throw error
            }

            if (!usernameCommitted) {
                if (existingOwnerClaim == null) {
                    runCatching { releaseUncommittedUsernameClaim(uid, key) }
                }
                return Result.failure(UsernameAlreadyTakenException())
            }

            Result.success(Unit)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Result.failure(error)
        }
    }

    suspend fun releaseUsername(
        username: String,
        uid: String
    ): Result<Unit> {
        val key = usernameKey(username)
        if (key.isBlank() || uid.isBlank()) return Result.success(Unit)

        val firebaseUser = auth.currentUser
        if (firebaseUser == null || firebaseUser.uid != uid) {
            return Result.failure(
                IllegalStateException("Authenticated user does not match username owner.")
            )
        }

        return try {
            val usernameRef = database.getReference("usernames").child(key)
            if (usernameRef.get().await().getValue(String::class.java) == uid) {
                usernameRef.removeValue().await()
            }

            val publicUsernameRef = database.getReference("publicUsernames").child(key)
            if (publicUsernameRef.get().await().getValue(String::class.java) == uid) {
                publicUsernameRef.removeValue().await()
            }

            val userRef = database.getReference("users").child(uid)
            val userSnapshot = userRef.get().await()
            val profileUsername = userSnapshot.child("username")
                .getValue(String::class.java)
                .orEmpty()
            if (userSnapshot.exists() &&
                (profileUsername.isBlank() || usernameKey(profileUsername) == key)
            ) {
                userRef.removeValue().await()
            }

            if (!userRef.get().await().exists()) {
                val ownerClaimRef = database.getReference("usernameClaims").child(uid)
                if (ownerClaimRef.get().await().getValue(String::class.java) == key) {
                    ownerClaimRef.removeValue().await()
                }
            }

            userCache.remove(uid)
            Result.success(Unit)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Result.failure(error)
        }
    }

    /**
     * Runs a server-serialized string reservation. Repeating the same value is
     * idempotent; an existing different value is never overwritten.
     */
    private suspend fun runStringClaimTransaction(
        reference: DatabaseReference,
        value: String
    ): Boolean = suspendCancellableCoroutine { continuation ->
        reference.runTransaction(
            object : Transaction.Handler {
                override fun doTransaction(currentData: MutableData): Transaction.Result {
                    val existing = currentData.getValue(String::class.java)
                    return when {
                        existing == null -> {
                            currentData.value = value
                            Transaction.success(currentData)
                        }
                        existing == value -> Transaction.success(currentData)
                        else -> Transaction.abort()
                    }
                }

                override fun onComplete(
                    error: DatabaseError?,
                    committed: Boolean,
                    currentData: DataSnapshot?
                ) {
                    if (error != null) {
                        continuation.resumeWithException(error.toException())
                    } else {
                        continuation.resume(committed)
                    }
                }
            }
        )
    }

    /**
     * Removes a newly-created owner marker only when registration did not
     * create a profile and the username key is not owned by this account.
     */
    private suspend fun releaseUncommittedUsernameClaim(
        uid: String,
        key: String
    ) {
        val userSnapshot = database.getReference("users").child(uid).get().await()
        val currentOwner = database.getReference("usernames").child(key).get().await()
            .getValue(String::class.java)
        if (!userSnapshot.exists() && currentOwner != uid) {
            val ownerClaimRef = database.getReference("usernameClaims").child(uid)
            if (ownerClaimRef.get().await().getValue(String::class.java) == key) {
                ownerClaimRef.removeValue().await()
            }
        }
    }

    /**
     * Backfills existing accounts' private owner marker only when the private
     * reservation index already proves that the username belongs to the UID.
     */
    private suspend fun ensureUsernameClaimOwnership(
        uid: String,
        key: String
    ) {
        val ownerClaimRef = database.getReference("usernameClaims").child(uid)
        val existingClaim = ownerClaimRef.get().await().getValue(String::class.java)
        if (existingClaim != null) {
            check(existingClaim == key) {
                "This account already has a different username reservation."
            }
            return
        }

        val existingOwner = database.getReference("usernames").child(key).get().await()
            .getValue(String::class.java)
        check(existingOwner == uid) {
            "The account does not own the username reservation."
        }

        check(runStringClaimTransaction(ownerClaimRef, key)) {
            "Could not migrate the account's username reservation."
        }
    }

    /*
     * =========================================================
     * READ RECEIPT VISIBILITY
     * =========================================================
     */

    fun observeReadReceiptsVisible(
        uid: String
    ): Flow<Boolean> =
        callbackFlow {

            if (
                uid.isBlank()
            ) {

                trySend(true)

                close()

                return@callbackFlow
            }

            val readReceiptRef =
                database
                    .getReference(
                        "users"
                    )
                    .child(
                        uid
                    )
                    .child(
                        "readReceiptsVisible"
                    )


            val listener =
                object :
                    ValueEventListener {

                    override fun onDataChange(
                        snapshot:
                        DataSnapshot
                    ) {

                        trySend(
                            snapshot.getValue(
                                Boolean::class.java
                            ) ?: true
                        )
                    }

                    override fun onCancelled(
                        error:
                        DatabaseError
                    ) {
                        Log.e(
                            "UserRepository",
                            "Preference listener cancelled for $uid: ${error.message}"
                        )
                        trySend(true)
                        close()
                    }
                }

            readReceiptRef
                .addValueEventListener(
                    listener
                )

            awaitClose {

                readReceiptRef
                    .removeEventListener(
                        listener
                    )
            }
        }

    suspend fun getReadReceiptsVisible(
        uid: String
    ): Boolean {

        if (
            uid.isBlank()
        ) {

            return true
        }

        return try {

            database
                .getReference(
                    "users"
                )
                .child(
                    uid
                )
                .child(
                    "readReceiptsVisible"
                )
                .get()
                .await()
                .getValue(
                    Boolean::class.java
                ) ?: true

        } catch (
            e: Exception
        ) {

            true
        }
    }

    suspend fun updateReadReceiptsVisible(
        uid: String,
        visible: Boolean
    ): Result<Unit> {

        if (
            uid.isBlank()
        ) {

            return Result.failure(
                IllegalArgumentException(
                    "UID cannot be blank"
                )
            )
        }

        val firebaseUser =
            auth.currentUser

        if (
            firebaseUser == null ||
            firebaseUser.uid != uid
        ) {

            return Result.failure(
                IllegalStateException(
                    "Authenticated user does not match preference owner."
                )
            )
        }

        return try {

            database
                .getReference(
                    "users"
                )
                .child(
                    uid
                )
                .child(
                    "readReceiptsVisible"
                )
                .setValue(
                    visible
                )
                .await()

            Result.success(
                Unit
            )

        } catch (
            e: Exception
        ) {

            Result.failure(
                e
            )
        }
    }

    /*
     * =========================================================
     * TYPING INDICATOR VISIBILITY
     * =========================================================
     */

    fun observeTypingIndicatorVisible(
        uid: String
    ): Flow<Boolean> =
        callbackFlow {

            if (
                uid.isBlank()
            ) {

                trySend(true)

                close()

                return@callbackFlow
            }

            val typingVisibilityRef =
                database
                    .getReference(
                        "users"
                    )
                    .child(
                        uid
                    )
                    .child(
                        "typingIndicatorVisible"
                    )


            val listener =
                object :
                    ValueEventListener {

                    override fun onDataChange(
                        snapshot:
                        DataSnapshot
                    ) {

                        trySend(
                            snapshot.getValue(
                                Boolean::class.java
                            ) ?: true
                        )
                    }

                    override fun onCancelled(
                        error:
                        DatabaseError
                    ) {
                        Log.e(
                            "UserRepository",
                            "Preference listener cancelled for $uid: ${error.message}"
                        )
                        trySend(true)
                        close()
                    }
                }

            typingVisibilityRef
                .addValueEventListener(
                    listener
                )

            awaitClose {

                typingVisibilityRef
                    .removeEventListener(
                        listener
                    )
            }
        }

    suspend fun getTypingIndicatorVisible(
        uid: String
    ): Boolean {

        if (
            uid.isBlank()
        ) {

            return true
        }

        return try {

            database
                .getReference(
                    "users"
                )
                .child(
                    uid
                )
                .child(
                    "typingIndicatorVisible"
                )
                .get()
                .await()
                .getValue(
                    Boolean::class.java
                ) ?: true

        } catch (
            e: Exception
        ) {

            true
        }
    }

    suspend fun updateTypingIndicatorVisible(
        uid: String,
        visible: Boolean
    ): Result<Unit> {

        if (
            uid.isBlank()
        ) {

            return Result.failure(
                IllegalArgumentException(
                    "UID cannot be blank"
                )
            )
        }

        val firebaseUser =
            auth.currentUser

        if (
            firebaseUser == null ||
            firebaseUser.uid != uid
        ) {

            return Result.failure(
                IllegalStateException(
                    "Authenticated user does not match preference owner."
                )
            )
        }

        return try {

            database
                .getReference(
                    "users"
                )
                .child(
                    uid
                )
                .child(
                    "typingIndicatorVisible"
                )
                .setValue(
                    visible
                )
                .await()

            Result.success(
                Unit
            )

        } catch (
            e: Exception
        ) {

            Result.failure(
                e
            )
        }
    }

    /*
     * =========================================================
     * USERNAME DISCOVERY VISIBILITY
     * =========================================================
     */

    fun observeDiscoverableByUsername(
        uid: String
    ): Flow<Boolean> =
        callbackFlow {

            if (
                uid.isBlank()
            ) {

                trySend(true)
                close()
                return@callbackFlow
            }

            val discoverableRef =
                database
                    .getReference(
                        "users"
                    )
                    .child(
                        uid
                    )
                    .child(
                        "discoverableByUsername"
                    )


            val listener =
                object :
                    ValueEventListener {

                    override fun onDataChange(
                        snapshot:
                        DataSnapshot
                    ) {

                        trySend(
                            snapshot.getValue(
                                Boolean::class.java
                            ) ?: true
                        )
                    }

                    override fun onCancelled(
                        error:
                        DatabaseError
                    ) {
                        Log.e(
                            "UserRepository",
                            "Preference listener cancelled for $uid: ${error.message}"
                        )
                        trySend(true)
                        close()
                    }
                }

            discoverableRef
                .addValueEventListener(
                    listener
                )

            awaitClose {

                discoverableRef
                    .removeEventListener(
                        listener
                    )
            }
        }

    suspend fun getDiscoverableByUsername(
        uid: String
    ): Boolean {

        if (
            uid.isBlank()
        ) {

            return true
        }

        return try {

            database
                .getReference(
                    "users"
                )
                .child(
                    uid
                )
                .child(
                    "discoverableByUsername"
                )
                .get()
                .await()
                .getValue(
                    Boolean::class.java
                ) ?: true

        } catch (
            _: Exception
        ) {

            true
        }
    }

    suspend fun updateDiscoverableByUsername(
        uid: String,
        discoverable: Boolean
    ): Result<Unit> {

        if (
            uid.isBlank()
        ) {

            return Result.failure(
                IllegalArgumentException(
                    "UID cannot be blank"
                )
            )
        }

        val firebaseUser =
            auth.currentUser

        if (
            firebaseUser == null ||
            firebaseUser.uid != uid
        ) {

            return Result.failure(
                IllegalStateException(
                    "Authenticated user does not match preference owner."
                )
            )
        }

        return try {

            val userSnapshot =
                database
                    .getReference(
                        "users"
                    )
                    .child(
                        uid
                    )
                    .get()
                    .await()

            val username =
                userSnapshot
                    .child(
                        "username"
                    )
                    .getValue(
                        String::class.java
                    )
                    ?.trim()
                    .orEmpty()

            if (
                username.isBlank()
            ) {
                return Result.failure(
                    IllegalStateException(
                        "User profile is missing a username."
                    )
                )
            }

            database.reference
                .updateChildren(
                    mapOf(
                        "users/$uid/discoverableByUsername" to
                                discoverable
                    )
                )
                .await()

            setPublicUsernameIndex(
                username =
                    username,

                uid =
                    uid,

                discoverable =
                    discoverable
            )

            Result.success(
                Unit
            )

        } catch (
            e: Exception
        ) {

            Result.failure(
                e
            )
        }
    }

    /*
     * =========================================================
     * SAVE USER
     * =========================================================
     */

    suspend fun saveUser(
        uid: String,
        username: String,
        displayName: String = username,
        bio: String = ""
    ): Result<Unit> {

        if (
            uid.isBlank()
        ) {

            return Result.failure(
                IllegalArgumentException(
                    "UID cannot be blank"
                )
            )
        }

        val cleanUsername =
            username.trim()

        val cleanDisplayName =
            displayName.trim()

        val cleanBio =
            bio.trim()

        if (
            cleanUsername.isBlank()
        ) {

            return Result.failure(
                IllegalArgumentException(
                    "Username cannot be blank"
                )
            )
        }

        if (
            cleanDisplayName.length > 30
        ) {

            return Result.failure(
                IllegalArgumentException(
                    "Display name must be 30 characters or less"
                )
            )
        }

        if (
            cleanBio.length > 160
        ) {

            return Result.failure(
                IllegalArgumentException(
                    "Bio must be 160 characters or less"
                )
            )
        }

        return try {

            val data =
                mapOf<String, Any>(

                    "uid" to
                            uid,

                    "username" to
                            cleanUsername,

                    "displayName" to
                            cleanDisplayName
                                .ifBlank {
                                    cleanUsername
                                },

                    "bio" to
                            cleanBio
                )

            database
                .getReference(
                    "users"
                )
                .child(
                    uid
                )
                .updateChildren(
                    data
                )
                .await()

            setPublicUsernameIndex(
                username =
                    cleanUsername,

                uid =
                    uid,

                discoverable =
                    true
            )

            Result.success(
                Unit
            )

        } catch (
            e: Exception
        ) {

            Result.failure(
                e
            )
        }
    }

    /*
     * =========================================================
     * UPDATE PROFILE
     * =========================================================
     */

    suspend fun updateProfile(
        uid: String,
        displayName: String,
        bio: String
    ): Result<Unit> {

        if (
            uid.isBlank()
        ) {

            return Result.failure(
                IllegalArgumentException(
                    "UID cannot be blank"
                )
            )
        }

        val cleanDisplayName =
            displayName.trim()

        val cleanBio =
            bio.trim()

        if (
            cleanDisplayName.length > 30
        ) {

            return Result.failure(
                IllegalArgumentException(
                    "Display name must be 30 characters or less"
                )
            )
        }

        if (
            cleanBio.length > 160
        ) {

            return Result.failure(
                IllegalArgumentException(
                    "Bio must be 160 characters or less"
                )
            )
        }

        return try {

            val profileData =
                mapOf<String, Any>(

                    "displayName" to
                            cleanDisplayName,

                    "bio" to
                            cleanBio
                )

            database
                .getReference(
                    "users"
                )
                .child(
                    uid
                )
                .updateChildren(
                    profileData
                )
                .await()

            userCache[uid]?.let { cached ->
                userCache[uid] = cached.copy(
                    user = cached.user.copy(
                        displayName = cleanDisplayName,
                        bio = cleanBio
                    ),
                    cachedAt = System.currentTimeMillis()
                )
            }

            Result.success(
                Unit
            )

        } catch (
            e: Exception
        ) {

            Result.failure(
                e
            )
        }
    }

    /*
     * =========================================================
     * USERNAME CHANGE + RATE LIMIT
     * =========================================================
     */

    private suspend fun estimatedServerTimeMillis(): Long {
        val offset = runCatching {
            database.getReference(".info/serverTimeOffset")
                .get()
                .await()
                .getValue(Long::class.java)
                ?: 0L
        }.getOrDefault(0L)
        return System.currentTimeMillis() + offset
    }

    suspend fun getUsernameChangeRateLimitStatus(
        uid: String
    ): UsernameChangeRateLimitStatus {
        if (uid.isBlank()) {
            return UsernameChangeRateLimitStatus(
                canChange = false,
                remainingChangesInWindow = 0,
                nextChangeAtMs = null,
                remainingMs = 0L
            )
        }

        return try {
            val snapshot = database
                .getReference("usernameChangeLimits")
                .child(uid)
                .get()
                .await()

            val windowStartAt = snapshot.child("windowStartAt")
                .getValue(Long::class.java)
            val changesInWindow = snapshot.child("changesInWindow")
                .getValue(Long::class.java)
                ?.toInt()
                ?: 0

            if (windowStartAt == null || windowStartAt <= 0L) {
                return UsernameChangeRateLimitStatus(
                    canChange = true,
                    remainingChangesInWindow = USERNAME_CHANGE_MAX_PER_WINDOW,
                    nextChangeAtMs = null,
                    remainingMs = 0L
                )
            }

            val serverNow = estimatedServerTimeMillis()
            val windowEndAt = windowStartAt + USERNAME_CHANGE_COOLDOWN_MS
            val remaining = (windowEndAt - serverNow).coerceAtLeast(0L)
            if (remaining == 0L) {
                return UsernameChangeRateLimitStatus(
                    canChange = true,
                    remainingChangesInWindow = USERNAME_CHANGE_MAX_PER_WINDOW,
                    nextChangeAtMs = null,
                    remainingMs = 0L
                )
            }

            val remainingChanges = (USERNAME_CHANGE_MAX_PER_WINDOW - changesInWindow).coerceAtLeast(0)
            UsernameChangeRateLimitStatus(
                canChange = remainingChanges > 0,
                remainingChangesInWindow = remainingChanges,
                nextChangeAtMs = windowEndAt,
                remainingMs = remaining
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Log.w("UserRepository", "Could not read username change rate limit", error)
            UsernameChangeRateLimitStatus(
                canChange = true,
                remainingChangesInWindow = USERNAME_CHANGE_MAX_PER_WINDOW,
                nextChangeAtMs = null,
                remainingMs = 0L
            )
        }
    }

    suspend fun updateUsernameAndProfile(
        uid: String,
        newUsername: String,
        displayName: String,
        bio: String
    ): Result<String> {
        if (uid.isBlank()) {
            return Result.failure(IllegalArgumentException("UID cannot be blank"))
        }

        val firebaseUser = auth.currentUser
        if (firebaseUser == null || firebaseUser.uid != uid) {
            return Result.failure(
                IllegalStateException("Authenticated user does not match profile owner.")
            )
        }

        val newKey = usernameKey(newUsername)
        if (!newKey.matches(Regex("^[a-z0-9_.]{3,20}$"))) {
            return Result.failure(
                IllegalArgumentException(
                    "Username must be 3–20 characters using letters, numbers, _ or ."
                )
            )
        }

        val cleanDisplayName = displayName.trim()
        val cleanBio = bio.trim()
        if (cleanDisplayName.length > 30) {
            return Result.failure(
                IllegalArgumentException("Display name must be 30 characters or less")
            )
        }
        if (cleanBio.length > 160) {
            return Result.failure(
                IllegalArgumentException("Bio must be 160 characters or less")
            )
        }

        return try {
            val userSnapshot = database.getReference("users").child(uid).get().await()
            val currentUsername = userSnapshot.child("username")
                .getValue(String::class.java)
                .orEmpty()
            val oldKey = usernameKey(currentUsername)
            val discoverable = userSnapshot.child("discoverableByUsername")
                .getValue(Boolean::class.java) ?: true

            if (newKey == oldKey) {
                updateProfile(
                    uid = uid,
                    displayName = cleanDisplayName,
                    bio = cleanBio
                ).getOrThrow()
                return Result.success(newKey)
            }

            val limitSnapshot = database
                .getReference("usernameChangeLimits")
                .child(uid)
                .get()
                .await()
            val existingWindowStart = limitSnapshot.child("windowStartAt")
                .getValue(Long::class.java)
            val existingChangesInWindow = limitSnapshot.child("changesInWindow")
                .getValue(Long::class.java)
                ?.toInt()
                ?: 0
            val serverNow = estimatedServerTimeMillis()
            val isNewWindow = existingWindowStart == null ||
                existingWindowStart <= 0L ||
                (serverNow - existingWindowStart) >= USERNAME_CHANGE_COOLDOWN_MS

            if (!isNewWindow && existingChangesInWindow >= USERNAME_CHANGE_MAX_PER_WINDOW) {
                val remainingMs = ((existingWindowStart!! + USERNAME_CHANGE_COOLDOWN_MS) - serverNow)
                    .coerceAtLeast(0L)
                return Result.failure(
                    UsernameChangeCooldownException(
                        remainingMs = remainingMs,
                        message = "You can change your username again in ${formatCooldownDuration(remainingMs)}."
                    )
                )
            }

            val existingNewOwner = database.getReference("usernames")
                .child(newKey)
                .get()
                .await()
                .getValue(String::class.java)
            if (existingNewOwner != null && existingNewOwner != uid) {
                return Result.failure(UsernameAlreadyTakenException())
            }

            val ownerClaimRef = database.getReference("usernameClaims").child(uid)
            val previousClaim = ownerClaimRef.get().await().getValue(String::class.java)
            if (previousClaim == null && oldKey.isNotBlank()) {
                ensureUsernameClaimOwnership(uid = uid, key = oldKey)
            }

            ownerClaimRef.setValue(newKey).await()

            val usernameRef = database.getReference("usernames").child(newKey)
            val usernameCommitted = try {
                runStringClaimTransaction(usernameRef, uid)
            } catch (error: Exception) {
                if (oldKey.isNotBlank()) {
                    runCatching { ownerClaimRef.setValue(oldKey).await() }
                } else if (previousClaim != null) {
                    runCatching { ownerClaimRef.setValue(previousClaim).await() }
                }
                throw error
            }

            if (!usernameCommitted) {
                if (oldKey.isNotBlank()) {
                    runCatching { ownerClaimRef.setValue(oldKey).await() }
                } else if (previousClaim != null) {
                    runCatching { ownerClaimRef.setValue(previousClaim).await() }
                }
                return Result.failure(UsernameAlreadyTakenException())
            }

            val updates = mutableMapOf<String, Any?>(
                "users/$uid/username" to newKey,
                "users/$uid/displayName" to cleanDisplayName,
                "users/$uid/bio" to cleanBio,
                "usernameChangeLimits/$uid/windowStartAt" to
                    if (isNewWindow) ServerValue.TIMESTAMP else existingWindowStart,
                "usernameChangeLimits/$uid/changesInWindow" to
                    if (isNewWindow) 1 else (existingChangesInWindow + 1)
            )

            if (oldKey.isNotBlank() && oldKey != newKey) {
                val oldOwner = database.getReference("usernames")
                    .child(oldKey)
                    .get()
                    .await()
                    .getValue(String::class.java)
                if (oldOwner == uid) {
                    updates["usernames/$oldKey"] = null
                }

                val oldPublicOwner = database.getReference("publicUsernames")
                    .child(oldKey)
                    .get()
                    .await()
                    .getValue(String::class.java)
                if (oldPublicOwner == uid) {
                    updates["publicUsernames/$oldKey"] = null
                }
            }

            if (discoverable) {
                updates["publicUsernames/$newKey"] = uid
            }

            try {
                database.reference.updateChildren(updates).await()
            } catch (error: Exception) {
                runCatching {
                    if (usernameRef.get().await().getValue(String::class.java) == uid) {
                        usernameRef.removeValue().await()
                    }
                }
                if (oldKey.isNotBlank()) {
                    runCatching { ownerClaimRef.setValue(oldKey).await() }
                }
                throw error
            }

            userCache[uid]?.let { cached ->
                userCache[uid] = cached.copy(
                    user = cached.user.copy(
                        username = newKey,
                        displayName = cleanDisplayName,
                        bio = cleanBio
                    ),
                    cachedAt = System.currentTimeMillis()
                )
            } ?: userCache.remove(uid)

            Result.success(newKey)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            val message = error.message.orEmpty()
            if (message.contains("Permission denied", ignoreCase = true)) {
                val refreshedStatus = runCatching { getUsernameChangeRateLimitStatus(uid) }.getOrNull()
                if (refreshedStatus != null && !refreshedStatus.canChange) {
                    return Result.failure(
                        UsernameChangeCooldownException(
                            remainingMs = refreshedStatus.remainingMs,
                            message = "You can change your username again in ${formatCooldownDuration(refreshedStatus.remainingMs)}."
                        )
                    )
                }
            }
            Result.failure(error)
        }
    }

    private fun formatCooldownDuration(remainingMs: Long): String {
        val totalMinutes = ((remainingMs + 59_999L) / 60_000L).coerceAtLeast(1L)
        val days = totalMinutes / (24L * 60L)
        val hours = (totalMinutes % (24L * 60L)) / 60L
        val minutes = totalMinutes % 60L
        return when {
            days > 0L && hours > 0L -> "${days}d ${hours}h"
            days > 0L -> "${days}d"
            hours > 0L -> "${hours}h"
            else -> "${minutes}m"
        }
    }

    /*
     * =========================================================
     * SAVE PROFILE PHOTO — NEW EDITOR FLOW
     * =========================================================
     *
     * The ProfilePhotoScreen performs the crop and gives us
     * compressed JPEG bytes.
     *
     * We convert those bytes to Base64 and store them in:
     *
     * users/{uid}/profilePhotoData
     *
     * Firebase Cloud Storage is NOT used.
     */

    suspend fun uploadProfilePhoto(
        uid: String,
        photoBytes: ByteArray
    ): Result<String> {

        if (
            uid.isBlank()
        ) {

            return Result.failure(
                IllegalArgumentException(
                    "UID cannot be blank"
                )
            )
        }

        if (
            photoBytes.isEmpty()
        ) {

            return Result.failure(
                IllegalArgumentException(
                    "Profile photo is empty"
                )
            )
        }

        if (
            photoBytes.size >
            PROFILE_PHOTO_MAX_BYTES
        ) {

            return Result.failure(
                IllegalArgumentException(
                    "Profile photo is too large after compression. Please choose another image."
                )
            )
        }

        val firebaseUser =
            auth.currentUser

        if (
            firebaseUser == null ||
            firebaseUser.uid != uid
        ) {

            return Result.failure(
                IllegalStateException(
                    "Authenticated user does not match profile owner"
                )
            )
        }

        return try {

            val base64Data =
                Base64.encodeToString(
                    photoBytes,
                    Base64.NO_WRAP
                )

            val profilePhotoData =
                PROFILE_PHOTO_PREFIX +
                        base64Data

            database.reference
                .updateChildren(
                    mapOf<String, Any?>(
                        "userPhotos/$uid" to profilePhotoData,
                        "users/$uid/profilePhotoData" to null,
                    )
                )
                .await()

            userCache[uid]?.let { cached ->
                userCache[uid] = cached.copy(
                    user = cached.user.copy(profilePhotoData = profilePhotoData),
                    cachedAt = System.currentTimeMillis()
                )
            }
            ProfilePhotoCache.savePhotoForUser(uid = uid, photoValue = profilePhotoData)

            Result.success(
                profilePhotoData
            )

        } catch (
            e: Exception
        ) {

            Result.failure(
                e
            )
        }
    }

    /*
     * =========================================================
     * LEGACY PICKER COMPATIBILITY
     * =========================================================
     *
     * This keeps the existing ProfileScreen compiling until
     * we replace it with the new editor navigation.
     *
     * It also automatically compresses the selected image.
     */

    suspend fun uploadProfilePhoto(
        uid: String,
        imageUri: Uri,
        contentResolver: ContentResolver,
        mimeType: String? = null
    ): Result<String> {

        if (
            uid.isBlank()
        ) {

            return Result.failure(
                IllegalArgumentException(
                    "UID cannot be blank"
                )
            )
        }

        if (
            !imageUri.toString().isNotBlank()
        ) {

            return Result.failure(
                IllegalArgumentException(
                    "Invalid image"
                )
            )
        }

        if (
            mimeType != null &&
            !mimeType.startsWith(
                "image/",
                ignoreCase = true
            )
        ) {

            return Result.failure(
                IllegalArgumentException(
                    "Please select an image."
                )
            )
        }

        return try {

            val bitmap =
                decodeProfileBitmap(
                    contentResolver =
                        contentResolver,

                    imageUri =
                        imageUri
                )
                    ?: return Result.failure(
                        IllegalArgumentException(
                            "Could not read the selected image."
                        )
                    )

            val compressedBytes =
                compressProfileBitmap(
                    bitmap
                )

            bitmap.recycle()

            if (
                compressedBytes == null
            ) {

                return Result.failure(
                    IllegalArgumentException(
                        "Could not compress the profile photo."
                    )
                )
            }

            uploadProfilePhoto(
                uid =
                    uid,

                photoBytes =
                    compressedBytes
            )

        } catch (
            e: Exception
        ) {

            Result.failure(
                e
            )
        }
    }

    /*
     * =========================================================
     * REMOVE PROFILE PHOTO
     * =========================================================
     */

    suspend fun removeProfilePhoto(
        uid: String
    ): Result<Unit> {

        if (
            uid.isBlank()
        ) {

            return Result.failure(
                IllegalArgumentException(
                    "UID cannot be blank"
                )
            )
        }

        val firebaseUser =
            auth.currentUser

        if (
            firebaseUser == null ||
            firebaseUser.uid != uid
        ) {

            return Result.failure(
                IllegalStateException(
                    "Authenticated user does not match profile owner"
                )
            )
        }

        return try {

            database.reference
                .updateChildren(
                    mapOf<String, Any?>(
                        "userPhotos/$uid" to null,
                        "users/$uid/profilePhotoData" to null,
                    )
                )
                .await()

            userCache[uid]?.let { cached ->
                userCache[uid] = cached.copy(
                    user = cached.user.copy(profilePhotoData = ""),
                    cachedAt = System.currentTimeMillis()
                )
            }
            ProfilePhotoCache.savePhotoForUser(uid = uid, photoValue = "")

            /*
             * Do not remove profilePhotoUrl here.
             *
             * It may belong to an older account version and
             * is intentionally retained for compatibility.
             */

            Result.success(
                Unit
            )

        } catch (
            e: Exception
        ) {

            Result.failure(
                e
            )
        }
    }

    /*
     * =========================================================
     * DECODE PROFILE IMAGE
     * =========================================================
     */

    private fun decodeProfileBitmap(
        contentResolver: ContentResolver,
        imageUri: Uri
    ): Bitmap? {

        val bounds =
            BitmapFactory.Options().apply {

                inJustDecodeBounds =
                    true
            }

        try {

            contentResolver
                .openInputStream(
                    imageUri
                )
                ?.use { inputStream ->

                    BitmapFactory.decodeStream(
                        inputStream,
                        null,
                        bounds
                    )
                }

        } catch (
            _: Exception
        ) {

            return null
        }

        if (
            bounds.outWidth <= 0 ||
            bounds.outHeight <= 0
        ) {

            return null
        }

        var sampleSize =
            1

        while (
            bounds.outWidth /
            sampleSize >
            2048 ||
            bounds.outHeight /
            sampleSize >
            2048
        ) {

            sampleSize *=
                2
        }

        val options =
            BitmapFactory.Options().apply {

                inSampleSize =
                    sampleSize

                inPreferredConfig =
                    Bitmap.Config.ARGB_8888
            }

        return try {

            contentResolver
                .openInputStream(
                    imageUri
                )
                ?.use { inputStream ->

                    BitmapFactory.decodeStream(
                        inputStream,
                        null,
                        options
                    )
                }

        } catch (
            _: Exception
        ) {

            null
        }
    }

    /*
     * =========================================================
     * COMPRESS PROFILE BITMAP
     * =========================================================
     */

    private fun compressProfileBitmap(
        bitmap: Bitmap
    ): ByteArray? {

        val maxDimension =
            max(
                bitmap.width,
                bitmap.height
            )

        val outputBitmap =
            if (
                maxDimension >
                PROFILE_PHOTO_MAX_DIMENSION
            ) {

                val scale =
                    PROFILE_PHOTO_MAX_DIMENSION /
                            maxDimension.toFloat()

                Bitmap.createScaledBitmap(

                    bitmap,

                    (
                            bitmap.width *
                                    scale
                            )
                        .toInt()
                        .coerceAtLeast(
                            1
                        ),

                    (
                            bitmap.height *
                                    scale
                            )
                        .toInt()
                        .coerceAtLeast(
                            1
                        ),

                    true
                )

            } else {

                bitmap
            }

        var quality =
            PROFILE_PHOTO_INITIAL_QUALITY

        var result =
            compressJpeg(
                outputBitmap,
                quality
            )

        while (
            result != null &&
            result.size >
            PROFILE_PHOTO_MAX_BYTES &&
            quality >
            PROFILE_PHOTO_MIN_QUALITY
        ) {

            quality -=
                5

            result =
                compressJpeg(
                    outputBitmap,
                    quality
                )
        }

        if (
            outputBitmap !== bitmap
        ) {

            outputBitmap.recycle()
        }

        return if (
            result != null &&
            result.size <=
            PROFILE_PHOTO_MAX_BYTES
        ) {

            result

        } else {

            null
        }
    }

    /*
     * =========================================================
     * BITMAP → JPEG
     * =========================================================
     */

    private fun compressJpeg(
        bitmap: Bitmap,
        quality: Int
    ): ByteArray? {

        return try {

            ByteArrayOutputStream()
                .use { outputStream ->

                    val success =
                        bitmap.compress(
                            Bitmap.CompressFormat.JPEG,
                            quality,
                            outputStream
                        )

                    if (
                        !success
                    ) {

                        null

                    } else {

                        outputStream.toByteArray()
                    }
                }

        } catch (
            _: Exception
        ) {

            null
        }
    }

    /*
     * =========================================================
     * DELETE ACCOUNT-OWNED DATA
     * =========================================================
     */

    suspend fun deleteAccountData(
        uid: String,
        username: String
    ): Result<Unit> {

        if (
            uid.isBlank()
        ) {

            return Result.failure(
                IllegalArgumentException(
                    "UID cannot be blank"
                )
            )
        }

        val firebaseUser =
            auth.currentUser

        if (
            firebaseUser == null ||
            firebaseUser.uid != uid
        ) {
            return Result.failure(
                IllegalStateException(
                    "Authenticated user does not match account owner."
                )
            )
        }

        return try {

            /*
             * Remove this account from its groups on the trusted Worker
             * before deleting its profile or Firebase Auth identity. This
             * also transfers creator ownership and removes group topic
             * subscriptions. This step is required to prevent ghost members.
             */
            val groupCleanupResult =
                CloudflareNotificationRepository()
                    .cleanupGroupsForAccountDeletion(uid)

            if (groupCleanupResult.isFailure) {
                return Result.failure(
                    groupCleanupResult.exceptionOrNull()
                        ?: IllegalStateException("Could not clean up group memberships.")
                )
            }

            // Personal-topic removal is mandatory before deleting the account:
            // otherwise a stale FCM subscription could continue receiving
            // account-addressed notifications after the profile is gone.
            val personalTopicCleanup =
                CloudflareNotificationRepository().clearMyPersonalTopic(uid)
            if (personalTopicCleanup.isFailure) {
                return Result.failure(
                    personalTopicCleanup.exceptionOrNull()
                        ?: IllegalStateException("Could not remove the personal notification topic.")
                )
            }

            // The personal topic is now confirmed removed. Clear the saved
            // token without repeating that network operation; group topics
            // were already removed by the deletion Worker.
            clearFcmToken(
                uid = uid,
                clearPersonalTopicSubscription = false
            ).onFailure { notificationError ->
                Log.w(
                    "UserRepository",
                    "Account data will be deleted, but some saved FCM token cleanup may remain.",
                    notificationError
                )
            }

            val usernameOwnerClaimRef =
                database.getReference("usernameClaims").child(uid)

            val usernameOwnerClaimSnapshot =
                usernameOwnerClaimRef.get().await()

            // Treat the claim and profile username as candidate keys only.
            // A stale/fallback username must never authorize deletion of an
            // index that has since been assigned to a different account.
            val usernameIndexCandidates =
                setOfNotNull(
                    usernameOwnerClaimSnapshot
                        .getValue(String::class.java)
                        ?.let(::usernameKey),
                    usernameKey(username)
                ).filter {
                    Regex("^[a-z0-9_.]{3,20}$").matches(it)
                }

            val ownedUsernameIndexKeys = mutableSetOf<String>()
            val ownedPublicUsernameIndexKeys = mutableSetOf<String>()

            for (candidateKey in usernameIndexCandidates) {
                val usernameIndexOwner =
                    database.getReference("usernames")
                        .child(candidateKey)
                        .get()
                        .await()
                        .getValue(String::class.java)

                if (usernameIndexOwner == uid) {
                    ownedUsernameIndexKeys.add(candidateKey)
                }

                val publicUsernameIndexOwner =
                    database.getReference("publicUsernames")
                        .child(candidateKey)
                        .get()
                        .await()
                        .getValue(String::class.java)

                if (publicUsernameIndexOwner == uid) {
                    ownedPublicUsernameIndexKeys.add(candidateKey)
                }
            }

            val blockedSnapshot =
                database
                    .getReference(
                        "blockedUsers"
                    )
                    .child(
                        uid
                    )
                    .get()
                    .await()

            val userChatsSnapshot =
                database
                    .getReference(
                        "userChats"
                    )
                    .child(
                        uid
                    )
                    .get()
                    .await()

            val updates =
                mutableMapOf<String, Any?>()

            updates[
                "users/$uid"
            ] =
                null

            updates[
                "userPhotos/$uid"
            ] =
                null

            updates[
                "presence/$uid"
            ] =
                null

            updates[
                "privateUsers/$uid"
            ] =
                null

            for (ownedKey in ownedUsernameIndexKeys) {
                updates["usernames/$ownedKey"] = null
            }

            for (ownedKey in ownedPublicUsernameIndexKeys) {
                updates["publicUsernames/$ownedKey"] = null
            }

            for (
            child in blockedSnapshot.children
            ) {

                val blockedUserId =
                    child.key

                if (
                    !blockedUserId.isNullOrBlank()
                ) {

                    updates[
                        "blockedUsers/$uid/$blockedUserId"
                    ] =
                        null
                }
            }

            for (
            child in userChatsSnapshot.children
            ) {

                val chatId =
                    child.key

                if (
                    !chatId.isNullOrBlank()
                ) {

                    updates[
                        "userChats/$uid/$chatId"
                    ] =
                        null
                }
            }

            /*
             * Delete all account-owned database data in one
             * multi-location update. This prevents the old
             * "release username first" partial-delete state.
             */
            if (
                updates.isNotEmpty()
            ) {

                database
                    .getReference()
                    .updateChildren(
                        updates
                    )
                    .await()
            }

            if (usernameOwnerClaimSnapshot.exists()) {
                usernameOwnerClaimRef.removeValue().await()
            }

            runCatching {
                database.getReference("usernameChangeLimits").child(uid).removeValue().await()
            }

            userCache.remove(
                uid
            )

            Result.success(
                Unit
            )

        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (
            e: Exception
        ) {

            Result.failure(
                e
            )
        }
    }

    /*
     * =========================================================
     * FCM TOKEN
     * =========================================================
     */

    suspend fun saveFcmToken(
        uid: String,
        token: String,
        olmDeviceId: String? = null,
    ): Result<Unit> {

        if (
            uid.isBlank() ||
            token.isBlank() ||
            token.length > 4096 ||
            (olmDeviceId != null && !Regex("[A-Za-z0-9_-]{1,64}").matches(olmDeviceId))
        ) {

            return Result.failure(
                IllegalArgumentException(
                    "Invalid FCM token data"
                )
            )
        }

        return try {

            val tokenUpdates = mutableMapOf<String, Any?>(
                "fcmToken" to token,
            )
            if (olmDeviceId != null) {
                tokenUpdates["olmDeviceFcmTokens/$olmDeviceId"] = token
            }
            database.getReference("privateUsers")
                .child(uid)
                .updateChildren(tokenUpdates)
                .await()

            val groupSyncResult =
                CloudflareNotificationRepository()
                    .syncMyGroupSubscriptions(uid)

            groupSyncResult.onFailure { notificationError ->
                Log.w(
                    "UserRepository",
                    "FCM token was saved, but group topics could not be synchronized.",
                    notificationError
                )
            }

            // Do not report registration as complete while group device/topic
            // reconciliation is still failing. The registration worker retries
            // this idempotent operation with the latest FCM token.
            groupSyncResult.getOrThrow()

            Result.success(
                Unit
            )

        } catch (
            e: Exception
        ) {

            Result.failure(
                e
            )
        }
    }

    /*
     * =========================================================
     * CLEAR FCM TOKEN
     * =========================================================
     */

    suspend fun clearFcmToken(
        uid: String,
        olmDeviceId: String? = null,
        clearPersonalTopicSubscription: Boolean = true,
    ): Result<Unit> {

        if (
            uid.isBlank()
        ) {

            return Result.success(
                Unit
            )
        }

        return try {

            CloudflareNotificationRepository()
                .syncMyGroupSubscriptions(
                    uid = uid,
                    subscribe = false
                )
                .onFailure { notificationError ->
                    Log.w(
                        "UserRepository",
                        "Some group notification topics could not be removed during logout.",
                        notificationError
                    )
                }

            if (clearPersonalTopicSubscription) {
                CloudflareNotificationRepository()
                    .clearMyPersonalTopic(uid)
                    .onFailure { notificationError ->
                        Log.w(
                            "UserRepository",
                            "Personal notification topic could not be cleared during logout.",
                            notificationError
                        )
                    }
            }

            val tokenUpdates = mutableMapOf<String, Any?>(
                "fcmToken" to null,
            )
            if (olmDeviceId != null &&
                Regex("[A-Za-z0-9_-]{1,64}").matches(olmDeviceId)
            ) {
                tokenUpdates["olmDeviceFcmTokens/$olmDeviceId"] = null
            }
            database.getReference("privateUsers")
                .child(uid)
                .updateChildren(tokenUpdates)
                .await()

            Result.success(
                Unit
            )

        } catch (
            e: Exception
        ) {

            Result.failure(
                e
            )
        }
    }

    /*
     * =========================================================
     * GET USER BY ID
     * =========================================================
     */

    suspend fun getUserById(
        uid: String
    ): User? {

        if (
            uid.isBlank()
        ) {

            return null
        }

        val userRef =
            database
                .getReference(
                    "users"
                )
                .child(
                    uid
                )


        val snapshot =
            userRef
                .get()
                .await()

        return snapshot.getValue(
            User::class.java
        )
    }

    /*
     * =========================================================
     * FAST USER LOOKUP
     * =========================================================
     */

    fun getCachedUser(
        uid: String
    ): User? {

        if (
            uid.isBlank()
        ) {
            return null
        }

        val cached =
            userCache[uid]
                ?: return null

        val now =
            System.currentTimeMillis()

        if (
            now - cached.cachedAt >=
            USER_CACHE_TTL_MS
        ) {
            userCache.remove(
                uid,
                cached
            )
            return null
        }

        return cached.user
    }

    fun getCachedPhotoForUser(
        uid: String
    ): String {
        if (uid.isBlank()) return ""
        getCachedUser(uid)?.let { cached ->
            val photo = cached.profilePhotoData.ifBlank { cached.profilePhotoUrl }
            if (photo.isNotBlank()) return photo
        }
        return ProfilePhotoCache.getCachedPhotoString(uid).orEmpty()
    }

    /**
     * Real-time observer for a user's profile (`displayName`, `username`, and
     * photo). Emits any in-memory cached user immediately while RTDB connects,
     * keeping `userCache` and `ProfilePhotoCache` warm with a single listener.
     */
    fun observeUser(uid: String): Flow<User?> {
        if (uid.isBlank()) return kotlinx.coroutines.flow.flowOf(null)

        return callbackFlow {
            getCachedUser(uid)?.let { cached ->
                trySend(cached)
            }

            val userRef = database.getReference("users").child(uid)
            val listener = object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    val rawUser = snapshot.getValue(User::class.java)
                    if (rawUser != null) {
                        val existingPhoto = userCache[uid]?.user?.profilePhotoData
                            ?.ifBlank { ProfilePhotoCache.getCachedPhotoString(uid).orEmpty() }
                            .orEmpty()
                        val user = if (rawUser.profilePhotoData.isBlank() && existingPhoto.isNotBlank()) {
                            rawUser.copy(profilePhotoData = existingPhoto)
                        } else {
                            rawUser
                        }
                        userCache[uid] = CachedUser(
                            user = user,
                            cachedAt = System.currentTimeMillis()
                        )
                        val photo = user.profilePhotoData.ifBlank { user.profilePhotoUrl }.trim()
                        if (photo.isNotBlank()) {
                            ProfilePhotoCache.savePhotoForUser(uid = uid, photoValue = photo)
                        }
                        trySend(user)
                    } else {
                        ProfilePhotoCache.savePhotoForUser(uid = uid, photoValue = "")
                        trySend(null)
                    }
                }

                override fun onCancelled(error: DatabaseError) {
                    Log.w("UserRepository", "User listener cancelled for $uid: ${error.message}")
                    close()
                }
            }

            userRef.addValueEventListener(listener)
            awaitClose { userRef.removeEventListener(listener) }
        }.distinctUntilChanged()
    }

    /**
     * Real-time observer for a user's profile photo (`profilePhotoData` with
     * fallback to `profilePhotoUrl`). Emits the disk/memory cached value
     * immediately on cold start and stays subscribed to RTDB so changes made on
     * another device appear in real time.
     */
    fun observeUserPhoto(uid: String): Flow<String> {
        if (uid.isBlank()) return kotlinx.coroutines.flow.flowOf("")

        return callbackFlow {
            // 1. Emit memory/disk cached photo immediately while RTDB connects.
            val memCached = getCachedPhotoForUser(uid)
            if (memCached.isNotBlank()) {
                trySend(memCached)
            } else {
                launch {
                    ProfilePhotoCache.getCachedPhotoStringAsync(uid)?.let { diskPhoto ->
                        trySend(diskPhoto)
                    }
                }
            }

            // 2. Subscribe to the dedicated userPhotos node so photo updates
            // don't re-download the full user profile (and vice versa).
            val photoRef = database.getReference("userPhotos").child(uid)
            val listener = object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    val photoData = snapshot.getValue(String::class.java)?.trim().orEmpty()
                    val resolved = if (photoData.isNotBlank()) {
                        photoData
                    } else {
                        // Legacy fallback for accounts that haven't migrated from users/$uid/profilePhotoData yet.
                        getCachedUser(uid)?.let { cached ->
                            cached.profilePhotoData.ifBlank { cached.profilePhotoUrl }.trim()
                        }.orEmpty()
                    }
                    if (photoData.isNotBlank()) {
                        userCache[uid]?.let { cached ->
                            if (cached.user.profilePhotoData != photoData) {
                                userCache[uid] = cached.copy(
                                    user = cached.user.copy(profilePhotoData = photoData),
                                    cachedAt = System.currentTimeMillis()
                                )
                            }
                        }
                    }
                    ProfilePhotoCache.savePhotoForUser(uid = uid, photoValue = resolved)
                    trySend(resolved)
                }

                override fun onCancelled(error: DatabaseError) {
                    Log.w("UserRepository", "User photo listener cancelled for $uid: ${error.message}")
                    close()
                }
            }

            photoRef.addValueEventListener(listener)
            awaitClose { photoRef.removeEventListener(listener) }
        }.distinctUntilChanged()
    }

    suspend fun getUserByIdFast(
        uid: String
    ): User? {

        if (
            uid.isBlank()
        ) {
            return null
        }

        getCachedUser(uid)?.let { cached ->
            return cached
        }

        val lookup = CompletableDeferred<User?>()
        val existingLookup = inFlightUserLookups.putIfAbsent(uid, lookup)
        if (existingLookup != null) {
            return existingLookup.await()
        }

        return try {
            val userRef =
                database
                    .getReference(
                        "users"
                    )
                    .child(
                        uid
                    )

            /*
             * A single-value listener is used instead of get().await().
             *
             * Realtime Database can satisfy this listener from the local
             * persisted snapshot when available, while Firebase refreshes
             * it in the background.
             */
            val user =
                suspendCancellableCoroutine<DataSnapshot> {
                        continuation ->

                    val listener =
                        object :
                            ValueEventListener {

                        override fun onDataChange(
                            snapshot:
                            DataSnapshot
                        ) {
                            if (continuation.isActive) {
                                continuation.resume(snapshot)
                            }
                        }

                        override fun onCancelled(
                            error:
                            DatabaseError
                        ) {
                            if (continuation.isActive) {
                                continuation.resumeWithException(
                                    error.toException()
                                )
                            }
                        }
                    }

                    userRef.addListenerForSingleValueEvent(listener)

                    continuation.invokeOnCancellation {
                        userRef.removeEventListener(listener)
                    }
                }.getValue(User::class.java)

            if (user != null) {
                val cachedPhoto = ProfilePhotoCache.getCachedPhotoString(uid).orEmpty()
                val resolvedUser = if (user.profilePhotoData.isBlank() && cachedPhoto.isNotBlank()) {
                    user.copy(profilePhotoData = cachedPhoto)
                } else {
                    user
                }
                userCache[uid] = CachedUser(
                    user = resolvedUser,
                    cachedAt = System.currentTimeMillis()
                )
                val photo = resolvedUser.profilePhotoData.ifBlank { resolvedUser.profilePhotoUrl }.trim()
                if (photo.isNotBlank()) {
                    ProfilePhotoCache.savePhotoForUser(uid = uid, photoValue = photo)
                }
                lookup.complete(resolvedUser)
                return resolvedUser
            }

            lookup.complete(null)
            null
        } catch (error: CancellationException) {
            // Wake waiting callers, but let the canceled owner stop normally.
            lookup.complete(null)
            throw error
        } catch (_: Exception) {
            lookup.complete(null)
            null
        } finally {
            inFlightUserLookups.remove(uid, lookup)
        }
    }



    /*
     * =========================================================
     * GET USER BY USERNAME
     * =========================================================
     */

    suspend fun getUserByUsername(
        username: String
    ): User? {

        val key =
            usernameKey(
                username
            )

        if (
            key.isBlank()
        ) {

            return null
        }

        val usernameRef =
            database
                .getReference(
                    "usernames"
                )
                .child(
                    key
                )


        val uidSnapshot =
            usernameRef
                .get()
                .await()

        val uid =
            uidSnapshot
                .getValue(
                    String::class.java
                )
                ?: return null

        return getUserById(
            uid
        )
    }

    /*
     * =========================================================
     * LIVE USERNAME PREFIX SEARCH
     * =========================================================
     *
     * Usernames are indexed in the separate "usernames" node
     * using lowercase keys. Querying that node by key gives us
     * efficient case-insensitive prefix suggestions without
     * loading the entire users collection into the device.
     */

    suspend fun searchUsersByUsernamePrefix(
        prefix: String,
        currentUserId: String,
        limit: Int = 8
    ): List<User> {

        val key =
            usernameKey(
                prefix
                    .trim()
                    .removePrefix("@")
            )

        if (
            key.isBlank() ||
            currentUserId.isBlank()
        ) {
            return emptyList()
        }

        val safeLimit =
            limit
                .coerceIn(
                    1,
                    20
                )

        return try {

            /*
             * Only the publicUsernames index contains accounts that opted
             * in to username discovery. The private reservation index is
             * intentionally not readable as a collection.
             */
            val snapshot =
                database
                    .getReference(
                        "publicUsernames"
                    )
                    .orderByKey()
                    .startAt(
                        key
                    )
                    .endAt(
                        key + ""
                    )
                    .limitToFirst(
                        safeLimit + 1
                    )
                    .get()
                    .await()

            val candidateIds =
                snapshot.children
                    .mapNotNull { child ->
                        child.getValue(
                            String::class.java
                        )
                    }
                    .filter {
                        it.isNotBlank() &&
                                it != currentUserId
                    }

            val candidateUsers =
                coroutineScope {
                    candidateIds
                        .map { uid ->
                            async {
                                runCatching {
                                    getUserByIdFast(
                                        uid
                                    )
                                }.getOrNull()
                            }
                        }
                        .awaitAll()
                }

            candidateUsers
                .filter { user ->
                    user != null &&
                            user.discoverableByUsername &&
                            user.username.isNotBlank() &&
                            user.username
                                .trim()
                                .lowercase(
                                    Locale.ROOT
                                )
                                .startsWith(
                                    key
                                )
                }
                .map { user ->
                    user!!
                }
                .sortedBy {
                    it.username.lowercase(
                        Locale.ROOT
                    )
                }
                .take(safeLimit)

        } catch (
            e: Exception
        ) {

            throw e
        }
    }

    /*
     * =========================================================
     * PUBLIC USERNAME SEARCH INDEX
     * =========================================================
     *
     * Only accounts that opt in to username discovery are
     * represented in this public index.
     */
    private suspend fun setPublicUsernameIndex(
        username: String,
        uid: String,
        discoverable: Boolean
    ) {

        val key =
            usernameKey(
                username
            )

        if (
            key.isBlank() ||
            uid.isBlank()
        ) {
            return
        }

        val publicRef =
            database
                .getReference(
                    "publicUsernames"
                )
                .child(
                    key
                )

        if (
            discoverable
        ) {

            ensureUsernameClaimOwnership(
                uid = uid,
                key = key
            )

            publicRef
                .setValue(
                    uid
                )
                .await()

        } else {

            publicRef
                .removeValue()
                .await()
        }
    }

    /*
     * =========================================================
     * ALL USERS FLOW
     * =========================================================
     */

    fun getUsersFlow(
        currentUserId: String
    ): Flow<List<User>> =
        callbackFlow {

            val usersRef =
                database
                    .getReference(
                        "users"
                    )


            val listener =
                object :
                    ValueEventListener {

                    override fun onDataChange(
                        snapshot:
                        DataSnapshot
                    ) {

                        val userList =
                            mutableListOf<User>()

                        for (
                        child in snapshot.children
                        ) {

                            val user =
                                child.getValue(
                                    User::class.java
                                )

                            if (
                                user != null &&
                                user.uid !=
                                currentUserId &&
                                user.username.isNotBlank()
                            ) {

                                userList.add(
                                    user
                                )
                            }
                        }

                        trySend(
                            userList
                        )
                    }

                    override fun onCancelled(
                        error:
                        DatabaseError
                    ) {
                        Log.e(
                            "UserRepository",
                            "Users listener cancelled: ${error.message}"
                        )
                        trySend(emptyList())
                        close()
                    }
                }

            usersRef
                .addValueEventListener(
                    listener
                )

            awaitClose {

                usersRef
                    .removeEventListener(
                        listener
                    )
            }
        }
}