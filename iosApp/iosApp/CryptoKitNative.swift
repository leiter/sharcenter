import CryptoKit
import Foundation
import Shared

/// The CryptoKit half of the identity crypto (`doc/IDENTITY_IOS_PLAN.md` T5, E2).
///
/// CryptoKit has no Objective-C API, so Kotlin cannot call it; Kotlin calls this instead, through
/// the `NativeCrypto` interface it exports. Kotlin checks sizes before and after every call
/// (`IosCryptoProvider`, `IosSymmetricCrypto`), so this stays a thin wrapper.
///
/// Nothing here may throw or crash: a Swift error does not become a Kotlin exception. Every failure
/// returns empty data, `false` or `nil`, which Kotlin turns into its own error.
final class CryptoKitNative: NSObject, NativeCrypto {

    func edPublicKey(seed: Data) -> Data {
        // `rawRepresentation` is the 32-byte RFC 8032 seed, the same thing Bouncy Castle takes.
        guard let key = try? Curve25519.Signing.PrivateKey(rawRepresentation: seed) else { return Data() }
        return key.publicKey.rawRepresentation
    }

    func edSign(seed: Data, message: Data) -> Data {
        guard let key = try? Curve25519.Signing.PrivateKey(rawRepresentation: seed),
              let signature = try? key.signature(for: message) else { return Data() }
        return signature
    }

    func edVerify(publicKey: Data, message: Data, signature: Data) -> Bool {
        guard let key = try? Curve25519.Signing.PublicKey(rawRepresentation: publicKey) else { return false }
        return key.isValidSignature(signature, for: message)
    }

    func gcmSeal(key: Data, nonce: Data, plaintext: Data, aad: Data) -> Data {
        guard let gcmNonce = try? AES.GCM.Nonce(data: nonce),
              let box = try? AES.GCM.seal(plaintext, using: SymmetricKey(data: key), nonce: gcmNonce, authenticating: aad)
        else { return Data() }
        // Ciphertext then the 16-byte tag — the layout the file format and the JVM side use.
        return box.ciphertext + box.tag
    }

    func gcmOpen(key: Data, nonce: Data, ciphertext: Data, aad: Data) -> Data? {
        guard ciphertext.count >= 16, let gcmNonce = try? AES.GCM.Nonce(data: nonce) else { return nil }
        let split = ciphertext.count - 16
        guard let box = try? AES.GCM.SealedBox(
            nonce: gcmNonce,
            ciphertext: ciphertext.prefix(split),
            tag: ciphertext.suffix(16)
        ) else { return nil }
        return try? AES.GCM.open(box, using: SymmetricKey(data: key), authenticating: aad)
    }
}
