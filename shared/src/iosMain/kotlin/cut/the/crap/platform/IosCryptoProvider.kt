@file:OptIn(ExperimentalForeignApi::class)

package cut.the.crap.platform

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.convert
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.usePinned
import platform.CoreCrypto.CCKeyDerivationPBKDF
import platform.CoreCrypto.CC_SHA256
import platform.CoreCrypto.CC_SHA256_DIGEST_LENGTH
import platform.CoreCrypto.kCCPBKDF2
import platform.CoreCrypto.kCCPRFHmacAlgSHA256
import platform.CoreCrypto.kCCSuccess
import platform.Security.SecRandomCopyBytes
import platform.Security.errSecSuccess
import platform.Security.kSecRandomDefault

/**
 * [CryptoProvider] for iOS: random bytes and SHA-256 from the system (Security, CommonCrypto),
 * Ed25519 from CryptoKit through [native].
 *
 * The size checks live here, not in Swift, so the contract of [CryptoProvider] is enforced in one
 * language. CryptoKit's Ed25519 signatures are randomised (valid RFC 8032 signatures, but not the
 * deterministic ones Bouncy Castle makes), which is why the iOS tests verify signatures instead of
 * comparing bytes (`doc/IDENTITY_IOS_PLAN.md` P6). Public keys are deterministic and match exactly.
 */
class IosCryptoProvider(private val native: NativeCrypto) : CryptoProvider {

    override fun randomBytes(size: Int): ByteArray {
        require(size >= 0) { "size must not be negative, was $size" }
        if (size == 0) return ByteArray(0)
        val bytes = ByteArray(size)
        val status = bytes.usePinned { SecRandomCopyBytes(kSecRandomDefault, size.convert(), it.addressOf(0)) }
        // Never fall back to a weaker source: a failing system RNG must stop the caller.
        check(status == errSecSuccess) { "SecRandomCopyBytes failed: $status" }
        return bytes
    }

    override fun sha256(data: ByteArray): ByteArray {
        val digest = ByteArray(CC_SHA256_DIGEST_LENGTH)
        val input = data.orPlaceholder() // addressOf(0) needs an element; length stays 0
        input.usePinned { inPin ->
            digest.usePinned { outPin ->
                CC_SHA256(inPin.addressOf(0), data.size.convert(), outPin.addressOf(0).reinterpret())
            }
        }
        return digest
    }

    override fun ed25519PublicKey(seed: ByteArray): ByteArray {
        requireSeed(seed)
        return native.edPublicKey(seed.toNSData()).toByteArray().also {
            check(it.size == ED25519_PUBLIC_KEY_SIZE) { "CryptoKit returned a ${it.size}-byte public key" }
        }
    }

    override fun ed25519Sign(seed: ByteArray, message: ByteArray): ByteArray {
        requireSeed(seed)
        return native.edSign(seed.toNSData(), message.toNSData()).toByteArray().also {
            check(it.size == ED25519_SIGNATURE_SIZE) { "CryptoKit returned a ${it.size}-byte signature" }
        }
    }

    override fun ed25519Verify(publicKey: ByteArray, message: ByteArray, signature: ByteArray): Boolean {
        if (publicKey.size != ED25519_PUBLIC_KEY_SIZE) return false
        if (signature.size != ED25519_SIGNATURE_SIZE) return false
        return native.edVerify(publicKey.toNSData(), message.toNSData(), signature.toNSData())
    }

    private fun requireSeed(seed: ByteArray) =
        require(seed.size == ED25519_SEED_SIZE) { "Seed must be $ED25519_SEED_SIZE bytes, was ${seed.size}" }
}

/**
 * [SymmetricCrypto] for iOS: PBKDF2 from CommonCrypto (called from Kotlin), AES-GCM from CryptoKit
 * through [native]. Must produce the same bytes as `JvmSymmetricCrypto` — the shared test vector in
 * `IdentityFileTest` and the iOS app tests pin that.
 */
class IosSymmetricCrypto(private val native: NativeCrypto) : SymmetricCrypto {

    override fun pbkdf2Sha256(password: ByteArray, salt: ByteArray, iterations: Int, length: Int): ByteArray {
        require(iterations > 0) { "iterations must be positive, was $iterations" }
        require(length > 0) { "length must be positive, was $length" }
        // Kotlin/Native binds the `const char *password` parameter as String and passes its UTF-8
        // bytes; the length argument below is the byte count, so no terminator is involved.
        // Callers always encode a String to UTF-8 (SymmetricCrypto's contract), so this is
        // lossless — and anything that would not survive the round trip is refused, not altered.
        val text = password.decodeToString()
        require(text.encodeToByteArray().contentEquals(password)) { "password must be valid UTF-8" }
        val out = ByteArray(length)
        val sl = salt.orPlaceholder() // addressOf(0) needs an element; the real length is passed
        val status = sl.usePinned { saltPin ->
            out.usePinned { outPin ->
                CCKeyDerivationPBKDF(
                    kCCPBKDF2,
                    text,
                    password.size.convert(),
                    saltPin.addressOf(0).reinterpret(),
                    salt.size.convert(),
                    kCCPRFHmacAlgSHA256,
                    iterations.convert(),
                    outPin.addressOf(0).reinterpret(),
                    length.convert(),
                )
            }
        }
        check(status == kCCSuccess) { "CCKeyDerivationPBKDF failed: $status" }
        return out
    }

    override fun aesGcmSeal(key: ByteArray, nonce: ByteArray, plaintext: ByteArray, aad: ByteArray): ByteArray {
        require(key.size == AES_256_KEY_SIZE) { "key must be $AES_256_KEY_SIZE bytes, was ${key.size}" }
        require(nonce.size == AES_GCM_NONCE_SIZE) { "nonce must be $AES_GCM_NONCE_SIZE bytes, was ${nonce.size}" }
        return native.gcmSeal(key.toNSData(), nonce.toNSData(), plaintext.toNSData(), aad.toNSData())
            .toByteArray()
            .also { check(it.size == plaintext.size + GCM_TAG_SIZE) { "CryptoKit AES-GCM seal failed" } }
    }

    override fun aesGcmOpen(key: ByteArray, nonce: ByteArray, ciphertext: ByteArray, aad: ByteArray): ByteArray? {
        if (key.size != AES_256_KEY_SIZE || nonce.size != AES_GCM_NONCE_SIZE) return null
        if (ciphertext.size < GCM_TAG_SIZE) return null
        return native.gcmOpen(key.toNSData(), nonce.toNSData(), ciphertext.toNSData(), aad.toNSData())
            ?.toByteArray()
    }

    private companion object {
        const val GCM_TAG_SIZE = 16
    }
}

/** `addressOf(0)` needs an element; callers pass the real (zero) length separately. */
private fun ByteArray.orPlaceholder(): ByteArray = if (isEmpty()) ByteArray(1) else this
