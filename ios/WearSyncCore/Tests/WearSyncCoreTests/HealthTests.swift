import Foundation
import Testing
@testable import WearSyncCore

@Suite struct HealthTests {
    private func data(_ hex: String) -> Data {
        let digits = Array(hex)
        return Data(stride(from: 0, to: digits.count, by: 2).map { UInt8(String(digits[$0...$0 + 1]), radix: 16)! })
    }

    /// The bytes after the batch identifier are produced by the Kotlin tests.
    private let heartRate = "0000000000000009" + "01000100000000000003e800000000000003e8404ec00000000000"
    private let sleep = "000000000000000a" + "08000100026e31000000000000000701000202" + "00000000000003e8" + "00000000000007d0"
        + "04" + "00000000000007d0" + "0000000000000bb8"

    @Test func decodesWhatTheWatchEncodes() throws {
        let first = try HealthBatch(decoding: data(heartRate))
        #expect(first.id == 9)
        #expect(first.records == .quantities(.heartRate, [Quantity(start: 1000, end: 1000, value: 61.5)]))
        #expect(first.acknowledgement == data("0000000000000009"))

        #expect(try HealthBatch(decoding: data(sleep)).records == .sleep([
            SleepSession(id: "n1", version: 7, detailed: true, segments: [
                SleepSegment(stage: .light, start: 1000, end: 2000), SleepSegment(stage: .rem, start: 2000, end: 3000),
            ]),
        ]))
    }

    @Test func refusesMalformedBatches() {
        #expect(throws: WireError.self) { try HealthBatch(decoding: data(sleep).dropLast()) }
        #expect(throws: WireError.self) { try HealthBatch(decoding: data("0000000000000001" + "630000")) }
    }

    @Test func requestAndStatusUseTheSameMask() throws {
        #expect(HealthBatch.request([.heartRate, .sleep]) == data("00000081"))
        let status = try HealthStatus(decoding: data("00000181" + "00000080" + "02" + "00000003"))
        #expect(status.available == [.heartRate, .sleep, .workout] && status.permitted == [.sleep])
        #expect(status.sleep == .sessions && status.pending == 3)
    }
}
