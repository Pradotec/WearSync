import SwiftUI

enum AppTab { case home, features, notifications, health, settings }

struct RootView: View {
    @Environment(AppModel.self) private var model
    @State private var tab = AppTab.home
    @State private var hasSeenWelcome = UserDefaults.standard.bool(forKey: "hasSeenWelcome")

    var body: some View {
        TabView(selection: $tab) {
            Tab("Dashboard", systemImage: "square.grid.2x2.fill", value: AppTab.home) { NavigationStack { DashboardView { tab = $0 } } }
            Tab("Features", systemImage: "square.stack.3d.up.fill", value: AppTab.features) { NavigationStack { FeaturesView() } }
            Tab("Notifications", systemImage: "bell.badge.fill", value: AppTab.notifications) { NavigationStack { NotificationsView() } }
            Tab("Health", systemImage: "heart.fill", value: AppTab.health) { NavigationStack { HealthView() } }
            Tab("Settings", systemImage: "gearshape.fill", value: AppTab.settings) { NavigationStack { SettingsView() } }
        }
        .fullScreenCover(isPresented: .constant(!hasSeenWelcome && model.link.watch == nil && model.link.pairingCode == nil)) { 
            WelcomeView {
                UserDefaults.standard.set(true, forKey: "hasSeenWelcome")
                hasSeenWelcome = true
            }
        }
        .onAppear {
            // Someone already paired knows the app, also after forgetting the watch.
            guard model.link.watch != nil else { return }
            UserDefaults.standard.set(true, forKey: "hasSeenWelcome")
            hasSeenWelcome = true
        }
        .sheet(isPresented: .constant(model.link.pairingCode != nil)) {
            PairingCodeView(code: model.link.pairingCode ?? "")
        }
        .fullScreenCover(isPresented: .constant(model.camera.isPresented)) { CameraView() }
        .fullScreenCover(isPresented: .constant(model.ringer.isRinging)) { RingingView() }
    }
}

private struct PairingCodeView: View {
    @Environment(AppModel.self) private var model
    let code: String

    var body: some View {
        VStack(spacing: 24) {
            Image(systemName: "lock.shield.fill").font(.system(size: 52)).foregroundStyle(.tint).accessibilityHidden(true)
            Text("Compare the codes").font(.title2.bold())
            Text("\(code.prefix(3)) \(code.suffix(3))")
                .font(.system(.largeTitle, design: .rounded, weight: .bold).monospacedDigit())
                .accessibilityLabel(code.map(String.init).joined(separator: " "))
            Text("Your watch must show the same code. If it does not, someone may be interfering: do not pair.")
                .multilineTextAlignment(.center)
                .foregroundStyle(.secondary)
            VStack(spacing: 12) {
                Button { model.link.answerPairing(true) } label: { Text("The codes match").frame(maxWidth: .infinity) }
                    .buttonStyle(.borderedProminent)
                .tint(.action)
                    .tint(.action)
                Button("They are different", role: .destructive) { model.link.answerPairing(false) }
            }
            .controlSize(.large)
        }
        .padding(28)
        .presentationDetents([.medium, .large])
        .interactiveDismissDisabled()
    }
}

private struct RingingView: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        VStack(spacing: 32) {
            Image(systemName: "iphone.radiowaves.left.and.right")
                .font(.system(size: 88))
                .foregroundStyle(.tint)
                .symbolEffect(.pulse)
                .accessibilityHidden(true)
            Text("Your watch is looking for this iPhone").font(.title2.bold()).multilineTextAlignment(.center)
            Button { model.ringer.silence() } label: { Text("Found it").frame(maxWidth: .infinity) }
                .buttonStyle(.borderedProminent)
                .tint(.action)
                .controlSize(.large)
        }
        .padding(32)
    }
}
