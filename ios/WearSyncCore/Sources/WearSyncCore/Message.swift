import Foundation

/// An application message. It only ever travels inside a sealed packet.
public struct Message: Equatable, Sendable {
    public let type: MessageType
    public let id: UInt32
    public let payload: Data
    public let timestampMs: UInt64?

    func encoded() -> Data {
        var writer = ByteWriter()
        writer.u8(ProtocolVersion.max)
        writer.u8(timestampMs == nil ? 0 : 1)
        writer.u16(type.rawValue)
        writer.u32(id)
        writer.u32(UInt32(payload.count))
        if let timestampMs { writer.u64(timestampMs) }
        writer.raw(payload)
        return writer.data
    }

    init(type: MessageType, id: UInt32, payload: Data, timestampMs: UInt64? = nil) {
        self.type = type
        self.id = id
        self.payload = payload
        self.timestampMs = timestampMs
    }

    init(decoding data: Data) throws {
        var reader = ByteReader(data)
        let version = try reader.u8()
        guard (ProtocolVersion.min...ProtocolVersion.max).contains(version) else { throw WireError("unsupported version") }
        let flags = try reader.u8()
        type = MessageType(rawValue: try reader.u16())
        id = try reader.u32()
        let length = Int(try reader.u32())
        timestampMs = flags & 1 != 0 ? try reader.u64() : nil
        guard length == reader.remaining else { throw WireError("payload length mismatch") }
        payload = reader.rest()
    }
}

/// A struct rather than an enum: receivers must tolerate types they do not know.
public struct MessageType: RawRepresentable, Hashable, Sendable {
    public let rawValue: Int
    public init(rawValue: Int) { self.rawValue = rawValue }

    public static let ping = Self(rawValue: 0x0001)
    public static let pong = Self(rawValue: 0x0002)
    public static let pairingDecision = Self(rawValue: 0x0010)
    public static let unpair = Self(rawValue: 0x0011)
    public static let deviceInfo = Self(rawValue: 0x0020)
    public static let battery = Self(rawValue: 0x0030)
    public static let findStart = Self(rawValue: 0x0040)
    public static let findStop = Self(rawValue: 0x0041)
    public static let notificationSettings = Self(rawValue: 0x0050)
    public static let notificationApps = Self(rawValue: 0x0051)
    public static let quickReplies = Self(rawValue: 0x0052)
    public static let quiet = Self(rawValue: 0x0053)
    public static let clock = Self(rawValue: 0x0054)
    public static let appIconRequest = Self(rawValue: 0x0055)
    public static let appIcon = Self(rawValue: 0x0056)
    public static let watchFace = Self(rawValue: 0x0057)
    public static let watchFaceSelect = Self(rawValue: 0x0058)
    public static let linkStatus = Self(rawValue: 0x0060)
    public static let watchReport = Self(rawValue: 0x0061)
    public static let watchReportRequest = Self(rawValue: 0x0062)
    public static let healthRequest = Self(rawValue: 0x0070)
    public static let healthBatch = Self(rawValue: 0x0071)
    public static let healthAck = Self(rawValue: 0x0072)
    public static let healthStatus = Self(rawValue: 0x0073)
    public static let healthSummary = Self(rawValue: 0x0074)
    public static let healthSummaryRequest = Self(rawValue: 0x0075)
    public static let agenda = Self(rawValue: 0x0080)
    public static let reminderDone = Self(rawValue: 0x0081)
    public static let reminderAdd = Self(rawValue: 0x0082)
    public static let reminderAdded = Self(rawValue: 0x0083)
    public static let weather = Self(rawValue: 0x0084)
    public static let weatherRequest = Self(rawValue: 0x0085)
    public static let cards = Self(rawValue: 0x0086)
    public static let loginCodes = Self(rawValue: 0x0087)
    public static let homeItems = Self(rawValue: 0x0088)
    public static let homeCommand = Self(rawValue: 0x0089)
    public static let homeRequest = Self(rawValue: 0x008A)
    public static let routes = Self(rawValue: 0x008B)
    public static let lists = Self(rawValue: 0x008C)
    public static let cameraStatus = Self(rawValue: 0x0090)
    public static let cameraFrame = Self(rawValue: 0x0091)
    public static let cameraFrameRequest = Self(rawValue: 0x0092)
    public static let cameraCommand = Self(rawValue: 0x0093)
    public static let voiceNote = Self(rawValue: 0x00A0)
    public static let voiceNoteRequest = Self(rawValue: 0x00A1)
    public static let voiceNotePart = Self(rawValue: 0x00A2)
    public static let voiceNoteSaved = Self(rawValue: 0x00A3)
    public static let assistants = Self(rawValue: 0x00B0)
    public static let assistantAsk = Self(rawValue: 0x00B1)
    public static let assistantAnswer = Self(rawValue: 0x00B2)
    public static let mailRequest = Self(rawValue: 0x00C0)
    public static let mailList = Self(rawValue: 0x00C1)
    public static let mailOpen = Self(rawValue: 0x00C2)
    public static let mailText = Self(rawValue: 0x00C3)
    public static let mailAction = Self(rawValue: 0x00C4)
    public static let mailReply = Self(rawValue: 0x00C5)
    public static let mailDone = Self(rawValue: 0x00C6)
    public static let showText = Self(rawValue: 0x00D0)
    public static let timerStart = Self(rawValue: 0x00D1)
}

public struct DeviceInfo: Equatable, Sendable, Codable {
    public var model: String
    public var osVersion: String
    public var appVersion: String

    public init(model: String, osVersion: String, appVersion: String) {
        self.model = model
        self.osVersion = osVersion
        self.appVersion = appVersion
    }

    public init(decoding data: Data) throws {
        var reader = ByteReader(data)
        model = try reader.string()
        osVersion = try reader.string()
        appVersion = try reader.string()
    }

    public func encoded() -> Data {
        var writer = ByteWriter()
        writer.string(model)
        writer.string(osVersion)
        writer.string(appVersion)
        return writer.data
    }
}

public struct BatteryStatus: Equatable, Sendable {
    public enum State: Int, Sendable { case unknown, discharging, charging, full }

    /// Nil when the platform does not report it.
    public var percent: Int?
    public var state: State

    public init(percent: Int?, state: State) {
        self.percent = percent
        self.state = state
    }

    public init(decoding data: Data) throws {
        var reader = ByteReader(data)
        let value = try reader.u8()
        guard value <= 100 || value == 0xFF else { throw WireError("battery out of range") }
        percent = value == 0xFF ? nil : value
        state = State(rawValue: try reader.u8()) ?? .unknown
    }

    public func encoded() -> Data {
        var writer = ByteWriter()
        writer.u8(percent ?? 0xFF)
        writer.u8(state.rawValue)
        return writer.data
    }
}

/// Preferences set on the iPhone and applied on the watch, where the filtering happens.
public struct NotificationSettings: Equatable, Sendable, Codable {
    public enum Vibration: Int, Sendable, Codable, CaseIterable { case off, normal, strong }

    public var enabled = true
    public var vibration = Vibration.normal
    public var hideContent = false
    public var dismissOnPhone = true
    public var blockedApps: Set<String> = []

    public init() {}

    public init(decoding data: Data) throws {
        var reader = ByteReader(data)
        let flags = try reader.u8()
        enabled = flags & 1 != 0
        hideContent = flags & 2 != 0
        dismissOnPhone = flags & 4 != 0
        vibration = Vibration(rawValue: try reader.u8()) ?? .normal
        for _ in 0..<(try reader.u16()) { blockedApps.insert(try reader.string()) }
    }

    public func encoded() -> Data {
        var writer = ByteWriter()
        writer.u8((enabled ? 1 : 0) | (hideContent ? 2 : 0) | (dismissOnPhone ? 4 : 0))
        writer.u8(vibration.rawValue)
        writer.u16(blockedApps.count)
        blockedApps.sorted().forEach { writer.string($0) }
        return writer.data
    }
}

/// An app that has notified the watch. iOS has no API to list installed apps, so the list is learned.
public struct KnownApp: Hashable, Sendable, Codable, Identifiable {
    public var id: String
    public var name: String

    public init(id: String, name: String) {
        self.id = id
        self.name = name
    }

    public static func decodeAll(_ data: Data) throws -> [KnownApp] {
        var reader = ByteReader(data)
        return try (0..<(try reader.u16())).map { _ in KnownApp(id: try reader.string(), name: try reader.string()) }
    }

    static func encodeAll(_ apps: [KnownApp]) -> Data {
        var writer = ByteWriter()
        writer.u16(apps.count)
        for app in apps {
            writer.string(app.id)
            writer.string(app.name)
        }
        return writer.data
    }
}

/// What the iPhone app cannot observe by itself: whether the watch really receives notifications.
public struct LinkStatus: Equatable, Sendable {
    public enum Notifications: Int, Sendable { case unknown, active, unavailable, notAllowedOnWatch }

    public var notifications: Notifications
    public var received: UInt32
    public var mtu: Int

    public init(notifications: Notifications, received: UInt32, mtu: Int) {
        self.notifications = notifications
        self.received = received
        self.mtu = mtu
    }

    public init(decoding data: Data) throws {
        var reader = ByteReader(data)
        notifications = Notifications(rawValue: try reader.u8()) ?? .unknown
        received = try reader.u32()
        mtu = try reader.u16()
    }

    func encoded() -> Data {
        var writer = ByteWriter()
        writer.u8(notifications.rawValue)
        writer.u32(received)
        writer.u16(mtu)
        return writer.data
    }
}
