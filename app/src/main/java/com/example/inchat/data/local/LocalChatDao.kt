package com.example.inchat.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

data class ChatLatestTimestamp(
    val chatId: String,
    val maxTimestamp: Long,
)

@Dao
interface LocalChatDao {

    @Query(
        "SELECT * FROM cached_messages " +
            "WHERE ownerUserId = :ownerUserId AND chatId = :chatId " +
            "ORDER BY timestamp ASC, messageId ASC"
    )
    fun observeMessages(
        ownerUserId: String,
        chatId: String
    ): Flow<List<CachedMessageEntity>>

    @Query(
        "SELECT * FROM cached_messages " +
            "WHERE ownerUserId = :ownerUserId AND chatId = :chatId " +
            "AND messageId = :messageId LIMIT 1"
    )
    suspend fun getMessage(
        ownerUserId: String,
        chatId: String,
        messageId: String
    ): CachedMessageEntity?

    @Query(
        "SELECT messageId FROM cached_messages " +
            "WHERE ownerUserId = :ownerUserId AND chatId = :chatId AND isPending = 1"
    )
    fun observePendingMessageIds(ownerUserId: String, chatId: String): Flow<List<String>>

    @Query(
        "SELECT * FROM cached_messages " +
            "WHERE ownerUserId = :ownerUserId AND chatId = :chatId AND isPending = 1"
    )
    suspend fun getPendingMessages(ownerUserId: String, chatId: String): List<CachedMessageEntity>

    @Query(
        "SELECT * FROM cached_messages " +
            "WHERE ownerUserId = :ownerUserId AND isPending = 1 " +
            "ORDER BY timestamp ASC, messageId ASC"
    )
    suspend fun getAllPendingMessages(ownerUserId: String): List<CachedMessageEntity>

    @Query(
        "SELECT * FROM cached_messages " +
            "WHERE ownerUserId = :ownerUserId AND isPending = 0 " +
            "ORDER BY timestamp ASC, messageId ASC"
    )
    suspend fun getAllSettledMessages(ownerUserId: String): List<CachedMessageEntity>

    @Query(
        "SELECT COUNT(*) FROM cached_messages " +
            "WHERE ownerUserId = :ownerUserId AND isPending = 0"
    )
    suspend fun countSettledMessages(ownerUserId: String): Int

    @Query(
        "SELECT messageId FROM cached_messages " +
            "WHERE ownerUserId = :ownerUserId AND chatId = :chatId AND isPending = 1"
    )
    suspend fun getPendingMessageIdsForChat(
        ownerUserId: String,
        chatId: String
    ): List<String>

    @Query(
        "UPDATE cached_messages SET isPending = 0 " +
            "WHERE ownerUserId = :ownerUserId AND chatId = :chatId AND messageId = :messageId"
    )
    suspend fun markMessageSent(ownerUserId: String, chatId: String, messageId: String)

    @Query(
        "SELECT EXISTS(SELECT 1 FROM cached_messages " +
            "WHERE ownerUserId = :ownerUserId AND chatId = :chatId LIMIT 1)"
    )
    suspend fun hasAnyMessages(ownerUserId: String, chatId: String): Boolean

    @Query(
        "SELECT * FROM cached_messages " +
            "WHERE ownerUserId = :ownerUserId AND systemEvent = '' AND text LIKE '%' || :query || '%' " +
            "ORDER BY timestamp DESC LIMIT :limit"
    )
    suspend fun searchMessages(
        ownerUserId: String,
        query: String,
        limit: Int = 30
    ): List<CachedMessageEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMessages(messages: List<CachedMessageEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMessage(message: CachedMessageEntity)

    @Query(
        "DELETE FROM cached_messages " +
            "WHERE ownerUserId = :ownerUserId AND chatId = :chatId " +
            "AND messageId = :messageId"
    )
    suspend fun deleteMessage(
        ownerUserId: String,
        chatId: String,
        messageId: String
    )

    @Query(
        "DELETE FROM cached_messages " +
            "WHERE ownerUserId = :ownerUserId AND chatId = :chatId " +
            "AND systemEvent = '' AND timestamp >= :enabledAtMs AND timestamp < :cutoffMs"
    )
    suspend fun deleteExpiredMessages(
        ownerUserId: String,
        chatId: String,
        enabledAtMs: Long,
        cutoffMs: Long
    ): Int

    @Query(
        "UPDATE cached_messages SET text = :text, edited = 1 " +
            "WHERE ownerUserId = :ownerUserId AND chatId = :chatId " +
            "AND messageId = :messageId"
    )
    suspend fun updateMessageText(
        ownerUserId: String,
        chatId: String,
        messageId: String,
        text: String
    )

    @Query(
        "SELECT * FROM cached_messages " +
            "WHERE ownerUserId = :ownerUserId AND chatId = :chatId " +
            "ORDER BY timestamp DESC, messageId DESC LIMIT 1"
    )
    fun observeLatestMessage(
        ownerUserId: String,
        chatId: String
    ): Flow<CachedMessageEntity?>

    @Query(
        "SELECT chatId, MAX(timestamp) AS maxTimestamp FROM cached_messages " +
            "WHERE ownerUserId = :ownerUserId AND timestamp > 0 " +
            "GROUP BY chatId"
    )
    fun observeLatestTimestampsByChat(ownerUserId: String): Flow<List<ChatLatestTimestamp>>

    @Query(
        "DELETE FROM cached_messages " +
            "WHERE ownerUserId = :ownerUserId AND chatId = :chatId"
    )
    suspend fun clearChatMessages(
        ownerUserId: String,
        chatId: String
    )

    @Query(
        "UPDATE cached_messages SET reactionsJson = :reactionsJson " +
            "WHERE ownerUserId = :ownerUserId AND chatId = :chatId " +
            "AND messageId = :messageId"
    )
    suspend fun updateMessageReactions(
        ownerUserId: String,
        chatId: String,
        messageId: String,
        reactionsJson: String
    )

    @Query(
        "DELETE FROM cached_messages " +
            "WHERE ownerUserId = :ownerUserId AND chatId = :chatId " +
            "AND timestamp >= :fromTimestamp"
    )
    suspend fun deleteMessagesFromTimestamp(
        ownerUserId: String,
        chatId: String,
        fromTimestamp: Long
    )

    /**
     * Replace the range covered by Firebase's latest-message query without
     * deleting older pages that the user has already loaded into Room.
     */
    @Transaction
    suspend fun replaceLatestSnapshot(
        ownerUserId: String,
        chatId: String,
        messages: List<CachedMessageEntity>
    ) {
        // An empty listener snapshot can occur before offline data is available.
        // Never interpret it as proof that the server deleted all saved history.
        if (messages.isNotEmpty()) {
            // Read all pending IDs in one query before replacing this range.
            // Otherwise the delete would erase local flags before the merge.
            // A single query avoids one SQLite lookup for every message in the
            // latest Firebase snapshot (up to 200 individual lookups before).
            val pendingMessageIds = getPendingMessageIdsForChat(
                ownerUserId = ownerUserId,
                chatId = chatId
            ).toHashSet()

            val mergedMessages = messages.map { incoming ->
                incoming.copy(
                    isPending = incoming.messageId in pendingMessageIds
                )
            }
            deleteMessagesFromTimestamp(
                ownerUserId = ownerUserId,
                chatId = chatId,
                fromTimestamp = messages.minOf { it.timestamp }
            )
            upsertMessages(mergedMessages)
        }
    }
}