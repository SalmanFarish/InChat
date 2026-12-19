package com.example.inchat.crypto

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class MediaEnvelopeCryptoTest {
    @Test
    fun encryptAndDecryptRoundTripsAndVerifiesHash() {
        val original = "sample-webp-image-bytes".encodeToByteArray()
        val encrypted = MediaEnvelopeCrypto.encrypt(original)

        assertNotEquals(original.toList(), encrypted.ciphertext.toList())
        assertEquals(64, encrypted.ciphertextSha256Hex.length)

        val decrypted = MediaEnvelopeCrypto.decrypt(
            ciphertext = encrypted.ciphertext,
            mediaKeyBase64 = encrypted.mediaKeyBase64,
            nonceBase64 = encrypted.nonceBase64,
            expectedSha256Hex = encrypted.ciphertextSha256Hex,
        )
        assertArrayEquals(original, decrypted)
    }

    @Test
    fun rejectsTamperedCiphertextViaSha256BeforeDecrypting() {
        val encrypted = MediaEnvelopeCrypto.encrypt("voice-note-bytes".encodeToByteArray())
        val tampered = encrypted.ciphertext.copyOf()
        tampered[0] = (tampered[0].toInt() xor 0x01).toByte()

        assertThrows(SecurityException::class.java) {
            MediaEnvelopeCrypto.decrypt(
                ciphertext = tampered,
                mediaKeyBase64 = encrypted.mediaKeyBase64,
                nonceBase64 = encrypted.nonceBase64,
                expectedSha256Hex = encrypted.ciphertextSha256Hex,
            )
        }
    }
}
