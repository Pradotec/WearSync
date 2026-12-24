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

struct WearSyncShortcuts: AppShortcutsProvider {
    static var appShortcuts: [AppShortcut] {
        AppShortcut(intent: RingWatchIntent(), phrases: ["Ring my watch with \(.applicationName)"], shortTitle: "Ring my watch", systemImageName: "bell.and.waves.left.and.right")
        AppShortcut(intent: WatchBatteryIntent(), phrases: ["Watch battery with \(.applicationName)"], shortTitle: "Watch battery", systemImageName: "battery.75percent")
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

    /// iOS gives an intent about thirty seconds.
    fileprivate func wait(until condition: (AppModel) -> Bool) async -> Bool {
        for _ in 0..<40 {
            if condition(self) { return true }
            try? await Task.sleep(for: .milliseconds(250))
        }
        return condition(self)
    }
}
