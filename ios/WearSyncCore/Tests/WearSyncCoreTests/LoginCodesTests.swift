import Foundation
import Testing
@testable import WearSyncCore

@Suite struct LoginCodesTests {
    private func code(_ algorithm: LoginCode.Algorithm, _ length: Int, digits: Int = 8) -> LoginCode {
        let secret = Data(String(repeating: "1234567890", count: 7).prefix(length).utf8)
        return LoginCode(issuer: "", account: "", secret: secret, digits: digits, algorithm: algorithm)
    }

    /// The test values of RFC 6238, appendix B.
    @Test(arguments: [(59.0, "94287082"), (1_111_111_109, "07081804"), (1_234_567_890, "89005924"), (20_000_000_000, "65353130")])
    func givesTheCodesOfTheStandard(_ time: Double, _ expected: String) {
        #expect(code(.sha1, 20).code(at: Date(timeIntervalSince1970: time)) == expected)
    }

    @Test func otherAlgorithmsAndLengths() {
        let date = Date(timeIntervalSince1970: 59)
        #expect(code(.sha256, 32).code(at: date) == "46119246" && code(.sha512, 64).code(at: date) == "90693936")
        #expect(code(.sha1, 20, digits: 6).code(at: date) == "287082")
    }

    @Test func readsTheCodeOfASite() throws {
        let full = try #require(LoginCode(uri: "otpauth://totp/Exemple%20SA:camille@exemple.fr?secret=JBSW%20Y3DP&issuer=Exemple&algorithm=SHA256&digits=8&period=60"))
        #expect(full.issuer == "Exemple" && full.account == "camille@exemple.fr" && full.secret == Data("Hello".utf8))
        #expect(full.digits == 8 && full.period == 60 && full.algorithm == .sha256)
        let short = try #require(LoginCode(uri: "otpauth://totp/Site:moi?secret=jbswy3dp"))
        #expect(short.issuer == "Site" && short.account == "moi" && short.digits == 6 && short.period == 30)
        for wrong in ["otpauth://hotp/a?secret=JBSWY3DP&counter=1", "otpauth://totp/a?secret=1", "otpauth://totp/a", "https://exemple.fr", "otpauth://totp/a?secret=JBSWY3DP&digits=20"] {
            #expect(LoginCode(uri: wrong) == nil)
        }
    }

    /// The same bytes as in LoginCodesTest.kt.
    @Test func encodesWhatTheWatchDecodes() {
        let codes = [LoginCode(issuer: "Été", account: "b", secret: Data([1, 2]))]
        let hex: String = LoginCodes.encode(codes).map { String(format: "%02x", $0) }.joined()
        #expect(hex == "00010005c38974c3a90001620002010206001e01")
    }
}
