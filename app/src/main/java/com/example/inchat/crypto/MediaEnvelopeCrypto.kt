package com.example.inchat.crypto

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

internal data class EncryptedMediaPayload(
    val ciphertext: ByteArray,
    val mediaKeyBase64: String,
    val nonceBase64: String,
    val ciphertextSha256Hex: String,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is EncryptedMediaPayload) return false
        return ciphertext.contentEquals(other.ciphertext) &&
            mediaKeyBase64 == other.mediaKeyBase64 &&
            nonceBase64 == other.nonceBase64 &&
            ciphertextSha256Hex == other.ciphertextSha256Hex
    }

    override fun hashCode(): Int {
        var result = ciphertext.contentHashCode()
        result = 31 * result + mediaKeyBase64.hashCode()
        result = 31 * result + nonceBase64.hashCode()
        result = 31 * result + ciphertextSha256Hex.hashCode()
        return result
    }
}

/**
 * Per-attachment symmetric AEAD encryption (AES-256-GCM + SHA-256 integrity).
 * Keys and nonces are generated fresh for every upload and only ever travel
 * inside Olm/Megolm end-to-end encrypted message envelopes.
 */
internal object MediaEnvelopeCrypto {
    private const val ALGORITHM = "AES/GCM/NoPadding"
    private const val KEY_BYTES = 32
    private const val NONCE_BYTES = 12
    private const val TAG_BITS = 128
    const val MAX_PLAINTEXT_BYTES = 24 * 1024 * 1024 - 16

    private val secureRandom = SecureRandom()

    fun encrypt(plaintext: ByteArray): EncryptedMediaPayload {
        require(plaintext.isNotEmpty()) { "Media plaintext cannot be empty." }
        require(plaintext.size <= MAX_PLAINTEXT_BYTES) {
            "Media plaintext exceeds maximum allowed size."
        }

        val keyBytes = ByteArray(KEY_BYTES).also { secureRandom.nextBytes(it) }
        val nonceBytes = ByteArray(NONCE_BYTES).also { secureRandom.nextBytes(it) }

        val cipher = Cipher.getInstance(ALGORITHM)
        cipher.init(
            Cipher.ENCRYPT_MODE,
            SecretKeySpec(keyBytes, "AES"),
            GCMParameterSpec(TAG_BITS, nonceBytes),
        )
        val ciphertext = cipher.doFinal(plaintext)
        val sha256Hex = sha256Hex(ciphertext)

        val encoder = Base64.getEncoder().withoutPadding()
        return EncryptedMediaPayload(
            ciphertext = ciphertext,
            mediaKeyBase64 = encoder.encodeToString(keyBytes),
            nonceBase64 = encoder.encodeToString(nonceBytes),
            ciphertextSha256Hex = sha256Hex,
        )
    }

    fun decrypt(
        ciphertext: ByteArray,
        mediaKeyBase64: String,
        nonceBase64: String,
        expectedSha256Hex: String,
    ): ByteArray {
        require(ciphertext.size >= 16) { "Encrypted media blob is too short." }
        val normalizedExpected = expectedSha256Hex.trim().lowercase()
        require(normalizedExpected.length == 64 && normalizedExpected.all { it in '0'..'9' || it in 'a'..'f' }) {
            "Invalid ciphertext SHA-256 hash."
        }

        val actualHash = sha256Bytes(ciphertext)
        val expectedHash = hexToBytes(normalizedExpected)
        if (!MessageDigest.isEqual(actualHash, expectedHash)) {
            throw SecurityException("Encrypted media failed SHA-256 integrity verification.")
        }

        val decoder = Base64.getDecoder()
        val keyBytes = decoder.decode(mediaKeyBase64)
        val nonceBytes = decoder.decode(nonceBase64)
        require(keyBytes.size == KEY_BYTES) { "Invalid media encryption key length." }
        require(nonceBytes.size == NONCE_BYTES) { "Invalid media encryption nonce length." }

        val cipher = Cipher.getInstance(ALGORITHM)
        cipher.init(
            Cipher.DECRYPT_MODE,
            SecretKeySpec(keyBytes, "AES"),
            GCMParameterSpec(TAG_BITS, nonceBytes),
        )
        return cipher.doFinal(ciphertext)
    }

    /**
     * Decrypts an incomplete prefix of an AES-256-GCM ciphertext for offline
     * partial video preview using the GCM payload counter (J0 + 1 = nonce || 2).
     * Never treat the output as authenticated/verified media.
     */
    fun decryptPartialPrefix(
        partialCiphertext: ByteArray,
        mediaKeyBase64: String,
        nonceBase64: String,
    ): ByteArray? = runCatching {
        if (partialCiphertext.size < 1024) return@runCatching null
        val decoder = Base64.getDecoder()
        val keyBytes = decoder.decode(mediaKeyBase64)
        val nonceBytes = decoder.decode(nonceBase64)
        if (keyBytes.size != KEY_BYTES || nonceBytes.size != NONCE_BYTES) return@runCatching null

        val ctrIv = ByteArray(16)
        System.arraycopy(nonceBytes, 0, ctrIv, 0, NONCE_BYTES)
        ctrIv[15] = 2

        val cipher = Cipher.getInstance("AES/CTR/NoPadding")
        cipher.init(
            Cipher.DECRYPT_MODE,
            SecretKeySpec(keyBytes, "AES"),
            IvParameterSpec(ctrIv),
        )
        cipher.doFinal(partialCiphertext)
    }.getOrNull()

    fun sha256Hex(bytes: ByteArray): String =
        sha256Bytes(bytes).joinToString("") { "%02x".format(it) }

    private fun sha256Bytes(bytes: ByteArray): ByteArray =
        MessageDigest.getInstance("SHA-256").digest(bytes)

    private fun hexToBytes(hex: String): ByteArray {
        val out = ByteArray(hex.length / 2)
        for (i in out.indices) {
            val high = hex[i * 2].digitToInt(16)
            val low = hex[i * 2 + 1].digitToInt(16)
            out[i] = ((high shl 4) or low).toByte()
        }
        return out
    }
}
