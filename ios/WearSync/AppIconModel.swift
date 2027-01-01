import Observation
import UIKit
import WearSyncCore

/// Gives the watch the real icons of the apps that notify it, if the user turns it on: Apple's App Store then learns which
/// apps these are, from an address of the user's. They are kept on the iPhone, so each is asked for once.
@MainActor @Observable
final class AppIconModel {
    private(set) var isEnabled: Bool
    /// For the list of apps on the iPhone as well.
    private(set) var images: [String: UIImage] = [:]

    @ObservationIgnored private let storage: Storage
    @ObservationIgnored private let log: DiagnosticsLog
    @ObservationIgnored private let send: (MessageType, Data) -> Void
    @ObservationIgnored private let folder: URL
    /// Nil for an app the App Store does not know.
    @ObservationIgnored private var addresses: [String: URL?] = [:]
    @ObservationIgnored private var work: Task<Void, Never>?

    init(storage: Storage, log: DiagnosticsLog, folder: URL = .applicationSupportDirectory.appending(path: "icons"), send: @escaping (MessageType, Data) -> Void) {
        self.storage = storage
        self.log = log
        self.folder = folder
        self.send = send
        isEnabled = storage.showsAppIcons
    }

    func setEnabled(_ enabled: Bool, known apps: [String]) {
        isEnabled = enabled
        storage.showsAppIcons = enabled
        guard enabled else {
            work?.cancel()
            images = [:]
            addresses = [:]
            try? FileManager.default.removeItem(at: folder)
            return send(.appIcon, AppIcons.none)
        }
        fetch(apps, for: apps)
    }

    /// Also tells the watch to erase them when it was turned off without it.
    func connected() { if !isEnabled { send(.appIcon, AppIcons.none) } }

    /// The watch asks for one at a time.
    func answer(_ app: String, known apps: [String]) {
        guard isEnabled else { return }
        fetch([app], for: apps + [app])
    }

    /// Shown in the app from what is kept, without asking anyone.
    func load(_ apps: [String]) {
        guard isEnabled else { return }
        for app in apps where images[app] == nil { images[app] = kept(app).flatMap(UIImage.init) }
    }

    private func fetch(_ wanted: [String], for apps: [String]) {
        let before = work
        work = BackgroundTime.run("icons") { [self] in
            await before?.value
            for app in wanted {
                guard !Task.isCancelled, isEnabled else { return }
                do {
                    let image = try await image(app, among: apps)
                    guard !Task.isCancelled, isEnabled else { return }
                    if let image { images[app] = UIImage(data: image) }
                    send(.appIcon, AppIcons.encode(app, image))
                } catch {
                    // Without an answer, the watch asks again at the next connection.
                    log.add("icon not fetched, code \((error as NSError).code)")
                    return
                }
            }
        }
    }

    private func image(_ app: String, among apps: [String]) async throws -> Data? {
        if let image = kept(app) { return image }
        if addresses[app] == nil {
            // All at once: the App Store refuses many requests in a row.
            let unknown = ([app] + apps.filter { $0 != app && addresses[$0] == nil && kept($0) == nil }).prefix(AppIcons.maxPerRequest)
            guard let url = AppIcons.request(Array(unknown), country: Locale.current.region?.identifier) else { return nil }
            let found = try AppIcons.addresses(await WeatherModel.load(url))
            for app in unknown { addresses[app] = .some(found[app]) }
        }
        guard let address = addresses[app] ?? nil else { return nil }
        let image = try await WeatherModel.load(address)
        guard image.count <= AppIcons.maxBytes, UIImage(data: image) != nil else { return nil }
        try? FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        try? image.write(to: file(app), options: [.atomic, .completeFileProtectionUntilFirstUserAuthentication])
        return image
    }

    private func kept(_ app: String) -> Data? { try? Data(contentsOf: file(app)) }
    private func file(_ app: String) -> URL { folder.appending(path: Data(app.utf8).base64EncodedString().replacingOccurrences(of: "/", with: "_")) }
}
