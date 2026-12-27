package cut.the.crap.platform

import platform.Foundation.NSData
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The Kotlin half of the iOS crypto (`doc/IDENTITY_IOS_PLAN.md` T6, E2): CommonCrypto, Security,
 * and the checks around the CryptoKit bridge. CryptoKit itself is Swift and is exercised by the
 * Xcode test target (`iosApp/iosAppTests`), which cannot run from Gradle.
 */
class IosCryptoTest {

    /** Records calls; answers with whatever sizes it is told to, so the checks can be hit. */
    private class FakeNative(
        val publicKeySize: Int = ED25519_PUBLIC_KEY_SIZE,
        val signatureSize: Int = ED25519_SIGNATURE_SIZE,
    ) : NativeCrypto {
        var calls = 0
        override fun edPublicKey(seed: NSData): NSData { calls++; return ByteArray(publicKeySize).toNSData() }
        override fun edSign(seed: NSData, message: NSData): NSData { calls++; return ByteArray(signatureSize).toNSData() }
        override fun edVerify(publicKey: NSData, message: NSData, signature: NSData): Boolean { calls++; return true }
        override fun gcmSeal(key: NSData, nonce: NSData, plaintext: NSData, aad: NSData): NSData {
            calls++; return ByteArray(plaintext.length.toInt() + 16).toNSData()
        }
        override fun gcmOpen(key: NSData, nonce: NSData, ciphertext: NSData, aad: NSData): NSData? { calls++; return null }
    }

    private val native = FakeNative()
    private val crypto = IosCryptoProvider(native)
    private val symmetric = IosSymmetricCrypto(native)

    @Test
    fun sha256MatchesTheFipsExamples() {
        assertEquals("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855", crypto.sha256(ByteArray(0)).toHex())
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", crypto.sha256("abc".encodeToByteArray()).toHex())
    }

    @Test
    fun randomBytesHaveTheAskedSizeAndDiffer() {
        assertEquals(0, crypto.randomBytes(0).size)
        val a = crypto.randomBytes(32)
        val b = crypto.randomBytes(32)
        assertEquals(32, a.size)
        assertFalse(a.contentEquals(b))
    }

    @Test
    fun ed25519SizesAreCheckedBeforeAndAfterTheBridge() {
        assertFailsWith<IllegalArgumentException> { crypto.ed25519PublicKey(ByteArray(31)) }
        assertFailsWith<IllegalArgumentException> { crypto.ed25519Sign(ByteArray(33), ByteArray(1)) }
        assertEquals(0, native.calls, "a bad seed never reaches Swift")

        assertFailsWith<IllegalStateException> { IosCryptoProvider(FakeNative(publicKeySize = 0)).ed25519PublicKey(ByteArray(32)) }
        assertFailsWith<IllegalStateException> { IosCryptoProvider(FakeNative(signatureSize = 0)).ed25519Sign(ByteArray(32), ByteArray(1)) }
    }

    @Test
    fun malformedVerifyInputIsFalseWithoutCallingSwift() {
        assertFalse(crypto.ed25519Verify(ByteArray(31), ByteArray(1), ByteArray(64)))
        assertFalse(crypto.ed25519Verify(ByteArray(32), ByteArray(1), ByteArray(63)))
        assertEquals(0, native.calls)
        assertTrue(crypto.ed25519Verify(ByteArray(32), ByteArray(1), ByteArray(64)))
    }

    @Test
    fun pbkdf2MatchesRfc7914() {
        val derived = symmetric.pbkdf2Sha256("passwd".encodeToByteArray(), "salt".encodeToByteArray(), 1, 64)
        assertEquals(
            "55ac046e56e3089fec1691c22544b605f94185216dde0465e68b9d57c20dacbc" +
                "49ca9cccf179b645991664b39d77ef317c71b845b1e30bd509112041d3a19783",
            derived.toHex(),
        )
    }

    @Test
    fun pbkdf2OfANonAsciiPasswordMatchesTheJvm() {
        // Same vector as JvmSymmetricCryptoTest: the file must open on both sides.
        val derived = symmetric.pbkdf2Sha256(
            "Grüße aus Köln!".encodeToByteArray(),
            "000102030405060708090a0b0c0d0e0f".hexToBytes(),
            1000,
            32,
        )
        assertEquals("a1ce9b9c74394b434f2386db03b24b0a4cc187248f45b983893adcc2b12edf0f", derived.toHex())
    }

    @Test
    fun aesGcmRejectsBadSizesWithoutCallingSwift() {
        assertFailsWith<IllegalArgumentException> { symmetric.aesGcmSeal(ByteArray(16), ByteArray(12), ByteArray(1), ByteArray(0)) }
        assertNull(symmetric.aesGcmOpen(ByteArray(32), ByteArray(11), ByteArray(32), ByteArray(0)))
        assertNull(symmetric.aesGcmOpen(ByteArray(32), ByteArray(12), ByteArray(15), ByteArray(0)), "shorter than a tag")
        assertEquals(0, native.calls)
    }

    @Test
    fun nsDataConversionRoundTrips() {
        val bytes = ByteArray(256) { it.toByte() }
        assertContentEquals(bytes, bytes.toNSData().toByteArray())
        assertContentEquals(ByteArray(0), ByteArray(0).toNSData().toByteArray())
    }
}

internal fun String.hexToBytes(): ByteArray = chunked(2).map { it.toInt(16).toByte() }.toByteArray()

internal fun ByteArray.toHex(): String = joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }
