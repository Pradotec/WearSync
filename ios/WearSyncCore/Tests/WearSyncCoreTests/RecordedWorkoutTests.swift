import Foundation
import Testing
@testable import WearSyncCore

@Suite struct RecordedWorkoutTests {
    /// The bytes checked by RecordedWorkoutTest.kt, after a batch id.
    static let hex = "0000000000000007"
        + "0a000100027731020000000000000f42400000000000186a000001000186a0000271000001000000000000ea60414800000001000000000000ea60433440"
        + "00000100001388430e00000001000013881d1eecf0fe991530420e000040800000"

    static func data(_ hex: String) -> Data {
        let digits = Array(hex)
        return Data(stride(from: 0, to: digits.count, by: 2).map { UInt8(String(digits[$0...$0 + 1]), radix: 16)! })
    }

    private func decoded() throws -> RecordedWorkout {
        guard case .recorded(let workout) = try HealthBatch(decoding: Self.data(Self.hex)).records else { throw WireError("wrong kind") }
        return workout
    }

    @Test func readsWhatTheWatchSends() throws {
        let workout = try decoded()
        #expect(workout.id == "w1" && workout.activity == .running && !workout.isIndoor)
        #expect(workout.start == 1_000_000 && workout.end == 1_600_000)
        #expect(workout.pauses == [Pause(start: 1_100_000, end: 1_160_000)])
        #expect(workout.energy == [Quantity(start: 1_000_000, end: 1_060_000, value: 12.5)])
        #expect(workout.distance == [Quantity(start: 1_000_000, end: 1_060_000, value: 180.25)])
        #expect(workout.heartRate == [Quantity(start: 1_005_000, end: 1_005_000, value: 142)])
        #expect(workout.route == [TrackPoint(time: 1_005_000, latitude: 48.8566, longitude: -2.3522, altitude: 35.5, accuracy: 4)])
    }

    @Test func truncatedOnesAreRefused() {
        let data = Self.data(Self.hex)
        for size in 8..<data.count { #expect(throws: WireError.self) { try HealthBatch(decoding: data.prefix(size)) } }
    }

    @Test func activeEnergyLeavesRestOut() throws {
        var workout = try decoded()
        #expect(abs(workout.activeEnergy(weight: 60)[0].value - 11.5) < 0.001) // one minute at 60 kcal an hour
        workout.energy[0].value = 0.5
        #expect(workout.activeEnergy(weight: 60).isEmpty)
    }
}
