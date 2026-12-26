package cut.the.crap.platform

/**
 * Password-based encryption for the identity file (`doc/IDENTITY_SPEC.md` §6.4,
 * `doc/IDENTITY_IOS_PLAN.md` P9) — the only place key material ever leaves the key store, and
 * only encrypted.
 *
 * Separate from [CryptoProvider] on purpose: that seam is the signing identity, used on every
 * request; this one is used when a user exports or imports a file, and nowhere else.
 *
 * Both operations must be byte-for-byte identical on every platform — a file written on Android
 * has to open on iOS — so the contract is the algorithms, not a library:
 * - [pbkdf2Sha256]: PBKDF2-HMAC-SHA256 (RFC 8018) over the password's **UTF-8 bytes**;
 * - [aesGcmSeal] / [aesGcmOpen]: AES-256-GCM, 12-byte nonce, 16-byte tag appended to the
 *   ciphertext.
 */
interface SymmetricCrypto {

    /** Derives [length] bytes from [password] (UTF-8 encoded by the caller) and [salt]. */
    fun pbkdf2Sha256(password: ByteArray, salt: ByteArray, iterations: Int, length: Int): ByteArray

    /** Encrypts [plaintext]; the result is the ciphertext followed by the 16-byte tag. */
    fun aesGcmSeal(key: ByteArray, nonce: ByteArray, plaintext: ByteArray, aad: ByteArray): ByteArray

    /**
     * Decrypts and authenticates [ciphertext] (with its tag). Returns null when authentication
     * fails — a wrong password and a tampered file look the same, and neither may throw.
     */
    fun aesGcmOpen(key: ByteArray, nonce: ByteArray, ciphertext: ByteArray, aad: ByteArray): ByteArray?
}

const val AES_256_KEY_SIZE: Int = 32
const val AES_GCM_NONCE_SIZE: Int = 12
