import Foundation

/// An event or a reminder, as shown on the watch.
public struct AgendaItem: Equatable, Sendable {
    /// Comes back from the watch to complete a reminder. Empty for events.
    public var id: String
    public var title: String
    public var location: String
    public var start: Date
    /// Same as `start` for a reminder.
    public var end: Date
    public var isAllDay: Bool
    public var isReminder: Bool

    public init(id: String = "", title: String, location: String = "", start: Date, end: Date, isAllDay: Bool, isReminder: Bool) {
        self.id = id
        self.title = title
        self.location = location
        self.start = start
        self.end = end
        self.isAllDay = isAllDay
        self.isReminder = isReminder
    }
}

/// What the watch keeps of the calendars and reminders. An empty one erases the previous one.
public struct Agenda: Equatable, Sendable {
    /// Bounded so that it always fits in one packet.
    static let maxItems = 60
    static let maxText = 120
    static let maxOverdue = 10

    public let items: [AgendaItem]

    public init(_ items: [AgendaItem] = []) {
        self.items = Array(items.sorted { $0.start < $1.start }.prefix(Self.maxItems))
    }

    /// Reminders left undone for years must not push the coming days out: only the latest overdue ones are kept.
    public init(_ items: [AgendaItem], today: Date) {
        let overdue = items.filter { $0.isReminder && $0.start < today }.sorted { $0.start > $1.start }.prefix(Self.maxOverdue)
        self.init(overdue + items.filter { !$0.isReminder || $0.start >= today })
    }

    public func encoded() -> Data {
        var writer = ByteWriter()
        writer.u16(items.count)
        for item in items {
            writer.u8((item.isAllDay ? 1 : 0) | (item.isReminder ? 2 : 0))
            writer.u64(Self.milliseconds(item.start))
            writer.u64(Self.milliseconds(max(item.start, item.end)))
            writer.string(item.id)
            writer.string(Self.shortened(item.title))
            writer.string(Self.shortened(item.location))
        }
        return writer.data
    }

    /// The payload of REMINDER_DONE.
    public static func completedReminder(_ payload: Data) throws -> String {
        var reader = ByteReader(payload)
        return try reader.string()
    }

    private static func milliseconds(_ date: Date) -> UInt64 { UInt64(max(0, date.timeIntervalSince1970 * 1000)) }

    /// By scalars: a single character may be arbitrarily long.
    private static func shortened(_ text: String) -> String {
        guard text.unicodeScalars.count > maxText else { return text }
        return String(String.UnicodeScalarView(text.unicodeScalars.prefix(maxText - 1))) + "…"
    }
}
