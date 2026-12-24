import Foundation

/// The camera screen of the iPhone app, as the watch sees it.
public struct CameraStatus: Equatable, Sendable {
    /// `unavailable`: the app is not on screen, or has no access to the camera.
    public enum State: Int, Sendable { case unavailable, open, busy }
    /// What became of the last photo asked for.
    public enum Photo: Int, Sendable { case none, saved, failed }

    public var state: State
    public var front: Bool
    public var photo: Photo

    public init(state: State, front: Bool = false, photo: Photo = .none) {
        self.state = state
        self.front = front
        self.photo = photo
    }

    public func encoded() -> Data {
        var writer = ByteWriter()
        writer.u8(state.rawValue)
        writer.u8(front ? 1 : 0)
        writer.u8(photo.rawValue)
        return writer.data
    }
}

/// What the watch asks of the camera.
public enum CameraCommand: Equatable, Sendable {
    case open
    case takePhoto(delaySeconds: Int)
    case switchCamera
    case close

    /// Nobody waits longer in front of a camera.
    private static let maxDelay = 10

    /// Nil for a command from a newer version.
    public init?(decoding data: Data) throws {
        var reader = ByteReader(data)
        let code = try reader.u8()
        let delay = try reader.u8()
        switch code {
        case 1: self = .open
        case 2: self = .takePhoto(delaySeconds: min(delay, Self.maxDelay))
        case 3: self = .switchCamera
        case 4: self = .close
        default: return nil
        }
    }
}

/// The user's own short answers. Empty means those of the watch app.
public enum QuickReplies {
    public static let maxCount = 20
    public static let maxLength = 160

    public static func encode(_ replies: [String]) -> Data {
        let kept = cleaned(replies)
        var writer = ByteWriter()
        writer.u16(kept.count)
        kept.forEach { writer.string($0) }
        return writer.data
    }

    public static func cleaned(_ replies: [String]) -> [String] {
        var seen = Set<String>()
        let trimmed = replies.map { String($0.trimmingCharacters(in: .whitespacesAndNewlines).prefix(maxLength)) }
        return Array(trimmed.filter { !$0.isEmpty && seen.insert($0).inserted }.prefix(maxCount))
    }
}
