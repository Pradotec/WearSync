import Foundation
import Testing
@testable import WearSyncCore

@Suite struct HealthSummaryTests {
    private func at(_ hours: Double) -> Date { Date(timeIntervalSince1970: hours * 3600) }

    private func hex(_ summary: HealthSummary) -> String { summary.encoded().map { String(format: "%02x", $0) }.joined() }

    /// The same bytes as in HealthSummaryTest.kt.
    @Test func encodesWhatTheWatchDecodes() {
        let second = Date(timeIntervalSince1970: 1)
        let full = HealthSummary(
            date: second, steps: 8000, distance: 5200, activeEnergy: 310, heart: .init(beatsPerMinute: 62, date: second), restingHeartRate: 54,
            sleep: Night(start: second, end: Date(timeIntervalSince1970: 2), asleep: 27_000, deep: 3_600, rem: 5_400)
        )
        #expect(hex(full) == "7f00000000000003e800001f400000145000000136003e00000000000003e8003600000000000003e800000000000007d001c2003c005a")
        let one = HealthSummary(date: second, restingHeartRate: 54)
        #expect(hex(one) == "2100000000000003e80036")
    }

    @Test func twoDevicesDoNotAddUp() {
        let night = Night([
            .init(source: "phone", stage: .asleep, start: at(1), end: at(7)),
            .init(source: "watch", stage: .asleep, start: at(0), end: at(3)),
            .init(source: "watch", stage: .deep, start: at(3), end: at(4)),
            .init(source: "watch", stage: .rem, start: at(4.5), end: at(8)),
        ])
        #expect(night == Night(start: at(0), end: at(8), asleep: 7.5 * 3600, deep: 3600, rem: 3.5 * 3600))
    }

    @Test func overlapsCountOnceAndNapsStayApart() {
        let night = Night([
            .init(source: "a", stage: .asleep, start: at(0), end: at(6)),
            .init(source: "a", stage: .asleep, start: at(5), end: at(7)),
            .init(source: "a", stage: .asleep, start: at(14), end: at(15)),
            .init(source: "a", stage: .asleep, start: at(20), end: at(20)),
        ])
        #expect(night == Night(start: at(0), end: at(7), asleep: 7 * 3600))
        #expect(Night([]) == nil)
    }
}
