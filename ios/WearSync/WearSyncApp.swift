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
                .onOpenURL { file in
                    guard file.isFileURL else { return }
                    delegate.model.addRoute(from: file)
                    // iOS leaves its copy to us.
                    if file.path().contains("/Documents/Inbox/") { try? FileManager.default.removeItem(at: file) }
                }
                .alert("Route not added", isPresented: Bindable(delegate.model).routeProblem) {} message: {
                    Text("The file has no track or route to follow, or the watch already has ten.")
                }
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
