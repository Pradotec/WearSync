import SwiftUI
import WearSyncCore

struct NotificationsView: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        @Bindable var model = model
        List {
            Section { NotificationStatusCard().listRowInsets(EdgeInsets()).listRowBackground(Color.clear) }
            Section {
                Toggle("Show on watch", isOn: $model.settings.enabled)
                Picker("Vibration", selection: $model.settings.vibration) {
                    Text("Off").tag(NotificationSettings.Vibration.off)
                    Text("Normal").tag(NotificationSettings.Vibration.normal)
                    Text("Strong").tag(NotificationSettings.Vibration.strong)
                }
                Toggle("Hide content", isOn: $model.settings.hideContent)
                Toggle("Clear on iPhone when dismissed", isOn: $model.settings.dismissOnPhone)
            } footer: {
                Text("Changes apply when the watch is connected. Calls always vibrate and show the caller.")
            }
            Section {
                Toggle("Quiet watch", isOn: $model.isQuiet)
                if model.isQuiet, model.isQuietFromFocus { Text("Asked for by a Focus").foregroundStyle(.secondary) }
            } footer: {
                Text("Notifications arrive on the watch without vibrating. Calls still ring. To follow a Focus: iOS Settings > Focus, choose one, then Add Filter > WearSync, and turn on Quiet.")
            }
            Section {
                Toggle("Real app icons on the watch", isOn: Binding { model.icons.isEnabled } set: { model.icons.setEnabled($0, known: model.knownApps.map(\.id)) })
            } footer: {
                Text("iOS does not give them to the watch, so this iPhone asks Apple's App Store for them, once for each app. Apple then sees which apps these are; the notifications themselves go nowhere.")
            }
            Section { NavigationLink("Short answers") { QuickRepliesView() } }
            Section {
                if model.knownApps.isEmpty { Text("No app has notified your watch yet.").foregroundStyle(.secondary) }
                ForEach(model.knownApps) { app in
                    Toggle(isOn: allowed(app)) {
                        HStack(spacing: 12) {
                            if let icon = model.icons.images[app.id] {
                                Image(uiImage: icon).resizable().frame(width: 32, height: 32).clipShape(.rect(cornerRadius: 8, style: .continuous)).accessibilityHidden(true)
                            }
                            VStack(alignment: .leading) {
                                Text(app.name)
                                Text(app.id).font(.caption).foregroundStyle(.secondary)
                            }
                        }
                    }
                }
            } header: {
                Text("Apps")
            } footer: {
                Text("iOS does not let WearSync list your apps, so each one appears here after its first notification. Apps silenced in iOS never reach the watch.")
            }
        }
        .navigationTitle("Notifications")
        .onAppear { model.icons.load(model.knownApps.map(\.id)) }
    }

    private func allowed(_ app: KnownApp) -> Binding<Bool> {
        Binding {
            !model.settings.blockedApps.contains(app.id)
        } set: { allow in
            if allow { model.settings.blockedApps.remove(app.id) } else { model.settings.blockedApps.insert(app.id) }
        }
    }
}
