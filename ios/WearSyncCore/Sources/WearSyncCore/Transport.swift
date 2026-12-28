import Foundation

public enum ProtocolVersion {
    public static let min = 1
    public static let max = 1

    /// The version both sides should use, or nil when there is none in common.
    public static func negotiate(peerMin: Int, peerMax: Int) -> Int? {
        let version = Swift.min(max, peerMax)
        return version >= Swift.max(min, peerMin) ? version : nil
    }
}

/// The unit carried by the transport: `version | kind | body | crc32`.
struct Packet {
    enum Kind {
        static let clientHello = 0x01
        static let serverHello = 0x02
        static let clientReveal = 0x03
        static let serverFinished = 0x04
        static let reject = 0x05
        static let sealed = 0x10
    }

    static let maxSize = 65_536

    let kind: Int
    let body: Data

    func encoded() -> Data {
        var writer = ByteWriter()
        writer.u8(ProtocolVersion.max)
        writer.u8(kind)
        writer.raw(body)
        writer.u32(CRC32.checksum(writer.data))
        return writer.data
    }

    init(kind: Int, body: Data) {
        self.kind = kind
        self.body = body
    }

    init(decoding data: Data) throws {
        guard data.count >= 6 else { throw WireError("packet too short") }
        var trailer = ByteReader(data.suffix(4))
        guard CRC32.checksum(data.dropLast(4)) == (try trailer.u32()) else { throw WireError("packet checksum mismatch") }
        var reader = ByteReader(data.dropLast(4))
        let version = try reader.u8()
        guard (ProtocolVersion.min...ProtocolVersion.max).contains(version) else { throw WireError("unsupported version") }
        kind = try reader.u8()
        body = reader.rest()
    }
}

/// Splits packets into GATT-sized fragments. See protocol/specification.md, "Fragments".
public struct Fragmenter {
    static let wireVersion = 1
    static let start = 1
    static let end = 2

    /// ATT_MTU 23 minus the 3-byte ATT header.
    public static let minFragment = 20
    public static let maxPacket = Packet.maxSize

    /// The longest attribute value Bluetooth allows. The MTU may leave room for more, which iOS would refuse to write.
    static let longestFragment = 512

    private var sequence = 0

    public init() {}

    public mutating func split(_ packet: Data, maxFragment available: Int) -> [Data] {
        let maxFragment = min(available, Self.longestFragment)
        precondition(maxFragment >= Self.minFragment && (1...Packet.maxSize).contains(packet.count))
        let bytes = Data(packet)
        var fragments: [Data] = []
        var offset = 0
        while offset < bytes.count {
            let first = offset == 0
            let end = min(offset + maxFragment - (first ? 8 : 4), bytes.count)
            var writer = ByteWriter()
            writer.u8(Self.wireVersion << 4 | (first ? Self.start : 0) | (end == bytes.count ? Self.end : 0))
            writer.u8(sequence)
            writer.u16(fragments.count)
            if first { writer.u32(UInt32(bytes.count)) }
            writer.raw(bytes[offset..<end])
            fragments.append(writer.data)
            offset = end
        }
        sequence = (sequence + 1) & 0xFF
        return fragments
    }
}

/// Rebuilds packets. GATT delivers in order, so a gap means loss: the packet is dropped, and fragments
/// are ignored until the next start.
public struct Reassembler {
    private var expected: Int?
    private var buffer = Data()
    private var sequence = 0
    private var nextIndex = 0

    public init() {}

    /// Returns a complete packet, or nil while more fragments are needed.
    public mutating func feed(_ fragment: Data) throws -> Data? {
        do {
            return try accept(fragment)
        } catch {
            reset()
            throw error
        }
    }

    public mutating func reset() {
        expected = nil
        buffer = Data()
        nextIndex = 0
    }

    private mutating func accept(_ fragment: Data) throws -> Data? {
        var reader = ByteReader(fragment)
        let head = try reader.u8()
        guard head >> 4 == Fragmenter.wireVersion else { throw WireError("unsupported fragment version") }
        let fragmentSequence = try reader.u8()
        let index = try reader.u16()

        if head & Fragmenter.start != 0 {
            reset()
            let total = Int(try reader.u32())
            guard (1...Packet.maxSize).contains(total) else { throw WireError("packet size out of range") }
            expected = total
            sequence = fragmentSequence
        }
        guard let expected else { throw WireError("fragment without start") }
        guard fragmentSequence == sequence, index == nextIndex else { throw WireError("fragment out of order") }

        buffer.append(reader.rest())
        nextIndex += 1
        guard buffer.count <= expected else { throw WireError("fragment overflow") }
        guard head & Fragmenter.end != 0 else { return nil }
        guard buffer.count == expected else { throw WireError("packet incomplete") }
        defer { reset() }
        return buffer
    }
}
