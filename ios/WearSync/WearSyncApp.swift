import SwiftUI

@main
struct WearSyncApp: App {
    @UIApplicationDelegateAdaptor private var delegate: AppDelegate

    var body: some Scene {
        WindowGroup {
            if let model = delegate.model {
                RootView()
                    .environment(model)
                    .preferredColorScheme(.dark)
                    .tint(.accentColor)
                    .onOpenURL { file in
                        guard file.isFileURL else { return }
                        model.addRoute(from: file)
                        // iOS leaves its copy to us.
                        if file.path().contains("/Documents/Inbox/") { try? FileManager.default.removeItem(at: file) }
                    }
                    .alert("Route not added", isPresented: Bindable(model).routeProblem) {} message: {
                        Text("The file has no track or route to follow, or the watch already has ten.")
                    }
            }
        }
    }
}

/// Owns the model because iOS may relaunch the app in the background for a Bluetooth event, without any
/// scene: the link must exist before, and independently of, the interface.
///
/// Between a restart of the iPhone and its first unlock, nothing of the app can be read: the watch would seem unknown,
/// and the settings lost, until the app is started again. So everything waits for that unlock.
@MainActor @Observable
final class AppDelegate: NSObject, UIApplicationDelegate {
    private(set) var model: AppModel?

    func application(
        _ application: UIApplication, didFinishLaunchingWithOptions options: [UIApplication.LaunchOptionsKey: Any]?
    ) -> Bool {
        if Storage.isLocked {
            NotificationCenter.default.addObserver(self, selector: #selector(begin), name: UIApplication.protectedDataDidBecomeAvailableNotification, object: nil)
        } else {
            begin()
        }
        return true
    }

    @objc private func begin() {
        guard model == nil, !Storage.isLocked else { return }
        let model = AppModel()
        self.model = model
        AppModel.running = model
        model.start()
    }
}
