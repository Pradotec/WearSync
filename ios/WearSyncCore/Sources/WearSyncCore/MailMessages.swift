import Foundation

/// What the watch and the iPhone say to each other about mail.
public enum MailMessages {
    /// The values are those of the protocol.
    public enum State: Int, Sendable { case notSetUp = 0, complete, unreachable, refused }
    public enum Action: Int, Sendable { case archive = 1, delete, markUnread, reply }

    public struct Item: Equatable, Sendable {
        public var id: String
        public var account: String
        public var mail: MailSummary

        public init(account: MailAccount, mail: MailSummary) {
            id = "\(account.id):\(mail.uid)"
            self.account = account.name
            self.mail = mail
        }
    }

    public static func list(_ state: State, _ items: [Item]) -> Data {
        var writer = ByteWriter()
        writer.u8(state.rawValue)
        writer.u16(items.count)
        for item in items {
            writer.string(item.id)
            writer.string(String(item.account.prefix(40)))
            writer.string(String(item.mail.from.prefix(80)))
            writer.string(String(item.mail.subject.prefix(200)))
            writer.u64(UInt64(max(0, item.mail.date.timeIntervalSince1970 * 1000)))
            writer.u8(item.mail.isUnread ? 1 : 0)
        }
        return writer.data
    }

    /// Nil when it could not be read.
    public static func text(_ id: String, _ text: String?) -> Data {
        var writer = ByteWriter()
        writer.string(id)
        writer.u8(text == nil ? 0 : 1)
        writer.string(String((text ?? "").prefix(8_000)))
        return writer.data
    }

    public static func done(_ id: String, _ action: Action, _ worked: Bool) -> Data {
        var writer = ByteWriter()
        writer.string(id)
        writer.u8(action.rawValue)
        writer.u8(worked ? 1 : 0)
        return writer.data
    }

    /// The account and the number of a mail that the watch names.
    public static func place(_ id: String) throws -> (account: String, uid: UInt32) {
        let parts = id.split(separator: ":")
        guard parts.count == 2, let uid = UInt32(parts[1]) else { throw WireError("mail id") }
        return (String(parts[0]), uid)
    }

    public static func opened(_ data: Data) throws -> String {
        var reader = ByteReader(data)
        return try reader.string()
    }

    public static func action(_ data: Data) throws -> (id: String, action: Action?) {
        var reader = ByteReader(data)
        return (try reader.string(), Action(rawValue: try reader.u8()))
    }

    public static func reply(_ data: Data) throws -> (id: String, text: String) {
        var reader = ByteReader(data)
        return (try reader.string(), try reader.string())
    }
}
