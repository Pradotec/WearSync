import Foundation
import Testing
@testable import WearSyncCore

/// Damaged or hostile bytes may only ever end in an error: a crash would stop the whole app.
@Suite struct FuzzTests {
    private struct Dice: RandomNumberGenerator {
        var state: UInt64
        mutating func next() -> UInt64 {
            state &+= 0x9E37_79B9_7F4A_7C15
            var mixed = (state ^ (state >> 30)) &* 0xBF58_476D_1CE4_E5B9
            mixed = (mixed ^ (mixed >> 27)) &* 0x94D0_49BB_1331_11EB
            return mixed ^ (mixed >> 31)
        }
    }

    /// The XML reader of Foundation on Linux crashes on some noise. Apple's, which the app uses, must not.
    private static func route(_ data: Data) -> Route? {
        #if canImport(Darwin)
        Route(gpx: data, name: "x")
        #else
        nil
        #endif
    }

    private func message(_ dice: inout Dice) -> Data {
        var writer = ByteWriter()
        for _ in 0..<Int.random(in: 1...30, using: &dice) {
            switch Int.random(in: 0..<7, using: &dice) {
            case 0: writer.u8(Int.random(in: 0...255, using: &dice))
            case 1: writer.u16(Int.random(in: 0..<4, using: &dice))
            case 2: writer.string(String(repeating: "é", count: Int.random(in: 0..<5, using: &dice)))
            case 3: writer.u64(UInt64.random(in: 0...UInt64.max, using: &dice))
            case 4: writer.u32(UInt32.max)
            case 5: writer.u16(0xFFFF)
            default: writer.raw(Data((0..<Int.random(in: 0..<12, using: &dice)).map { _ in UInt8.random(in: 0...255, using: &dice) }))
            }
        }
        return writer.data
    }

    @Test func noDecoderCrashes() throws {
        let place = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        defer { try? FileManager.default.removeItem(at: place) }
        let notes = VoiceNoteFolder(place)
        let decoders: [(Data) throws -> Any?] = [
            { try Agenda.completedReminder($0) }, { try AssistantMessages.Question(decoding: $0) }, { try NewReminder(decoding: $0) }, { try HealthBatch(decoding: $0) },
            { try HealthStatus(decoding: $0) }, { try HomeCommand.decode($0) }, { try MailMessages.opened($0) }, { try MailMessages.action($0) }, { try MailMessages.reply($0) },
            { try DeviceInfo(decoding: $0) }, { try BatteryStatus(decoding: $0) }, { try NotificationSettings(decoding: $0) }, { try KnownApp.decodeAll($0) },
            { try LinkStatus(decoding: $0) }, { try WatchReport(decoding: $0) }, { try CameraCommand(decoding: $0) }, { try Message(decoding: $0) },
            { HealthBatch.probe($0) }, { MailMessage($0).text }, { Self.route($0) }, { try HomeAssistant.items($0) },
        ]
        var dice = Dice(state: 1)
        for decode in decoders { for _ in 0..<3_000 { _ = try? decode(message(&dice)) } }
        for _ in 0..<300 {
            _ = try? notes.offered(message(&dice))
            _ = try? notes.received(message(&dice))
        }
    }

    @Test func mailsOfEveryShapeAreRead() {
        let pieces = ["Content-Type: multipart/mixed; boundary=a\n", "--a\n", "--a--\n", "\n", "=?utf-8?B?w4k", "=?utf-8?Q?=C3?=", "Content-Transfer-Encoding: base64\n", "=\n", "=C3", "&#x110000;", "&#0;", "<p", "<!--", "é\u{200C}", "\u{0}",
                      "Content-Type: text/html; charset=utf-16\n", "Subject:", " \t", "\"", ";;=;", "Content-Transfer-Encoding: quoted-printable\n"]
        var dice = Dice(state: 2)
        for _ in 0..<4_000 {
            let text = (0..<Int.random(in: 1...25, using: &dice)).map { _ in pieces.randomElement(using: &dice)! }.joined()
            _ = MailMessage(Data(text.utf8)).text
            _ = MailMessage.decoded(text)
            _ = MailMessage.person(text)
            _ = AssistantService.plain(text)
        }
    }

    @Test func hostileTextsAreCut() {
        let family = String(repeating: "👨‍👩‍👧‍👦", count: 9_000), marks = "e" + String(repeating: "\u{301}", count: 70_000)
        for text in [family, marks, String(repeating: "é", count: 65_536), ""] {
            let mail = MailSummary(uid: 1, from: text, subject: text, date: .now, isUnread: true)
            let account = MailAccount(name: text, address: "a", password: "a", imapHost: "", smtpHost: "")
            let list = MailMessages.list(.complete, Array(repeating: MailMessages.Item(account: account, mail: mail), count: 40))
            #expect(list.count < 60_000)
            #expect(MailMessages.text("a", text).count < 20_000 && AssistantMessages.answer(.success(text)).count < 20_000)
            var writer = ByteWriter()
            writer.string(text)
            #expect(writer.data.count <= 65_537)
            var reader = ByteReader(writer.data)
            #expect((try? reader.string()).map(text.hasPrefix) != false || !text.isEmpty)
        }
        #expect("aé".cut(toBytes: 2) == "a" && "aé".cut(toBytes: 3) == "aé")
    }

    @Test func packetsSurviveABadLink() throws {
        var dice = Dice(state: 3)
        var fragmenter = Fragmenter()
        var reassembler = Reassembler()
        for round in 0..<1_500 {
            let packet = Data((0..<Int.random(in: 1...(round % 100 == 0 ? 60_000 : 2_000), using: &dice)).map { UInt8(truncatingIfNeeded: $0 &* 7 &+ round) })
            var fragments = fragmenter.split(packet, maxFragment: Int.random(in: 20...512, using: &dice))
            switch Int.random(in: 0..<4, using: &dice) {
            case 0 where fragments.count > 1: fragments.remove(at: Int.random(in: 0..<fragments.count, using: &dice))
            case 1: fragments.shuffle(using: &dice)
            case 2: fragments.insert(fragments.randomElement(using: &dice)!, at: Int.random(in: 0..<fragments.count, using: &dice))
            default: break
            }
            for fragment in fragments { if let whole = try? reassembler.feed(fragment) { #expect(whole == packet) } }
            let next = Data([1, 2, UInt8(truncatingIfNeeded: round)])
            var received: Data?
            for fragment in fragmenter.split(next, maxFragment: 20) { received = try reassembler.feed(fragment) }
            #expect(received == next)
        }
    }
}

private extension HealthBatch {
    /// With each kind in turn, so that every branch is reached.
    static func probe(_ data: Data) -> Int {
        HealthKind.allCases.count { kind in (try? HealthBatch(decoding: Data(count: 8) + Data([UInt8(kind.rawValue), 0, 1]) + data)) != nil }
    }
}
