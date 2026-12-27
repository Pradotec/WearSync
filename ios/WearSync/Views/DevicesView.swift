import SwiftUI
import WearSyncCore

struct DevicesView: View {
    @Environment(AppModel.self) private var model
    @State private var confirmsForget = false

    var body: some View {
        let link = model.link
        List {
            if let watch = link.watch, link.state != .searching {
                paired(watch)
            } else {
                pairing
            }
            if let error = link.lastError { Section { ErrorBanner(message: error) } }
        }
        .navigationTitle("Devices")
        .confirmationDialog("Forget this watch?", isPresented: $confirmsForget, titleVisibility: .visible) {
            Button("Forget watch", role: .destructive) { model.forgetWatch() }
        } message: {
            Text("WearSync removes its keys and settings on both devices. To remove the Bluetooth pairing too, also forget the watch in Settings > Bluetooth.")
        }
    }

    @ViewBuilder private func paired(_ watch: SavedWatch) -> some View {
        let link = model.link
        let description = LinkDescription(link)
        Section {
            Label { Text(description.title) } icon: { Image(systemName: description.symbol).foregroundStyle(description.color) }
            LabeledContent("Model", value: watch.info?.model ?? watch.name)
            if let info = watch.info {
                LabeledContent("System", value: info.osVersion)
                LabeledContent("WearSync on watch", value: info.appVersion)
            }
        } footer: {
            Text(description.detail)
        }
        Section { NavigationLink("Check of the watch") { WatchReportView() } }
        Section {
            if link.state == .paused {
                Button("Reconnect") { link.resume() }
            } else if link.state != .bluetoothUnavailable {
                Button("Disconnect") { link.pause() }
            }
            Button("Pair another watch") { link.search() }.disabled(link.state == .bluetoothUnavailable)
            Button("Forget watch", role: .destructive) { confirmsForget = true }
        } footer: {
            Text("Disconnecting stops this app only. iOS may keep sending notifications to the watch until you turn that off in Settings > Bluetooth.")
        }
    }

    @ViewBuilder private var pairing: some View {
        let link = model.link
        Section("Before you start") {
            Label("Install WearSync on the watch and open it.", systemImage: "1.circle.fill")
            Label("On the watch, tap Pair iPhone.", systemImage: "2.circle.fill")
            Label("Search here, then accept every request.", systemImage: "3.circle.fill")
        }
        if link.state == .searching {
            Section {
                ForEach(link.candidates) { candidate in
                    Button { link.choose(candidate) } label: {
                        LabeledContent {
                            Text(candidate.rssi.map { "\($0) dBm" } ?? String(localized: "Connected to iOS")).monospacedDigit()
                        } label: {
                            Label(candidate.name, systemImage: "applewatch")
                        }
                    }
                }
                HStack(spacing: 12) {
                    ProgressView()
                    Text("Searching for watches…").foregroundStyle(.secondary)
                }
                Button("Stop searching", role: .cancel) { link.stopSearch() }
            }
        } else {
            Section {
                Button("Search for watches") { link.search() }.disabled(link.state == .bluetoothUnavailable)
            } footer: {
                if link.state == .bluetoothUnavailable { Text(LinkDescription(link).detail) }
            }
        }
    }
}
