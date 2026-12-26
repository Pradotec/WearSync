import CoreLocation
import Observation
import UIKit
import WearSyncCore

/// Fetches the weather for the watch, if the user turns it on. This is the only thing WearSync does on the Internet, and
/// the only data that leaves is a position rounded to about ten kilometres.
@MainActor @Observable
final class WeatherModel: NSObject {
    private(set) var isEnabled: Bool
    private(set) var isDenied = false
    private(set) var lastFetch: Date?
    private(set) var hasFailed = false

    @ObservationIgnored private let storage: Storage
    @ObservationIgnored private let log: DiagnosticsLog
    @ObservationIgnored private let send: (MessageType, Data) -> Void
    @ObservationIgnored private let locations = CLLocationManager()
    @ObservationIgnored private var update: Task<Void, Never>?
    @ObservationIgnored private var latest: Data?

    /// The watch asks each time its screen opens.
    private static let lifetime: TimeInterval = 20 * 60

    init(storage: Storage, log: DiagnosticsLog, send: @escaping (MessageType, Data) -> Void) {
        self.storage = storage
        self.log = log
        self.send = send
        isEnabled = storage.sharesWeather
        super.init()
        locations.delegate = self
        locations.desiredAccuracy = kCLLocationAccuracyReduced
        NotificationCenter.default.addObserver(forName: UIApplication.didBecomeActiveNotification, object: nil, queue: .main) { [weak self] _ in
            MainActor.assumeIsolated { self?.locate() }
        }
    }

    func setEnabled(_ enabled: Bool) {
        isEnabled = enabled
        storage.sharesWeather = enabled
        if enabled {
            locate()
        } else {
            storage.weatherPlace = nil
            latest = nil
            lastFetch = nil
            hasFailed = false
        }
        sync()
    }

    /// Also erases it from the watch when it is turned off.
    func sync() {
        guard isEnabled else {
            update?.cancel()
            return send(.weather, Weather.none)
        }
        if let latest, let lastFetch, Date.now.timeIntervalSince(lastFetch) < Self.lifetime { return send(.weather, latest) }
        fetch()
    }

    /// iOS gives the position while the app is on screen only. Otherwise the last place is used.
    private func locate() {
        guard isEnabled else { return }
        switch locations.authorizationStatus {
        case .notDetermined: locations.requestWhenInUseAuthorization()
        case .authorizedWhenInUse, .authorizedAlways:
            isDenied = false
            locations.requestLocation()
        default: isDenied = true
        }
    }

    private func fetch() {
        guard let place = storage.weatherPlace, place.count == 2, let url = Weather.request(latitude: place[0], longitude: place[1]) else { return }
        update?.cancel()
        // The watch may have woken the app only for this: ask for the time to finish.
        let background = UIApplication.shared.beginBackgroundTask(withName: "weather")
        update = Task {
            defer { UIApplication.shared.endBackgroundTask(background) }
            do {
                let data = try await Self.load(url)
                let weather = try Weather(openMeteo: data, now: .now).encoded()
                guard !Task.isCancelled, isEnabled else { return }
                latest = weather
                lastFetch = .now
                hasFailed = false
                send(.weather, weather)
            } catch {
                guard !Task.isCancelled else { return }
                hasFailed = true
                log.add("weather not fetched, code \((error as NSError).code)")
            }
        }
    }

    /// Without cookies or cache.
    nonisolated static func load(_ url: URL) async throws -> Data {
        let configuration = URLSessionConfiguration.ephemeral
        configuration.timeoutIntervalForRequest = 15
        let session = URLSession(configuration: configuration)
        defer { session.finishTasksAndInvalidate() }
        let (data, response) = try await session.data(from: url)
        guard (response as? HTTPURLResponse)?.statusCode == 200 else { throw URLError(.badServerResponse) }
        return data
    }
}

// The manager was created on the main thread, so its callbacks run there.
extension WeatherModel: @preconcurrency CLLocationManagerDelegate {
    func locationManagerDidChangeAuthorization(_ manager: CLLocationManager) { if manager.authorizationStatus != .notDetermined { locate() } }

    func locationManager(_ manager: CLLocationManager, didUpdateLocations locations: [CLLocation]) {
        guard isEnabled, let here = locations.last?.coordinate else { return }
        let place = [Weather.rounded(here.latitude), Weather.rounded(here.longitude)]
        if place != storage.weatherPlace {
            storage.weatherPlace = place
            lastFetch = nil
        }
        sync()
    }

    func locationManager(_ manager: CLLocationManager, didFailWithError error: Error) { log.add("no position, code \((error as NSError).code)") }
}
