package com.example.inchat.crypto

import com.example.inchat.data.model.ReplyTo
import org.json.JSONObject
import java.nio.charset.StandardCharsets

internal data class EncryptedMediaEnvelope(
    val kind: String,
    val mediaId: String,
    val mediaKey: String,
    val nonce: String,
    val ciphertextHash: String,
    val mimeType: String,
    val sizeBytes: Long,
    val durationMs: Long = 0L,
    val width: Int = 0,
    val height: Int = 0,
    val thumbBase64: String = "",
    val viewOnce: Boolean = false,
    val fileName: String = "",
) {
    companion object {
        val ALLOWED_MIME_TYPES: Map<String, Set<String>> = mapOf(
            "photo" to setOf("image/webp", "image/jpeg", "image/png", "image/gif"),
            "audio" to setOf("audio/mp4", "audio/aac", "audio/ogg"),
            "video" to setOf("video/mp4"),
        )
        private val GENERIC_MIME_PATTERN = Regex("[a-z0-9.+_-]+/[a-z0-9.+_-]+")
        private val MEDIA_ID_PATTERN = Regex("[A-Za-z0-9_-]{16,128}")
        private val SHA256_PATTERN = Regex("[a-f0-9]{64}")
        private const val MAX_SIZE_BYTES = 24L * 1024L * 1024L
        private const val MAX_THUMB_BASE64_CHARS = 8192
        private const val MAX_FILE_NAME_CHARS = 256

        fun validate(envelope: EncryptedMediaEnvelope) {
            if (envelope.kind == "file") {
                val cleanMime = envelope.mimeType.lowercase().trim()
                require(cleanMime.length <= 128 && GENERIC_MIME_PATTERN.matches(cleanMime)) {
                    "Unsupported document MIME type '${envelope.mimeType}'"
                }
            } else {
                val allowedMimes = ALLOWED_MIME_TYPES[envelope.kind]
                    ?: throw IllegalArgumentException("Unsupported media kind: ${envelope.kind}")
                require(envelope.mimeType in allowedMimes) {
                    "Unsupported MIME type '${envelope.mimeType}' for kind '${envelope.kind}'"
                }
            }
            require(MEDIA_ID_PATTERN.matches(envelope.mediaId)) { "Invalid mediaId" }
            require(envelope.mediaKey.isNotBlank() && envelope.mediaKey.length <= 128) {
                "Invalid mediaKey"
            }
            require(envelope.nonce.isNotBlank() && envelope.nonce.length <= 128) {
                "Invalid nonce"
            }
            require(SHA256_PATTERN.matches(envelope.ciphertextHash)) {
                "Invalid ciphertextHash"
            }
            require(envelope.sizeBytes in 1L..MAX_SIZE_BYTES) {
                "Media sizeBytes out of bounds"
            }
            require(envelope.durationMs >= 0L && envelope.width >= 0 && envelope.height >= 0) {
                "Media dimensions/duration cannot be negative"
            }
            require(envelope.thumbBase64.length <= MAX_THUMB_BASE64_CHARS) {
                "Media thumbnail exceeds size limit"
            }
            require(envelope.fileName.length <= MAX_FILE_NAME_CHARS) {
                "Document fileName exceeds size limit"
            }
            if (envelope.viewOnce) {
                require(envelope.kind == "photo" || envelope.kind == "video") {
                    "View-once is only supported for photos and videos"
                }
            }
        }
    }
}

/** Reply, media, and control metadata are serialized inside the existing E2EE body. */
internal data class DecodedEncryptedMessageContent(
    val text: String,
    val replyTo: ReplyTo?,
    val media: EncryptedMediaEnvelope? = null,
    val forwarded: Boolean = false,
    val controlType: String? = null,
    val controlTimerMs: Long = 0L,
    val controlTargetMessageId: String? = null,
)

internal object EncryptedMessageContentCodec {
    private const val PREFIX = "inchat.e2ee.content.v1:"
    private const val SCHEMA_VERSION = 1
    private const val MAX_CONTENT_BYTES = 64 * 1024
    private const val MAX_QUOTED_TEXT_CHARS = 4096
    private const val MAX_NICKNAME_CHARS = 128
    private val ID = Regex("[A-Za-z0-9_-]{1,128}")
    private val FIELDS = setOf("schemaVersion", "type", "text", "replyTo")
    private val FIELDS_WITH_FORWARDED = FIELDS + "forwarded"
    private val FORWARDED_TEXT_FIELDS = setOf("schemaVersion", "type", "text", "forwarded")
    private val MEDIA_FIELDS = setOf(
        "schemaVersion",
        "type",
        "text",
        "media",
    )
    private val MEDIA_FIELDS_WITH_REPLY = MEDIA_FIELDS + "replyTo"
    private val MEDIA_FIELDS_WITH_FORWARDED = MEDIA_FIELDS + "forwarded"
    private val MEDIA_FIELDS_WITH_REPLY_AND_FORWARDED = MEDIA_FIELDS_WITH_REPLY + "forwarded"
    private val MEDIA_ENVELOPE_FIELDS = setOf(
        "kind",
        "mediaId",
        "mediaKey",
        "nonce",
        "ciphertextHash",
        "mimeType",
        "sizeBytes",
        "durationMs",
        "width",
        "height",
    )
    private val MEDIA_ENVELOPE_OPTIONAL_FIELDS = setOf("thumbBase64", "viewOnce", "fileName")
    private val REPLY_FIELDS = setOf("messageId", "senderId", "senderNickname", "text")

    fun encode(
        text: String,
        replyTo: ReplyTo?,
        currentUserId: String,
        currentUserNickname: String,
        forwarded: Boolean = false,
    ): String {
        require(text.isNotBlank()) { "Encrypted message text cannot be empty" }
        if (replyTo == null && !forwarded) return text
        val root = if (replyTo == null) {
            JSONObject()
                .put("schemaVersion", SCHEMA_VERSION)
                .put("type", "forwarded_text")
                .put("text", text)
                .put("forwarded", true)
        } else {
            val reply = buildReplyJson(replyTo, currentUserId, currentUserNickname)
            JSONObject()
                .put("schemaVersion", SCHEMA_VERSION)
                .put("type", "text_with_reply")
                .put("text", text)
                .put("replyTo", reply)
                .apply {
                    if (forwarded) put("forwarded", true)
                }
        }
        val encoded = PREFIX + root.toString()
        require(encoded.toByteArray(StandardCharsets.UTF_8).size <= MAX_CONTENT_BYTES) {
            "Encrypted message content exceeds the size limit"
        }
        return encoded
    }

    fun encodeMedia(
        media: EncryptedMediaEnvelope,
        caption: String = "",
        replyTo: ReplyTo? = null,
        currentUserId: String = "",
        currentUserNickname: String = "",
        forwarded: Boolean = false,
    ): String {
        EncryptedMediaEnvelope.validate(media)
        val cleanCaption = caption.trim()
        require(cleanCaption.length <= MAX_QUOTED_TEXT_CHARS) { "Caption is too long" }

        val mediaJson = JSONObject()
            .put("kind", media.kind)
            .put("mediaId", media.mediaId)
            .put("mediaKey", media.mediaKey)
            .put("nonce", media.nonce)
            .put("ciphertextHash", media.ciphertextHash)
            .put("mimeType", media.mimeType)
            .put("sizeBytes", media.sizeBytes)
            .put("durationMs", media.durationMs)
            .put("width", media.width)
            .put("height", media.height)
            .apply {
                if (media.thumbBase64.isNotBlank() && !media.viewOnce) {
                    put("thumbBase64", media.thumbBase64)
                }
                if (media.viewOnce) {
                    put("viewOnce", true)
                }
                if (media.fileName.isNotBlank()) {
                    put("fileName", media.fileName)
                }
            }

        val root = JSONObject()
            .put("schemaVersion", SCHEMA_VERSION)
            .put("type", "media")
            .put("text", cleanCaption)
            .put("media", mediaJson)

        if (replyTo != null) {
            root.put("replyTo", buildReplyJson(replyTo, currentUserId, currentUserNickname))
        }
        if (forwarded) {
            root.put("forwarded", true)
        }

        val encoded = PREFIX + root.toString()
        require(encoded.toByteArray(StandardCharsets.UTF_8).size <= MAX_CONTENT_BYTES) {
            "Encrypted message content exceeds the size limit"
        }
        return encoded
    }

    fun encodeDisappearingTimer(
        timerMs: Long,
        fallbackText: String,
    ): String {
        val root = JSONObject()
            .put("schemaVersion", SCHEMA_VERSION)
            .put("type", "disappearing_timer")
            .put("timerMs", timerMs.coerceAtLeast(0L))
            .put("text", fallbackText)
        return PREFIX + root.toString()
    }

    fun encodePinMessage(
        targetMessageId: String,
        fallbackText: String,
    ): String {
        val root = JSONObject()
            .put("schemaVersion", SCHEMA_VERSION)
            .put("type", "pin_message")
            .put("targetMessageId", targetMessageId.trim())
            .put("text", fallbackText)
        return PREFIX + root.toString()
    }

    fun encodeReaction(emoji: String): String {
        val cleanEmoji = emoji.trim()
        require(cleanEmoji.isNotEmpty() && cleanEmoji.length <= 32) {
            "Reaction emoji is invalid"
        }
        val root = JSONObject()
            .put("schemaVersion", SCHEMA_VERSION)
            .put("type", "reaction")
            .put("emoji", cleanEmoji)
        return PREFIX + root.toString()
    }

    fun decodeReaction(content: String): String? {
        if (!content.startsWith(PREFIX)) return null
        if (content.toByteArray(StandardCharsets.UTF_8).size > MAX_CONTENT_BYTES) return null
        return runCatching {
            val json = JSONObject(content.removePrefix(PREFIX))
            require(json.opt("schemaVersion") == SCHEMA_VERSION)
            require(json.opt("type") == "reaction")
            val emoji = (json.opt("emoji") as? String)?.trim().orEmpty()
            require(emoji.isNotEmpty() && emoji.length <= 32)
            emoji
        }.getOrNull()
    }

    fun decode(content: String): DecodedEncryptedMessageContent {
        if (!content.startsWith(PREFIX)) return DecodedEncryptedMessageContent(content, null, null)
        if (content.toByteArray(StandardCharsets.UTF_8).size > MAX_CONTENT_BYTES) {
            return DecodedEncryptedMessageContent(content, null, null)
        }
        return try {
            val json = JSONObject(content.removePrefix(PREFIX))
            require(json.opt("schemaVersion") == SCHEMA_VERSION) {
                "Unsupported encrypted message content version"
            }
            when (json.opt("type")) {
                "text_with_reply" -> decodeTextWithReply(json)
                "forwarded_text" -> decodeForwardedText(json)
                "media" -> decodeMediaEnvelope(json)
                "disappearing_timer" -> DecodedEncryptedMessageContent(
                    text = json.optString("text", ""),
                    replyTo = null,
                    media = null,
                    controlType = "disappearing_timer",
                    controlTimerMs = json.optLong("timerMs", 0L).coerceAtLeast(0L),
                )
                "pin_message" -> DecodedEncryptedMessageContent(
                    text = json.optString("text", ""),
                    replyTo = null,
                    media = null,
                    controlType = "pin_message",
                    controlTargetMessageId = json.optString("targetMessageId", "").trim(),
                )
                else -> throw IllegalArgumentException("Unsupported encrypted message content type")
            }
        } catch (_: Exception) {
            // A malformed marker must not crash the whole conversation timeline.
            DecodedEncryptedMessageContent(content, null, null)
        }
    }

    private fun buildReplyJson(
        replyTo: ReplyTo,
        currentUserId: String,
        currentUserNickname: String,
    ): JSONObject {
        require(ID.matches(currentUserId)) { "Reply sender account ID is invalid" }
        require(ID.matches(replyTo.messageId)) { "Reply target message ID is invalid" }
        require(ID.matches(replyTo.senderId)) { "Reply target sender ID is invalid" }
        require(replyTo.text.isNotBlank() && replyTo.text.length <= MAX_QUOTED_TEXT_CHARS) {
            "Reply quote is empty or too long"
        }
        val nickname = (if (replyTo.senderId == currentUserId) {
            currentUserNickname
        } else {
            replyTo.senderNickname
        }).trim()
        require(nickname.isNotBlank() && nickname.length <= MAX_NICKNAME_CHARS) {
            "Reply target nickname is invalid"
        }
        return JSONObject()
            .put("messageId", replyTo.messageId)
            .put("senderId", replyTo.senderId)
            .put("senderNickname", nickname)
            .put("text", replyTo.text)
    }

    private fun parseReplyJson(replyJson: JSONObject): ReplyTo {
        require(replyJson.keys().asSequence().toSet() == REPLY_FIELDS) {
            "Encrypted reply metadata has missing or unknown fields"
        }
        fun stringField(name: String): String = replyJson.opt(name) as? String
            ?: throw IllegalArgumentException("Encrypted reply field '$name' is invalid")
        val reply = ReplyTo(
            messageId = stringField("messageId"),
            senderId = stringField("senderId"),
            senderNickname = stringField("senderNickname"),
            text = stringField("text"),
        )
        require(ID.matches(reply.messageId) && ID.matches(reply.senderId)) {
            "Encrypted reply identity is invalid"
        }
        require(reply.senderNickname.isNotBlank() && reply.senderNickname.length <= MAX_NICKNAME_CHARS) {
            "Encrypted reply nickname is invalid"
        }
        require(reply.text.isNotBlank() && reply.text.length <= MAX_QUOTED_TEXT_CHARS) {
            "Encrypted reply quote is invalid"
        }
        return reply
    }

    private fun decodeTextWithReply(json: JSONObject): DecodedEncryptedMessageContent {
        val keys = json.keys().asSequence().toSet()
        require(keys == FIELDS || keys == FIELDS_WITH_FORWARDED) {
            "Encrypted message content has missing or unknown fields"
        }
        val text = json.opt("text") as? String
            ?: throw IllegalArgumentException("Encrypted message text is invalid")
        require(text.isNotBlank()) { "Encrypted message text cannot be empty" }
        val replyJson = json.optJSONObject("replyTo")
            ?: throw IllegalArgumentException("Encrypted reply metadata is missing")
        val forwarded = if (json.has("forwarded")) {
            json.opt("forwarded") as? Boolean
                ?: throw IllegalArgumentException("Encrypted forwarded flag is invalid")
        } else {
            false
        }
        return DecodedEncryptedMessageContent(text, parseReplyJson(replyJson), null, forwarded)
    }

    private fun decodeForwardedText(json: JSONObject): DecodedEncryptedMessageContent {
        require(json.keys().asSequence().toSet() == FORWARDED_TEXT_FIELDS) {
            "Encrypted forwarded text has missing or unknown fields"
        }
        val text = json.opt("text") as? String
            ?: throw IllegalArgumentException("Encrypted message text is invalid")
        require(text.isNotBlank()) { "Encrypted message text cannot be empty" }
        val forwarded = json.opt("forwarded") as? Boolean
            ?: throw IllegalArgumentException("Encrypted forwarded flag is invalid")
        require(forwarded) { "Forwarded flag must be true" }
        return DecodedEncryptedMessageContent(text, null, null, true)
    }

    private fun decodeMediaEnvelope(json: JSONObject): DecodedEncryptedMessageContent {
        val keys = json.keys().asSequence().toSet()
        require(
            keys == MEDIA_FIELDS ||
                keys == MEDIA_FIELDS_WITH_REPLY ||
                keys == MEDIA_FIELDS_WITH_FORWARDED ||
                keys == MEDIA_FIELDS_WITH_REPLY_AND_FORWARDED
        ) {
            "Encrypted media message has missing or unknown fields"
        }
        val forwarded = if (json.has("forwarded")) {
            json.opt("forwarded") as? Boolean
                ?: throw IllegalArgumentException("Encrypted forwarded flag is invalid")
        } else {
            false
        }
        val caption = json.opt("text") as? String
            ?: throw IllegalArgumentException("Encrypted media caption is invalid")
        require(caption.length <= MAX_QUOTED_TEXT_CHARS) { "Encrypted media caption is too long" }

        val mediaJson = json.optJSONObject("media")
            ?: throw IllegalArgumentException("Encrypted media envelope is missing")
        val mediaKeys = mediaJson.keys().asSequence().toSet()
        require(
            mediaKeys.containsAll(MEDIA_ENVELOPE_FIELDS) &&
                (mediaKeys - MEDIA_ENVELOPE_FIELDS).all { it in MEDIA_ENVELOPE_OPTIONAL_FIELDS }
        ) {
            "Encrypted media envelope has missing or unknown fields"
        }

        val thumbBase64 = if (mediaJson.has("thumbBase64")) {
            mediaJson.opt("thumbBase64") as? String
                ?: throw IllegalArgumentException("Encrypted media thumbnail is invalid")
        } else {
            ""
        }
        val viewOnce = if (mediaJson.has("viewOnce")) {
            mediaJson.opt("viewOnce") as? Boolean
                ?: throw IllegalArgumentException("Encrypted media viewOnce flag is invalid")
        } else {
            false
        }
        val fileName = if (mediaJson.has("fileName")) {
            mediaJson.opt("fileName") as? String
                ?: throw IllegalArgumentException("Encrypted media fileName is invalid")
        } else {
            ""
        }

        val envelope = EncryptedMediaEnvelope(
            kind = mediaJson.opt("kind") as? String ?: "",
            mediaId = mediaJson.opt("mediaId") as? String ?: "",
            mediaKey = mediaJson.opt("mediaKey") as? String ?: "",
            nonce = mediaJson.opt("nonce") as? String ?: "",
            ciphertextHash = mediaJson.opt("ciphertextHash") as? String ?: "",
            mimeType = mediaJson.opt("mimeType") as? String ?: "",
            sizeBytes = (mediaJson.opt("sizeBytes") as? Number)?.toLong() ?: -1L,
            durationMs = (mediaJson.opt("durationMs") as? Number)?.toLong() ?: -1L,
            width = (mediaJson.opt("width") as? Number)?.toInt() ?: -1,
            height = (mediaJson.opt("height") as? Number)?.toInt() ?: -1,
            thumbBase64 = if (viewOnce) "" else thumbBase64,
            viewOnce = viewOnce,
            fileName = fileName,
        )
        EncryptedMediaEnvelope.validate(envelope)

        val reply = if (json.has("replyTo")) {
            val replyJson = json.optJSONObject("replyTo")
                ?: throw IllegalArgumentException("Encrypted reply metadata is missing")
            parseReplyJson(replyJson)
        } else {
            null
        }
        return DecodedEncryptedMessageContent(caption, reply, envelope, forwarded)
    }
}
