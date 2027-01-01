import Foundation
import Testing
@testable import WearSyncCore

struct AppIconsTests {
    @Test func onlyIdentifiersAreAskedFor() throws {
        let url = try #require(AppIcons.request(["net.whatsapp.WhatsApp", "bad id", "a&country=x", "com.google.Gmail"], country: "FR")).absoluteString
        #expect(url.hasPrefix("https://itunes.apple.com/lookup?bundleId=net.whatsapp.WhatsApp,com.google.Gmail&country=FR"))
        #expect(AppIcons.request(["bad id", ""], country: nil) == nil)
    }

    @Test func iconsComeFromAppleOnly() throws {
        let answer = """
            {"resultCount":4,"results":[
             {"bundleId":"a.b","artworkUrl100":"https://is1-ssl.mzstatic.com/image/thumb/x.png/100x100bb.jpg","trackName":"A"},
             {"bundleId":"c.d","artworkUrl100":"https://example.com/100x100bb.jpg"},
             {"bundleId":"e.f","artworkUrl100":"http://is1-ssl.mzstatic.com/100x100bb.jpg"},
             {"bundleId":"g.h"}]}
            """
        #expect(try AppIcons.addresses(Data(answer.utf8)) == ["a.b": URL(string: "https://is1-ssl.mzstatic.com/image/thumb/x.png/128x128bb.jpg")!])
        #expect(throws: (any Error).self) { try AppIcons.addresses(Data("<html>".utf8)) }
    }

    /// The same bytes as in ListsTest.kt.
    @Test func theWatchAsksAndGets() throws {
        #expect(try AppIcons.requested(Data([0, 3, 0x61, 0x2E, 0x62])) == "a.b")
        #expect(AppIcons.encode("a.b", Data([1, 2])) == Data([0, 3, 0x61, 0x2E, 0x62, 1, 2]))
        #expect(AppIcons.encode("a", Data(count: 50_000)) == Data([0, 1, 0x61]))
    }
}
