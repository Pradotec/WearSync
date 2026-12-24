import Foundation
import Testing
@testable import WearSyncCore

struct CameraTests {
    @Test func statusFollowsTheSpecification() {
        #expect(CameraStatus(state: .open, front: true, photo: .saved).encoded() == Data([1, 1, 1]))
        #expect(CameraStatus(state: .unavailable).encoded() == Data([0, 0, 0]))
        #expect(CameraStatus(state: .busy, photo: .failed).encoded() == Data([2, 0, 2]))
    }

    @Test func commandsAreReadAndBounded() throws {
        #expect(try CameraCommand(decoding: Data([1, 0])) == .open)
        #expect(try CameraCommand(decoding: Data([2, 3])) == .takePhoto(delaySeconds: 3))
        #expect(try CameraCommand(decoding: Data([2, 255])) == .takePhoto(delaySeconds: 10))
        #expect(try CameraCommand(decoding: Data([3, 0])) == .switchCamera)
        #expect(try CameraCommand(decoding: Data([4, 0])) == .close)
        #expect(try CameraCommand(decoding: Data([9, 0])) == nil)
        #expect(throws: WireError.self) { try CameraCommand(decoding: Data([2])) }
    }

    @Test func shortAnswersAreCleaned() {
        #expect(QuickReplies.encode([" OK ", "", "OK"]) == Data([0, 1, 0, 2, 79, 75]))
        #expect(QuickReplies.encode([]) == Data([0, 0]))
        #expect(QuickReplies.cleaned((0..<50).map(String.init)).count == QuickReplies.maxCount)
        #expect(QuickReplies.cleaned([String(repeating: "é", count: 500)]).first?.count == QuickReplies.maxLength)
    }
}
