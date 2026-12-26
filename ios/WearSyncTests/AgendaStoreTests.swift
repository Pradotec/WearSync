import EventKit
import Foundation
import Testing
import WearSyncCore
@testable import WearSync

/// Uses the simulator's Calendar and Reminders, once the UI tests gave access to them.
@MainActor @Suite(.serialized, .enabled(if: ProcessInfo.processInfo.environment["WEARSYNC_STORE"] == "agenda"))
struct AgendaStoreTests {
    private let reader = AgendaReader()
    private let store = EKEventStore()

    @Test func accessWasGiven() { #expect(AgendaReader.access == .init(events: true, reminders: true)) }

    @Test func eventsOfTheComingDaysAreRead() async throws {
        let calendar = try #require(store.defaultCalendarForNewEvents)
        let name = "WearSync \(UUID().uuidString)"
        func add(_ title: String, inHours hours: Double, allDay: Bool = false) throws -> EKEvent {
            let event = EKEvent(eventStore: store)
            event.calendar = calendar
            event.title = title
            event.location = "Salle 2"
            event.startDate = Date.now.addingTimeInterval(hours * 3600)
            event.endDate = event.startDate.addingTimeInterval(3600)
            event.isAllDay = allDay
            try store.save(event, span: .thisEvent, commit: true)
            return event
        }
        let events = try [add(name, inHours: 26), add(name + " all day", inHours: 50, allDay: true), add(name + " far", inHours: 24 * 9)]
        defer { for event in events { try? store.remove(event, span: .thisEvent, commit: true) } }

        let found = await reader.read().items.filter { $0.title.hasPrefix(name) }
        #expect(found.map(\.title) == [name, name + " all day"])
        #expect(found.map(\.isAllDay) == [false, true] && found.allSatisfy { !$0.isReminder && $0.location == "Salle 2" })
    }

    @Test func aReminderFromTheWatchIsAddedThenCompleted() async throws {
        let title = "WearSync \(UUID().uuidString)"
        let due = Date.now.addingTimeInterval(26 * 3600)
        var payload = Data()
        withUnsafeBytes(of: UInt64(due.timeIntervalSince1970 * 1000).bigEndian) { payload.append(contentsOf: $0) }
        withUnsafeBytes(of: UInt16(title.utf8.count).bigEndian) { payload.append(contentsOf: $0) }
        payload.append(contentsOf: title.utf8)

        #expect(await reader.add(try NewReminder(decoding: payload)))
        let added = try #require(await reader.read().items.first { $0.title == title })
        #expect(added.isReminder && !added.isAllDay && abs(added.start.timeIntervalSince(due)) <= 60)
        #expect(await reader.complete(added.id))
        #expect(await reader.read().items.contains { $0.title == title } == false)
        #expect(await reader.complete("unknown") == false)
    }
}
