import Foundation
import WearSyncCore

// The iPhone app's own code, without its screens and CoreBluetooth: run.py carries its packets to the emulated watch.
// One command per line on the standard input, one event per line on the standard output, with bytes in hexadecimal.

func say(_ words: Any...) {
    FileHandle.standardOutput.write(Data((words.map { "\($0)" }.joined(separator: " ") + "\n").utf8)) // unbuffered
}

func hex(_ data: Data) -> String { data.map { String(format: "%02x", $0) }.joined() }

func bytes(_ hex: Substring) -> Data {
    let digits = Array(hex)
    return Data(stride(from: 0, to: digits.count - 1, by: 2).compactMap { UInt8(String(digits[$0...$0 + 1]), radix: 16) })
}

final class Peer {
    private var trusted: Data?
    private lazy var channel = SecureChannel(role: .initiator, identity: P256KeyPair()) { [unowned self] in trusted == $0 }
    private var fragmenter = Fragmenter()
    private var reassembler = Reassembler()
    private var available = 20
    let notes = VoiceNoteFolder(FileManager.default.temporaryDirectory.appendingPathComponent("notes-\(UUID().uuidString)"))
    private var lamps = try! JSONDecoder().decode([HomeItem].self, from: Data("""
        [{"id":"light.salon","name":"Salon","kind":1,"state":"off","isOn":false,"step":1,"range":[0,1]},
         {"id":"cover.volet","name":"Volet","kind":3,"state":"closed","isOn":false,"step":1,"range":[0,1]},
         {"id":"sensor.dehors","name":"Dehors","kind":6,"state":"4.2 °C","isOn":false,"step":1,"range":[0,1]}]
        """.utf8))

    /// As `WatchLink` does for each connection.
    func start(available: Int) {
        self.available = available
        channel.reset()
        reassembler.reset()
        perform(channel.start())
    }

    func rotate() { perform(channel.start()) }
    func approve() { perform(channel.decide(approved: true)) }
    func send(_ type: MessageType, _ payload: Data = Data()) { perform(channel.send(type, payload)) }

    func receive(_ fragment: Data) {
        do {
            if let packet = try reassembler.feed(fragment) { perform(channel.receive(packet)) }
        } catch {
            say("error fragment")
        }
    }

    private func perform(_ events: [ChannelEvent]) {
        for event in events {
            switch event {
            case .transmit(let packet): fragmenter.split(packet, maxFragment: available).forEach { say("tx", hex($0)) }
            case .approvalNeeded(let code): say("code", code)
            case .established(let key, let new):
                if new { trusted = key }
                say("open", new ? "new" : "known")
            case .received(let message): read(message)
            case .failed(let reason): say("failed", reason)
            }
        }
    }

    /// With the decoders of `AppModel`.
    private func read(_ message: Message) {
        do {
            switch message.type {
            case .deviceInfo: say("got info", try DeviceInfo(decoding: message.payload).appVersion)
            case .battery: say("got battery", try BatteryStatus(decoding: message.payload).percent ?? -1)
            case .linkStatus: say("got link", try LinkStatus(decoding: message.payload).notifications)
            case .healthStatus: say("got health", try HealthStatus(decoding: message.payload).available.count)
            case .healthBatch:
                let batch = try HealthBatch(decoding: message.payload)
                say("got batch", batch.id)
                send(.healthAck, batch.acknowledgement)
            case .watchReport: say("got report", try WatchReport(decoding: message.payload).lines.map { "\($0.title)=\($0.grade)" }.joined(separator: ","))
            case .reminderAdd: say("got reminder", try NewReminder(decoding: message.payload).title)
            case .homeCommand:
                let (id, command) = try HomeCommand.decode(message.payload)
                say("got home", id, command)
                for index in lamps.indices where lamps[index].id == id && command == .main {
                    lamps[index].isOn.toggle()
                    lamps[index].state = lamps[index].isOn ? "on" : "off"
                }
                send(.homeItems, HomeItems.encode(.connected, lamps))
            case .voiceNote, .voiceNotePart:
                guard let answer = message.type == .voiceNote ? try notes.offered(message.payload) : try notes.received(message.payload) else { return say("error voice note") }
                if case .saved(let id) = answer, let note = notes.notes().first(where: { $0.id == id }) { say("got note", note.durationMs, note.file.path) }
                let (type, payload) = answer.message
                send(type, payload)
            case .assistantAsk:
                let question = try AssistantMessages.Question(decoding: message.payload)
                say("got question", question.assistant?.name ?? "?", question.isNew, question.text)
                send(.assistantAnswer, AssistantMessages.answer(question.text.contains("demain") ? .success("Oui, il fera beau demain à Paris.") : .failure(.noCredit)))
            case .mailRequest: sendMails()
            case .mailOpen:
                let id = try MailMessages.opened(message.payload)
                say("got mail open", id)
                send(.mailText, MailMessages.text(id, "Bonjour,\nLe colis arrive demain matin.\nCamille"))
            case .mailAction:
                let (id, action) = try MailMessages.action(message.payload)
                say("got mail action", id, action.map { "\($0)" } ?? "?")
                if let action { send(.mailDone, MailMessages.done(id, action, true)) }
            case .mailReply:
                let (id, text) = try MailMessages.reply(message.payload)
                say("got mail reply", id, text)
                send(.mailDone, MailMessages.done(id, .reply, true))
            case .pong: say("got pong", hex(message.payload))
            default: say("got", message.type.rawValue)
            }
        } catch {
            say("error message", message.type.rawValue)
        }
    }

    private func sendMails() {
        func item(_ service: String, _ uid: UInt32, _ from: String, _ subject: String, _ isUnread: Bool) -> MailMessages.Item {
            var account = MailAccount(name: service, address: "", password: "", imapHost: "", smtpHost: "")
            account.id = service.lowercased()
            return MailMessages.Item(account: account, mail: MailSummary(uid: uid, from: from, subject: subject, date: .now.addingTimeInterval(-600 * Double(uid)), isUnread: isUnread))
        }
        send(.mailList, MailMessages.list(.complete, [item("Gmail", 1, "Camille Roux", "Votre colis", true), item("Yahoo", 2, "La Banque", "Relevé du mois", false)]))
    }

    /// What the app sends once connected, with an agenda and cards long enough for many fragments.
    func share() {
        let now = Date.now
        send(.deviceInfo, DeviceInfo(model: "iPhone", osVersion: "iOS 26", appVersion: "test").encoded())
        send(.notificationSettings, NotificationSettings().encoded())
        send(.battery, BatteryStatus(percent: 77, state: .charging).encoded())
        send(.quickReplies, QuickReplies.encode(["J'arrive", "Été"]))
        let events = (0..<60).map { index in
            let start = now.addingTimeInterval(Double(index + 1) * 3600)
            return AgendaItem(title: "Rendez-vous \(index) " + String(repeating: "é", count: 90), location: "Salle \(index)", start: start, end: start.addingTimeInterval(1800), isAllDay: false, isReminder: false)
        }
        send(.agenda, Agenda(events, today: now).encoded())
        send(.cards, PassCards.encode([PassCard(name: "Marché", format: .ean13, value: "4006381333931"), PassCard(name: "Billet", format: .qr, value: String(repeating: "7", count: 900))]))
        let answer = """
            {"current":{"temperature_2m":12.4,"apparent_temperature":10.6,"weather_code":3,"is_day":1},
             "hourly":{"time":[\(Int(now.timeIntervalSince1970))],"temperature_2m":[12],"weather_code":[3],"precipitation_probability":[20],"is_day":[1]},
             "daily":{"time":[\(Int(now.timeIntervalSince1970))],"weather_code":[61],"temperature_2m_min":[5],"temperature_2m_max":[14],"precipitation_probability_max":[60]}}
            """
        do { send(.weather, try Weather(openMeteo: Data(answer.utf8), now: now).encoded()) } catch { say("error weather") }
        send(.healthRequest, HealthBatch.request(Set(HealthKind.allCases)))
        send(.loginCodes, LoginCodes.encode([login]))
        send(.homeItems, HomeItems.encode(.connected, lamps))
        send(.routes, Routes.encode([Route(name: "Tour du lac", points: [.init(48, 2), .init(48.01, 2)])]))
        send(.assistants, AssistantMessages.list([.claude, .chatGPT, .home]))
        sendMails()
        send(.watchReportRequest)
        say("shared")
    }
}

let login = LoginCode(uri: "otpauth://totp/Exemple:camille?secret=JBSWY3DPEHPK3PXP&issuer=Exemple")!
if CommandLine.arguments.count == 4, CommandLine.arguments[1] == "home" {
    try await testHome(CommandLine.arguments[2], CommandLine.arguments[3])
    exit(0)
}

if CommandLine.arguments.count == 5, CommandLine.arguments[1] == "mail" {
    try await testMail(CommandLine.arguments[2], UInt16(CommandLine.arguments[3])!, UInt16(CommandLine.arguments[4])!)
    exit(0)
}
if CommandLine.arguments.last == "assistants" {
    // The real services, which must at least refuse a wrong key as expected.
    for assistant in [Assistant.claude, .chatGPT] {
        do {
            try await AssistantService(assistant, key: "wrong", model: nil, searchesWeb: false)!.check()
            say("error: a wrong key was accepted by", assistant.name)
            exit(1)
        } catch {
            say(assistant.name, "says:", error)
            if (error as? AssistantFailure) != .refusedKey { exit(1) }
        }
    }
    exit(0)
}

let peer = Peer()
while let line = readLine() {
    let words = line.split(separator: " ")
    switch words.first {
    case "start": peer.start(available: Int(words[1]) ?? 20)
    case "rx": peer.receive(bytes(words[1]))
    case "approve": peer.approve()
    case "share": peer.share()
    case "rotate": peer.rotate()
    case "login": say("login", login.code(at: Date(timeIntervalSince1970: Double(words[1]) ?? 0)))
    case "ping": peer.send(.ping, bytes(words[1]))
    default: say("error command")
    }
}
