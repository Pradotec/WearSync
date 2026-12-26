import HealthKit
import Observation
import UIKit
import WearSyncCore

/// Shows the user's day in Apple Health on the watch, if the user turns it on.
@MainActor @Observable
final class SummaryModel {
    private(set) var isEnabled: Bool
    /// iOS may take a while to show its request.
    private(set) var isRequesting = false

    @ObservationIgnored private let reader = HealthReader()
    @ObservationIgnored private let storage: Storage
    @ObservationIgnored private let log: DiagnosticsLog
    @ObservationIgnored private let send: (MessageType, Data) -> Void
    @ObservationIgnored private var update: Task<Void, Never>?
    @ObservationIgnored private var lastRead = Date.distantPast

    private static let lifetime: TimeInterval = 15 * 60

    init(storage: Storage, log: DiagnosticsLog, send: @escaping (MessageType, Data) -> Void) {
        self.storage = storage
        self.log = log
        self.send = send
        isEnabled = storage.sharesHealth
        for name in [UIApplication.protectedDataDidBecomeAvailableNotification, UIApplication.didBecomeActiveNotification] {
            NotificationCenter.default.addObserver(forName: name, object: nil, queue: .main) { [weak self] _ in
                MainActor.assumeIsolated { self?.syncIfStale() }
            }
        }
    }

    func setEnabled(_ enabled: Bool) {
        isEnabled = enabled
        storage.sharesHealth = enabled
        guard enabled else { return sync() }
        Task {
            isRequesting = true
            defer { isRequesting = false }
            do {
                try await reader.requestAccess()
            } catch {
                log.add("health access not requested, code \((error as NSError).code)")
            }
            sync()
        }
    }

    /// Also erases it from the watch when it is turned off.
    func sync() {
        update?.cancel()
        guard isEnabled else { return send(.healthSummary, HealthSummary.none) }
        // The watch may have woken the app only for this: ask for the time to finish.
        let background = UIApplication.shared.beginBackgroundTask(withName: "summary")
        update = Task {
            do {
                let summary = try await reader.read()
                if !Task.isCancelled, isEnabled {
                    lastRead = .now
                    send(.healthSummary, summary.encoded())
                }
            } catch {
                // Usually a locked iPhone: the watch keeps the previous one, with its time.
                log.add("health not read, code \((error as NSError).code)")
            }
            UIApplication.shared.endBackgroundTask(background)
        }
    }

    func syncIfStale() {
        if isEnabled, Date.now.timeIntervalSince(lastRead) > Self.lifetime { sync() }
    }
}

/// Reads Apple Health for the summary. HealthKit merges the sources of a total by itself, but not those of sleep.
@MainActor
final class HealthReader {
    private static let types: Set<HKObjectType> = [
        HKQuantityType(.stepCount), HKQuantityType(.distanceWalkingRunning), HKQuantityType(.activeEnergyBurned),
        HKQuantityType(.heartRate), HKQuantityType(.restingHeartRate), HKCategoryType(.sleepAnalysis),
    ]
    private static let beatsPerMinute = HKUnit.count().unitDivided(by: .minute())

    private let store = HKHealthStore()

    func requestAccess() async throws {
        guard HKHealthStore.isHealthDataAvailable() else { return }
        // Seen in the simulator: a request to read only takes back the permission to write the same types. So it names
        // again what the user was already asked, which iOS does not ask twice.
        let known = HealthWriter.allTypes.filter { store.authorizationStatus(for: $0) != .notDetermined }
        try await store.requestAuthorization(toShare: known, read: Self.types)
    }

    func read(now: Date = .now) async throws -> HealthSummary {
        var summary = HealthSummary(date: now)
        guard HKHealthStore.isHealthDataAvailable() else { return summary }
        let today = Calendar.current.startOfDay(for: now)
        summary.steps = try await total(.stepCount, .count(), since: today)
        summary.distance = try await total(.distanceWalkingRunning, .meter(), since: today)
        summary.activeEnergy = try await total(.activeEnergyBurned, .kilocalorie(), since: today)
        if let beat = try await latest(.heartRate, since: today) {
            summary.heart = .init(beatsPerMinute: Self.rate(beat), date: beat.startDate)
        }
        // iOS works it out during the day: yesterday's stays the latest for a while.
        summary.restingHeartRate = try await latest(.restingHeartRate, since: today.addingTimeInterval(-24 * 3600)).map(Self.rate)
        summary.sleep = try await sleep(since: today.addingTimeInterval(-6 * 3600))
        return summary
    }

    private static func rate(_ sample: HKQuantitySample) -> Int { Int(sample.quantity.doubleValue(for: beatsPerMinute).rounded()) }

    private func total(_ identifier: HKQuantityTypeIdentifier, _ unit: HKUnit, since start: Date) async throws -> Int? {
        let samples = HKSamplePredicate.quantitySample(type: HKQuantityType(identifier), predicate: HKQuery.predicateForSamples(withStart: start, end: nil))
        do {
            let statistics = try await HKStatisticsQueryDescriptor(predicate: samples, options: .cumulativeSum).result(for: store)
            return statistics?.sumQuantity().map { Int($0.doubleValue(for: unit).rounded()) }
        } catch let error as HKError where Self.isMissing(error) {
            return nil
        }
    }

    private func latest(_ identifier: HKQuantityTypeIdentifier, since start: Date) async throws -> HKQuantitySample? {
        let samples = HKSamplePredicate.quantitySample(type: HKQuantityType(identifier), predicate: HKQuery.predicateForSamples(withStart: start, end: nil))
        do {
            return try await HKSampleQueryDescriptor(predicates: [samples], sortDescriptors: [SortDescriptor(\.startDate, order: .reverse)], limit: 1)
                .result(for: store).first
        } catch let error as HKError where Self.isMissing(error) {
            return nil
        }
    }

    private func sleep(since start: Date) async throws -> Night? {
        let samples = HKSamplePredicate.categorySample(type: HKCategoryType(.sleepAnalysis), predicate: HKQuery.predicateForSamples(withStart: start, end: nil))
        do {
            let found = try await HKSampleQueryDescriptor(predicates: [samples], sortDescriptors: []).result(for: store)
            return Night(found.compactMap(Self.segment))
        } catch let error as HKError where Self.isMissing(error) {
            return nil
        }
    }

    static func segment(_ sample: HKCategorySample) -> Night.Segment? {
        let stage: Night.Segment.Stage
        switch HKCategoryValueSleepAnalysis(rawValue: sample.value) {
        case .asleepDeep: stage = .deep
        case .asleepREM: stage = .rem
        case .asleepCore, .asleepUnspecified: stage = .asleep
        default: return nil // in bed, or awake
        }
        return Night.Segment(source: sample.sourceRevision.source.bundleIdentifier, stage: stage, start: sample.startDate, end: sample.endDate)
    }

    /// Nothing recorded, or nothing WearSync may know of. Anything else, such as a locked iPhone, is a failure.
    private static func isMissing(_ error: HKError) -> Bool {
        [.errorNoData, .errorAuthorizationNotDetermined, .errorAuthorizationDenied].contains(error.code)
    }
}
