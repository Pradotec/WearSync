#if canImport(CryptoKit)
import CryptoKit
#else
import Crypto
#endif
import Foundation

/// An account protected by codes that change with time (TOTP, RFC 6238).
public struct LoginCode: Equatable, Sendable, Codable, Identifiable {
    /// The values are those of the protocol.
    public enum Algorithm: Int, Sendable, Codable { case sha1 = 1, sha256, sha512 }

    public var id: UUID
    public var issuer: String
    public var account: String
    public var secret: Data
    public var digits: Int
    /// In seconds.
    public var period: Int
    public var algorithm: Algorithm

    public init(id: UUID = UUID(), issuer: String, account: String, secret: Data, digits: Int = 6, period: Int = 30, algorithm: Algorithm = .sha1) {
        (self.id, self.issuer, self.account, self.secret) = (id, issuer, account, secret)
        (self.digits, self.period, self.algorithm) = (digits, period, algorithm)
    }

    /// The content of the QR code that a site shows: `otpauth://totp/Site:name?secret=…`. Codes that count uses (HOTP) are
    /// refused, as the phone and the watch would fall out of step.
    public init?(uri: String) {
        guard let parts = URLComponents(string: uri.trimmingCharacters(in: .whitespacesAndNewlines)),
              parts.scheme?.lowercased() == "otpauth", parts.host?.lowercased() == "totp" else { return nil }
        let query = Dictionary((parts.queryItems ?? []).map { ($0.name.lowercased(), $0.value ?? "") }, uniquingKeysWith: { first, _ in first })
        guard let secret = query["secret"].flatMap(Self.base32) else { return nil }
        let label = parts.path.drop { $0 == "/" }.split(separator: ":", maxSplits: 1).map { $0.trimmingCharacters(in: .whitespaces) }
        let algorithm: Algorithm
        switch query["algorithm"]?.uppercased() ?? "SHA1" {
        case "SHA1": algorithm = .sha1
        case "SHA256": algorithm = .sha256
        case "SHA512": algorithm = .sha512
        default: return nil
        }
        self.init(
            issuer: query["issuer"].flatMap { $0.isEmpty ? nil : $0 } ?? (label.count == 2 ? label[0] : ""), account: label.last ?? "", secret: secret,
            digits: query["digits"].flatMap(Int.init) ?? 6, period: query["period"].flatMap(Int.init) ?? 30, algorithm: algorithm
        )
        guard isValid else { return nil }
    }

    public var isValid: Bool { !secret.isEmpty && secret.count <= 256 && (6...10).contains(digits) && (1...3600).contains(period) }

    public func code(at date: Date) -> String {
        let counter = UInt64(max(0, date.timeIntervalSince1970)) / UInt64(period)
        let message = withUnsafeBytes(of: counter.bigEndian) { Data($0) }
        let key = SymmetricKey(data: secret)
        let hash: [UInt8] = switch algorithm {
        case .sha1: Array(HMAC<Insecure.SHA1>.authenticationCode(for: message, using: key))
        case .sha256: Array(HMAC<SHA256>.authenticationCode(for: message, using: key))
        case .sha512: Array(HMAC<SHA512>.authenticationCode(for: message, using: key))
        }
        let offset = Int(hash[hash.count - 1] & 0xF)
        let number = hash[offset..<offset + 4].reduce(UInt64(0)) { $0 << 8 | UInt64($1) } & 0x7FFF_FFFF
        let modulus = (0..<digits).reduce(UInt64(1)) { power, _ in power * 10 }
        let text = String(number % modulus)
        return String(repeating: "0", count: digits - text.count) + text
    }

    /// As sites write secrets: letters and digits, with or without spaces and padding.
    public static func base32(_ text: String) -> Data? {
        var bits = 0, held = 0
        var data = Data()
        for character in text.uppercased() where !" -=".contains(character) {
            guard let index = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567".firstIndex(of: character) else { return nil }
            bits = (bits << 5 | "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567".distance(from: "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567".startIndex, to: index)) & 0xFFFF
            held += 5
            if held >= 8 {
                held -= 8
                data.append(UInt8(bits >> held & 0xFF))
            }
        }
        return data.isEmpty ? nil : data
    }
}

public enum LoginCodes {
    public static let maxCount = 50

    /// Replaces those of the watch.
    public static func encode(_ codes: [LoginCode]) -> Data {
        let kept = codes.filter(\.isValid).prefix(maxCount)
        var writer = ByteWriter()
        writer.u16(kept.count)
        for code in kept {
            for text in [code.issuer, code.account] { writer.string(String(String.UnicodeScalarView(text.unicodeScalars.prefix(60)))) }
            writer.u16(code.secret.count)
            writer.raw(code.secret)
            writer.u8(code.digits)
            writer.u16(code.period)
            writer.u8(code.algorithm.rawValue)
        }
        return writer.data
    }
}
