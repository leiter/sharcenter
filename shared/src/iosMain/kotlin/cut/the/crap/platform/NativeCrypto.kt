package cut.the.crap.platform

import platform.Foundation.NSData

/**
 * The CryptoKit operations Kotlin cannot reach itself, implemented in Swift
 * (`iosApp/iosApp/CryptoKitNative.swift`) and handed to [cut.the.crap.setupKoin] at startup.
 *
 * CryptoKit has no Objective-C API, so Kotlin/Native cannot call it directly
 * (`doc/IDENTITY_IOS_PLAN.md` P2/P3). Everything that *is* reachable from Kotlin — random bytes,
 * SHA-256, PBKDF2, the Keychain — stays in Kotlin; this is only Ed25519 and AES-GCM.
 *
 * Deliberately dumb: no size checks, no error types. [IosCryptoProvider] and [IosSymmetricCrypto]
 * validate before calling and check what comes back. `NSData` rather than `ByteArray` because it
 * bridges to Swift `Data` without a copy loop on the Swift side.
 *
 * An implementation must never throw across the bridge (Swift errors do not become Kotlin
 * exceptions; they crash). On failure it returns empty data, `false` or `nil` as documented.
 */
interface NativeCrypto {

    /** The 32-byte public key for a 32-byte RFC 8032 seed; empty on failure. */
    fun edPublicKey(seed: NSData): NSData

    /** A 64-byte detached signature; empty on failure. */
    fun edSign(seed: NSData, message: NSData): NSData

    /** False for a bad signature and for malformed input alike. */
    fun edVerify(publicKey: NSData, message: NSData, signature: NSData): Boolean

    /** AES-256-GCM: ciphertext followed by the 16-byte tag; empty on failure. */
    fun gcmSeal(key: NSData, nonce: NSData, plaintext: NSData, aad: NSData): NSData

    /** The plaintext, or null when authentication fails or the input is malformed. */
    fun gcmOpen(key: NSData, nonce: NSData, ciphertext: NSData, aad: NSData): NSData?
}
