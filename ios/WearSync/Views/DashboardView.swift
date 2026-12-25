import SwiftUI
import WearSyncCore

struct DashboardView: View {
    @Environment(AppModel.self) private var model
    let open: (AppTab) -> Void

    var body: some View {
        let link = model.link
        let description = LinkDescription(link)
        ScrollView {
            VStack(spacing: 16) {
                Card {
                    HStack(spacing: 16) {
                        Image(systemName: description.symbol)
                            .font(.system(size: 34))
                            .foregroundStyle(description.color)
                            .contentTransition(.symbolEffect(.replace))
                            .accessibilityHidden(true)
                        VStack(alignment: .leading, spacing: 4) {
                            Text(description.title).font(.title3.bold())
                            Text(description.detail).font(.subheadline).foregroundStyle(.secondary)
                        }
                    }
                    if let watch = link.watch {
                        Divider()
                        LabeledContent("Watch", value: watch.info?.model ?? watch.name)
                        if let lastSync = model.lastSync {
                            LabeledContent("Last sync") { Text(lastSync, format: .relative(presentation: .named)) }
                        }
                    }
                    if let error = link.lastError { ErrorBanner(message: error) }
                }

                if link.watch == nil { GettingStartedCard(open: open) }
                if link.watch != nil {
                    NotificationStatusCard()
                    BatteryTile(title: "Watch battery", symbol: "applewatch", status: link.state == .ready ? model.battery : nil)
                    Button {
                        model.ringWatch(!model.ringingWatch)
                    } label: {
                        Label(model.ringingWatch ? "Stop ringing" : "Find my watch", systemImage: "bell.and.waves.left.and.right.fill")
                            .frame(maxWidth: .infinity)
                    }
                    .buttonStyle(.borderedProminent)
                    .controlSize(.large)
                    .disabled(link.state != .ready)
                    Button { model.camera.present() } label: {
                        Label("Camera remote", systemImage: "camera.fill").frame(maxWidth: .infinity)
                    }
                    .buttonStyle(.bordered)
                    .controlSize(.large)
                    .disabled(link.state != .ready)
                }
            }
            .padding()
            .animation(.snappy, value: link.state)
        }
        .navigationTitle("WearSync")
    }
}

/// The first steps. Most of them do not need the watch.
private struct GettingStartedCard: View {
    @Environment(AppModel.self) private var model
    let open: (AppTab) -> Void

    var body: some View {
        Card {
            Text("Get started").font(.headline)
            step("Pair your watch", symbol: "applewatch", done: false, tab: .devices)
            if model.health.isAvailable {
                step("Connect Apple Health", symbol: "heart.fill", done: !model.health.needsRequest, tab: .health)
            }
            step("Show your calendar on the watch", symbol: "calendar", done: model.agenda.isEnabled, tab: .settings)
            step("Write your short answers", symbol: "text.bubble.fill", done: !model.quickReplies.isEmpty, tab: .notifications)
            Text("Everything but the pairing can be done before you have the watch.").font(.footnote).foregroundStyle(.secondary)
        }
    }

    private func step(_ title: LocalizedStringKey, symbol: String, done: Bool, tab: AppTab) -> some View {
        Button { open(tab) } label: {
            HStack(spacing: 12) {
                Image(systemName: symbol).foregroundStyle(.tint).frame(width: 28).accessibilityHidden(true)
                Text(title).multilineTextAlignment(.leading).foregroundStyle(Color.primary)
                Spacer()
                Image(systemName: done ? "checkmark.circle.fill" : "chevron.right")
                    .foregroundStyle(done ? Color.green : .secondary)
                    .accessibilityLabel("Finished")
                    .accessibilityHidden(!done)
            }
            .padding(.vertical, 6)
            .contentShape(.rect)
        }
        .buttonStyle(.plain)
    }
}

/// Says what is really known: the watch reports whether it receives notifications.
struct NotificationStatusCard: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        Card {
            Label(title, systemImage: symbol).font(.headline).foregroundStyle(isWorking ? Color.accentColor : .orange)
            Text(detail).font(.subheadline).foregroundStyle(.secondary)
        }
    }

    private var status: LinkStatus.Notifications { model.link.state == .ready ? model.linkStatus?.notifications ?? .unknown : .unknown }
    private var isWorking: Bool { status == .active }
    private var symbol: String { isWorking ? "bell.badge.fill" : "bell.slash.fill" }

    private var title: LocalizedStringKey {
        if isWorking { return "Notifications are arriving" }
        return status == .unknown ? "Notifications not confirmed" : "Notifications are blocked"
    }

    private var detail: LocalizedStringKey {
        switch status {
        case .active: "The watch reads them directly from iOS, even when this app is closed."
        case .notAllowedOnWatch: "On the watch, allow WearSync to show notifications."
        case .unavailable: "In Settings > Bluetooth, tap ⓘ next to your watch and turn on Share System Notifications."
        case .unknown:
            model.link.notificationsAuthorized == false
                ? "In Settings > Bluetooth, tap ⓘ next to your watch and turn on Share System Notifications."
                : "The watch confirms this once it is connected."
        }
    }
}
