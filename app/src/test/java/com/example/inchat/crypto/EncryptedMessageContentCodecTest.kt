package com.example.inchat.crypto

import com.example.inchat.data.model.ReplyTo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class EncryptedMessageContentCodecTest {
    @Test
    fun roundTripsReplyMetadataInsideEncryptedBody() {
        val reply = ReplyTo("message_123", "user_456", "Alice", "Quoted text")
        val encoded = EncryptedMessageContentCodec.encode(
            text = "My response",
            replyTo = reply,
            currentUserId = "user_789",
            currentUserNickname = "Bob",
        )
        val decoded = EncryptedMessageContentCodec.decode(encoded)
        assertEquals("My response", decoded.text)
        assertEquals(reply, decoded.replyTo)
        assertNull(decoded.media)
    }

    @Test
    fun usesCurrentNicknameWhenReplyingToOwnMessage() {
        val encoded = EncryptedMessageContentCodec.encode(
            text = "Another response",
            replyTo = ReplyTo("message_1", "user_1", "You", "Original"),
            currentUserId = "user_1",
            currentUserNickname = "Bob",
        )
        assertEquals("Bob", EncryptedMessageContentCodec.decode(encoded).replyTo?.senderNickname)
    }

    @Test
    fun preservesLegacyPlainTextBodies() {
        val decoded = EncryptedMessageContentCodec.decode("hello")
        assertEquals("hello", decoded.text)
        assertNull(decoded.replyTo)
        assertNull(decoded.media)
    }

    @Test
    fun roundTripsEncryptedMediaEnvelopeInsideEncryptedBody() {
        val envelope = EncryptedMediaEnvelope(
            kind = "photo",
            mediaId = "0123456789abcdef0123456789abcdef",
            mediaKey = "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA",
            nonce = "BBBBBBBBBBBBBBBB",
            ciphertextHash = "c".repeat(64),
            mimeType = "image/webp",
            sizeBytes = 245_760L,
            width = 1080,
            height = 1440,
        )
        val encoded = EncryptedMessageContentCodec.encodeMedia(
            media = envelope,
            caption = "Look at this",
        )
        val decoded = EncryptedMessageContentCodec.decode(encoded)
        assertEquals("Look at this", decoded.text)
        assertEquals(envelope, decoded.media)
        assertNull(decoded.replyTo)
    }

    @Test
    fun rejectsGenericFileMimeTypesInMediaEnvelope() {
        val invalid = EncryptedMediaEnvelope(
            kind = "photo",
            mediaId = "0123456789abcdef0123456789abcdef",
            mediaKey = "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA",
            nonce = "BBBBBBBBBBBBBBBB",
            ciphertextHash = "c".repeat(64),
            mimeType = "application/pdf",
            sizeBytes = 1024L,
        )
        assertThrows(IllegalArgumentException::class.java) {
            EncryptedMessageContentCodec.encodeMedia(media = invalid)
        }
    }
}
