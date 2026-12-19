package com.example.inchat.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction

@Dao
interface CachedConversationDao {
    @Query(
        "SELECT * FROM cached_conversations " +
            "WHERE ownerUserId = :ownerUserId " +
            "ORDER BY isHidden ASC, isPinned DESC, lastTimestamp DESC",
    )
    suspend fun getCachedConversations(ownerUserId: String): List<CachedConversationEntity>

    @Query(
        "SELECT * FROM cached_conversations " +
            "WHERE ownerUserId = :ownerUserId AND chatId = :chatId LIMIT 1",
    )
    suspend fun getCachedConversation(
        ownerUserId: String,
        chatId: String,
    ): CachedConversationEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(conversations: List<CachedConversationEntity>)

    @Query("DELETE FROM cached_conversations WHERE ownerUserId = :ownerUserId")
    suspend fun deleteAllForOwner(ownerUserId: String)

    @Transaction
    suspend fun replaceForOwner(
        ownerUserId: String,
        conversations: List<CachedConversationEntity>,
    ) {
        deleteAllForOwner(ownerUserId)
        if (conversations.isNotEmpty()) {
            insertAll(conversations)
        }
    }
}
