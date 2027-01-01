import Foundation
import Testing
@testable import WearSyncCore

struct WatchFacesTests {
    /// The same bytes as in ListsTest.kt.
    @Test func theFaceIsReadAndChosen() throws {
        let status = try FaceStatus(decoding: Data([3, 0, 4, 0x62, 0x6F, 0x6C, 0x64]))
        #expect(status.state == .active && status.design == .bold)
        #expect(FaceDesign.select(.bold) == Data([0, 4, 0x62, 0x6F, 0x6C, 0x64]))
        #expect(FaceDesign.select(nil) == Data([0, 0]))
        #expect(try FaceStatus(decoding: Data([1, 0, 0])).design == nil)
        #expect(throws: (any Error).self) { try FaceStatus(decoding: Data([9, 0, 0])) }
    }
}
