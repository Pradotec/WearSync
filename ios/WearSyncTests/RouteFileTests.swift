import Foundation
import Testing
import WearSyncCore
@testable import WearSync

@Suite struct RouteFileTests {
    @MainActor @Test func routesAreReadAndKept() throws {
        let folder = FileManager.default.temporaryDirectory.appending(path: UUID().uuidString)
        try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: folder) }
        let file = folder.appending(path: "Tour du lac.gpx")
        try Data("<gpx><trk><trkseg><trkpt lat=\"48\" lon=\"2\"/><trkpt lat=\"48.01\" lon=\"2\"/></trkseg></trk></gpx>".utf8).write(to: file)
        let route = try #require(RouteFiles.read(file))
        #expect(route.name == "Tour du lac" && route.points.count == 2)

        let files = RouteFiles(file: folder.appending(path: "routes"))
        #expect(files.load().isEmpty)
        files.save([route])
        #expect(files.load() == [route])
        files.save([])
        #expect(files.load().isEmpty)
        #expect(RouteFiles.read(folder.appending(path: "absent.gpx")) == nil)
    }
}
