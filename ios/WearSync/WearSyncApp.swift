import SwiftUI

@main
struct WearSyncApp: App {
    @UIApplicationDelegateAdaptor private var delegate: AppDelegate

    var body: some Scene {
        WindowGroup {
            RootView()
                .environment(delegate.model)
                .preferredColorScheme(.dark)
                .tint(.accentColor)
        }
    }
}

/// Owns the model because iOS may relaunch the app in the background for a Bluetooth event, without any
/// scene: the link must exist before, and independently of, the interface.
final class AppDelegate: NSObject, UIApplicationDelegate {
    let model = AppModel()

    func application(
        _ application: UIApplication, didFinishLaunchingWithOptions options: [UIApplication.LaunchOptionsKey: Any]?
    ) -> Bool {
        AppModel.running = model
        model.start()
        return true
    }
}
