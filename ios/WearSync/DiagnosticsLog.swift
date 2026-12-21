import Foundation
import Observation
import os

/// The only way WearSync logs. Callers pass technical facts: never names, identifiers, keys or content.
@MainActor @Observable
final class DiagnosticsLog {
    struct Entry: Identifiable {
        let id: Int
        let date: Date
        let text: String
    }

    private(set) var entries: [Entry] = []
    private var nextId = 0
    @ObservationIgnored private let logger = Logger(subsystem: "com.pradotec.wearsync", category: "link")

    func add(_ text: String) {
        logger.info("\(text, privacy: .public)")
        entries.append(Entry(id: nextId, date: .now, text: text))
        nextId += 1
        if entries.count > 200 { entries.removeFirst(entries.count - 200) }
    }
}
