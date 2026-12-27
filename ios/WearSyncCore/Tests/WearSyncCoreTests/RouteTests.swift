import Foundation
import Testing
@testable import WearSyncCore

@Suite struct RouteTests {
    private func gpx(_ body: String) -> Data { Data("<?xml version=\"1.0\"?><gpx version=\"1.1\" xmlns=\"http://www.topografix.com/GPX/1/1\">\(body)</gpx>".utf8) }

    @Test func readsTracksAndRoutes() throws {
        let track = gpx("<metadata><name>Tour &amp; détour</name></metadata><wpt lat=\"1\" lon=\"1\"><name>Eau</name></wpt><trk><name>Autre</name><trkseg><trkpt lat=\"48.0\" lon=\"2.0\"><ele>3</ele></trkpt></trkseg><trkseg><trkpt lat=\"48.01\" lon=\"2.0\"/></trkseg></trk>")
        let route = try #require(Route(gpx: track, name: "fichier"))
        #expect(route.name == "Tour & détour" && route.points == [.init(48, 2), .init(48.01, 2)])
        #expect(abs(route.metres - 1_113) < 2)
        #expect(Route(gpx: gpx("<rte><rtept lat=\"1\" lon=\"1\"/><rtept lat=\"1\" lon=\"2\"/></rte>"), name: "fichier")?.name == "fichier")
        #expect(Route(gpx: gpx("<wpt lat=\"1\" lon=\"1\"/>"), name: "x") == nil)
        #expect(Route(gpx: Data(track.dropLast(40)), name: "x") == nil)
        #expect(Route(gpx: gpx("<trk><trkseg><trkpt lat=\"91\" lon=\"1\"/><trkpt lat=\"nan\" lon=\"1\"/></trkseg></trk>"), name: "x") == nil)
    }

    @Test func keepsTheShapeWithFewerPoints() {
        // Straight, then a corner.
        let corner = (0...100).map { Route.Point(48 + Double($0) / 10_000, 2) } + (1...100).map { Route.Point(48.01, 2 + Double($0) / 10_000) }
        #expect(Route.simplified(corner) == [corner[0], corner[100], corner[200]])
        // Twenty thousand points of a winding way.
        let winding = (0..<20_000).map { Route.Point(48 + Double($0) / 100_000, 2 + sin(Double($0) / 40) / 1_000) }
        let kept = Route.simplified(winding)
        #expect(kept.count <= Route.maxPoints && kept.count > 100)
        #expect(kept.first == winding.first && kept.last == winding.last)
    }

    /// The same bytes as in RouteTest.kt.
    @Test func encodesWhatTheWatchDecodes() {
        let hex: String = Routes.encode([Route(name: "Été", points: [.init(48.5, -2.25), .init(-33.000001, 151)])]).map { String(format: "%02x", $0) }.joined()
        #expect(hex == "00010005c38974c3a9000202e40d20ffddaaf0fe0875bf090013c0")
        let long = Route(name: "x", points: Array(repeating: .init(1, 1), count: 500))
        #expect(Routes.encode(Array(repeating: long, count: 12)).count < 60_000)
    }
}
