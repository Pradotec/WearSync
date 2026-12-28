import HealthKit
import Observation
import UIKit
import WearSyncCore

/// Moves batches from the watch to Apple Health. A batch is acknowledged only after it was saved: until
/// then the watch keeps it.
@MainActor @Observable
final class HealthModel {
    private(set) var status: HealthStatus?
    private(set) var summary = HealthWriter.Summary()
    private(set) var authorized: Set<HealthKind> = []
    private(set) var needsRequest = false
    /// iOS may take a while to show its request.
    private(set) var isRequesting = false
    private(set) var lastSaved: Date?
    private(set) var problem: String?

    var isAvailable: Bool { writer.isAvailable }

    @ObservationIgnored private let writer = HealthWriter()
    @ObservationIgnored private let log: DiagnosticsLog
    @ObservationIgnored private let send: (MessageType, Data) -> Void
    @ObservationIgnored private var saving = false
    @ObservationIgnored private var lastResume = Date.distantPast
    private static let patience: TimeInterval = 600

    init(log: DiagnosticsLog, send: @escaping (MessageType, Data) -> Void) {
        self.log = log
        self.send = send
        refreshAuthorization()
        // Apple Health may be unreadable while the iPhone is locked: resume as soon as it is not.
        for name in [UIApplication.protectedDataDidBecomeAvailableNotification, UIApplication.didBecomeActiveNotification] {
            NotificationCenter.default.addObserver(self, selector: #selector(resume), name: name, object: nil)
        }
    }

    func requestAuthorization() async {
        guard !isRequesting else { return }
        isRequesting = true
        defer { isRequesting = false }
        do {
            try await writer.requestAuthorization()
        } catch {
            report(error)
        }
        resume()
    }

    /// Asks the watch for everything it kept. Harmless when it has nothing, or is away.
    @objc func resume() {
        lastResume = .now
        refreshAuthorization()
        send(.healthRequest, HealthBatch.request(authorized))
        Task { await refreshSummary() }
    }

    /// The watch waits for an answer to each batch. One that could not be saved, or was lost, must not stop the others
    /// until someone opens the app.
    func resumeIfStuck() {
        guard problem != nil || (status?.pending ?? 0) > 0, Date.now.timeIntervalSince(lastResume) > Self.patience else { return }
        resume()
    }

    func receive(_ batch: HealthBatch, from watch: SavedWatch?) {
        guard !saving else { return } // sent again after a repeated request
        saving = true
        let device = HKDevice(
            name: watch?.name, manufacturer: nil, model: watch?.info?.model, hardwareVersion: nil, firmwareVersion: nil,
            softwareVersion: watch?.info?.osVersion, localIdentifier: nil, udiDeviceIdentifier: nil
        )
        // iOS may have woken the app only for this packet: ask for the time to finish.
        let background = UIApplication.shared.beginBackgroundTask(withName: "health")
        Task {
            do {
                try await writer.save(batch, from: device)
                saving = false
                lastSaved = .now
                problem = nil
                send(.healthAck, batch.acknowledgement)
            } catch {
                saving = false
                report(error)
            }
            UIApplication.shared.endBackgroundTask(background)
        }
    }

    func update(_ status: HealthStatus) {
        self.status = status
        if status.pending == 0 { Task { await refreshSummary() } }
    }

    func forget() {
        status = nil
        lastSaved = nil
        problem = nil
    }

    func refreshSummary() async {
        if let latest = try? await writer.summary() { summary = latest }
    }

    private func refreshAuthorization() {
        authorized = writer.authorized
        needsRequest = writer.needsRequest
    }

    private func report(_ error: Error) {
        let code = (error as NSError).code
        log.add("health: not saved, code \(code)")
        problem = (error as? HKError)?.code == .errorDatabaseInaccessible
            ? String(localized: "Waiting for this iPhone to be unlocked.")
            : String(localized: "Apple Health did not accept the last data (code \(code)). The watch keeps it.")
    }
}
