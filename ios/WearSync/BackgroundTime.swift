import UIKit

/// The watch may have woken the app only for one thing: asks iOS for the time to finish it, some thirty seconds.
/// iOS ends an app that does not give that time back, so what is still going on is then cancelled.
@MainActor
final class BackgroundTime {
    private var identifier = UIBackgroundTaskIdentifier.invalid
    private var cancel: () -> Void = {}

    private init(_ name: String) {
        identifier = UIApplication.shared.beginBackgroundTask(withName: name) { [weak self] in
            MainActor.assumeIsolated { self?.expire() }
        }
    }

    @discardableResult
    static func run(_ name: String, _ work: @escaping @MainActor () async -> Void) -> Task<Void, Never> {
        let time = BackgroundTime(name)
        let task = Task {
            await work()
            time.end()
        }
        time.cancel = { task.cancel() }
        return task
    }

    /// A moment is left, for the work to say that it was cut short.
    private func expire() {
        cancel()
        Task {
            try? await Task.sleep(for: .seconds(1))
            end()
        }
    }

    private func end() {
        guard identifier != .invalid else { return }
        UIApplication.shared.endBackgroundTask(identifier)
        identifier = .invalid
    }
}
