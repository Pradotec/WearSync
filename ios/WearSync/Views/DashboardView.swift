import SwiftUI
import WearSyncCore

struct DashboardView: View {
    @Environment(AppModel.self) private var model
    @Environment(\.dynamicTypeSize) private var typeSize
    /// Minutes of the timer just started, to say so for a moment.
    @State private var started: Int?
    let open: (AppTab) -> Void

    var body: some View {
        let link = model.link
        let description = LinkDescription(link)
        ScrollView {
            VStack(spacing: 16) {
                NavigationLink { DevicesView() } label: { hero(link, description) }.buttonStyle(.plain)
                if let error = link.lastError { Card { ErrorBanner(message: error) } }
                if link.watch == nil { GettingStartedCard(open: open) } else {
                    ToFinishCard(open: open)
                    actions(isReady: link.state == .ready)
                    NotificationStatusCard()
                }
            }
            .padding()
            .animation(.snappy, value: link.state)
        }
        .navigationTitle("WearSync")
    }

    private func hero(_ link: WatchLink, _ description: LinkDescription) -> some View {
        Card {
            HStack(spacing: 16) {
                Image(systemName: description.symbol)
                    .font(.system(size: 34))
                    .foregroundStyle(description.color)
                    .contentTransition(.symbolEffect(.replace))
                    .accessibilityHidden(true)
                VStack(alignment: .leading, spacing: 4) {
                    Text(description.title).font(.title3.bold())
                    Text(link.watch.map { $0.info?.model ?? $0.name } ?? "").font(.subheadline.weight(.medium)).opacity(link.watch == nil ? 0 : 1).frame(height: link.watch == nil ? 0 : nil)
                    Text(description.detail).font(.subheadline).foregroundStyle(.secondary)
                }
                .multilineTextAlignment(.leading)
                Spacer(minLength: 0)
                Image(systemName: "chevron.right").font(.footnote.bold()).foregroundStyle(.tertiary).accessibilityHidden(true)
            }
            if link.watch != nil {
                Divider()
                HStack {
                    battery(link.state == .ready ? model.battery : nil)
                    Spacer()
                    if let lastSync = model.lastSync { Text(lastSync, format: .relative(presentation: .named)).font(.subheadline).foregroundStyle(.secondary) }
                }
            }
        }
        .accessibilityElement(children: .combine)
        .accessibilityAddTraits(.isButton)
    }

    private func battery(_ status: BatteryStatus?) -> some View {
        let percent = status?.percent
        let charging = status?.state == .charging || status?.state == .full
        let symbol = charging ? "battery.100percent.bolt" : (percent ?? 100) <= 20 ? "battery.25percent" : (percent ?? 100) <= 60 ? "battery.50percent" : "battery.100percent"
        return Label { Text(percent.map { "\($0)%" } ?? "—").monospacedDigit() } icon: { Image(systemName: symbol).foregroundStyle((percent ?? 100) <= 15 && !charging ? Color.red : .green) }
            .font(.headline)
            .accessibilityLabel("Watch battery")
            .accessibilityValue(percent.map { "\($0)%" } ?? "—")
    }

    private func actions(isReady: Bool) -> some View {
        LazyVGrid(columns: typeSize.isAccessibilitySize ? [GridItem(.flexible())] : [GridItem(.adaptive(minimum: 150), spacing: 12)], spacing: 12) {
            Button { model.ringWatch(!model.ringingWatch) } label: {
                ActionTile(title: model.ringingWatch ? "Stop ringing" : "Find my watch", symbol: "bell.and.waves.left.and.right.fill", isOn: model.ringingWatch)
            }
            .disabled(!isReady)
            Button { model.camera.present() } label: { ActionTile(title: "Camera remote", symbol: "camera.fill") }.disabled(!isReady)
            // Kept for when the watch is back.
            Button { model.isQuiet.toggle() } label: { ActionTile(title: model.isQuiet && model.isQuietFromFocus ? "Quiet, from a Focus" : "Quiet watch", symbol: model.isQuiet ? "bell.slash.fill" : "bell.fill", isOn: model.isQuiet) }
                .accessibilityAddTraits(model.isQuiet ? .isSelected : [])
            Menu {
                ForEach([1, 3, 5, 10, 15, 30, 60], id: \.self) { minutes in Button("\(minutes) min") {
                    model.startTimer(seconds: minutes * 60)
                    started = minutes
                } }
            } label: { ActionTile(title: started.map { "\($0) min started" } ?? "Watch timer", symbol: "timer", isOn: started != nil) }
            .disabled(!isReady)
        }
        .buttonStyle(.plain)
        .sensoryFeedback(.selection, trigger: model.isQuiet)
        .sensoryFeedback(.success, trigger: started) { $1 != nil }
        .task(id: started) {
            guard started != nil else { return }
            try? await Task.sleep(for: .seconds(3))
            if !Task.isCancelled { started = nil }
        }
        .sensoryFeedback(.impact, trigger: model.ringingWatch)
    }
}

private struct ActionTile: View {
    @Environment(\.isEnabled) private var isEnabled
    let title: LocalizedStringKey
    let symbol: String
    var isOn = false

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            Image(systemName: symbol).font(.title2).foregroundStyle(isOn ? Color.white : .accentColor).frame(height: 28)
            Text(title).font(.subheadline.weight(.semibold)).foregroundStyle(isOn ? Color.white : .primary).multilineTextAlignment(.leading)
        }
        .frame(maxWidth: .infinity, minHeight: 64, alignment: .leading)
        .padding(16)
        .background(isOn ? Color.action : Color(.secondarySystemBackground), in: .rect(cornerRadius: 20, style: .continuous))
        .contentShape(.rect(cornerRadius: 20))
        .opacity(isEnabled ? 1 : 0.45)
    }
}

/// What was turned on and does not work yet, which would otherwise go unnoticed.
private struct ToFinishCard: View {
    @Environment(AppModel.self) private var model
    let open: (AppTab) -> Void

    var body: some View {
        if !problems.isEmpty {
            Card {
                Text("To finish").font(.headline)
                ForEach(problems) { problem in
                    Button { open(problem.tab) } label: {
                        HStack(spacing: 12) {
                            Image(systemName: problem.id).foregroundStyle(.orange).frame(width: 28).accessibilityHidden(true)
                            Text(problem.title).multilineTextAlignment(.leading).foregroundStyle(Color.primary)
                            Spacer()
                            Image(systemName: "chevron.right").foregroundStyle(.secondary).accessibilityHidden(true)
                        }
                        .padding(.vertical, 6)
                        .contentShape(.rect)
                    }
                    .buttonStyle(.plain)
                }
            }
        }
    }

    private struct Problem: Identifiable {
        /// Its symbol.
        let id: String
        let title: LocalizedStringKey
        let tab: AppTab
    }

    private var problems: [Problem] {
        var found: [Problem] = []
        if model.health.isAvailable, model.health.needsRequest { found.append(Problem(id: "heart.fill", title: "Allow the health data in Apple Health", tab: .health)) }
        if model.agenda.isRefused { found.append(Problem(id: "calendar", title: "Allow the calendar and reminders", tab: .features)) }
        if model.mail.isRefused { found.append(Problem(id: "envelope.fill", title: "A mail password is refused", tab: .features)) }
        if model.home.status == .refused { found.append(Problem(id: "house.fill", title: "Home Assistant refuses its key", tab: .features)) }
        return found
    }
}

/// The first steps. Most of them do not need the watch.
private struct GettingStartedCard: View {
    @Environment(AppModel.self) private var model
    let open: (AppTab) -> Void

    var body: some View {
        Card {
            Text("Get started").font(.headline)
            NavigationLink { DevicesView() } label: { label("Pair your watch", symbol: "applewatch", done: false) }.buttonStyle(.plain)
            if model.health.isAvailable {
                step("Connect Apple Health", symbol: "heart.fill", done: !model.health.needsRequest, tab: .health)
            }
            step("Show your calendar on the watch", symbol: "calendar", done: model.agenda.isEnabled, tab: .features)
            step("Write your short answers", symbol: "text.bubble.fill", done: !model.quickReplies.isEmpty, tab: .notifications)
            Text("Everything but the pairing can be done before you have the watch.").font(.footnote).foregroundStyle(.secondary)
        }
    }

    private func step(_ title: LocalizedStringKey, symbol: String, done: Bool, tab: AppTab) -> some View {
        Button { open(tab) } label: { label(title, symbol: symbol, done: done) }.buttonStyle(.plain)
    }

    private func label(_ title: LocalizedStringKey, symbol: String, done: Bool) -> some View {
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
}

/// Says what is really known: the watch reports whether it receives notifications.
struct NotificationStatusCard: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        Card {
            Label(title, systemImage: symbol).font(.headline).foregroundStyle(isWorking ? Color.accentColor : status == .unknown ? Color.primary : .orange)
            Text(detail).font(.subheadline).foregroundStyle(.secondary)
        }
    }

    private var status: LinkStatus.Notifications { model.link.state == .ready ? model.linkStatus?.notifications ?? .unknown : .unknown }
    private var isWorking: Bool { status == .active }
    private var symbol: String { isWorking ? "bell.badge.fill" : status == .unknown ? "bell.fill" : "bell.slash.fill" }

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
