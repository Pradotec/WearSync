import Foundation

/// A list of the Reminders app: what is left to do in it.
public struct TaskList: Equatable, Sendable {
    public struct Item: Equatable, Sendable {
        public var id: String
        public var title: String

        public init(id: String, title: String) { (self.id, self.title) = (id, title) }
    }

    public var name: String
    public var items: [Item]

    public init(name: String, items: [Item]) { (self.name, self.items) = (name, items) }

    static let maxLists = 30
    static let maxItems = 100
    /// In bytes: a single character may take many.
    static let maxText = 200
    /// Well under one packet.
    static let maxBytes = 50_000

    /// Replaces the lists of the watch. What does not fit is left out, the longest lists first being cut.
    public static func encode(_ lists: [TaskList]) -> Data {
        var kept: [TaskList] = [], bytes = 1
        for list in lists.prefix(maxLists) where !list.items.isEmpty {
            var items: [Item] = []
            let name = list.name.cut(toBytes: maxText)
            guard bytes + 4 + name.utf8.count <= maxBytes else { break }
            bytes += 4 + name.utf8.count
            for item in list.items.prefix(maxItems) {
                let short = Item(id: item.id, title: item.title.cut(toBytes: maxText))
                let size = 4 + short.id.utf8.count + short.title.utf8.count
                guard bytes + size <= maxBytes else { break }
                bytes += size
                items.append(short)
            }
            if !items.isEmpty { kept.append(TaskList(name: name, items: items)) }
        }
        var writer = ByteWriter()
        writer.u8(kept.count)
        for list in kept {
            writer.string(list.name)
            writer.u16(list.items.count)
            for item in list.items {
                writer.string(item.id)
                writer.string(item.title)
            }
        }
        return writer.data
    }
}

/// Payloads of the messages that a shortcut or a Focus sends.
public enum EverydayMessages {
    public static func quiet(_ quiet: Bool) -> Data { Data([quiet ? 1 : 0]) }

    public static func text(_ text: String, title: String) -> Data {
        var writer = ByteWriter()
        writer.string(title.cut(toBytes: 200))
        writer.string(text.cut(toBytes: 6000))
        return writer.data
    }

    public static func timer(seconds: Int) -> Data {
        var writer = ByteWriter()
        writer.u32(UInt32(max(1, min(86_400, seconds))))
        return writer.data
    }

    /// The watch may have no network to know the time from.
    public static func clock(_ date: Date, offset: Int) -> Data {
        var writer = ByteWriter()
        writer.u64(UInt64(max(0, date.timeIntervalSince1970 * 1000)))
        writer.u32(UInt32(bitPattern: Int32(offset)))
        return writer.data
    }
}
