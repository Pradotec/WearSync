import HealthKit
import WearSyncCore

/// Writes what the watch measured to Apple Health.
///
/// Every sample carries a sync identifier derived from the record, so HealthKit itself ignores a batch
/// received twice. WearSync asks for write access only: it can read back its own samples, nothing else.
@MainActor
final class HealthWriter {
    static let types: [HealthKind: HKSampleType] = [
        .heartRate: HKQuantityType(.heartRate),
        .steps: HKQuantityType(.stepCount),
        .distance: HKQuantityType(.distanceWalkingRunning),
        .floors: HKQuantityType(.flightsClimbed),
        .activeEnergy: HKQuantityType(.activeEnergyBurned),
        .restingHeartRate: HKQuantityType(.restingHeartRate),
        .oxygenSaturation: HKQuantityType(.oxygenSaturation),
        .sleep: HKCategoryType(.sleepAnalysis),
        .workout: HKObjectType.workoutType(),
    ]

    /// Marks the samples of one sleep session, to replace them together.
    private static let sessionKey = "WearSyncSession"
    private static let detailedKey = "WearSyncDetailed"

    private let store = HKHealthStore()

    var isAvailable: Bool { HKHealthStore.isHealthDataAvailable() }

    /// Kinds the user lets WearSync write.
    var authorized: Set<HealthKind> {
        guard isAvailable else { return [] }
        return Set(Self.types.filter { store.authorizationStatus(for: $0.value) == .sharingAuthorized }.keys)
    }

    /// True until the user has answered for every kind.
    var needsRequest: Bool {
        isAvailable && Self.types.values.contains { store.authorizationStatus(for: $0) == .notDetermined }
    }

    func requestAuthorization() async throws {
        try await store.requestAuthorization(toShare: Set(Self.types.values), read: [])
    }

    /// Throws when Apple Health did not save the batch, for example while the iPhone is locked.
    func save(_ batch: HealthBatch, from device: HKDevice) async throws {
        switch batch.records {
        case .quantities(let kind, let items):
            let samples = Self.samples(kind, items, device: device)
            if !samples.isEmpty { try await store.save(samples) }
        case .sleep(let sessions):
            for session in sessions { try await save(session, device: device) }
        case .workouts(let workouts):
            for workout in workouts { try await save(workout, device: device) }
        }
    }

    // MARK: Conversion

    static func samples(_ kind: HealthKind, _ items: [Quantity], device: HKDevice) -> [HKQuantitySample] {
        guard let type = types[kind] as? HKQuantityType, let unit = unit(kind) else { return [] }
        // An invalid sample makes HealthKit refuse, or crash on, the whole array.
        return items.filter { $0.value.isFinite && $0.value > 0 && $0.end >= $0.start }.map { item in
            HKQuantitySample(
                type: type, quantity: HKQuantity(unit: unit, doubleValue: item.value),
                start: date(item.start), end: date(item.end), device: device,
                metadata: [
                    HKMetadataKeySyncIdentifier: "wearsync-\(kind.rawValue)-\(item.start)-\(item.end)",
                    HKMetadataKeySyncVersion: 1,
                ]
            )
        }
    }

    static func samples(_ session: SleepSession, device: HKDevice) -> [HKCategorySample] {
        session.segments.enumerated().filter { $1.end > $1.start }.map { index, segment in
            let value: HKCategoryValueSleepAnalysis = switch segment.stage {
            case .asleep: .asleepUnspecified
            case .awake: .awake
            case .light: .asleepCore
            case .deep: .asleepDeep
            case .rem: .asleepREM
            }
            return HKCategorySample(
                type: HKCategoryType(.sleepAnalysis), value: value.rawValue,
                start: date(segment.start), end: date(segment.end), device: device,
                metadata: [
                    HKMetadataKeySyncIdentifier: "wearsync-sleep-\(session.id)-\(index)",
                    HKMetadataKeySyncVersion: NSNumber(value: session.version),
                    sessionKey: session.id,
                    detailedKey: session.detailed,
                ]
            )
        }
    }

    static func activity(_ activity: WorkoutActivity) -> HKWorkoutActivityType {
        switch activity {
        case .other: .other
        case .walking: .walking
        case .running: .running
        case .cycling: .cycling
        case .swimming: .swimming
        case .strength: .traditionalStrengthTraining
        case .yoga: .yoga
        case .hiking: .hiking
        case .elliptical: .elliptical
        case .rowing: .rowing
        case .hiit: .highIntensityIntervalTraining
        case .stairs: .stairClimbing
        case .dancing: .cardioDance
        case .pilates: .pilates
        case .tennis: .tennis
        case .football: .soccer
        case .basketball: .basketball
        }
    }

    private static func unit(_ kind: HealthKind) -> HKUnit? {
        switch kind {
        case .heartRate, .restingHeartRate: .count().unitDivided(by: .minute())
        case .steps, .floors: .count()
        case .distance: .meter()
        case .activeEnergy: .kilocalorie()
        case .oxygenSaturation: .percent()
        case .sleep, .workout: nil
        }
    }

    private static func date(_ milliseconds: UInt64) -> Date { Date(timeIntervalSince1970: Double(milliseconds) / 1000) }

    // MARK: Saving

    private func save(_ session: SleepSession, device: HKDevice) async throws {
        let samples = Self.samples(session, device: device)
        guard let start = samples.map(\.startDate).min(), let end = samples.map(\.endDate).max() else { return }
        let type = HKCategoryType(.sleepAnalysis)
        let overlap = HKQuery.predicateForSamples(withStart: start, end: end)
        func detailed(_ value: Bool) -> NSPredicate {
            let mark = HKQuery.predicateForObjects(withMetadataKey: Self.detailedKey, operatorType: .equalTo, value: value)
            return NSCompoundPredicate(andPredicateWithSubpredicates: [overlap, mark])
        }

        if session.detailed {
            // An updated session may have fewer stages; the system's coarse sleep is now superseded.
            let previous = HKQuery.predicateForObjects(withMetadataKey: Self.sessionKey, operatorType: .equalTo, value: session.id)
            try await delete(type, matching: previous)
            try await delete(type, matching: detailed(false))
        } else {
            let own = HKSamplePredicate.categorySample(type: type, predicate: detailed(true))
            let better = try await HKSampleQueryDescriptor(predicates: [own], sortDescriptors: [], limit: 1).result(for: store)
            guard better.isEmpty else { return }
        }
        try await store.save(samples)
    }

    /// Only ever reaches samples written by WearSync: HealthKit protects those of other apps.
    private func delete(_ type: HKSampleType, matching predicate: NSPredicate) async throws {
        do {
            _ = try await store.deleteObjects(of: type, predicate: predicate)
        } catch let error as HKError where error.code == .errorNoData {
            // Nothing to replace.
        }
    }

    private func save(_ workout: Workout, device: HKDevice) async throws {
        guard workout.end > workout.start else { return }
        let configuration = HKWorkoutConfiguration()
        configuration.activityType = Self.activity(workout.activity)
        let builder = HKWorkoutBuilder(healthStore: store, configuration: configuration, device: device)
        try await builder.beginCollection(at: Self.date(workout.start))
        try await builder.addMetadata([
            HKMetadataKeySyncIdentifier: "wearsync-workout-\(workout.id)",
            HKMetadataKeySyncVersion: NSNumber(value: workout.version),
        ])
        try await builder.endCollection(at: Self.date(workout.end))
        _ = try await builder.finishWorkout()
    }

    // MARK: Reading back

    struct Summary: Equatable {
        var steps: Int?
        var heartRate: Int?
        var heartRateDate: Date?
        /// Asleep during the last night, stages added up.
        var sleep: TimeInterval?
        var workouts = 0
    }

    /// What WearSync itself wrote: today's totals, and sleep since yesterday evening.
    func summary(now: Date = .now) async throws -> Summary {
        var summary = Summary()
        guard isAvailable else { return summary }
        let calendar = Calendar.current
        let today = calendar.startOfDay(for: now)
        let own = HKQuery.predicateForObjects(from: .default())
        func since(_ start: Date) -> NSPredicate {
            NSCompoundPredicate(andPredicateWithSubpredicates: [own, HKQuery.predicateForSamples(withStart: start, end: nil)])
        }

        let steps = HKSamplePredicate.quantitySample(type: HKQuantityType(.stepCount), predicate: since(today))
        let total = try await HKStatisticsQueryDescriptor(predicate: steps, options: .cumulativeSum).result(for: store)
        summary.steps = total?.sumQuantity().map { Int($0.doubleValue(for: .count())) }

        let beats = HKSamplePredicate.quantitySample(type: HKQuantityType(.heartRate), predicate: since(today))
        let last = try await HKSampleQueryDescriptor(predicates: [beats], sortDescriptors: [SortDescriptor(\.startDate, order: .reverse)], limit: 1)
            .result(for: store).first
        summary.heartRate = last.map { Int($0.quantity.doubleValue(for: .count().unitDivided(by: .minute())).rounded()) }
        summary.heartRateDate = last?.startDate

        let evening = today.addingTimeInterval(-6 * 3600)
        let night = HKSamplePredicate.categorySample(type: HKCategoryType(.sleepAnalysis), predicate: since(evening))
        let asleep = try await HKSampleQueryDescriptor(predicates: [night], sortDescriptors: []).result(for: store).filter {
            HKCategoryValueSleepAnalysis(rawValue: $0.value).map(HKCategoryValueSleepAnalysis.allAsleepValues.contains) ?? false
        }
        if !asleep.isEmpty { summary.sleep = asleep.reduce(0) { $0 + $1.endDate.timeIntervalSince($1.startDate) } }

        let workouts = HKSamplePredicate.workout(since(today))
        summary.workouts = try await HKSampleQueryDescriptor(predicates: [workouts], sortDescriptors: []).result(for: store).count
        return summary
    }
}
