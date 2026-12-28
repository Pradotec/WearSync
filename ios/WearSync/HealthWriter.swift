import CoreLocation
import HealthKit
import WearSyncCore

/// Writes what the watch measured to Apple Health.
///
/// Every sample carries a sync identifier derived from the record, so HealthKit itself ignores a batch
/// received twice. Besides its own samples, WearSync reads the user's weight only, to leave the energy of the body at rest
/// out of workouts.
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
        .vo2Max: HKQuantityType(.vo2Max),
        .respiratoryRate: HKQuantityType(.respiratoryRate),
        .mindfulness: HKCategoryType(.mindfulSession),
        .water: HKQuantityType(.dietaryWater),
        .sleep: HKCategoryType(.sleepAnalysis),
        .workout: HKObjectType.workoutType(),
        .recordedWorkout: HKObjectType.workoutType(),
    ]

    /// Only found inside recorded workouts, which do without them if need be.
    private static let workoutTypes: Set<HKSampleType> = [HKQuantityType(.distanceCycling), HKSeriesType.workoutRoute()]
    static var allTypes: Set<HKSampleType> { workoutTypes.union(types.values) }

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
        isAvailable && Self.allTypes.contains { store.authorizationStatus(for: $0) == .notDetermined }
    }

    func requestAuthorization() async throws {
        try await store.requestAuthorization(toShare: Self.allTypes, read: [HKQuantityType(.bodyMass)])
    }

    /// Throws when Apple Health did not save the batch, for example while the iPhone is locked.
    func save(_ batch: HealthBatch, from device: HKDevice) async throws {
        switch batch.records {
        case .quantities(.mindfulness, let items):
            let sessions = Self.mindfulness(items, device: device)
            if !sessions.isEmpty { try await store.save(sessions) }
        case .quantities(let kind, let items):
            let samples = Self.samples(kind, items, device: device)
            if !samples.isEmpty { try await store.save(samples) }
        case .sleep(let sessions):
            for session in sessions { try await save(session, device: device) }
        case .workouts(let workouts):
            for workout in workouts { try await save(workout, device: device) }
        case .recorded(let workout):
            try await save(workout, device: device)
        }
    }

    // MARK: Conversion

    static func samples(_ kind: HealthKind, _ items: [Quantity], device: HKDevice) -> [HKQuantitySample] {
        guard let type = types[kind] as? HKQuantityType, let unit = unit(kind) else { return [] }
        return samples(type, unit, "\(kind.rawValue)", items, device: device)
    }

    static func mindfulness(_ items: [Quantity], device: HKDevice) -> [HKCategorySample] {
        items.filter { $0.end > $0.start }.map { item in
            HKCategorySample(
                type: HKCategoryType(.mindfulSession), value: HKCategoryValue.notApplicable.rawValue, start: date(item.start), end: date(item.end), device: device,
                metadata: [HKMetadataKeySyncIdentifier: "wearsync-\(HealthKind.mindfulness.rawValue)-\(item.start)-\(item.end)", HKMetadataKeySyncVersion: 1]
            )
        }
    }

    private static func samples(_ type: HKQuantityType, _ unit: HKUnit, _ name: String, _ items: [Quantity], device: HKDevice) -> [HKQuantitySample] {
        // An invalid sample makes HealthKit refuse, or crash on, the whole array.
        items.filter { $0.value.isFinite && $0.value > 0 && $0.end >= $0.start }.map { item in
            HKQuantitySample(
                type: type, quantity: HKQuantity(unit: unit, doubleValue: item.value),
                start: date(item.start), end: date(item.end), device: device,
                metadata: [
                    HKMetadataKeySyncIdentifier: "wearsync-\(name)-\(item.start)-\(item.end)",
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
        case .vo2Max: .literUnit(with: .milli).unitDivided(by: .gramUnit(with: .kilo).unitMultiplied(by: .minute()))
        case .heartRate, .restingHeartRate, .respiratoryRate: .count().unitDivided(by: .minute())
        case .steps, .floors: .count()
        case .distance: .meter()
        case .activeEnergy: .kilocalorie()
        case .oxygenSaturation: .percent()
        case .water: .literUnit(with: .milli)
        case .mindfulness, .sleep, .workout, .recordedWorkout: nil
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

    private func save(_ recorded: RecordedWorkout, device: HKDevice) async throws {
        guard recorded.end > recorded.start else { return }
        let identifier = "wearsync-workout-\(recorded.id)"
        let own = HKQuery.predicateForObjects(withMetadataKey: HKMetadataKeySyncIdentifier, operatorType: .equalTo, value: identifier)
        // Received again because something went wrong after it was saved: only its route may be missing.
        var workout = try await HKSampleQueryDescriptor(predicates: [.workout(own)], sortDescriptors: [], limit: 1).result(for: store).first
        if workout == nil {
            let configuration = HKWorkoutConfiguration()
            configuration.activityType = Self.activity(recorded.activity)
            configuration.locationType = recorded.isIndoor ? .indoor : .outdoor
            let builder = HKWorkoutBuilder(healthStore: store, configuration: configuration, device: device)
            try await builder.beginCollection(at: Self.date(recorded.start))
            let samples = Self.samples(recorded, weight: try await weight(), device: device)
                .filter { store.authorizationStatus(for: $0.sampleType) == .sharingAuthorized }
            if !samples.isEmpty { try await builder.addSamples(samples) }
            let events = Self.events(recorded)
            if !events.isEmpty { try await builder.addWorkoutEvents(events) }
            var metadata: [String: Any] = [
                HKMetadataKeySyncIdentifier: identifier,
                HKMetadataKeySyncVersion: 1,
                HKMetadataKeyIndoorWorkout: recorded.isIndoor,
            ]
            if recorded.ascent.isFinite, recorded.ascent > 0 {
                metadata[HKMetadataKeyElevationAscended] = HKQuantity(unit: .meter(), doubleValue: recorded.ascent)
            }
            try await builder.addMetadata(metadata)
            try await builder.endCollection(at: Self.date(recorded.end))
            workout = try await builder.finishWorkout()
        }

        let places = Self.locations(recorded)
        guard let workout, !places.isEmpty, store.authorizationStatus(for: HKSeriesType.workoutRoute()) == .sharingAuthorized else { return }
        let routes = HKSamplePredicate.workoutRoute(HKQuery.predicateForObjects(from: workout))
        guard try await HKSampleQueryDescriptor(predicates: [routes], sortDescriptors: [], limit: 1).result(for: store).isEmpty else { return }
        let route = HKWorkoutRouteBuilder(healthStore: store, device: device)
        try await route.insertRouteData(places)
        try await route.finishRoute(with: workout, metadata: nil)
    }

    /// In kilograms, or nil when it is unknown or not shared with WearSync.
    private func weight() async throws -> Double? {
        let type = HKQuantityType(.bodyMass)
        let latest = HKSampleQueryDescriptor(
            predicates: [.quantitySample(type: type)], sortDescriptors: [SortDescriptor(\.startDate, order: .reverse)], limit: 1
        )
        do {
            return try await latest.result(for: store).first?.quantity.doubleValue(for: .gramUnit(with: .kilo))
        } catch let error as HKError where error.code == .errorAuthorizationNotDetermined || error.code == .errorAuthorizationDenied {
            return nil
        }
    }

    /// Everything a workout contains, within its bounds. Without a weight, its energy is left out rather than overstated.
    static func samples(_ workout: RecordedWorkout, weight: Double?, device: HKDevice) -> [HKQuantitySample] {
        func inside(_ items: [Quantity]) -> [Quantity] { items.filter { $0.start >= workout.start && $0.end <= workout.end } }
        let cycling = workout.activity == .cycling
        let distance = cycling
            ? samples(HKQuantityType(.distanceCycling), .meter(), "cycling", inside(workout.distance), device: device)
            : samples(.distance, inside(workout.distance), device: device)
        let energy = weight.map { samples(.activeEnergy, inside(workout.activeEnergy(weight: $0)), device: device) } ?? []
        return distance + energy + samples(.heartRate, inside(workout.heartRate), device: device)
    }

    static func events(_ workout: RecordedWorkout) -> [HKWorkoutEvent] {
        workout.pauses.filter { $0.start >= workout.start && $0.end <= workout.end && $0.end > $0.start }.flatMap { pause in
            [
                HKWorkoutEvent(type: .pause, dateInterval: DateInterval(start: date(pause.start), duration: 0), metadata: nil),
                HKWorkoutEvent(type: .resume, dateInterval: DateInterval(start: date(pause.end), duration: 0), metadata: nil),
            ]
        }
    }

    static func locations(_ workout: RecordedWorkout) -> [CLLocation] {
        workout.route.filter { abs($0.latitude) <= 90 && abs($0.longitude) <= 180 }.map { point in
            CLLocation(
                coordinate: CLLocationCoordinate2D(latitude: point.latitude, longitude: point.longitude),
                altitude: point.altitude.isFinite ? point.altitude : 0,
                horizontalAccuracy: point.accuracy,
                verticalAccuracy: point.altitude.isFinite ? point.accuracy : -1, // negative: no altitude
                timestamp: date(point.time)
            )
        }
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
        do {
            let total = try await HKStatisticsQueryDescriptor(predicate: steps, options: .cumulativeSum).result(for: store)
            summary.steps = total?.sumQuantity().map { Int($0.doubleValue(for: .count())) }
        } catch let error as HKError where error.code == .errorNoData {
            // No steps yet today, which must not hide the last night.
        }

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
