import AppIntents

/// For Siri and the Shortcuts app. iOS may start WearSync in the background for them.
struct RingWatchIntent: AppIntent {
    static let title: LocalizedStringResource = "Ring my watch"
    static let description = IntentDescription("Makes the watch ring until you stop it on the watch.")

    @MainActor func perform() async throws -> some IntentResult & ProvidesDialog {
        try await AppModel.connected().ringWatch(true)
        return .result(dialog: "Your watch is ringing.")
    }
}

struct WatchBatteryIntent: AppIntent {
    static let title: LocalizedStringResource = "Watch battery"
    static let description = IntentDescription("Gives the battery level of the watch.")

    @MainActor func perform() async throws -> some IntentResult & ReturnsValue<Int> & ProvidesDialog {
        let model = try await AppModel.connected()
        // The watch sends its level as soon as it is connected.
        guard await model.wait(until: { $0.battery?.percent != nil }), let percent = model.battery?.percent else {
            throw WatchUnavailable.noAnswer
        }
        return .result(value: percent, dialog: "Your watch is at \(percent) percent.")
    }
}

struct ShowOnWatchIntent: AppIntent {
    static let title: LocalizedStringResource = "Show on my watch"
    static let description = IntentDescription("Shows a text on the watch, which vibrates.")

    @Parameter(title: "Text", inputOptions: String.IntentInputOptions(multiline: true)) var text: String
    @Parameter(title: "Title", default: "") var header: String

    static var parameterSummary: some ParameterSummary { Summary("Show \(\.$text) on my watch") { \.$header } }

    @MainActor func perform() async throws -> some IntentResult {
        try await AppModel.connected().show(text, title: header)
        return .result()
    }
}

struct StartWatchTimerIntent: AppIntent {
    static let title: LocalizedStringResource = "Start a timer on my watch"
    static let description = IntentDescription("The watch rings at the end, even without the iPhone.")

    @Parameter(title: "Minutes", default: 5, inclusiveRange: (1, 1440)) var minutes: Int

    static var parameterSummary: some ParameterSummary { Summary("Start a timer of \(\.$minutes) minutes on my watch") }

    @MainActor func perform() async throws -> some IntentResult & ProvidesDialog {
        try await AppModel.connected().startTimer(seconds: minutes * 60)
        return .result(dialog: "\(minutes) min on your watch.")
    }
}

struct QuietWatchIntent: AppIntent {
    static let title: LocalizedStringResource = "Quiet watch"
    static let description = IntentDescription("Notifications arrive on the watch without vibrating. Calls still ring.")

    @Parameter(title: "Quiet", default: true) var quiet: Bool

    /// Kept for later when the watch is away.
    @MainActor func perform() async throws -> some IntentResult {
        guard let model = AppModel.running else { throw WatchUnavailable.notPaired }
        model.isQuiet = quiet
        await model.reachWatch()
        return .result()
    }
}

/// In iOS Settings > Focus, the watch can follow a Focus. iOS runs it again with the default value when the Focus ends.
struct WatchFocusFilter: SetFocusFilterIntent {
    static let title: LocalizedStringResource = "Quiet watch"
    static let description: IntentDescription? = IntentDescription("Notifications arrive on the watch without vibrating. Calls still ring.")

    @Parameter(title: "Quiet", default: false) var quiet: Bool

    var displayRepresentation: DisplayRepresentation {
        DisplayRepresentation(title: quiet ? "The watch does not vibrate" : "The watch vibrates")
    }

    @MainActor func perform() async throws -> some IntentResult {
        guard let model = AppModel.running else { throw WatchUnavailable.noAnswer }
        model.followFocus(quiet)
        await model.reachWatch()
        return .result()
    }
}

struct WearSyncShortcuts: AppShortcutsProvider {
    static var appShortcuts: [AppShortcut] {
        AppShortcut(intent: RingWatchIntent(), phrases: ["Ring my watch with \(.applicationName)"], shortTitle: "Ring my watch", systemImageName: "bell.and.waves.left.and.right")
        AppShortcut(intent: WatchBatteryIntent(), phrases: ["Watch battery with \(.applicationName)"], shortTitle: "Watch battery", systemImageName: "battery.75percent")
        AppShortcut(intent: StartWatchTimerIntent(), phrases: ["Start a timer on my watch with \(.applicationName)"], shortTitle: "Watch timer", systemImageName: "timer")
        AppShortcut(intent: ShowOnWatchIntent(), phrases: ["Show a text on my watch with \(.applicationName)"], shortTitle: "Show on my watch", systemImageName: "text.bubble")
        AppShortcut(intent: QuietWatchIntent(), phrases: ["Quiet my watch with \(.applicationName)"], shortTitle: "Quiet watch", systemImageName: "bell.slash")
    }
}

enum WatchUnavailable: Error, CustomLocalizedStringResourceConvertible {
    case notPaired, noAnswer

    var localizedStringResource: LocalizedStringResource {
        switch self {
        case .notPaired: "Pair your watch in WearSync first."
        case .noAnswer: "Your watch does not answer. It may be out of reach."
        }
    }
}

extension AppModel {
    /// The app's model, once its watch is connected.
    fileprivate static func connected() async throws -> AppModel {
        guard let model = running, model.link.watch != nil else { throw WatchUnavailable.notPaired }
        guard await model.wait(until: { $0.link.isEstablished }) else { throw WatchUnavailable.noAnswer }
        return model
    }

    /// Without this, iOS would suspend the app before a change has left. When the watch is away, it gets it later.
    fileprivate func reachWatch() async {
        if link.watch != nil { _ = await wait(until: { $0.link.isEstablished }) }
    }

    /// iOS gives an intent about thirty seconds.
    fileprivate func wait(until condition: (AppModel) -> Bool) async -> Bool {
        for _ in 0..<40 {
            if condition(self) { return true }
            try? await Task.sleep(for: .milliseconds(250))
        }
        return condition(self)
    }
}
