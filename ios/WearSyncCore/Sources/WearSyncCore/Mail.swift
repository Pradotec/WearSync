import Foundation

public struct MailAccount: Codable, Equatable, Identifiable, Sendable {
    public var id: String
    public var name: String
    /// Also the user name.
    public var address: String
    /// An app password, not that of the account.
    public var password: String
    public var imapHost: String
    public var smtpHost: String
    public var imapPort: UInt16
    public var smtpPort: UInt16

    public init(name: String, address: String, password: String, imapHost: String, smtpHost: String, imapPort: UInt16 = 993, smtpPort: UInt16 = 465) {
        id = String(UUID().uuidString.prefix(8))
        (self.name, self.address, self.password) = (name, address.trimmingCharacters(in: .whitespacesAndNewlines), password.filter { !$0.isWhitespace })
        (self.imapHost, self.smtpHost, self.imapPort, self.smtpPort) = (imapHost, smtpHost, imapPort, smtpPort)
    }
}

public struct MailSummary: Equatable, Sendable {
    public var uid: UInt32
    public var from: String
    public var subject: String
    public var date: Date
    public var isUnread: Bool

    public init(uid: UInt32, from: String, subject: String, date: Date, isUnread: Bool) {
        (self.uid, self.from, self.subject, self.date, self.isUnread) = (uid, from, subject, date, isUnread)
    }
}

public enum MailFailure: Error, Equatable, Sendable {
    case unreachable, refused
    /// The server said no to something else.
    case rejected
}

public enum MailMove: Sendable { case archive, trash }

/// An encrypted connection to a mail server. Nothing is ever sent in clear.
public protocol MailTransport: Sendable {
    func write(_ data: Data) async throws
    /// What came, at least a byte.
    func read() async throws -> Data
    func close()
}

/// Reads and answers the mail of one account, over IMAP and SMTP. Each call makes a connection of its own.
public struct MailClient: Sendable {
    private let account: MailAccount
    private let open: @Sendable (String, UInt16) async throws -> any MailTransport
    /// The text comes first in a message, before its attachments.
    private static let readBytes = 200_000

    public init(_ account: MailAccount, open: @escaping @Sendable (String, UInt16) async throws -> any MailTransport) {
        self.account = account
        self.open = open
    }

    /// The latest of the inbox first.
    public func latest(_ count: Int) async throws -> [MailSummary] {
        try await inbox { imap, total in
            guard total > 0 else { return [] }
            let lines = try await imap.run("FETCH \(max(1, total - count + 1)):\(total) (UID FLAGS INTERNALDATE BODY.PEEK[HEADER.FIELDS (FROM SUBJECT)])")
            return lines.compactMap(Self.summary).sorted { ($0.date, $0.uid) > ($1.date, $1.uid) }
        }
    }

    /// Reading it on the watch marks it as read, as anywhere.
    public func text(_ uid: UInt32) async throws -> String {
        try await inbox { imap, _ in
            let message = MailMessage(try await fetch(uid, "BODY.PEEK[]<0.\(Self.readBytes)>", imap))
            _ = try? await imap.run("UID STORE \(uid) +FLAGS.SILENT (\\Seen)")
            return message.text ?? ""
        }
    }

    public func markUnread(_ uid: UInt32) async throws {
        try await inbox { imap, _ in _ = try await imap.run("UID STORE \(uid) -FLAGS.SILENT (\\Seen)") }
    }

    public func move(_ uid: UInt32, to place: MailMove) async throws {
        try await inbox { imap, _ in
            guard let folder = Self.folder(place, in: try await imap.run("LIST \"\" \"*\"")) else { throw MailFailure.rejected }
            do {
                _ = try await imap.run("UID MOVE \(uid) \(folder)")
            } catch MailFailure.rejected { // an older server
                _ = try await imap.run("UID COPY \(uid) \(folder)")
                _ = try await imap.run("UID STORE \(uid) +FLAGS.SILENT (\\Deleted)")
                _ = try await imap.run("UID EXPUNGE \(uid)")
            }
        }
    }

    /// To the sender alone.
    public func reply(to uid: UInt32, _ text: String, now: Date = .now) async throws {
        let original = try await inbox { imap, _ in
            MailMessage(try await fetch(uid, "BODY.PEEK[HEADER.FIELDS (FROM REPLY-TO SUBJECT MESSAGE-ID REFERENCES)]", imap))
        }
        guard let header = original["reply-to"] ?? original["from"], case let to = MailMessage.person(header).address, Self.isAddress(to), Self.isAddress(account.address) else { throw MailFailure.rejected }
        try await Smtp.send(Self.answer(original, to: to, from: account.address, text, now: now), from: account.address, to: to, account: account, over: try await open(account.smtpHost, account.smtpPort))
        try? await inbox { imap, _ in _ = try await imap.run("UID STORE \(uid) +FLAGS.SILENT (\\Answered)") }
    }

    // MARK: Details

    private func inbox<T: Sendable>(_ use: (Imap, Int) async throws -> T) async throws -> T {
        let imap = Imap(try await open(account.imapHost, account.imapPort))
        defer { imap.transport.close() }
        try await imap.logIn(account.address, account.password)
        let lines = try await imap.run("SELECT INBOX")
        let total = lines.compactMap { line -> Int? in
            if case .atom(let number)? = line.first, line.count > 1, case .atom("EXISTS") = line[1] { Int(number) } else { nil }
        }.last ?? 0
        let result = try await use(imap, total)
        _ = try? await imap.run("LOGOUT")
        return result
    }

    private func fetch(_ uid: UInt32, _ what: String, _ imap: Imap) async throws -> Data {
        for line in try await imap.run("UID FETCH \(uid) (UID \(what))") {
            let found = Self.attributes(line)
            if case .atom(let number)? = found["UID"], UInt32(number) == uid, case .string(let data)? = found.first(where: { $0.key.hasPrefix("BODY[") })?.value { return data }
        }
        throw MailFailure.rejected // moved or deleted elsewhere
    }

    static func attributes(_ line: [Imap.Value]) -> [String: Imap.Value] {
        guard line.count > 2, case .atom("FETCH") = line[1], case .list(let values) = line[2] else { return [:] }
        var found: [String: Imap.Value] = [:]
        for index in stride(from: 0, to: values.count - 1, by: 2) { if case .atom(let name) = values[index] { found[name.uppercased()] = values[index + 1] } }
        return found
    }

    static func summary(_ line: [Imap.Value]) -> MailSummary? {
        let found = attributes(line)
        guard case .atom(let number)? = found["UID"], let uid = UInt32(number), case .string(let head)? = found.first(where: { $0.key.hasPrefix("BODY[") })?.value else { return nil }
        let message = MailMessage(head)
        var isUnread = true
        if case .list(let flags)? = found["FLAGS"] { isUnread = !flags.contains { if case .atom(let flag) = $0 { flag.lowercased() == "\\seen" } else { false } } }
        var date = Date.distantPast
        if case .string(let text)? = found["INTERNALDATE"] { date = internalDate(String(decoding: text, as: UTF8.self)) ?? date }
        return MailSummary(uid: uid, from: MailMessage.person(message["from"] ?? "").name, subject: MailMessage.decoded(message["subject"] ?? ""), date: date, isUnread: isUnread)
    }

    /// `17-Jul-2026 02:44:25 -0700`
    static func internalDate(_ text: String) -> Date? {
        let format = DateFormatter()
        format.locale = Locale(identifier: "en_US_POSIX")
        format.dateFormat = "d-MMM-yyyy HH:mm:ss Z"
        return format.date(from: text.trimmingCharacters(in: .whitespaces))
    }

    /// As the server spells it, quotes included. Servers mark the folders; a few only give them the usual names.
    static func folder(_ place: MailMove, in list: [[Imap.Value]]) -> String? {
        // Gmail archives by leaving a mail in "All mail" only.
        let marks = place == .archive ? ["\\archive", "\\all"] : ["\\trash"]
        let names = place == .archive ? ["archive", "archives"] : ["trash", "deleted", "corbeille", "deleted items"]
        let folders = list.compactMap { line -> (flags: [String], name: String)? in
            guard line.count > 3, case .atom("LIST") = line[0], case .list(let flags) = line[1] else { return nil }
            let name: String? = switch line[3] {
            case .atom(let name): name
            case .string(let name): String(decoding: name, as: UTF8.self)
            case .list: nil
            }
            return name.map { (flags.compactMap { if case .atom(let flag) = $0 { flag.lowercased() } else { nil } }, $0) }
        }
        let found = marks.lazy.compactMap { mark in folders.first { $0.flags.contains(mark) } }.first ?? folders.first { names.contains($0.name.lowercased()) }
        return found.map { "\"" + $0.name.replacingOccurrences(of: "\\", with: "\\\\").replacingOccurrences(of: "\"", with: "\\\"") + "\"" }
    }

    static func isAddress(_ text: String) -> Bool {
        text.contains("@") && text.utf8.allSatisfy { $0 > 32 && $0 < 127 && $0 != 60 && $0 != 62 }
    }

    static func answer(_ original: MailMessage, to: String, from: String, _ text: String, now: Date) -> Data {
        func encoded(_ text: String) -> String { text.utf8.allSatisfy { $0 > 31 && $0 < 127 } ? text : "=?utf-8?B?\(Data(text.utf8).base64EncodedString())?=" }
        func ids(_ header: String?) -> String { (header ?? "").filter { $0.isASCII && !$0.isNewline } }
        let format = DateFormatter()
        format.locale = Locale(identifier: "en_US_POSIX")
        format.dateFormat = "EEE, d MMM yyyy HH:mm:ss Z"
        var subject = MailMessage.decoded(original["subject"] ?? "").filter { !$0.isNewline }
        if subject.range(of: #"^(re|réf|aw)\s*:"#, options: [.regularExpression, .caseInsensitive]) == nil { subject = "Re: " + subject }
        // A line of a header may not be longer than 998 bytes.
        var lines = ["From: <\(from)>", "To: <\(to)>", "Subject: \(encoded(String(subject.prefix(200))))", "Date: \(format.string(from: now))",
                     "Message-ID: <\(UUID().uuidString)@\(from.split(separator: "@").last ?? "wearsync")>"]
        let id = ids(original["message-id"])
        if !id.isEmpty {
            lines.append("In-Reply-To: \(id.prefix(900))")
            lines.append("References: \((ids(original["references"]) + " " + id).trimmingCharacters(in: .whitespaces).suffix(900).drop { $0 != "<" })")
        }
        lines += ["MIME-Version: 1.0", "Content-Type: text/plain; charset=utf-8", "Content-Transfer-Encoding: base64", "", Data(text.utf8).base64EncodedString(options: [.lineLength76Characters, .endLineWithCarriageReturn, .endLineWithLineFeed])]
        return Data(lines.joined(separator: "\r\n").utf8)
    }
}

/// Reads whole lines out of what comes.
private final class Lines {
    private let transport: any MailTransport
    private var buffer = Data()
    private static let maxBytes = 5_000_000

    init(_ transport: any MailTransport) { self.transport = transport }

    /// Without its end.
    func line() async throws -> Data {
        var from = 0
        while true {
            if let end = buffer.dropFirst(from).firstIndex(of: 10) {
                var line = buffer[buffer.startIndex..<end]
                buffer = Data(buffer[(end + 1)...])
                if line.last == 13 { line = line.dropLast() }
                return Data(line)
            }
            from = buffer.count
            try await more()
        }
    }

    func bytes(_ count: Int) async throws -> Data {
        guard count <= Self.maxBytes else { throw MailFailure.rejected }
        while buffer.count < count { try await more() }
        defer { buffer = Data(buffer.dropFirst(count)) }
        return Data(buffer.prefix(count))
    }

    private func more() async throws {
        guard buffer.count <= Self.maxBytes else { throw MailFailure.rejected }
        buffer.append(try await transport.read())
    }
}

/// IMAP4rev1 (RFC 3501), as far as it is needed here.
final class Imap {
    enum Value: Equatable { case atom(String), string(Data), list([Value]) }

    let transport: any MailTransport
    private let lines: Lines
    private var number = 0
    private var isGreeted = false

    init(_ transport: any MailTransport) {
        self.transport = transport
        lines = Lines(transport)
    }

    func logIn(_ user: String, _ password: String) async throws {
        let offers = try await run("CAPABILITY").joined().compactMap { if case .atom(let name) = $0 { name.uppercased() } else { nil } }
        do {
            if offers.contains("AUTH=PLAIN") {
                _ = try await run("AUTHENTICATE PLAIN", then: Data("\0\(user)\0\(password)".utf8).base64EncodedString())
            } else {
                // The older way, which some servers only know.
                func quoted(_ text: String) throws -> String {
                    guard text.utf8.allSatisfy({ $0 > 31 && $0 < 127 }) else { throw MailFailure.rejected }
                    return "\"" + text.replacingOccurrences(of: "\\", with: "\\\\").replacingOccurrences(of: "\"", with: "\\\"") + "\""
                }
                _ = try await run("LOGIN \(try quoted(user)) \(try quoted(password))")
            }
        } catch MailFailure.rejected {
            throw MailFailure.refused
        }
    }

    /// Runs a command, and returns what came before its end, without the leading `*`.
    func run(_ command: String, then secret: String? = nil) async throws -> [[Value]] {
        if !isGreeted {
            let hello = try await response()
            guard hello.first == .atom("*"), hello.count > 1, hello[1] == .atom("OK") else { throw MailFailure.unreachable }
            isGreeted = true
        }
        number += 1
        let tag = "W\(number)"
        try await transport.write(Data("\(tag) \(command)\r\n".utf8))
        var answers: [[Value]] = []
        while true {
            let answer = try await response()
            switch answer.first {
            case .atom(tag):
                guard answer.count > 1, answer[1] == .atom("OK") else { throw MailFailure.rejected }
                return answers
            case .atom("+"):
                // A second one, for a refused password, waits for an empty line.
                try await transport.write(Data(((answers.isEmpty ? secret : nil) ?? "").utf8) + Data("\r\n".utf8))
                if secret != nil { answers.append([.atom("+")]) }
            default: answers.append(Array(answer.dropFirst()))
            }
        }
    }

    private func response() async throws -> [Value] {
        var pieces: [Value] = []
        var stack: [[Value]] = []
        func add(_ value: Value) { pieces.append(value) }
        while true {
            let line = [UInt8](try await lines.line())
            var at = 0
            var literal: Int?
            while at < line.count {
                switch line[at] {
                case 32: at += 1
                case 40: // (
                    stack.append(pieces)
                    pieces = []
                    at += 1
                case 41: // )
                    let inner = pieces
                    pieces = stack.popLast() ?? []
                    add(.list(inner))
                    at += 1
                case 34: // "
                    var text = Data()
                    at += 1
                    while at < line.count, line[at] != 34 {
                        if line[at] == 92, at + 1 < line.count { at += 1 }
                        text.append(line[at])
                        at += 1
                    }
                    at += 1
                    add(.string(text))
                case 123 where line.last == 125: // {123}, whose bytes follow the line
                    let digits = line[(at + 1)..<(line.count - 1)].filter { $0 != 43 }
                    guard let count = Int(String(decoding: digits, as: UTF8.self)), count >= 0 else { throw MailFailure.rejected }
                    literal = count
                    at = line.count
                default:
                    var text: [UInt8] = []
                    var depth = 0
                    // Names such as BODY[HEADER.FIELDS (FROM SUBJECT)]<0> hold spaces and brackets.
                    while at < line.count, depth > 0 || ![32, 40, 41].contains(line[at]) {
                        // Some servers leave no space before the {123} of the bytes that follow.
                        if depth == 0, line[at] == 123, line.last == 125 { break }
                        if line[at] == 91 { depth += 1 } else if line[at] == 93 { depth -= 1 }
                        text.append(line[at])
                        at += 1
                    }
                    add(.atom(String(decoding: text, as: UTF8.self)))
                }
            }
            guard let literal else { break }
            add(.string(try await lines.bytes(literal)))
        }
        // Free text after OK, NO or BAD may hold a lone bracket.
        while let outer = stack.popLast() { pieces = outer + pieces }
        return pieces
    }
}

/// SMTP submission (RFC 6409).
enum Smtp {
    static func send(_ message: Data, from: String, to: String, account: MailAccount, over transport: any MailTransport) async throws {
        defer { transport.close() }
        let lines = Lines(transport)

        func answer() async throws -> Int {
            while true {
                let line = String(decoding: try await lines.line(), as: UTF8.self)
                guard let code = Int(line.prefix(3)) else { throw MailFailure.unreachable }
                if line.dropFirst(3).first != "-" { return code }
            }
        }
        func say(_ text: String, expect: ClosedRange<Int>, otherwise failure: MailFailure = .rejected) async throws {
            try await transport.write(Data((text + "\r\n").utf8))
            guard expect.contains(try await answer()) else { throw failure }
        }

        guard try await answer() == 220 else { throw MailFailure.unreachable }
        try await say("EHLO [127.0.0.1]", expect: 250...250) // not the name of the iPhone
        try await say("AUTH PLAIN " + Data("\0\(account.address)\0\(account.password)".utf8).base64EncodedString(), expect: 235...235, otherwise: .refused)
        try await say("MAIL FROM:<\(from)>", expect: 250...250)
        try await say("RCPT TO:<\(to)>", expect: 250...251)
        try await say("DATA", expect: 354...354)
        // A line with a dot alone would end the message.
        let text = String(decoding: message, as: UTF8.self).replacingOccurrences(of: "\r\n.", with: "\r\n..")
        try await say(text + "\r\n.", expect: 250...250)
        try? await say("QUIT", expect: 221...221)
    }
}
