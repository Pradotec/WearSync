import Foundation

extension FaceDesign {
    /// The payload of WATCH_FACE_SELECT. Without a design, the iPhone only asks.
    public static func select(_ design: Self?) -> Data {
        var writer = ByteWriter()
        writer.string(design?.rawValue ?? "")
        return writer.data
    }
}

public struct FaceStatus: Equatable, Sendable {
    public enum State: Int, Sendable { case unsupported, absent, installed, active, refused }

    public var state: State
    /// Nil without one, or for one this version does not know.
    public var design: FaceDesign?

    public init(decoding payload: Data) throws {
        var reader = ByteReader(payload)
        guard let state = State(rawValue: try reader.u8()) else { throw WireError("unknown state") }
        self.state = state
        design = FaceDesign(rawValue: try reader.string())
    }
}
