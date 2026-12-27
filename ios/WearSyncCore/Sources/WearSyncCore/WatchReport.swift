import Foundation

/// What the watch found out about itself, in its own language. Holds no personal data, so that it can be shared.
public struct WatchReport: Equatable, Sendable {
    public enum Grade: Int, Sendable { case unknown, good, partial, missing }

    public struct Line: Equatable, Sendable {
        public var grade: Grade
        public var title: String
        public var text: String
    }

    public var lines: [Line]

    public init(decoding data: Data) throws {
        var reader = ByteReader(data)
        lines = try (0..<(try reader.u8())).map { _ in
            Line(grade: Grade(rawValue: try reader.u8()) ?? .unknown, title: try reader.string(), text: try reader.string())
        }
    }
}
