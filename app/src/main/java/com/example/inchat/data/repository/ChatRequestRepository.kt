package com.example.inchat.data.repository

import android.util.Log
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ServerValue
import com.google.firebase.database.ValueEventListener
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

enum class ChatRequestStatus {
    NONE,
    PENDING_OUTGOING,
    PENDING_INCOMING,
    ACCEPTED,
    DECLINED,
}

data class ChatRequestState(
    val status: ChatRequestStatus = ChatRequestStatus.NONE,
    val requestedBy: String = "",
    val updatedAt: Long = 0L,
) {
    val canCall: Boolean
        get() = status == ChatRequestStatus.ACCEPTED
}

class ChatRequestRepository(
    private val database: FirebaseDatabase = FirebaseDatabase.getInstance(),
    private val auth: FirebaseAuth = FirebaseAuth.getInstance(),
) {
    companion object {
        private const val TAG = "ChatRequestRepository"
        private const val STATUS_PENDING = "pending"
        private const val STATUS_ACCEPTED = "accepted"
        private const val STATUS_DECLINED = "declined"
    }

    private fun chatRoomId(userId1: String, userId2: String): String =
        if (userId1 < userId2) "${userId1}_${userId2}" else "${userId2}_${userId1}"

    private fun requestRef(chatId: String) =
        database.getReference("chats").child(chatId).child("request")

    private suspend fun hasServerDeliveryHistory(
        chatId: String,
    ): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            database.getReference("chats").child(chatId).child("deliveredBy").get().await().exists()
        }.getOrDefault(false)
    }

    private suspend fun hasLegacyConversationHistory(
        currentUserId: String,
        chatId: String,
    ): Boolean = hasServerDeliveryHistory(chatId)

    private fun parseSnapshot(
        snapshot: DataSnapshot,
        currentUserId: String,
    ): ChatRequestState? {
        if (!snapshot.exists()) return null
        val rawStatus = snapshot.child("status").getValue(String::class.java)?.trim().orEmpty()
        val requestedBy = snapshot.child("requestedBy").getValue(String::class.java)?.trim().orEmpty()
        val updatedAt = snapshot.child("updatedAt").getValue(Long::class.java) ?: 0L
        val status = when (rawStatus) {
            STATUS_ACCEPTED -> ChatRequestStatus.ACCEPTED
            STATUS_DECLINED -> ChatRequestStatus.DECLINED
            STATUS_PENDING -> {
                if (requestedBy == currentUserId) {
                    ChatRequestStatus.PENDING_OUTGOING
                } else {
                    ChatRequestStatus.PENDING_INCOMING
                }
            }
            else -> return null
        }
        return ChatRequestState(
            status = status,
            requestedBy = requestedBy,
            updatedAt = updatedAt,
        )
    }

    suspend fun getRequestState(
        currentUserId: String,
        otherUserId: String,
    ): ChatRequestState {
        if (currentUserId.isBlank() || otherUserId.isBlank() || currentUserId == otherUserId) {
            return ChatRequestState()
        }
        val chatId = chatRoomId(currentUserId, otherUserId)
        val snapshot = runCatching { requestRef(chatId).get().await() }.getOrNull()
        val parsed = snapshot?.let { parseSnapshot(it, currentUserId) }
        if (parsed != null) return parsed

        if (hasLegacyConversationHistory(currentUserId, chatId)) {
            return ChatRequestState(status = ChatRequestStatus.ACCEPTED)
        }
        return ChatRequestState(status = ChatRequestStatus.NONE)
    }

    fun observeRequestState(
        currentUserId: String,
        otherUserId: String,
    ): Flow<ChatRequestState> = callbackFlow {
        if (currentUserId.isBlank() || otherUserId.isBlank() || currentUserId == otherUserId) {
            trySend(ChatRequestState())
            close()
            return@callbackFlow
        }

        val chatId = chatRoomId(currentUserId, otherUserId)
        val ref = requestRef(chatId)

        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val parsed = parseSnapshot(snapshot, currentUserId)
                if (parsed != null) {
                    trySend(parsed)
                } else {
                    launch {
                        val isLegacy = hasLegacyConversationHistory(currentUserId, chatId)
                        trySend(
                            ChatRequestState(
                                status = if (isLegacy) ChatRequestStatus.ACCEPTED else ChatRequestStatus.NONE
                            )
                        )
                    }
                }
            }

            override fun onCancelled(error: DatabaseError) {
                Log.w(TAG, "Request state listener cancelled for $chatId: ${error.message}")
                trySend(ChatRequestState())
            }
        }

        ref.addValueEventListener(listener)
        awaitClose { ref.removeEventListener(listener) }
    }

    suspend fun markPendingOnFirstMessageIfNeeded(
        currentUserId: String,
        otherUserId: String,
    ): Result<Unit> {
        return try {
            val firebaseUser = auth.currentUser
            if (firebaseUser == null || firebaseUser.uid != currentUserId) {
                return Result.failure(IllegalStateException("Authenticated user mismatch."))
            }
            if (currentUserId.isBlank() || otherUserId.isBlank() || currentUserId == otherUserId) {
                return Result.failure(IllegalArgumentException("Invalid chat participants."))
            }
            val chatId = chatRoomId(currentUserId, otherUserId)
            ChatRepository().ensureChat(currentUserId, otherUserId).getOrThrow()

            val ref = requestRef(chatId)
            val existing = ref.get().await()
            if (!existing.exists()) {
                val isLegacy = hasLegacyConversationHistory(currentUserId, chatId)
                if (isLegacy) {
                    ref.setValue(
                        mapOf(
                            "status" to STATUS_ACCEPTED,
                            "requestedBy" to currentUserId,
                            "updatedAt" to ServerValue.TIMESTAMP,
                        )
                    ).await()
                } else {
                    ref.setValue(
                        mapOf(
                            "status" to STATUS_PENDING,
                            "requestedBy" to currentUserId,
                            "updatedAt" to ServerValue.TIMESTAMP,
                        )
                    ).await()
                }
            }
            Result.success(Unit)
        } catch (e: Exception) {
            Log.w(TAG, "Could not mark chat request pending", e)
            Result.failure(e)
        }
    }

    suspend fun acceptRequest(
        currentUserId: String,
        otherUserId: String,
    ): Result<Unit> {
        return try {
            val firebaseUser = auth.currentUser
            if (firebaseUser == null || firebaseUser.uid != currentUserId) {
                return Result.failure(IllegalStateException("Authenticated user mismatch."))
            }
            val chatId = chatRoomId(currentUserId, otherUserId)
            ChatRepository().ensureChat(currentUserId, otherUserId).getOrThrow()

            val ref = requestRef(chatId)
            val existingRequestedBy = runCatching {
                ref.child("requestedBy").get().await().getValue(String::class.java)
            }.getOrNull()?.takeIf { it.isNotBlank() } ?: otherUserId

            ref.setValue(
                mapOf(
                    "status" to STATUS_ACCEPTED,
                    "requestedBy" to existingRequestedBy,
                    "updatedAt" to ServerValue.TIMESTAMP,
                )
            ).await()
            Result.success(Unit)
        } catch (e: Exception) {
            Log.e(TAG, "Could not accept chat request", e)
            Result.failure(e)
        }
    }

    suspend fun declineRequest(
        currentUserId: String,
        otherUserId: String,
    ): Result<Unit> {
        return try {
            val firebaseUser = auth.currentUser
            if (firebaseUser == null || firebaseUser.uid != currentUserId) {
                return Result.failure(IllegalStateException("Authenticated user mismatch."))
            }
            val chatId = chatRoomId(currentUserId, otherUserId)
            ChatRepository().ensureChat(currentUserId, otherUserId).getOrThrow()

            val ref = requestRef(chatId)
            val existingRequestedBy = runCatching {
                ref.child("requestedBy").get().await().getValue(String::class.java)
            }.getOrNull()?.takeIf { it.isNotBlank() } ?: otherUserId

            ref.setValue(
                mapOf(
                    "status" to STATUS_DECLINED,
                    "requestedBy" to existingRequestedBy,
                    "updatedAt" to ServerValue.TIMESTAMP,
                )
            ).await()
            Result.success(Unit)
        } catch (e: Exception) {
            Log.e(TAG, "Could not decline chat request", e)
            Result.failure(e)
        }
    }
}
