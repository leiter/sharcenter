package cut.the.crap.platform

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * Published vectors, plus values computed independently with Apple's CommonCrypto and CryptoKit —
 * the libraries the iOS implementation will use. If these hold here and in the iOS suite, a file
 * written on one platform opens on the other (`doc/IDENTITY_IOS_PLAN.md` E2).
 */
class JvmSymmetricCryptoTest {

    private val crypto = JvmSymmetricCrypto()

    @Test
    fun `PBKDF2-HMAC-SHA256 matches RFC 7914 section 11`() {
        val derived = crypto.pbkdf2Sha256("passwd".encodeToByteArray(), "salt".encodeToByteArray(), 1, 64)
        assertEquals(
            "55ac046e56e3089fec1691c22544b605f94185216dde0465e68b9d57c20dacbc" +
                "49ca9cccf179b645991664b39d77ef317c71b845b1e30bd509112041d3a19783",
            derived.toHex(),
        )
    }

    @Test
    fun `a non-ASCII password derives what CommonCrypto derives from its UTF-8 bytes`() {
        val derived = crypto.pbkdf2Sha256(
            "Grüße aus Köln!".encodeToByteArray(),
            "000102030405060708090a0b0c0d0e0f".hexToBytes(),
            1000,
            32,
        )
        assertEquals("a1ce9b9c74394b434f2386db03b24b0a4cc187248f45b983893adcc2b12edf0f", derived.toHex())
    }

    @Test
    fun `AES-256-GCM matches the GCM specification's test case 16`() {
        val sealed = crypto.aesGcmSeal(TC16_KEY, TC16_NONCE, TC16_PLAINTEXT, TC16_AAD)
        assertEquals(TC16_CIPHERTEXT_AND_TAG, sealed.toHex())
        assertContentEquals(TC16_PLAINTEXT, crypto.aesGcmOpen(TC16_KEY, TC16_NONCE, sealed, TC16_AAD))
    }

    @Test
    fun `tampering, a wrong key or wrong associated data return null instead of throwing`() {
        val sealed = TC16_CIPHERTEXT_AND_TAG.hexToBytes()
        val flipped = sealed.copyOf().also { it[0] = (it[0].toInt() xor 1).toByte() }
        val wrongKey = TC16_KEY.copyOf().also { it[31] = (it[31].toInt() xor 1).toByte() }

        assertNull(crypto.aesGcmOpen(TC16_KEY, TC16_NONCE, flipped, TC16_AAD))
        assertNull(crypto.aesGcmOpen(wrongKey, TC16_NONCE, sealed, TC16_AAD))
        assertNull(crypto.aesGcmOpen(TC16_KEY, TC16_NONCE, sealed, "other".encodeToByteArray()))
        assertNull(crypto.aesGcmOpen(TC16_KEY, TC16_NONCE, ByteArray(3), TC16_AAD), "shorter than a tag")
        assertNull(crypto.aesGcmOpen(ByteArray(16), TC16_NONCE, sealed, TC16_AAD), "wrong key size")
    }

    private companion object {
        val TC16_KEY = "feffe9928665731c6d6a8f9467308308feffe9928665731c6d6a8f9467308308".hexToBytes()
        val TC16_NONCE = "cafebabefacedbaddecaf888".hexToBytes()
        val TC16_PLAINTEXT = ("d9313225f88406e5a55909c5aff5269a86a7a9531534f7da2e4c303d8a318a72" +
            "1c3c0c95956809532fcf0e2449a6b525b16aedf5aa0de657ba637b39").hexToBytes()
        val TC16_AAD = "feedfacedeadbeeffeedfacedeadbeefabaddad2".hexToBytes()
        const val TC16_CIPHERTEXT_AND_TAG =
            "522dc1f099567d07f47f37a32a84427d643a8cdcbfe5c0c97598a2bd2555d1aa" +
                "8cb08e48590dbb3da7b08b1056828838c5f61e6393ba7a0abcc9f662" +
                "76fc6ece0f4e1768cddf8853bb2d551b"
    }
}

private fun String.hexToBytes(): ByteArray = chunked(2).map { it.toInt(16).toByte() }.toByteArray()

private fun ByteArray.toHex(): String = joinToString("") { byte ->
    (byte.toInt() and 0xff).toString(16).padStart(2, '0')
}
