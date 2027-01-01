import Observation
import UIKit
import UserNotifications
import WearSyncCore

/// What the screens show and do, above the Bluetooth link.
@MainActor @Observable
final class AppModel {
    /// The one the app runs with. Shortcuts have no other way to it.
    static weak var running: AppModel?

    let link: WatchLink
    let ringer = Ringer()
    let log = DiagnosticsLog()
    let health: HealthModel
    let agenda: AgendaModel
    let summary: SummaryModel
    let camera: CameraModel
    let weather: WeatherModel
    let home: HomeModel
    let voiceNotes: VoiceNotesModel
    let assistant: AssistantModel
    let mail: MailModel
    let icons: AppIconModel

    private(set) var battery: BatteryStatus?
    private(set) var linkStatus: LinkStatus?
    private(set) var report: WatchReport?
    private(set) var knownApps: [KnownApp]
    private(set) var lastSync: Date?
    private(set) var ringingWatch = false
    private(set) var face: FaceStatus?
    /// Asked for, without an answer yet.
    private(set) var changingFace: FaceDesign?
    private(set) var roundTrip: Duration?

    var settings: NotificationSettings {
        didSet {
            guard settings != oldValue else { return }
            storage.notificationSettings = settings
            link.send(.notificationSettings, settings.encoded())
        }
    }

    /// A Focus made the watch quiet, and will end it.
    private(set) var isQuietFromFocus: Bool

    func followFocus(_ quiet: Bool) {
        if quiet {
            if storage.quietBeforeFocus == nil { storage.quietBeforeFocus = isQuiet }
            isQuiet = true
        } else if let before = storage.quietBeforeFocus {
            storage.quietBeforeFocus = nil
            isQuiet = before
        }
        isQuietFromFocus = storage.quietBeforeFocus == false
    }

    private(set) var warnsWatchBattery: Bool

    /// The watch then shows notifications without vibrating. Calls still ring.
    var isQuiet: Bool {
        didSet {
            guard isQuiet != oldValue else { return }
            storage.isQuiet = isQuiet
            link.send(.quiet, EverydayMessages.quiet(isQuiet))
        }
    }

    var quickReplies: [String] {
        didSet {
            guard quickReplies != oldValue else { return }
            storage.quickReplies = quickReplies
            link.send(.quickReplies, QuickReplies.encode(quickReplies))
        }
    }

    var cards: [PassCard] {
        didSet {
            guard cards != oldValue else { return }
            storage.cards = cards
            link.send(.cards, PassCards.encode(cards))
        }
    }

    var routes: [Route] {
        didSet {
            guard routes != oldValue else { return }
            RouteFiles().save(routes)
            link.send(.routes, Routes.encode(routes))
        }
    }

    /// Set when a file chosen or shared by the user could not be added.
    var routeProblem = false

    func addRoute(from file: URL) {
        guard routes.count < Routes.maxCount, let route = RouteFiles.read(file) else { return routeProblem = true }
        routes.append(route)
    }

    var loginCodes: [LoginCode] {
        didSet {
            guard loginCodes != oldValue else { return }
            storage.loginCodes = loginCodes
            link.send(.loginCodes, LoginCodes.encode(loginCodes))
        }
    }

    @ObservationIgnored private let storage: Storage
    @ObservationIgnored private var lowBattery = LowBattery()
    @ObservationIgnored private var pingStarted: ContinuousClock.Instant?

    init(storage: Storage = Storage()) {
        self.storage = storage
        settings = storage.notificationSettings
        knownApps = storage.knownApps
        quickReplies = storage.quickReplies
        cards = storage.cards
        loginCodes = storage.loginCodes
        routes = RouteFiles().load()
        warnsWatchBattery = storage.warnsWatchBattery
        isQuiet = storage.isQuiet
        isQuietFromFocus = storage.quietBeforeFocus == false
        let link = WatchLink(storage: storage, log: log)
        self.link = link
        health = HealthModel(log: log) { [weak link] in link?.send($0, $1) }
        agenda = AgendaModel(storage: storage, log: log) { [weak link] in link?.send($0, $1) }
        summary = SummaryModel(storage: storage, log: log) { [weak link] in link?.send($0, $1) }
        weather = WeatherModel(storage: storage, log: log) { [weak link] in link?.send($0, $1) }
        home = HomeModel(storage: storage, log: log) { [weak link] in link?.send($0, $1) }
        assistant = AssistantModel(storage: storage, log: log, home: { [home] in home.home }) { [weak link] in link?.send($0, $1) }
        mail = MailModel(storage: storage, log: log) { [weak link] in link?.send($0, $1) }
        icons = AppIconModel(storage: storage, log: log) { [weak link] in link?.send($0, $1) }
        voiceNotes = VoiceNotesModel(log: log) { [weak link] in link?.send($0, $1) }
        camera = CameraModel(log: log) { [weak link] in link?.send($0, $1) }
        link.onEstablished = { [weak self] in self?.sendEverything() }
        link.onLost = { [weak self] in self?.camera.watchLost() }
        link.onMessage = { [weak self] in self?.receive($0) }
        ringer.onSilenced = { [weak self] in self?.link.send(.findStop) }
    }

    func start() {
        link.start()
        UIDevice.current.isBatteryMonitoringEnabled = true
        for name in [UIDevice.batteryLevelDidChangeNotification, UIDevice.batteryStateDidChangeNotification] {
            NotificationCenter.default.addObserver(self, selector: #selector(sendBattery), name: name, object: nil)
        }
        NotificationCenter.default.addObserver(self, selector: #selector(sendClock), name: UIApplication.significantTimeChangeNotification, object: nil)
    }

    func show(_ text: String, title: String) { link.send(.showText, EverydayMessages.text(text, title: title)) }
    func startTimer(seconds: Int) { link.send(.timerStart, EverydayMessages.timer(seconds: seconds)) }

    @objc private func sendClock() { link.send(.clock, EverydayMessages.clock(.now, offset: TimeZone.current.secondsFromGMT())) }

    func ringWatch(_ ring: Bool) {
        link.send(ring ? .findStart : .findStop)
        ringingWatch = ring
    }

    func requestFace() { link.send(.watchFaceSelect, FaceDesign.select(nil)) }

    func changeFace(_ design: FaceDesign) {
        changingFace = design
        link.send(.watchFaceSelect, FaceDesign.select(design))
        // A watch app from before 0.28 does not answer.
        Task {
            try? await Task.sleep(for: .seconds(45))
            if changingFace == design { changingFace = nil }
        }
    }

    func requestReport() { link.send(.watchReportRequest) }

    func ping() {
        pingStarted = .now
        link.send(.ping)
    }

    func forgetWatch() {
        link.forget()
        battery = nil
        linkStatus = nil
        report = nil
        face = nil
        changingFace = nil
        knownApps = []
        lastSync = nil
        health.forget()
    }

    /// Needs the permission to show notifications.
    func setWarnsWatchBattery(_ enabled: Bool) {
        warnsWatchBattery = enabled
        storage.warnsWatchBattery = enabled
        guard enabled else { return clearBatteryWarning() }
        Task {
            guard await !Ringer.requestPermission() else { return }
            warnsWatchBattery = false
            storage.warnsWatchBattery = false
        }
    }

    private func checkWatchBattery() {
        guard let battery else { return }
        switch lowBattery.update(battery) {
        case .warn:
            guard warnsWatchBattery else { return }
            let content = UNMutableNotificationContent()
            content.title = String(localized: "Watch battery low")
            content.body = String(localized: "\(battery.percent ?? 0)% left")
            UNUserNotificationCenter.current().add(UNNotificationRequest(identifier: Self.batteryWarning, content: content, trigger: nil))
        case .clear: clearBatteryWarning()
        case .none: break
        }
    }

    private func clearBatteryWarning() {
        UNUserNotificationCenter.current().removeDeliveredNotifications(withIdentifiers: [Self.batteryWarning])
    }

    private static let batteryWarning = "watch-battery"

    private func sendEverything() {
        ringingWatch = false
        camera.watchBack()
        let device = UIDevice.current
        let info = DeviceInfo(model: device.model, osVersion: "\(device.systemName) \(device.systemVersion)", appVersion: Self.version)
        link.send(.deviceInfo, info.encoded())
        link.send(.notificationSettings, settings.encoded())
        link.send(.quickReplies, QuickReplies.encode(quickReplies))
        link.send(.quiet, EverydayMessages.quiet(isQuiet))
        sendClock()
        icons.connected()
        if cards.isEmpty { cards = storage.cards } // the Keychain was locked when iOS started the app
        link.send(.cards, PassCards.encode(cards))
        if loginCodes.isEmpty { loginCodes = storage.loginCodes }
        link.send(.loginCodes, LoginCodes.encode(loginCodes))
        if routes.isEmpty { routes = RouteFiles().load() } // locked, too
        link.send(.routes, Routes.encode(routes))
        sendBattery()
        health.resume()
        agenda.connected()
        summary.sync()
        weather.sync()
        home.refresh()
        assistant.sync()
        mail.sync()
    }

    @objc private func sendBattery() {
        let device = UIDevice.current
        let state: BatteryStatus.State = switch device.batteryState {
        case .unplugged: .discharging
        case .charging: .charging
        case .full: .full
        default: .unknown
        }
        let percent = device.batteryLevel < 0 ? nil : Int((device.batteryLevel * 100).rounded())
        link.send(.battery, BatteryStatus(percent: percent, state: state).encoded())
    }

    private func receive(_ message: Message) {
        lastSync = .now
        do {
            switch message.type {
            case .deviceInfo: link.updateInfo(try DeviceInfo(decoding: message.payload))
            case .battery:
                battery = try BatteryStatus(decoding: message.payload)
                checkWatchBattery()
                agenda.syncIfStale()
                summary.syncIfStale()
                health.resumeIfStuck()
            case .reminderDone: agenda.complete(try Agenda.completedReminder(message.payload))
            case .reminderAdd: agenda.add(try NewReminder(decoding: message.payload))
            case .healthSummaryRequest: summary.sync()
            case .weatherRequest: weather.sync()
            case .homeRequest: home.refresh()
            case .homeCommand:
                let (id, command) = try HomeCommand.decode(message.payload)
                home.perform(command, on: id)
            case .cameraCommand: if let command = try CameraCommand(decoding: message.payload) { camera.handle(command) }
            case .cameraFrameRequest: camera.requestFrame()
            case .watchReport: report = try WatchReport(decoding: message.payload)
            case .linkStatus: linkStatus = try LinkStatus(decoding: message.payload)
            case .notificationApps: merge(try KnownApp.decodeAll(message.payload))
            case .appIconRequest: icons.answer(try AppIcons.requested(message.payload), known: knownApps.map(\.id))
            case .watchFace:
                face = try FaceStatus(decoding: message.payload)
                changingFace = nil
            case .healthStatus: health.update(try HealthStatus(decoding: message.payload))
            case .healthBatch: health.receive(try HealthBatch(decoding: message.payload), from: link.watch)
            case .assistantAsk: assistant.answer(try AssistantMessages.Question(decoding: message.payload))
            case .mailRequest: mail.list()
            case .mailOpen: mail.open(try MailMessages.opened(message.payload))
            case .mailAction:
                let (id, action) = try MailMessages.action(message.payload)
                if let action, action != .reply { mail.perform(action, on: id) }
            case .mailReply:
                let (id, text) = try MailMessages.reply(message.payload)
                if !text.isEmpty { mail.perform(.reply, on: id, reply: text) }
            case .voiceNote: try voiceNotes.offered(message.payload)
            case .voiceNotePart: try voiceNotes.received(message.payload)
            case .findStart:
                camera.dismiss() // it would cover the button that stops the sound
                ringer.start()
            case .findStop:
                ringer.stop()
                ringingWatch = false
            case .ping: link.send(.pong, message.payload)
            case .pong: roundTrip = pingStarted.map { ContinuousClock.now - $0 }
            case .unpair: forgetWatch()
            default: break // from a newer version
            }
        } catch {
            log.add("message \(message.type.rawValue) malformed")
        }
    }

    /// The watch only remembers apps since it started, so earlier ones are kept here.
    private func merge(_ apps: [KnownApp]) {
        var byId = Dictionary(knownApps.map { ($0.id, $0) }, uniquingKeysWith: { $1 })
        for app in apps { byId[app.id] = app }
        let merged = byId.values.sorted { $0.name.localizedStandardCompare($1.name) == .orderedAscending }
        guard merged != knownApps else { return }
        knownApps = merged
        storage.knownApps = merged
    }

    static var version: String { Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? "?" }
}
