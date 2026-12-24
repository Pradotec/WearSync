import Foundation
import Testing
@testable import WearSyncCore

struct EverydayTests {
    @Test func remindersFromTheWatch() throws {
        let undated = try NewReminder(decoding: Data([0, 0, 0, 0, 0, 0, 0, 0, 0, 4, 32, 80, 97, 105]))
        #expect(undated.title == "Pai")
        #expect(undated.due == nil)
        let dated = try NewReminder(decoding: Data([0, 0, 0, 0, 0, 0, 0x27, 0x10, 0, 1, 65]))
        #expect(dated.due == Date(timeIntervalSince1970: 10))
        #expect(throws: WireError.self) { try NewReminder(decoding: Data([0, 0, 0, 0, 0, 0, 0, 0, 0, 1, 32])) }
        #expect(throws: WireError.self) { try NewReminder(decoding: Data([0, 0])) }
    }

    @Test func aLowBatteryWarnsOnceUntilCharged() {
        var battery = LowBattery()
        #expect(battery.update(.init(percent: nil, state: .unknown)) == .none)
        #expect(battery.update(.init(percent: 21, state: .discharging)) == .none)
        #expect(battery.update(.init(percent: 20, state: .discharging)) == .warn)
        #expect(battery.update(.init(percent: 22, state: .discharging)) == .none)
        #expect(battery.update(.init(percent: 19, state: .charging)) == .clear)
        #expect(battery.update(.init(percent: 19, state: .discharging)) == .warn)
        #expect(battery.update(.init(percent: 25, state: .discharging)) == .clear)
    }
}
