import Foundation
import Testing
@testable import WearSyncCore

/// Plays a conversation written in advance, and keeps what was said.
private final class Script: MailTransport, @unchecked Sendable {
    private var answers: [String]
    private(set) var said: [String] = []

    init(_ answers: [String]) { self.answers = answers }
    func write(_ data: Data) async throws { said.append(String(decoding: data, as: UTF8.self)) }
    func read() async throws -> Data {
        guard !answers.isEmpty else { throw MailFailure.unreachable }
        return Data(answers.removeFirst().utf8)
    }
    func close() {}
}

@Suite struct MailTests {
    private let account = MailAccount(name: "Gmail", address: "camille@example.org", password: "abcd efgh", imapHost: "imap", smtpHost: "smtp")

    @Test func theInboxIsListed() async throws {
        let head = "From: =?UTF-8?B?w4lsb2RpZQ==?= Martin <elodie@example.org>\r\nSubject: =?utf-8?Q?R=C3=A9union?=\r\n =?utf-8?Q?_de_lundi?=\r\n\r\n"
        let script = Script([
            "* OK Gimap ready\r\n", "* CAPABILITY IMAP4rev1 AUTH=PLAIN SASL-IR\r\nW1 OK\r\n", "+ \r\n", "* CAPABILITY IMAP4rev1\r\nW2 OK done (Success)\r\n",
            "* FLAGS (\\Answered \\Seen)\r\n* 3 EXISTS\r\n* OK [UIDNEXT 9] :(\r\nW3 OK [READ-WRITE] INBOX\r\n",
            "* 3 FETCH (UID 8 FLAGS () INTERNALDATE \"17-Jul-2026 02:44:25 -0700\" BODY[HEADER.FIELDS (FROM SUBJECT)] {\(head.utf8.count)}\r\n" + head.prefix(30),
            head.dropFirst(30) + ")\r\n* 2 FETCH (UID 5 FLAGS (\\Seen $Phishing) INTERNALDATE \" 1-Jul-2026 02:44:25 +0000\" BODY[HEADER.FIELDS (FROM SUBJECT)] \"\")\r\nW4 OK Success\r\n",
            "* BYE\r\nW5 OK\r\n",
        ])
        let mails = try await MailClient(account) { _, _ in script }.latest(2)
        #expect(mails.map(\.uid) == [8, 5] && mails.map(\.isUnread) == [true, false])
        #expect(mails[0].from == "Élodie Martin" && mails[0].subject == "Réunion de lundi")
        #expect(mails[0].date == Date(timeIntervalSince1970: 1_784_281_465))
        #expect(script.said[2] == Data("\0camille@example.org\0abcdefgh".utf8).base64EncodedString() + "\r\n")
        #expect(script.said[4].hasPrefix("W4 FETCH 2:3 "))
    }

    @Test func aWrongPasswordIsTold() async {
        let script = Script(["* OK\r\n* CAPABILITY AUTH=PLAIN\r\nW1 OK\r\n+ \r\n", "+ eyJzdGF0dXMiOiI0MDAifQ==\r\n", "W2 NO [AUTHENTICATIONFAILED] Invalid credentials (Failure)\r\n"])
        await #expect(throws: MailFailure.refused) { try await MailClient(account) { _, _ in script }.latest(5) }
        #expect(script.said.last == "\r\n")
        let older = Script(["* OK\r\n* CAPABILITY IMAP4rev1\r\nW1 OK\r\nW2 NO\r\n"])
        await #expect(throws: MailFailure.refused) { try await MailClient(account) { _, _ in older }.latest(5) }
        #expect(older.said.last == "W2 LOGIN \"camille@example.org\" \"abcdefgh\"\r\n")
    }

    @Test func textIsFoundInEveryKindOfMessage() {
        func text(_ message: String) -> String? { MailMessage(Data(message.replacingOccurrences(of: "\n", with: "\r\n").utf8)).text }
        #expect(text("Subject: a\n\nBonjour\n\n\n\nCamille\n") == "Bonjour\n\nCamille")
        #expect(text("Content-Type: text/plain; charset=\"iso-8859-1\"\nContent-Transfer-Encoding: quoted-printable\n\n=C9t=E9 =3D =\nsoleil") == "Été = soleil")
        #expect(text("Content-Type: text/html\nContent-Transfer-Encoding: base64\n\n" + Data("<style>p{}</style><p>Prix&nbsp;: 5&nbsp;&euro; &#233;&amp;</p>\u{200C}<div>Fin</div>".utf8).base64EncodedString()) == "Prix : 5 € é&\nFin")
        let parts = """
            Content-Type: multipart/mixed; boundary="a b"

            --a b
            Content-Type: multipart/alternative; boundary=c

            --c
            Content-Type: text/html

            <b>HTML</b>
            --c
            Content-Type: text/plain

            Le texte
            --c--
            --a b
            Content-Type: application/pdf
            Content-Disposition: attachment

            JVBERi0=
            --a b--
            """
        #expect(text(parts) == "Le texte")
        #expect(text(String(parts.prefix(170))) == "HTML", "cut in the middle")
        #expect(text("Content-Type: image/png\n\nabc") == nil)
        #expect(MailMessage.person("contact@example.org").name == "contact@example.org" && MailMessage.person("\"Dupont, Jean\" <j@x.fr>").name == "Dupont, Jean")
        #expect(MailMessage.decoded("a =? b") == "a =? b")
    }

    @Test func foldersAreRecognized() async throws {
        let gmail: [[Imap.Value]] = [
            [.atom("LIST"), .list([.atom("\\HasNoChildren")]), .string(Data("/".utf8)), .string(Data("INBOX".utf8))],
            [.atom("LIST"), .list([.atom("\\All"), .atom("\\HasNoChildren")]), .string(Data("/".utf8)), .string(Data("[Gmail]/Tous les messages".utf8))],
            [.atom("LIST"), .list([.atom("\\Trash")]), .string(Data("/".utf8)), .string(Data("[Gmail]/Corbeille".utf8))],
        ]
        #expect(MailClient.folder(.archive, in: gmail) == "\"[Gmail]/Tous les messages\"" && MailClient.folder(.trash, in: gmail) == "\"[Gmail]/Corbeille\"")
        #expect(MailClient.folder(.archive, in: [gmail[0]]) == nil)
        #expect(MailClient.folder(.trash, in: [[.atom("LIST"), .list([]), .atom("NIL"), .atom("Trash")]]) == "\"Trash\"")
    }

    @Test func answersFollowTheConversation() async throws {
        let original = MailMessage(Data("From: E <elodie@example.org>\r\nReply-To: <bureau@example.org>\r\nSubject: =?utf-8?Q?=C3=89t=C3=A9?=\r\nMessage-ID: <2@x>\r\nReferences: <1@x>\r\n\r\n".utf8))
        let data = MailClient.answer(original, to: "bureau@example.org", from: "camille@example.org", "D'accord !\n.", now: .now)
        let answer = MailMessage(data)
        #expect(MailMessage.decoded(answer["subject"] ?? "") == "Re: Été" && answer["references"] == "<1@x> <2@x>" && answer["in-reply-to"] == "<2@x>")
        #expect(answer.text == "D'accord !\n.")

        let script = Script(["220 hi\r\n", "250-smtp\r\n250 AUTH PLAIN\r\n", "235 ok\r\n", "250 ok\r\n", "250 ok\r\n", "354 go\r\n", "250 sent\r\n", "221 bye\r\n"])
        try await Smtp.send(data, from: "camille@example.org", to: "bureau@example.org", account: account, over: script)
        #expect(script.said[3] == "RCPT TO:<bureau@example.org>\r\n" && script.said[5].hasSuffix("\r\n.\r\n"))
        #expect(!MailClient.isAddress("a@b>\r\nRCPT TO:<c@d"))
    }

    @Test func messagesOfTheWatch() throws {
        let item = MailMessages.Item(account: account, mail: MailSummary(uid: 7, from: "E", subject: "S", date: Date(timeIntervalSince1970: 1), isUnread: true))
        #expect(try MailMessages.place(item.id) == (account.id, 7))
        let data = MailMessages.list(.complete, [item])
        #expect(data.prefix(3) == Data([1, 0, 1]) && data.suffix(9) == Data([0, 0, 0, 0, 0, 0, 3, 0xE8, 1]))
        #expect(MailMessages.text("a", nil) == Data([0, 1, 97, 0, 0, 0]) && MailMessages.done("a", .delete, true) == Data([0, 1, 97, 2, 1]))
        #expect(try MailMessages.reply(Data([0, 1, 97, 0, 2]) + Data("OK".utf8)) == ("a", "OK"))
        #expect(throws: WireError.self) { try MailMessages.place("a") }
    }
}
