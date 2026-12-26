import SwiftUI
import UserNotifications

struct SettingsView: View {
    @Environment(AppModel.self) private var model
    @Environment(\.openURL) private var openURL
    @State private var permission: UNAuthorizationStatus?

    var body: some View {
        List {
            Section {
                Toggle("Show on watch", isOn: Binding { model.agenda.isEnabled } set: { model.agenda.setEnabled($0) })
                if model.agenda.isEnabled, !model.agenda.isRequesting, !model.agenda.access.events || !model.agenda.access.reminders {
                    Button("Allow full access in Settings") {
                        if let url = URL(string: UIApplication.openSettingsURLString) { openURL(url) }
                    }
                }
            } header: {
                Text("Calendar and reminders")
            } footer: {
                Text("The next seven days go to your watch, nowhere else. You can add and complete reminders there.")
            }
            Section {
                switch permission {
                case .notDetermined:
                    Button("Allow the watch to ring this iPhone") {
                        Task {
                            _ = await Ringer.requestPermission()
                            await refresh()
                        }
                    }
                case .denied:
                    Button("Allow notifications in Settings") {
                        if let url = URL(string: UIApplication.openNotificationSettingsURLString) { openURL(url) }
                    }
                case nil:
                    EmptyView()
                default:
                    Label("The watch can ring this iPhone", systemImage: "checkmark.circle.fill")
                }
            } header: {
                Text("Find My Phone")
            } footer: {
                Text("With WearSync open, the sound ignores the silent switch. In the background it respects the silent switch and Focus. It cannot ring after you force-quit the app.")
            }
            Section {
                Toggle("Warn when the watch battery is low", isOn: Binding { model.warnsWatchBattery } set: { model.setWarnsWatchBattery($0) })
            } footer: {
                Text("At 20 percent, when the watch is connected. If this turns off again, allow notifications for WearSync in iOS Settings.")
            }
            Section("Privacy and security") {
                Label("Notifications go from iOS to the watch. This app never sees them.", systemImage: "eye.slash")
                Label("Health data goes between the watch and Apple Health, nowhere else.", systemImage: "heart.text.square")
                Label("Nothing is sent to a server: no account, no analytics.", systemImage: "network.slash")
                Label("Messages between the apps are encrypted end to end, with new keys for every connection.", systemImage: "lock.fill")
            }
            Section {
                NavigationLink("Diagnostics") { DiagnosticsView() }
            }
            Section("About") {
                LabeledContent("WearSync", value: AppModel.version)
                Link("Source code", destination: URL(string: "https://github.com/Pradotec/WearSync")!)
            }
        }
        .navigationTitle("Settings")
        .task { await refresh() }
    }

    private func refresh() async {
        permission = await UNUserNotificationCenter.current().notificationSettings().authorizationStatus
    }
}
