import XCTest
import Shared
@testable import ShareCenter

/// CryptoKit and the Keychain inside the real, signed app (`doc/IDENTITY_IOS_PLAN.md` T5, T7, E2).
///
/// The Kotlin side is tested by `./gradlew :shared:iosSimulatorArm64Test`, which cannot reach Swift
/// and has no keychain. These tests go through the same Kotlin classes the app uses
/// (`IosCryptoProvider`, `IosSymmetricCrypto`, `IdentityFileCodec`, `KeychainItem`), with the
/// Swift `CryptoKitNative` underneath, against the vectors the JVM tests assert.
final class IdentityCryptoTests: XCTestCase {

    private let native = CryptoKitNative()
    private lazy var crypto = IosCryptoProvider(native: native)
    private lazy var symmetric = IosSymmetricCrypto(native: native)

    // MARK: Ed25519

    /// RFC 8032 §7.1, tests 1–3: public-key derivation is deterministic and must match exactly.
    func testPublicKeysMatchRfc8032() {
        for vector in Self.rfc8032 {
            XCTAssertEqual(crypto.ed25519PublicKey(seed: kotlin(vector.seed)).hex, vector.publicKey)
        }
    }

    /// Bouncy Castle's (deterministic) RFC 8032 signatures verify with CryptoKit.
    func testRfc8032SignaturesVerify() {
        for vector in Self.rfc8032 {
            XCTAssertTrue(crypto.ed25519Verify(
                publicKey: kotlin(vector.publicKey),
                message: kotlin(vector.message),
                signature: kotlin(vector.signature)
            ))
            var tampered = Data(hex: vector.signature)
            tampered[0] ^= 1
            XCTAssertFalse(crypto.ed25519Verify(
                publicKey: kotlin(vector.publicKey),
                message: kotlin(vector.message),
                signature: KotlinByteArray.from(tampered)
            ))
        }
    }

    /// CryptoKit signs with added randomness (P6): two signatures differ, both verify. The server
    /// only verifies, so that is all the wire format needs. `JvmCryptoProviderTest` verifies one of
    /// these signatures with Bouncy Castle.
    func testSignaturesAreRandomisedAndVerify() {
        let seed = KotlinByteArray.from(Data((1...32).map { UInt8($0) }))
        let message = KotlinByteArray.from(Data("ctc cross-check".utf8))
        let publicKey = crypto.ed25519PublicKey(seed: seed)
        let first = crypto.ed25519Sign(seed: seed, message: message)
        let second = crypto.ed25519Sign(seed: seed, message: message)

        XCTAssertNotEqual(first.hex, second.hex)
        XCTAssertTrue(crypto.ed25519Verify(publicKey: publicKey, message: message, signature: first))
        XCTAssertTrue(crypto.ed25519Verify(publicKey: publicKey, message: message, signature: second))
        XCTAssertEqual(publicKey.hex, "79b5562e8fe654f94078b112e8a98ba7901f853ae695bed7e0e3910bad049664")
    }

    // MARK: AES-GCM and the identity file

    /// The GCM specification's test case 16, as in `JvmSymmetricCryptoTest`.
    func testAesGcmMatchesTestCase16() {
        let key = kotlin("feffe9928665731c6d6a8f9467308308feffe9928665731c6d6a8f9467308308")
        let nonce = kotlin("cafebabefacedbaddecaf888")
        let aad = kotlin("feedfacedeadbeeffeedfacedeadbeefabaddad2")
        let plaintext = kotlin("d9313225f88406e5a55909c5aff5269a86a7a9531534f7da2e4c303d8a318a72" +
            "1c3c0c95956809532fcf0e2449a6b525b16aedf5aa0de657ba637b39")
        let expected = "522dc1f099567d07f47f37a32a84427d643a8cdcbfe5c0c97598a2bd2555d1aa" +
            "8cb08e48590dbb3da7b08b1056828838c5f61e6393ba7a0abcc9f662" +
            "76fc6ece0f4e1768cddf8853bb2d551b"

        let sealed = symmetric.aesGcmSeal(key: key, nonce: nonce, plaintext: plaintext, aad: aad)
        XCTAssertEqual(sealed.hex, expected)
        XCTAssertEqual(symmetric.aesGcmOpen(key: key, nonce: nonce, ciphertext: sealed, aad: aad)?.hex, plaintext.hex)
        XCTAssertNil(symmetric.aesGcmOpen(key: key, nonce: nonce, ciphertext: sealed, aad: kotlin("00")))
    }

    /// The file `IdentityFileTest` writes on the JVM opens here — the cross-platform promise of
    /// the identity file (IDENTITY_SPEC §6.4).
    func testTheJvmVectorFileOpens() {
        let codec = IdentityFileCodec(crypto: symmetric, random: crypto, iterations: 1000)

        let result = codec.read(text: Self.vectorFile, password: "correct horse battery")

        let valid = result as? IdentityFileReadResultValid
        XCTAssertNotNil(valid, "got \(result)")
        XCTAssertEqual(valid?.userId, "user-1")
        XCTAssertEqual(valid?.displayName, "Alice")
        XCTAssertTrue(codec.read(text: Self.vectorFile, password: "correct horse batterY") is IdentityFileReadResultWrongPassword)
    }

    /// Round trip at the real iteration count, which also shows what 600 000 iterations cost here.
    func testDefaultIterationsRoundTrip() {
        let codec = IdentityFileCodec(crypto: symmetric, random: crypto, iterations: IdentityFileCodec.companion.DEFAULT_ITERATIONS)
        let seed = KotlinByteArray.from(Data(repeating: 7, count: 32))
        let text = codec.write(seed: seed, userId: nil, displayName: nil, password: "a long enough one", createdAt: 1)
        XCTAssertTrue(codec.read(text: text, password: "a long enough one") is IdentityFileReadResultValid)
    }

    // MARK: Keychain

    func testKeychainItemRoundTrips() {
        let item = KeychainItem(service: "cut.the.crap.sharecenter.identity.test", account: "seed")
        item.delete()
        XCTAssertNil(item.read())
        item.write(bytes: KotlinByteArray.from(Data(repeating: 3, count: 32)))
        XCTAssertEqual(item.read()?.hex, String(repeating: "03", count: 32))
        item.write(bytes: KotlinByteArray.from(Data(repeating: 4, count: 32)))
        XCTAssertEqual(item.read()?.hex, String(repeating: "04", count: 32))
        item.delete()
        XCTAssertNil(item.read())
        item.delete()
    }

    // MARK: Vectors

    private struct Rfc8032 { let seed, publicKey, message, signature: String }

    private static let rfc8032 = [
        Rfc8032(
            seed: "9d61b19deffd5a60ba844af492ec2cc44449c5697b326919703bac031cae7f60",
            publicKey: "d75a980182b10ab7d54bfed3c964073a0ee172f3daa62325af021a68f707511a",
            message: "",
            signature: "e5564300c360ac729086e2cc806e828a84877f1eb8e5d974d873e0652249015" +
                "55fb8821590a33bacc61e39701cf9b46bd25bf5f0595bbe24655141438e7a100b"
        ),
        Rfc8032(
            seed: "4ccd089b28ff96da9db6c346ec114e0f5b8a319f35aba624da8cf6ed4fb8a6fb",
            publicKey: "3d4017c3e843895a92b70aa74d1b7ebc9c982ccf2ec4968cc0cd55f12af4660c",
            message: "72",
            signature: "92a009a9f0d4cab8720e820b5f642540a2b27b5416503f8fb3762223ebdb69d" +
                "a085ac1e43e15996e458f3613d0f11d8c387b2eaeb4302aeeb00d291612bb0c00"
        ),
        Rfc8032(
            seed: "c5aa8df43f9f837bedb7442f31dcb7b166d38535076f094b85ce3a2e0b4458f7",
            publicKey: "fc51cd8e6218a1a38da47ed00230f0580816ed13ba3303ac5deb911548908025",
            message: "af82",
            signature: "6291d657deec24024827e69c3abe01a30ce548a284743a445e3680d7db5ac3a" +
                "c18ff9b538d16f290ae67f760984dc6594a7c15e9716ed28dc027beceea1ec40a"
        ),
    ]

    /// Written by `IdentityFileCodec` on the JVM with salt 0x40…0x4f, nonce 0x80…0x8b, seed 0…31
    /// (`IdentityFileTest`, "the file is byte-compatible with CryptoKit").
    private static let vectorFile = """
    {"format":"ctc-identity","v":1,\
    "kdf":{"alg":"PBKDF2-HMAC-SHA256","iter":1000,"salt":"QEFCQ0RFRkdISUpLTE1OTw"},\
    "cipher":{"alg":"AES-256-GCM","nonce":"gIGCg4SFhoeIiYqL"},\
    "ciphertext":"MhCCdBelugft6XqVocMBBcLpZrtCu-65I7llzLT0xlh8UThVAN8qC1wx_CO6e1g-RAEEMN6Ihb5YILnXgieR-PaOIF4bJuC_\
    hy0rshZs6y2vcg_pAjNIL_4D7mOEoY2gsjB_sy8Zb0a-aAtvaZkI7g",\
    "created_at":1767000000}
    """
}

// MARK: - Kotlin ByteArray helpers

private func kotlin(_ hex: String) -> KotlinByteArray { KotlinByteArray.from(Data(hex: hex)) }

private extension KotlinByteArray {
    static func from(_ data: Data) -> KotlinByteArray {
        let array = KotlinByteArray(size: Int32(data.count))
        for (index, byte) in data.enumerated() { array.set(index: Int32(index), value: Int8(bitPattern: byte)) }
        return array
    }

    var hex: String {
        (0..<size).map { String(format: "%02x", UInt8(bitPattern: get(index: $0))) }.joined()
    }
}

private extension Data {
    init(hex: String) {
        var bytes = [UInt8]()
        var index = hex.startIndex
        while index < hex.endIndex {
            let next = hex.index(index, offsetBy: 2)
            bytes.append(UInt8(hex[index..<next], radix: 16)!)
            index = next
        }
        self.init(bytes)
    }
}
