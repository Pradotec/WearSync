import Foundation

/// Received bytes that do not follow the specification. Never carries received content.
public struct WireError: Error, Equatable {
    public let reason: String
    init(_ reason: String) { self.reason = reason }
}

/// Big-endian writer.
struct ByteWriter {
    private(set) var data = Data()

    mutating func u8(_ value: Int) { data.append(UInt8(truncatingIfNeeded: value)) }
    mutating func u16(_ value: Int) { append(UInt16(truncatingIfNeeded: value)) }
    mutating func u32(_ value: UInt32) { append(value) }
    mutating func u64(_ value: UInt64) { append(value) }
    mutating func raw(_ value: Data) { data.append(value) }

    /// u16 byte length, then UTF-8.
    mutating func string(_ value: String) {
        let bytes = Data(value.utf8)
        precondition(bytes.count <= 0xFFFF, "string too long")
        u16(bytes.count)
        raw(bytes)
    }

    private mutating func append<T: FixedWidthInteger>(_ value: T) {
        withUnsafeBytes(of: value.bigEndian) { data.append(contentsOf: $0) }
    }
}

/// Bounds-checked big-endian reader.
struct ByteReader {
    private let bytes: [UInt8]
    private var position = 0

    init(_ data: Data) { bytes = [UInt8](data) }

    var remaining: Int { bytes.count - position }

    mutating func u8() throws -> Int { Int(try integer(UInt8.self)) }
    mutating func u16() throws -> Int { Int(try integer(UInt16.self)) }
    mutating func u32() throws -> UInt32 { try integer(UInt32.self) }
    mutating func u64() throws -> UInt64 { try integer(UInt64.self) }

    mutating func raw(_ count: Int) throws -> Data {
        guard count >= 0, remaining >= count else { throw WireError("truncated") }
        defer { position += count }
        return Data(bytes[position..<position + count])
    }

    mutating func rest() -> Data {
        defer { position = bytes.count }
        return Data(bytes[position...])
    }

    mutating func string() throws -> String {
        guard let value = String(data: try raw(try u16()), encoding: .utf8) else { throw WireError("invalid UTF-8") }
        return value
    }

    private mutating func integer<T: FixedWidthInteger>(_: T.Type) throws -> T {
        try raw(T.bitWidth / 8).reduce(0) { $0 << 8 | T($1) }
    }
}

enum CRC32 {
    private static let table: [UInt32] = (0..<256).map { index in
        (0..<8).reduce(UInt32(index)) { value, _ in value & 1 == 1 ? 0xEDB8_8320 ^ (value >> 1) : value >> 1 }
    }

    static func checksum(_ data: Data) -> UInt32 {
        ~data.reduce(~UInt32(0)) { table[Int(($0 ^ UInt32($1)) & 0xFF)] ^ ($0 >> 8) }
    }
}
