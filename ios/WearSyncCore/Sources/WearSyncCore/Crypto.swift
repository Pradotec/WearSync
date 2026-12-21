import Foundation
#if canImport(CryptoKit)
import CryptoKit
#else
import Crypto
#endif

/// A P-256 key pair. `publicKey` is the X9.63 uncompressed point.
public struct P256KeyPair {
    private let privateKey: P256.KeyAgreement.PrivateKey

    public init() { privateKey = P256.KeyAgreement.PrivateKey() }

    /// From the 32-byte scalar returned by `export()`.
    public init(importing data: Data) throws { privateKey = try P256.KeyAgreement.PrivateKey(rawRepresentation: data) }

    public var publicKey: Data { privateKey.publicKey.x963Representation }

    /// For the Keychain only.
    public func export() -> Data { privateKey.rawRepresentation }

    /// ECDH x-coordinate. CryptoKit checks that the peer's point is on the curve.
    func agree(_ peer: Data) throws -> Data {
        do {
            let key = try P256.KeyAgreement.PublicKey(x963Representation: peer)
            return try privateKey.sharedSecretFromKeyAgreement(with: key).withUnsafeBytes { Data($0) }
        } catch {
            throw WireError("bad public key")
        }
    }
}

func sha256(_ parts: Data...) -> Data {
    var hash = SHA256()
    parts.forEach { hash.update(data: $0) }
    return Data(hash.finalize())
}

/// Random material of one handshake. Injected so the cross-platform test vectors are reproducible.
struct HandshakeSecrets {
    var ephemeral = P256KeyPair()
    var nonce = SymmetricKey(size: .bits256).withUnsafeBytes { Data($0) }
}

/// Keys and pairing code derived from a finished exchange (specification.md, "Key schedule").
struct KeySchedule {
    let initiatorKey: SymmetricKey
    let responderKey: SymmetricKey
    let code: String
    private let initiatorConfirm: SymmetricKey
    private let responderConfirm: SymmetricKey
    private let transcript: Data

    init(shared: Data, transcript: Data) {
        func derive(_ label: String, _ length: Int = 32) -> SymmetricKey {
            HKDF<SHA256>.deriveKey(
                inputKeyMaterial: SymmetricKey(data: shared), salt: transcript,
                info: Data("WearSync v1 \(label)".utf8), outputByteCount: length)
        }
        initiatorKey = derive("i2w key")
        responderKey = derive("w2i key")
        initiatorConfirm = derive("i2w confirm")
        responderConfirm = derive("w2i confirm")
        let number = derive("pairing code", 4).withUnsafeBytes { $0.reduce(UInt32(0)) { $0 << 8 | UInt32($1) } }
        let digits = String(number % 1_000_000)
        code = String(repeating: "0", count: 6 - digits.count) + digits
        self.transcript = transcript
    }

    func initiatorMac(flag: Int) -> Data { mac(initiatorConfirm, flag) }
    func responderMac(flag: Int) -> Data { mac(responderConfirm, flag) }

    /// Constant-time.
    func isValidInitiatorMac(_ mac: Data, flag: Int) -> Bool { isValid(mac, initiatorConfirm, flag) }
    func isValidResponderMac(_ mac: Data, flag: Int) -> Bool { isValid(mac, responderConfirm, flag) }

    static func commitment(nonce: Data, identity: Data, ephemeral: Data) -> Data {
        sha256(Data("WearSync v1 commit".utf8), nonce, identity, ephemeral)
    }

    static func transcript(clientHello: Data, serverHello: Data, clientNonce: Data) -> Data {
        sha256(Data("WearSync v1 transcript".utf8), clientHello, serverHello, clientNonce)
    }

    private func mac(_ key: SymmetricKey, _ flag: Int) -> Data {
        Data(HMAC<SHA256>.authenticationCode(for: transcript + [UInt8(flag)], using: key))
    }

    private func isValid(_ mac: Data, _ key: SymmetricKey, _ flag: Int) -> Bool {
        HMAC<SHA256>.isValidAuthenticationCode(mac, authenticating: transcript + [UInt8(flag)], using: key)
    }
}

/// The two AES-256-GCM directions of one connection. The nonce is a counter, never reused: keys are fresh
/// for every handshake. A sealed body is `counter u64 | ciphertext | tag`.
struct SessionCipher {
    let sendKey: SymmetricKey
    let receiveKey: SymmetricKey
    let sendPrefix: String
    let receivePrefix: String
    private var sent: UInt64 = 0
    private var received: UInt64 = 0

    private static let additionalData = Data([UInt8(ProtocolVersion.max), UInt8(Packet.Kind.sealed)])

    init(sendKey: SymmetricKey, receiveKey: SymmetricKey, sendPrefix: String, receivePrefix: String) {
        self.sendKey = sendKey
        self.receiveKey = receiveKey
        self.sendPrefix = sendPrefix
        self.receivePrefix = receivePrefix
    }

    mutating func seal(_ plaintext: Data) throws -> Data {
        sent += 1
        let box = try AES.GCM.seal(
            plaintext, using: sendKey, nonce: Self.nonce(sendPrefix, sent), authenticating: Self.additionalData)
        var writer = ByteWriter()
        writer.u64(sent)
        writer.raw(box.ciphertext)
        writer.raw(box.tag)
        return writer.data
    }

    /// Rejects forged, corrupted, replayed and reordered bodies.
    mutating func open(_ body: Data) throws -> Data {
        var reader = ByteReader(body)
        let counter = try reader.u64()
        guard counter > received else { throw WireError("replayed packet") }
        guard reader.remaining >= 16 else { throw WireError("truncated") }
        let ciphertext = try reader.raw(reader.remaining - 16)
        do {
            let box = try AES.GCM.SealedBox(
                nonce: Self.nonce(receivePrefix, counter), ciphertext: ciphertext, tag: reader.rest())
            let plaintext = try AES.GCM.open(box, using: receiveKey, authenticating: Self.additionalData)
            received = counter
            return plaintext
        } catch {
            throw WireError("packet authentication failed")
        }
    }

    private static func nonce(_ prefix: String, _ counter: UInt64) throws -> AES.GCM.Nonce {
        var writer = ByteWriter()
        writer.raw(Data(prefix.utf8))
        writer.u64(counter)
        return try AES.GCM.Nonce(data: writer.data)
    }
}
