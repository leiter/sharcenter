package cut.the.crap.identity

import cut.the.crap.platform.AES_256_KEY_SIZE
import cut.the.crap.platform.AES_GCM_NONCE_SIZE
import cut.the.crap.platform.CryptoProvider
import cut.the.crap.platform.ED25519_SEED_SIZE
import cut.the.crap.platform.SymmetricCrypto
import cut.the.crap.tools.decodeBase64Url
import cut.the.crap.tools.encodeBase64Url
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Shortest password accepted for an identity file. Ten characters, not a strength meter. */
const val IDENTITY_FILE_MIN_PASSWORD_LENGTH: Int = 10

/** The file's MIME type and the extension it is saved with. */
const val IDENTITY_FILE_MIME_TYPE: String = "application/json"
const val IDENTITY_FILE_EXTENSION: String = "ctcid"

/** What reading an identity file produced. Only [Valid] carries key material. */
sealed interface IdentityFileReadResult {
    class Valid internal constructor(
        internal val seed: ByteArray,
        val userId: String?,
        val displayName: String?,
    ) : IdentityFileReadResult {
        override fun toString(): String = "Valid(userId=$userId)"
    }

    /** Authentication failed: a wrong password, or a file altered after it was written. */
    data object WrongPassword : IdentityFileReadResult

    /** Not JSON, or JSON that is not an identity file. */
    data object NotAnIdentityFile : IdentityFileReadResult

    /** An identity file from a newer version of the app. */
    data object UnsupportedVersion : IdentityFileReadResult

    /** Looks like an identity file, but its fields are unusable (bad lengths, absurd iterations). */
    data object Corrupt : IdentityFileReadResult
}

/**
 * Reads and writes the password-encrypted identity file (`doc/IDENTITY_SPEC.md` §6.4).
 *
 * ```jsonc
 * { "format": "ctc-identity", "v": 1,
 *   "kdf":    { "alg": "PBKDF2-HMAC-SHA256", "iter": 600000, "salt": "<b64url 16 B>" },
 *   "cipher": { "alg": "AES-256-GCM", "nonce": "<b64url 12 B>" },
 *   "ciphertext": "<b64url, tag appended>",
 *   "created_at": 1767000000 }
 * ```
 *
 * The plaintext is `{"seed":…,"user_id":…,"display_name":…}`. The header is bound to the
 * ciphertext as GCM associated data, so changing the salt, nonce, iterations or version makes the
 * file fail to open rather than open differently.
 *
 * Pure: no storage, no clock, randomness injected — so the format can be pinned by a fixed vector.
 */
class IdentityFileCodec(
    private val crypto: SymmetricCrypto,
    /** Only for salt and nonce. */
    private val random: CryptoProvider,
    private val iterations: Int = DEFAULT_ITERATIONS,
) {

    /** Encrypts [seed] (and the labels that help the user recognise it) under [password]. */
    fun write(seed: ByteArray, userId: String?, displayName: String?, password: String, createdAt: Long): String =
        write(
            seed, userId, displayName, password, createdAt,
            random.randomBytes(SALT_SIZE), random.randomBytes(AES_GCM_NONCE_SIZE),
        )

    internal fun write(
        seed: ByteArray,
        userId: String?,
        displayName: String?,
        password: String,
        createdAt: Long,
        salt: ByteArray,
        nonce: ByteArray,
    ): String {
        require(seed.size == ED25519_SEED_SIZE) { "seed must be $ED25519_SEED_SIZE bytes" }
        val saltText = salt.encodeBase64Url()
        val nonceText = nonce.encodeBase64Url()
        val key = crypto.pbkdf2Sha256(password.encodeToByteArray(), salt, iterations, AES_256_KEY_SIZE)
        val plaintext = payloadJson.encodeToString(Payload.serializer(), Payload(seed.encodeBase64Url(), userId, displayName))
        val ciphertext = crypto.aesGcmSeal(
            key,
            nonce,
            plaintext.encodeToByteArray(),
            associatedData(VERSION, iterations, saltText, nonceText),
        )
        return json.encodeToString(
            FileDto.serializer(),
            FileDto(
                format = FORMAT,
                version = VERSION,
                kdf = KdfDto(KDF_ALG, iterations, saltText),
                cipher = CipherDto(CIPHER_ALG, nonceText),
                ciphertext = ciphertext.encodeBase64Url(),
                createdAt = createdAt,
            ),
        )
    }

    fun read(text: String, password: String): IdentityFileReadResult {
        val file = try {
            json.decodeFromString(FileDto.serializer(), text)
        } catch (e: Exception) {
            return IdentityFileReadResult.NotAnIdentityFile
        }
        if (file.format != FORMAT) return IdentityFileReadResult.NotAnIdentityFile
        if (file.version > VERSION) return IdentityFileReadResult.UnsupportedVersion
        if (file.version != VERSION || file.kdf.alg != KDF_ALG || file.cipher.alg != CIPHER_ALG) {
            return IdentityFileReadResult.Corrupt
        }
        // Bounded both ways: zero is meaningless, and a hostile file must not hang the app for
        // minutes before the password can even be checked.
        if (file.kdf.iter !in 1..MAX_ITERATIONS) return IdentityFileReadResult.Corrupt

        val salt = file.kdf.salt.decodeOrNull() ?: return IdentityFileReadResult.Corrupt
        val nonce = file.cipher.nonce.decodeOrNull() ?: return IdentityFileReadResult.Corrupt
        val ciphertext = file.ciphertext.decodeOrNull() ?: return IdentityFileReadResult.Corrupt
        if (salt.isEmpty() || nonce.size != AES_GCM_NONCE_SIZE) return IdentityFileReadResult.Corrupt

        val key = crypto.pbkdf2Sha256(password.encodeToByteArray(), salt, file.kdf.iter, AES_256_KEY_SIZE)
        val plaintext = crypto.aesGcmOpen(
            key,
            nonce,
            ciphertext,
            associatedData(file.version, file.kdf.iter, file.kdf.salt, file.cipher.nonce),
        ) ?: return IdentityFileReadResult.WrongPassword

        val payload = try {
            payloadJson.decodeFromString(Payload.serializer(), plaintext.decodeToString())
        } catch (e: Exception) {
            return IdentityFileReadResult.Corrupt
        }
        val seed = payload.seed.decodeOrNull()
        if (seed == null || seed.size != ED25519_SEED_SIZE) return IdentityFileReadResult.Corrupt
        return IdentityFileReadResult.Valid(seed, payload.userId, payload.displayName)
    }

    @Serializable
    private data class FileDto(
        val format: String,
        @SerialName("v") val version: Int,
        val kdf: KdfDto,
        val cipher: CipherDto,
        val ciphertext: String,
        @SerialName("created_at") val createdAt: Long,
    )

    @Serializable
    private data class KdfDto(val alg: String, val iter: Int, val salt: String)

    @Serializable
    private data class CipherDto(val alg: String, val nonce: String)

    @Serializable
    private data class Payload(
        val seed: String,
        @SerialName("user_id") val userId: String? = null,
        @SerialName("display_name") val displayName: String? = null,
    )

    companion object {
        const val FORMAT = "ctc-identity"
        const val VERSION = 1
        const val KDF_ALG = "PBKDF2-HMAC-SHA256"
        const val CIPHER_ALG = "AES-256-GCM"

        /** OWASP's 2023 figure for PBKDF2-HMAC-SHA256; about a second on a mid-range phone. */
        const val DEFAULT_ITERATIONS = 600_000
        const val MAX_ITERATIONS = 10_000_000
        const val SALT_SIZE = 16

        private val json = Json {
            ignoreUnknownKeys = true
            prettyPrint = true
            encodeDefaults = true
        }

        /** Compact, so the encrypted bytes are easy to reproduce outside Kotlin (test vectors). */
        private val payloadJson = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }

        /** The GCM associated data: every header field the decryption depends on. */
        internal fun associatedData(version: Int, iterations: Int, salt: String, nonce: String): ByteArray =
            "$FORMAT|$version|$iterations|$salt|$nonce".encodeToByteArray()

        private fun String.decodeOrNull(): ByteArray? = try {
            decodeBase64Url()
        } catch (e: Exception) {
            null
        }
    }
}

/** What importing an identity file did. */
sealed interface IdentityImportResult {
    /** The seed is stored; [userId] and [displayName] are what the file said, unverified. */
    data class Imported(val userId: String?, val displayName: String?) : IdentityImportResult
    data object WrongPassword : IdentityImportResult
    data object NotAnIdentityFile : IdentityImportResult
    data object UnsupportedVersion : IdentityImportResult
    data object Corrupt : IdentityImportResult
}

/**
 * Exports this install's identity to a file and imports one (`doc/IDENTITY_IOS_PLAN.md` E3).
 *
 * The seed crosses [IdentityManager]'s boundary only here, and only encrypted.
 */
class IdentityFiles(
    private val manager: IdentityManager,
    private val codec: IdentityFileCodec,
) {

    /** The encrypted file's text, or null when there is no identity to export. */
    suspend fun export(password: String, userId: String?, displayName: String?, createdAt: Long): String? {
        require(password.length >= IDENTITY_FILE_MIN_PASSWORD_LENGTH) { "password too short" }
        val seed = manager.exportSeed() ?: return null
        return codec.write(seed, userId, displayName, password, createdAt)
    }

    /**
     * Reads [text] and, if it opens, **replaces** this install's identity with it. The caller
     * confirms that with the user first; every failure leaves the current identity untouched.
     */
    suspend fun import(text: String, password: String): IdentityImportResult =
        when (val read = codec.read(text, password)) {
            is IdentityFileReadResult.Valid -> {
                manager.replaceSeed(read.seed)
                IdentityImportResult.Imported(read.userId, read.displayName)
            }
            IdentityFileReadResult.WrongPassword -> IdentityImportResult.WrongPassword
            IdentityFileReadResult.NotAnIdentityFile -> IdentityImportResult.NotAnIdentityFile
            IdentityFileReadResult.UnsupportedVersion -> IdentityImportResult.UnsupportedVersion
            IdentityFileReadResult.Corrupt -> IdentityImportResult.Corrupt
        }
}
