import Foundation
import HealthKit
import Testing
import WearSyncCore
@testable import WearSync

/// Writes to the simulator's Apple Health and reads it back. Needs the access that the UI tests give, so CI runs this
/// after them, with WEARSYNC_HEALTH set to what was allowed: "write", or "read" when reading was as well.
@MainActor @Suite(.serialized, .enabled(if: ProcessInfo.processInfo.environment["WEARSYNC_HEALTH"] != nil))
struct HealthStoreTests {
    private let writer = HealthWriter()
    private let store = HKHealthStore()
    private let device = HKDevice(name: "Watch", manufacturer: nil, model: "Test", hardwareVersion: nil, firmwareVersion: nil, softwareVersion: nil, localIdentifier: nil, udiDeviceIdentifier: nil)
    private let midnight = Calendar.current.startOfDay(for: .now)

    /// Minutes after midnight, or before it: nothing may be in the future, whenever the tests run.
    private func milliseconds(_ minutes: Double) -> UInt64 { UInt64((midnight.timeIntervalSince1970 + minutes * 60) * 1000) }

    private func own(_ type: HKSampleType) async throws -> [HKSample] {
        let mine = HKSamplePredicate.sample(type: type, predicate: HKQuery.predicateForObjects(from: .default()))
        return try await HKSampleQueryDescriptor(predicates: [mine], sortDescriptors: [SortDescriptor(\.startDate)]).result(for: store)
    }

    private func erase() async throws {
        for type in Set(HealthWriter.types.values) {
            let found = try await own(type)
            if !found.isEmpty { try await store.delete(found) }
        }
    }

    private func night(_ id: String, version: UInt64, detailed: Bool, _ segments: [(UInt8, Double, Double)]) throws -> HealthBatch {
        let bytes = Bytes()
        bytes.u64(1).u8(8).u16(1).string(id).u64(version).u8(detailed ? 1 : 0).u16(segments.count)
        // From six in the evening, where the last night begins for WearSync.
        for (stage, from, to) in segments { bytes.u8(Int(stage)).u64(milliseconds(from - 360)).u64(milliseconds(to - 360)) }
        return try HealthBatch(decoding: bytes.data)
    }

    @Test func accessWasGiven() {
        #expect(writer.authorized == Set(HealthKind.allCases))
        #expect(!writer.needsRequest)
    }

    @Test func aNightWithStagesReplacesTheCoarseOne() async throws {
        try await erase()
        let sleep = HKCategoryType(.sleepAnalysis)
        try await writer.save(night("coarse", version: 1, detailed: false, [(0, 0, 330)]), from: device)
        #expect(try await own(sleep).count == 1)
        // No steps yet today: the night shows all the same.
        #expect(try await writer.summary().sleep == 330 * 60)

        let stages: [(UInt8, Double, Double)] = [(2, 5, 100), (3, 100, 200), (1, 200, 210), (4, 210, 300)]
        try await writer.save(night("night", version: 1, detailed: true, stages), from: device)
        try await writer.save(night("night", version: 1, detailed: true, stages), from: device)
        #expect(try await own(sleep).count == 4)
        #expect(try await writer.summary().sleep == 285 * 60)

        try await writer.save(night("night", version: 2, detailed: true, [(2, 5, 100), (3, 100, 300)]), from: device)
        try await writer.save(night("coarse", version: 2, detailed: false, [(0, 0, 330)]), from: device)
        let values = try await own(sleep).compactMap { ($0 as? HKCategorySample)?.value }
        #expect(values == [HKCategoryValueSleepAnalysis.asleepCore.rawValue, HKCategoryValueSleepAnalysis.asleepDeep.rawValue])
        // What the watch is then shown, once reading was allowed as well.
        guard ProcessInfo.processInfo.environment["WEARSYNC_HEALTH"] == "read" else { return }
        #expect(try await HealthReader().read().sleep != nil)
    }

    @Test func stepsReceivedTwiceCountOnce() async throws {
        try await erase()
        let bytes = Bytes()
        bytes.u64(2).u8(2).u16(2)
        for (from, steps) in [(0.0, 120.0), (1.0, 80.0)] {
            bytes.u64(milliseconds(from)).u64(milliseconds(from + 1)).u64(steps.bitPattern)
        }
        let batch = try HealthBatch(decoding: bytes.data)
        try await writer.save(batch, from: device)
        try await writer.save(batch, from: device)
        #expect(try await writer.summary().steps == 200)
    }

    @Test func aRunIsSavedOnceWithItsHeartRateDistanceAndRoute() async throws {
        try await erase()
        let bytes = Bytes()
        bytes.u64(3).u8(10).u16(1).string("run-\(UUID().uuidString)").u8(2).u8(0).u64(milliseconds(0)).u64(milliseconds(10))
        bytes.u16(1).u32(60_000).u32(120_000) // a pause
        bytes.u16(1).u32(0).u32(60_000).f32(20) // energy
        bytes.u16(2).u32(0).u32(60_000).f32(150).u32(120_000).u32(600_000).f32(1_250) // distance
        bytes.u16(2).u32(5_000).f32(130).u32(10_000).f32(140) // heart rate
        bytes.u16(2)
        for index in 0..<2 {
            bytes.u32(UInt32(index * 10_000)).u32(UInt32(bitPattern: Int32(488_566_000 + index * 1_000))).u32(UInt32(bitPattern: 23_522_000)).f32(35).f32(5)
        }
        bytes.f32(42) // climbed
        let batch = try HealthBatch(decoding: bytes.data)
        try await writer.save(batch, from: device)
        try await writer.save(batch, from: device)

        let workouts = try await own(HKObjectType.workoutType()).compactMap { $0 as? HKWorkout }
        #expect(workouts.count == 1)
        let run = try #require(workouts.first)
        #expect(run.workoutActivityType == .running && run.duration == 540)
        #expect((run.metadata?[HKMetadataKeyElevationAscended] as? HKQuantity)?.doubleValue(for: .meter()) == 42)
        let metres = run.statistics(for: HKQuantityType(.distanceWalkingRunning))?.sumQuantity()?.doubleValue(for: .meter())
        #expect(metres.map { Int($0.rounded()) } == 1_400)
        #expect(run.statistics(for: HKQuantityType(.heartRate))?.averageQuantity() != nil)
        let routes = HKSamplePredicate.workoutRoute(HKQuery.predicateForObjects(from: run))
        #expect(try await HKSampleQueryDescriptor(predicates: [routes], sortDescriptors: []).result(for: store).count == 1)
        #expect(try await writer.summary().workouts == 1)
    }
}

/// The big-endian fields of protocol/specification.md.
private final class Bytes {
    private(set) var data = Data()

    private func append(_ value: some FixedWidthInteger) -> Self {
        withUnsafeBytes(of: value.bigEndian) { data.append(contentsOf: $0) }
        return self
    }

    @discardableResult func u8(_ value: Int) -> Self { append(UInt8(value)) }
    @discardableResult func u16(_ value: Int) -> Self { append(UInt16(value)) }
    @discardableResult func u32(_ value: UInt32) -> Self { append(value) }
    @discardableResult func u64(_ value: UInt64) -> Self { append(value) }
    @discardableResult func f32(_ value: Float) -> Self { append(value.bitPattern) }

    @discardableResult func string(_ value: String) -> Self {
        u16(value.utf8.count)
        data.append(contentsOf: value.utf8)
        return self
    }
}
