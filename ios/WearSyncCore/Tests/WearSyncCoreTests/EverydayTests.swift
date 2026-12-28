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

    /// The same bytes as in ListsTest.kt.
    @Test func listsTextsAndClocks() {
        func hex(_ data: Data) -> String { data.map { String(format: "%02x", $0) }.joined() }
        let lists = [TaskList(name: "Courses", items: [.init(id: "a1", title: "Pain"), .init(id: "b", title: "Œufs")]), TaskList(name: "Vide", items: [])]
        #expect(hex(TaskList.encode(lists)) == "010007436f757273657300020002613100045061696e0001620005c592756673")
        #expect(hex(EverydayMessages.text("Cd", title: "Ab")) == "0002416200024364")
        #expect(hex(EverydayMessages.clock(Date(timeIntervalSince1970: 1_800_000_000), offset: -3600)) == "000001a3185c5000fffff1f0")
        #expect(hex(EverydayMessages.timer(seconds: 300)) == "0000012c" && hex(EverydayMessages.timer(seconds: -5)) == "00000001")
        #expect(hex(EverydayMessages.quiet(true)) == "01")
    }

    @Test func endlessListsFitInAPacket() {
        let item = TaskList.Item(id: UUID().uuidString, title: String(repeating: "é", count: 500))
        let data = TaskList.encode(Array(repeating: TaskList(name: "L", items: Array(repeating: item, count: 900)), count: 90))
        #expect(data.count < 51_000 && data.count > 45_000)
        let family = String(repeating: "👨‍👩‍👧‍👦", count: 3000)
        #expect(TaskList.encode(Array(repeating: TaskList(name: family, items: [.init(id: "a", title: family)]), count: 500)).count < 51_000)
        #expect(EverydayMessages.text(family, title: family).count < 6_300)
    }
}
