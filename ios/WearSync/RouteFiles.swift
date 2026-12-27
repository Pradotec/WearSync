import Foundation
import WearSyncCore

/// The routes the user added: they may tell where someone lives, so iOS encrypts the file until the first unlock.
struct RouteFiles {
    var file = URL.applicationSupportDirectory.appending(path: "routes")

    func load() -> [Route] {
        guard let data = try? Data(contentsOf: file) else { return [] }
        return (try? JSONDecoder().decode([Route].self, from: data)) ?? []
    }

    func save(_ routes: [Route]) {
        guard !routes.isEmpty, let data = try? JSONEncoder().encode(routes) else {
            try? FileManager.default.removeItem(at: file)
            return
        }
        try? FileManager.default.createDirectory(at: file.deletingLastPathComponent(), withIntermediateDirectories: true)
        try? data.write(to: file, options: [.atomic, .completeFileProtectionUntilFirstUserAuthentication])
    }

    /// Nil when the file cannot be read or has no way to follow.
    static func read(_ file: URL) -> Route? {
        let isOurs = file.startAccessingSecurityScopedResource()
        defer { if isOurs { file.stopAccessingSecurityScopedResource() } }
        guard let size = try? file.resourceValues(forKeys: [.fileSizeKey]).fileSize, size <= 30_000_000, let data = try? Data(contentsOf: file) else { return nil }
        return Route(gpx: data, name: file.deletingPathExtension().lastPathComponent)
    }
}
