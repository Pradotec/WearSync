import Observation
import UIKit
import WearSyncCore

/// Home Assistant for the watch: this iPhone talks to it, at the address the user gave and nowhere else.
@MainActor @Observable
final class HomeModel {
    private(set) var status = HomeStatus.off
    /// Everything Home Assistant offers, to choose from.
    private(set) var available: [HomeItem] = []
    private(set) var address: String
    /// Identifiers, in the order of the watch.
    var chosen: [String] {
        didSet {
            guard chosen != oldValue else { return }
            storage.homeItems = chosen
            show()
        }
    }

    @ObservationIgnored private var commands = 0
    @ObservationIgnored private let storage: Storage
    @ObservationIgnored private let log: DiagnosticsLog
    @ObservationIgnored private let send: (MessageType, Data) -> Void

    init(storage: Storage, log: DiagnosticsLog, send: @escaping (MessageType, Data) -> Void) {
        self.storage = storage
        self.log = log
        self.send = send
        address = storage.homeAddress ?? ""
        chosen = storage.homeItems
        if storage.homeAddress != nil { status = .unreachable } // until it answers
    }

    var isSetUp: Bool { storage.homeAddress != nil }

    /// Keeps the address and the key only once Home Assistant accepted them. Nil when it did.
    func connect(address: String, token: String) async -> HomeAssistant.Failure? {
        do {
            let home = try HomeAssistant(address: address, token: token)
            available = Self.sorted(try await home.items())
            storage.homeToken = token.trimmingCharacters(in: .whitespacesAndNewlines)
            storage.homeAddress = home.address.absoluteString
            self.address = home.address.absoluteString
            status = .connected
            show()
            return nil
        } catch {
            return error as? HomeAssistant.Failure ?? .unreachable
        }
    }

    func forget() {
        storage.homeToken = nil
        storage.homeAddress = nil
        (address, available, chosen, status) = ("", [], [], .off)
        show()
    }

    func refresh() {
        guard isSetUp else { return show() }
        background { await $0.load() }
    }

    /// From the watch, for something it was given.
    func perform(_ command: HomeCommand, on id: String) {
        guard chosen.contains(id) else { return }
        background { model in
            guard let home = model.home else { return }
            do {
                if model.available.isEmpty { await model.load() }
                guard let index = model.available.firstIndex(where: { $0.id == id }) else { return }
                let item = model.available[index]
                // Known at once, so that pressing three times makes three steps.
                if let target = HomeAssistant.target(command, item) { model.available[index].target = target }
                model.commands += 1
                let number = model.commands
                try await home.perform(command, on: item)
                // Devices take a moment to tell their new state. After several commands, only the last one asks.
                for delay in [400, 1_500] {
                    try? await Task.sleep(for: .milliseconds(delay))
                    guard number == model.commands else { return }
                    await model.load()
                }
            } catch {
                model.fail(error)
            }
        }
    }

    private var home: HomeAssistant? {
        guard let address = storage.homeAddress, let token = storage.homeToken else { return nil }
        return try? HomeAssistant(address: address, token: token)
    }

    private func load() async {
        guard let home else { return }
        do {
            available = Self.sorted(try await home.items())
            status = .connected
            show()
        } catch {
            fail(error)
        }
    }

    private func fail(_ error: Error) {
        let failure = error as? HomeAssistant.Failure
        status = failure == .refused ? .refused : .unreachable
        log.add("home: \(failure.map { "\($0)" } ?? "failed")")
        show()
    }

    private func show() {
        let known = Dictionary(available.map { ($0.id, $0) }, uniquingKeysWith: { first, _ in first })
        send(.homeItems, HomeItems.encode(status, chosen.compactMap { known[$0] }))
    }

    private static func sorted(_ items: [HomeItem]) -> [HomeItem] {
        items.sorted { ($0.kind.rawValue, $0.name.lowercased()) < ($1.kind.rawValue, $1.name.lowercased()) }
    }

    /// The watch may have woken the app only for this: ask for the time to finish.
    private func background(_ work: @escaping @MainActor (HomeModel) async -> Void) {
        let task = UIApplication.shared.beginBackgroundTask(withName: "home")
        Task {
            await work(self)
            UIApplication.shared.endBackgroundTask(task)
        }
    }
}
