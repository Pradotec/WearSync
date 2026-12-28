import Foundation
import WearSyncCore
#if canImport(Glibc)
import Glibc
#else
import Darwin
#endif

/// In clear, which only suits a server on the same machine: the app itself uses TLS (see MailLine.swift).
private final class LocalLine: MailTransport {
    private let socket: Int32

    init(_ port: UInt16) throws {
        #if canImport(Glibc)
        socket = Glibc.socket(AF_INET, Int32(SOCK_STREAM.rawValue), 0)
        #else
        socket = Darwin.socket(AF_INET, SOCK_STREAM, 0)
        #endif
        var address = sockaddr_in()
        address.sin_family = sa_family_t(AF_INET)
        address.sin_port = port.bigEndian
        address.sin_addr.s_addr = inet_addr("127.0.0.1")
        let result = withUnsafePointer(to: &address) { $0.withMemoryRebound(to: sockaddr.self, capacity: 1) { connect(socket, $0, socklen_t(MemoryLayout<sockaddr_in>.size)) } }
        guard result == 0 else { throw MailFailure.unreachable }
    }

    func write(_ data: Data) async throws {
        guard data.withUnsafeBytes({ send(socket, $0.baseAddress, $0.count, 0) }) == data.count else { throw MailFailure.unreachable }
    }

    func read() async throws -> Data {
        var bytes = [UInt8](repeating: 0, count: 65_536)
        let count = recv(socket, &bytes, bytes.count, 0)
        guard count > 0 else { throw MailFailure.unreachable }
        return Data(bytes.prefix(count))
    }

    func close() { shutdown(socket, Int32(SHUT_RDWR)) }
}

/// The mails of test.py, on a real mail server.
func testMail(_ password: String, _ imap: UInt16, _ smtp: UInt16) async throws {
    func client(_ name: String, _ password: String) -> MailClient {
        MailClient(MailAccount(name: name, address: "\(name)@example.org", password: password, imapHost: "", smtpHost: "", imapPort: imap, smtpPort: smtp)) { try LocalLine($1) }
    }
    func check(_ what: String, _ condition: Bool) throws {
        guard condition else { throw Unexpected(what: what) }
        say("ok:", what)
    }

    let camille = client("camille", password)
    var mails = try await camille.latest(20)
    say(mails.map { "\($0.uid) \($0.from): \($0.subject) \($0.isUnread)" }.joined(separator: " | "))
    try check("the inbox is listed", mails.count == 3 && mails.contains { $0.from == "Élodie Martin" && $0.subject == "Réunion d’été" } && mails.allSatisfy(\.isUnread))
    try check("the dates are read", mails.allSatisfy { abs($0.date.timeIntervalSinceNow) < 600 })
    try check("only the latest", try await camille.latest(2).count == 2)

    let meeting = mails.first { $0.subject.hasPrefix("Réunion") }!, letter = mails.first { $0.subject == "Lettre" }!, long = mails.first { $0.subject == "Long" }!
    try check("the text of a mail with an attachment", try await camille.text(meeting.uid) == "On se voit à 9 h ?\n.\nÉlodie")
    try check("a mail in HTML", try await camille.text(letter.uid) == "Bonjour Camille\nPrix : 5 €")
    try check("the beginning of a very long one", try await camille.text(long.uid).hasPrefix("mot mot mot"))
    mails = try await camille.latest(20)
    try check("they are read now", mails.allSatisfy { !$0.isUnread })
    try await camille.markUnread(meeting.uid)
    try check("unread again", try await camille.latest(20).first { $0.uid == meeting.uid }?.isUnread == true)

    try await camille.reply(to: meeting.uid, "D’accord !\n.")
    let elodie = client("elodie", password)
    var answers: [MailSummary] = []
    for _ in 0..<20 where answers.isEmpty {
        answers = try await elodie.latest(5)
        try await Task.sleep(for: .milliseconds(300))
    }
    try check("the answer arrived", answers.first?.subject == "Re: Réunion d’été")
    try check("whole", try await elodie.text(answers[0].uid) == "D’accord !\n.")

    try await camille.move(meeting.uid, to: .archive)
    try await camille.move(letter.uid, to: .trash)
    try check("archived and deleted", try await camille.latest(20).map(\.uid) == [long.uid])

    do {
        _ = try await client("camille", "wrong").latest(1)
        throw Unexpected(what: "a wrong password was accepted")
    } catch MailFailure.refused { say("ok: a wrong password is refused") }
}
