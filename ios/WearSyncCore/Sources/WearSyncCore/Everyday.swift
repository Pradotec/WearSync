import Foundation

/// A reminder made on the watch, the payload of REMINDER_ADD.
public struct NewReminder: Equatable, Sendable {
    public var title: String
    public var due: Date?

    public init(decoding data: Data) throws {
        var reader = ByteReader(data)
        let milliseconds = try reader.u64()
        title = try reader.string().trimmingCharacters(in: .whitespacesAndNewlines)
        due = milliseconds == 0 ? nil : Date(timeIntervalSince1970: Double(milliseconds) / 1000)
        guard !title.isEmpty else { throw WireError("reminder without title") }
    }
}

/// Warns once when a battery gets low, not at every percent.
public struct LowBattery: Sendable {
    public enum Change: Sendable { case none, warn, clear }

    private let threshold: Int
    private var warned = false
    private static let margin = 5

    public init(threshold: Int = 20) { self.threshold = threshold }

    public mutating func update(_ battery: BatteryStatus) -> Change {
        guard let percent = battery.percent else { return .none }
        let charging = battery.state == .charging || battery.state == .full
        if !warned, !charging, percent <= threshold {
            warned = true
            return .warn
        }
        // A level that hesitates around the threshold must not warn again.
        if warned, charging || percent >= threshold + Self.margin {
            warned = false
            return .clear
        }
        return .none
    }
}
