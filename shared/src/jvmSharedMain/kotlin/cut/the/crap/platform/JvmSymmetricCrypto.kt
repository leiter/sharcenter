package cut.the.crap.platform

import org.bouncycastle.crypto.InvalidCipherTextException
import org.bouncycastle.crypto.digests.SHA256Digest
import org.bouncycastle.crypto.engines.AESEngine
import org.bouncycastle.crypto.generators.PKCS5S2ParametersGenerator
import org.bouncycastle.crypto.modes.GCMBlockCipher
import org.bouncycastle.crypto.modes.GCMModeCipher
import org.bouncycastle.crypto.params.AEADParameters
import org.bouncycastle.crypto.params.KeyParameter

/**
 * [SymmetricCrypto] for Android and desktop, on Bouncy Castle's lightweight API — the same
 * library and reasoning as [JvmCryptoProvider].
 *
 * Not `javax.crypto`: how `PBEKeySpec` turns the `char[]` password into bytes is
 * provider-specific, and Android's providers have differed across versions. Taking explicit UTF-8
 * bytes is what makes a password with an umlaut open the same file on iOS.
 */
class JvmSymmetricCrypto : SymmetricCrypto {

    override fun pbkdf2Sha256(password: ByteArray, salt: ByteArray, iterations: Int, length: Int): ByteArray {
        require(iterations > 0) { "iterations must be positive" }
        val generator = PKCS5S2ParametersGenerator(SHA256Digest())
        generator.init(password, salt, iterations)
        return (generator.generateDerivedParameters(length * 8) as KeyParameter).key
    }

    override fun aesGcmSeal(key: ByteArray, nonce: ByteArray, plaintext: ByteArray, aad: ByteArray): ByteArray {
        val cipher = gcm(forEncryption = true, key, nonce, aad)
        val out = ByteArray(cipher.getOutputSize(plaintext.size))
        val written = cipher.processBytes(plaintext, 0, plaintext.size, out, 0)
        cipher.doFinal(out, written)
        return out
    }

    override fun aesGcmOpen(key: ByteArray, nonce: ByteArray, ciphertext: ByteArray, aad: ByteArray): ByteArray? {
        if (key.size != AES_256_KEY_SIZE || nonce.size != AES_GCM_NONCE_SIZE || ciphertext.size < TAG_SIZE) {
            return null
        }
        val cipher = gcm(forEncryption = false, key, nonce, aad)
        val out = ByteArray(cipher.getOutputSize(ciphertext.size))
        return try {
            val written = cipher.processBytes(ciphertext, 0, ciphertext.size, out, 0)
            cipher.doFinal(out, written)
            out
        } catch (e: InvalidCipherTextException) {
            null
        }
    }

    private fun gcm(forEncryption: Boolean, key: ByteArray, nonce: ByteArray, aad: ByteArray): GCMModeCipher {
        require(key.size == AES_256_KEY_SIZE) { "AES-256 needs a 32-byte key" }
        require(nonce.size == AES_GCM_NONCE_SIZE) { "GCM needs a 12-byte nonce" }
        return GCMBlockCipher.newInstance(AESEngine.newInstance()).apply {
            init(forEncryption, AEADParameters(KeyParameter(key), TAG_SIZE * 8, nonce, aad))
        }
    }

    private companion object {
        const val TAG_SIZE = 16
    }
}
