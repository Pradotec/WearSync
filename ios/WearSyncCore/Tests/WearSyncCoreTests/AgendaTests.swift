import Foundation
import Testing
@testable import WearSyncCore

@Suite struct AgendaTests {
    private func item(_ title: String, _ start: Double, location: String = "") -> AgendaItem {
        AgendaItem(title: title, location: location, start: Date(timeIntervalSince1970: start), end: Date(timeIntervalSince1970: start), isAllDay: false, isReminder: false)
    }

    /// The same bytes as in AgendaTest.kt.
    @Test func encodesWhatTheWatchDecodes() {
        let second = Date(timeIntervalSince1970: 1)
        let agenda = Agenda([AgendaItem(id: "r", title: "é", start: second, end: second, isAllDay: false, isReminder: true)])
        #expect(agenda.encoded().map { String(format: "%02x", $0) }.joined() == "00010200000000000003e800000000000003e80001720002c3a90000")
        #expect(Agenda().encoded() == Data([0, 0]))
    }

    @Test func theLongestAgendaFitsInOnePacket() {
        let long = String(repeating: "👨‍👩‍👧", count: 400)
        let agenda = Agenda((0..<200).map { item(long, Double(200 - $0), location: long) })
        #expect(agenda.items.count == 60 && agenda.items[0].start == Date(timeIntervalSince1970: 1))
        #expect(agenda.encoded().count < 60_000)
    }

    @Test func readsTheCompletedReminder() throws {
        #expect(try Agenda.completedReminder(Data([0, 2, 0x72, 0x31])) == "r1")
        #expect(throws: WireError.self) { try Agenda.completedReminder(Data([0, 2, 0x72])) }
    }

    @Test func oldRemindersDoNotHideTheComingDays() {
        let today = Date(timeIntervalSince1970: 1_800_000_000)
        func item(_ days: Double, reminder: Bool) -> AgendaItem {
            let date = today.addingTimeInterval(days * 86_400)
            return AgendaItem(title: "\(days)", start: date, end: date, isAllDay: false, isReminder: reminder)
        }
        let old = (1...200).map { item(-Double($0), reminder: true) }
        let agenda = Agenda(old + [item(-0.1, reminder: false), item(1, reminder: false), item(2, reminder: true)], today: today)
        #expect(agenda.items.count == 13)
        #expect(agenda.items.first?.title == "-10.0" && agenda.items.suffix(3).map(\.title) == ["-0.1", "1.0", "2.0"])
    }
}
