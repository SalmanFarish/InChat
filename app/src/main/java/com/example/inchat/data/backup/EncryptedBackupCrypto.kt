package com.example.inchat.data.backup

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets
import java.security.SecureRandom
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

class InvalidBackupPinException(
    message: String = "Incorrect backup PIN. Please check your PIN and try again.",
    val cachedEncryptedBytes: ByteArray? = null,
) : Exception(message)

class CorruptBackupException(
    message: String = "The backup file is damaged or not a valid InChat backup.",
) : Exception(message)

internal object EncryptedBackupCrypto {

    private val MAGIC = "INCHATB1".toByteArray(StandardCharsets.US_ASCII)
    private const val FORMAT_VERSION: Byte = 1
    private const val FORMAT_VERSION_SEAMLESS: Byte = 2
    private const val DEFAULT_PBKDF2_ITERATIONS = 210_000
    private const val SEAMLESS_PBKDF2_ITERATIONS = 60_000
    private const val SALT_BYTES = 16
    private const val IV_BYTES = 12
    private const val GCM_TAG_BITS = 128
    private const val KEY_BITS = 256
    private val secureRandom = SecureRandom()

    fun encryptSeamless(plainUtf8: String, uid: String): ByteArray {
        require(uid.isNotBlank()) { "User ID is required." }

        val compressed = gzip(plainUtf8.toByteArray(StandardCharsets.UTF_8))
        val salt = ByteArray(SALT_BYTES).also { secureRandom.nextBytes(it) }
        val iv = ByteArray(IV_BYTES).also { secureRandom.nextBytes(it) }
        val key = deriveKey("inchat-seamless-backup-v2|$uid", salt, SEAMLESS_PBKDF2_ITERATIONS)

        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        cipher.updateAAD("inchat-drive-backup-v2|$uid".toByteArray(StandardCharsets.UTF_8))
        val ciphertext = cipher.doFinal(compressed)

        val headerSize = MAGIC.size + 1 + 4 + SALT_BYTES + IV_BYTES
        val buffer = ByteBuffer.allocate(headerSize + ciphertext.size)
        buffer.put(MAGIC)
        buffer.put(FORMAT_VERSION_SEAMLESS)
        buffer.putInt(SEAMLESS_PBKDF2_ITERATIONS)
        buffer.put(salt)
        buffer.put(iv)
        buffer.put(ciphertext)
        return buffer.array()
    }

    fun encrypt(plainUtf8: String, pin: String, uid: String): ByteArray {
        require(pin.length >= 6) { "Backup PIN must be at least 6 characters." }
        require(uid.isNotBlank()) { "User ID is required." }

        val compressed = gzip(plainUtf8.toByteArray(StandardCharsets.UTF_8))
        val salt = ByteArray(SALT_BYTES).also { secureRandom.nextBytes(it) }
        val iv = ByteArray(IV_BYTES).also { secureRandom.nextBytes(it) }
        val key = deriveKey(pin, salt, DEFAULT_PBKDF2_ITERATIONS)

        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        cipher.updateAAD("inchat-drive-backup-v1|$uid".toByteArray(StandardCharsets.UTF_8))
        val ciphertext = cipher.doFinal(compressed)

        val headerSize = MAGIC.size + 1 + 4 + SALT_BYTES + IV_BYTES
        val buffer = ByteBuffer.allocate(headerSize + ciphertext.size)
        buffer.put(MAGIC)
        buffer.put(FORMAT_VERSION)
        buffer.putInt(DEFAULT_PBKDF2_ITERATIONS)
        buffer.put(salt)
        buffer.put(iv)
        buffer.put(ciphertext)
        return buffer.array()
    }

    fun decrypt(envelope: ByteArray, pin: String = "", uid: String): String {
        val minSize = MAGIC.size + 1 + 4 + SALT_BYTES + IV_BYTES + 16
        if (envelope.size < minSize) throw CorruptBackupException()

        val buffer = ByteBuffer.wrap(envelope)
        val magic = ByteArray(MAGIC.size)
        buffer.get(magic)
        if (!magic.contentEquals(MAGIC)) throw CorruptBackupException()

        val version = buffer.get()
        if (version != FORMAT_VERSION && version != FORMAT_VERSION_SEAMLESS) {
            throw CorruptBackupException("This backup was created by a newer version of InChat.")
        }

        val iterations = buffer.int
        if (iterations < 10_000 || iterations > 2_000_000) {
            throw CorruptBackupException()
        }

        val salt = ByteArray(SALT_BYTES).also { buffer.get(it) }
        val iv = ByteArray(IV_BYTES).also { buffer.get(it) }
        val ciphertext = ByteArray(buffer.remaining()).also { buffer.get(it) }

        val plainCompressed = if (version == FORMAT_VERSION_SEAMLESS) {
            val key = deriveKey("inchat-seamless-backup-v2|$uid", salt, iterations)
            try {
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
                cipher.updateAAD("inchat-drive-backup-v2|$uid".toByteArray(StandardCharsets.UTF_8))
                cipher.doFinal(ciphertext)
            } catch (_: AEADBadTagException) {
                throw CorruptBackupException("This backup belongs to a different account or is damaged.")
            }
        } else {
            if (pin.isBlank()) {
                throw InvalidBackupPinException("This older backup requires your backup PIN.")
            }
            val key = deriveKey(pin, salt, iterations)
            try {
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
                cipher.updateAAD("inchat-drive-backup-v1|$uid".toByteArray(StandardCharsets.UTF_8))
                cipher.doFinal(ciphertext)
            } catch (_: AEADBadTagException) {
                throw InvalidBackupPinException()
            }
        }

        val uncompressed = gunzip(plainCompressed)
        return String(uncompressed, StandardCharsets.UTF_8)
    }

    private fun deriveKey(pin: String, salt: ByteArray, iterations: Int): SecretKeySpec {
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val spec = PBEKeySpec(pin.toCharArray(), salt, iterations, KEY_BITS)
        return try {
            val bytes = factory.generateSecret(spec).encoded
            SecretKeySpec(bytes, "AES")
        } finally {
            spec.clearPassword()
        }
    }

    private fun gzip(input: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        GZIPOutputStream(out).use { it.write(input) }
        return out.toByteArray()
    }

    private fun gunzip(input: ByteArray): ByteArray {
        return GZIPInputStream(ByteArrayInputStream(input)).use { it.readBytes() }
    }
}
