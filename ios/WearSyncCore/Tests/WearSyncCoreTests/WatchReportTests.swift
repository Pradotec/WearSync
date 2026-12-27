import Foundation
import Testing
@testable import WearSyncCore

@Suite struct WatchReportTests {
    /// The same bytes as in WatchReportTest.kt.
    @Test func readsWhatTheWatchSends() throws {
        let bytes: [UInt8] = [2, 1, 0, 5, 0xC3, 0x89, 0x74, 0xC3, 0xA9, 0, 1, 0x61, 3, 0, 1, 0x42, 0, 0]
        let report = try WatchReport(decoding: Data(bytes))
        #expect(report.lines == [.init(grade: .good, title: "Été", text: "a"), .init(grade: .missing, title: "B", text: "")])
        #expect(throws: WireError.self) { try WatchReport(decoding: Data(bytes.dropLast(3))) }
    }
}
