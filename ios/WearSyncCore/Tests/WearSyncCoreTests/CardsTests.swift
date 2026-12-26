import Foundation
import Testing
@testable import WearSyncCore

@Suite struct CardsTests {
    /// The same bytes as in CardsTest.kt.
    @Test func encodesWhatTheWatchDecodes() {
        let cards = [PassCard(name: "Été", format: .qr, value: "a"), PassCard(name: "B", format: .ean13, value: "4006381333931")]
        let hex: String = PassCards.encode(cards).map { String(format: "%02x", $0) }.joined()
        #expect(hex == "0002010005c38974c3a90001610600014200" + "0d34303036333831333333393331")
    }

    @Test func valuesMustSuitTheirFormat() {
        func valid(_ format: PassCard.Format, _ value: String) -> Bool { PassCard(name: "", format: format, value: value).isValid }
        #expect(valid(.ean13, "4006381333931") && !valid(.ean13, "4006381333932") && !valid(.ean13, "400638133393"))
        #expect(valid(.ean8, "96385074") && valid(.itf, "1234") && !valid(.itf, "123") && !valid(.itf, "12a4"))
        #expect(valid(.code39, "CODE-39") && !valid(.code39, "code") && valid(.code128, "a-1") && !valid(.code128, "é"))
        #expect(valid(.qr, "é") && !valid(.qr, "") && !valid(.qr, String(repeating: "a", count: 1_001)))
    }

    @Test func shopNumbersAreRecognised() {
        #expect(PassCard.likelyFormat(of: "4006381333931") == .ean13 && PassCard.likelyFormat(of: "96385074") == .ean8)
        #expect(PassCard.likelyFormat(of: "4006381333932") == nil && PassCard.likelyFormat(of: "CLIENT-42") == nil)
    }

    @Test func onlyValidCardsAreSentAndNotTooMany() {
        let wrong = PassCard(name: "", format: .ean8, value: "1")
        let many = (0..<40).map { PassCard(name: "\($0)", format: .qr, value: "\($0)") }
        #expect(PassCards.encode([wrong]) == Data([0, 0]))
        #expect(PassCards.encode([wrong] + many).prefix(2) == Data([0, 30]))
    }
}
