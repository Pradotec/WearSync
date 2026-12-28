import EventKit
import Observation
import UIKit
import WearSyncCore

/// Sends the coming days of the calendars and reminders to the watch, if the user turns it on.
/// iOS already forwards their alerts to the watch, like any other notification.
@MainActor @Observable
final class AgendaModel {
    private(set) var isEnabled: Bool
    private(set) var access: AgendaReader.Access
    private(set) var isRequesting = false
    /// Those of the Reminders app, to choose from.
    private(set) var lists: [ReminderList] = []
    /// Kept off the watch, by identifier.
    var hidden: Set<String> {
        didSet {
            guard hidden != oldValue else { return }
            storage.hiddenLists = hidden
            sync()
        }
    }

    @ObservationIgnored private let reader = AgendaReader()
    @ObservationIgnored private let storage: Storage
    @ObservationIgnored private let log: DiagnosticsLog
    @ObservationIgnored private let send: (MessageType, Data) -> Void
    @ObservationIgnored private var update: Task<Void, Never>?
    @ObservationIgnored private var lastRead = Date.distantPast
    /// Lists may be long: they are not sent again unchanged.
    @ObservationIgnored private var sentLists: Data?

    /// The days move on even when nothing changes in the calendars.
    private static let lifetime: TimeInterval = 6 * 3600

    /// Turned on, but iOS does not let WearSync read everything.
    var isRefused: Bool { isEnabled && !isRequesting && !(access.events && access.reminders) }

    init(storage: Storage, log: DiagnosticsLog, send: @escaping (MessageType, Data) -> Void) {
        self.storage = storage
        self.log = log
        self.send = send
        isEnabled = storage.sharesAgenda
        hidden = storage.hiddenLists
        access = AgendaReader.access
        for name in [Notification.Name.EKEventStoreChanged, UIApplication.didBecomeActiveNotification] {
            NotificationCenter.default.addObserver(forName: name, object: nil, queue: .main) { [weak self] _ in
                MainActor.assumeIsolated { self?.sync() }
            }
        }
    }

    func setEnabled(_ enabled: Bool) {
        isEnabled = enabled
        storage.sharesAgenda = enabled
        guard enabled else { return sync() }
        Task {
            isRequesting = true
            defer { isRequesting = false }
            await reader.requestAccess()
            sync()
        }
    }

    /// The watch may have forgotten everything meanwhile.
    func connected() {
        sentLists = nil
        sync()
    }

    /// Also erases it from the watch when it is turned off.
    func sync() {
        access = AgendaReader.access
        update?.cancel()
        guard isEnabled else {
            sentLists = nil
            send(.lists, TaskList.encode([]))
            return send(.agenda, Agenda().encoded())
        }
        update = Task {
            // One change in Calendar arrives as several notifications.
            try? await Task.sleep(for: .seconds(1))
            guard !Task.isCancelled else { return }
            let agenda = await reader.read()
            guard !Task.isCancelled, isEnabled else { return }
            lastRead = .now
            send(.agenda, agenda.encoded())
            lists = await reader.lists()
            guard !Task.isCancelled, isEnabled else { return }
            let kept = TaskList.encode(lists.filter { !hidden.contains($0.id) }.map(\.tasks))
            if kept != sentLists { send(.lists, kept) }
            sentLists = kept
            log.add("agenda sent: \(agenda.items.count)")
        }
    }

    func syncIfStale() {
        if isEnabled, Date.now.timeIntervalSince(lastRead) > Self.lifetime { sync() }
    }

    /// Tells the watch whether it worked.
    func add(_ reminder: NewReminder) {
        guard isEnabled else { return send(.reminderAdded, Data([0])) }
        Task {
            let added = await reader.add(reminder)
            log.add("reminder added: \(added)")
            send(.reminderAdded, Data([added ? 1 : 0]))
            sync()
        }
    }

    func complete(_ reminder: String) {
        guard isEnabled else { return }
        Task {
            let done = await reader.complete(reminder)
            log.add("reminder completed: \(done)")
            sentLists = nil
            // The watch already removed it: tell it when that did not work.
            sync()
        }
    }
}

struct ReminderList: Identifiable, Sendable {
    let id: String
    let tasks: TaskList
}

/// The only user of EventKit.
actor AgendaReader {
    struct Access: Equatable, Sendable {
        var events: Bool
        var reminders: Bool
    }

    private static let days = 7
    private let store = EKEventStore()

    nonisolated static var access: Access {
        Access(
            events: EKEventStore.authorizationStatus(for: .event) == .fullAccess,
            reminders: EKEventStore.authorizationStatus(for: .reminder) == .fullAccess
        )
    }

    // EventKit answers on its own queues, hence the @Sendable closures.

    func requestAccess() async {
        _ = await withCheckedContinuation { (done: CheckedContinuation<Bool, Never>) in
            store.requestFullAccessToEvents { @Sendable granted, _ in done.resume(returning: granted) }
        }
        _ = await withCheckedContinuation { (done: CheckedContinuation<Bool, Never>) in
            store.requestFullAccessToReminders { @Sendable granted, _ in done.resume(returning: granted) }
        }
    }

    func read(now: Date = .now) async -> Agenda {
        let end = Calendar.current.date(byAdding: .day, value: Self.days, to: Calendar.current.startOfDay(for: now)) ?? now
        let access = Self.access
        var items = access.events ? events(from: now, to: end) : []
        if access.reminders { items += await reminders(until: end) }
        return Agenda(items, today: Calendar.current.startOfDay(for: now))
    }

    /// Everything left to do, list by list, in the order of the Reminders app.
    func lists() async -> [ReminderList] {
        guard Self.access.reminders else { return [] }
        let predicate = store.predicateForIncompleteReminders(withDueDateStarting: nil, ending: nil, calendars: nil)
        let found: [String: [TaskList.Item]] = await withCheckedContinuation { done in
            store.fetchReminders(matching: predicate) { @Sendable reminders in
                let items = (reminders ?? []).map { ($0.calendar.calendarIdentifier, TaskList.Item(id: $0.calendarItemIdentifier, title: $0.title ?? "")) }
                done.resume(returning: Dictionary(grouping: items, by: \.0).mapValues { $0.map(\.1) })
            }
        }
        return store.calendars(for: .reminder).map { calendar in
            ReminderList(id: calendar.calendarIdentifier, tasks: TaskList(name: calendar.title, items: found[calendar.calendarIdentifier] ?? []))
        }
    }

    func complete(_ id: String) -> Bool {
        guard Self.access.reminders, let reminder = store.calendarItem(withIdentifier: id) as? EKReminder else { return false }
        reminder.isCompleted = true
        do {
            try store.save(reminder, commit: true)
            return true
        } catch {
            return false
        }
    }

    func add(_ new: NewReminder) -> Bool {
        guard Self.access.reminders, let list = store.defaultCalendarForNewReminders() else { return false }
        let reminder = EKReminder(eventStore: store)
        reminder.title = new.title
        reminder.calendar = list
        if let due = new.due {
            reminder.dueDateComponents = Calendar.current.dateComponents([.year, .month, .day, .hour, .minute], from: due)
            reminder.addAlarm(EKAlarm(absoluteDate: due))
        }
        do {
            try store.save(reminder, commit: true)
            return true
        } catch {
            return false
        }
    }

    private func events(from start: Date, to end: Date) -> [AgendaItem] {
        store.events(matching: store.predicateForEvents(withStart: start, end: end, calendars: nil))
            .filter { event in
                let declined = event.attendees?.contains { $0.isCurrentUser && $0.participantStatus == .declined } ?? false
                return event.status != .canceled && !declined
            }
            .map {
                AgendaItem(
                    title: $0.title ?? "", location: $0.location ?? "", start: $0.startDate, end: $0.endDate,
                    isAllDay: $0.isAllDay, isReminder: false
                )
            }
    }

    /// Those with a date, including overdue ones.
    private func reminders(until end: Date) async -> [AgendaItem] {
        let predicate = store.predicateForIncompleteReminders(withDueDateStarting: nil, ending: end, calendars: nil)
        return await withCheckedContinuation { (done: CheckedContinuation<[AgendaItem], Never>) in
            store.fetchReminders(matching: predicate) { @Sendable reminders in
                done.resume(returning: (reminders ?? []).compactMap(Self.item))
            }
        }
    }

    private nonisolated static func item(_ reminder: EKReminder) -> AgendaItem? {
        guard let due = reminder.dueDateComponents, let date = Calendar.current.date(from: due) else { return nil }
        return AgendaItem(
            id: reminder.calendarItemIdentifier, title: reminder.title ?? "", location: reminder.location ?? "", start: date, end: date,
            isAllDay: due.hour == nil, isReminder: true
        )
    }
}
