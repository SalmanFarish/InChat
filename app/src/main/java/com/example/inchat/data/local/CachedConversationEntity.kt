package com.example.inchat.data.local

import androidx.room.Entity
import com.example.inchat.data.model.Conversation

@Entity(
    tableName = "cached_conversations",
    primaryKeys = ["ownerUserId", "chatId"],
)
data class CachedConversationEntity(
    val ownerUserId: String,
    val chatId: String,
    val otherUserId: String,
    val otherUsername: String,
    val lastMessage: String,
    val lastTimestamp: Long,
    val lastSenderId: String,
    val unreadCount: Long,
    val chatType: String,
    val groupName: String,
    val memberCount: Long,
    val lastSenderNickname: String,
    val isPinned: Boolean,
    val isHidden: Boolean,
    val isFavorite: Boolean,
    val updatedAtMillis: Long,
) {
    fun toConversation(): Conversation =
        Conversation(
            chatId = chatId,
            otherUserId = otherUserId,
            otherUsername = otherUsername,
            lastMessage = lastMessage,
            lastTimestamp = lastTimestamp,
            lastSenderId = lastSenderId,
            unreadCount = unreadCount,
            chatType = chatType,
            groupName = groupName,
            memberCount = memberCount,
            lastSenderNickname = lastSenderNickname,
            isPinned = isPinned,
            isHidden = isHidden,
            isFavorite = isFavorite,
        )
}

fun Conversation.toCachedEntity(
    ownerUserId: String,
    updatedAtMillis: Long,
): CachedConversationEntity =
    CachedConversationEntity(
        ownerUserId = ownerUserId,
        chatId = chatId,
        otherUserId = otherUserId,
        otherUsername = otherUsername,
        lastMessage = lastMessage,
        lastTimestamp = lastTimestamp,
        lastSenderId = lastSenderId,
        unreadCount = unreadCount,
        chatType = chatType,
        groupName = groupName,
        memberCount = memberCount,
        lastSenderNickname = lastSenderNickname,
        isPinned = isPinned,
        isHidden = isHidden,
        isFavorite = isFavorite,
        updatedAtMillis = updatedAtMillis,
    )
