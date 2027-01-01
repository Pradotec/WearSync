import SwiftUI
import WearSyncCore

/// Everything the watch can do with this iPhone, each with its state.
struct FeaturesView: View {
    @Environment(AppModel.self) private var model
    @Environment(\.dynamicTypeSize) private var typeSize

    var body: some View {
        List {
            Section("Every day") {
                row("Calendar and lists", "calendar", .red, agendaState, isProblem: agendaState == "Access needed") { AgendaSettingsView() }
                row("Weather", "cloud.sun.fill", .cyan, weatherState, isProblem: weatherState == "Location refused") { WeatherSettingsView() }
                row("Cards and tickets", "wallet.pass.fill", .orange, count(model.cards.count)) { CardsView() }
                row("Login codes", "key.fill", .indigo, count(model.loginCodes.count)) { LoginCodesView() }
                row("Voice notes", "waveform", .pink, model.voiceNotes.notes.isEmpty ? "None" : count(model.voiceNotes.notes.count)) { VoiceNotesView() }
                row("Watch faces", "clock.fill", .blue, faceState) { FacesView() }
                row("Routes", "map.fill", .green, count(model.routes.count)) { RoutesView() }
            }
            Section {
                row("Mail", "envelope.fill", .blue, model.mail.isRefused ? "Password refused" : count(model.mail.accounts.count), isProblem: model.mail.isRefused) { MailView() }
                row("Assistants", "sparkles", .purple, count(model.assistant.connected.count)) { AssistantsView() }
                row("Home Assistant", "house.fill", .teal, homeState, isProblem: model.home.status == .refused || model.home.status == .unreachable) { HomeSettingsView() }
            } header: {
                Text("Your services")
            } footer: {
                Text("The watch goes through this iPhone for these. Tuya and Smart Life devices come with Home Assistant.")
            }
            Section {
                Label("Timers, alarms, workouts, compass, calculator and more are on the watch itself, and work without this iPhone.", systemImage: "applewatch")
                    .font(.subheadline).foregroundStyle(.secondary)
            }
        }
        .navigationTitle("Features")
    }

    private var faceState: LocalizedStringKey { model.face?.design.map { "\($0.title)" } ?? "\(FaceDesign.allCases.count)" }

    private var agendaState: LocalizedStringKey {
        guard model.agenda.isEnabled else { return "Off" }
        return model.agenda.isRefused ? "Access needed" : "On"
    }

    private var weatherState: LocalizedStringKey {
        guard model.weather.isEnabled else { return "Off" }
        return model.weather.isDenied ? "Location refused" : "On"
    }

    private var homeState: LocalizedStringKey {
        switch model.home.status {
        case .off: "Not set up"
        case .connected: "On"
        case .unreachable: "Not reachable"
        case .refused: "Key refused"
        }
    }

    private func count(_ number: Int) -> LocalizedStringKey { number == 0 ? "Not set up" : "\(number)" }

    private func row<Destination: View>(
        _ title: LocalizedStringKey, _ symbol: String, _ color: Color, _ state: LocalizedStringKey, isProblem: Bool = false, @ViewBuilder destination: () -> Destination
    ) -> some View {
        NavigationLink(destination: destination) {
            HStack(spacing: 14) {
                SymbolTile(symbol: symbol, color: color)
                // One above the other when the text is very large.
                let layout = typeSize.isAccessibilitySize ? AnyLayout(VStackLayout(alignment: .leading)) : AnyLayout(HStackLayout())
                layout {
                    Text(title)
                    if !typeSize.isAccessibilitySize { Spacer(minLength: 8) }
                    Text(state).foregroundStyle(isProblem ? Color.orange : .secondary)
                }
            }
        }
    }
}

/// As in iOS Settings.
struct SymbolTile: View {
    let symbol: String
    let color: Color

    var body: some View {
        Image(systemName: symbol)
            .font(.system(size: 15, weight: .semibold))
            .foregroundStyle(.white)
            .frame(width: 30, height: 30)
            .background(color.gradient, in: .rect(cornerRadius: 8, style: .continuous))
            .accessibilityHidden(true)
    }
}

struct AgendaSettingsView: View {
    @Environment(AppModel.self) private var model
    @Environment(\.openURL) private var openURL

    var body: some View {
        List {
            Section {
                Toggle("Show on watch", isOn: Binding { model.agenda.isEnabled } set: { model.agenda.setEnabled($0) })
                if model.agenda.isEnabled, !model.agenda.isRequesting, !model.agenda.access.events || !model.agenda.access.reminders {
                    Button("Allow full access in Settings") {
                        if let url = URL(string: UIApplication.openSettingsURLString) { openURL(url) }
                    }
                }
            } footer: {
                Text("The next seven days go to your watch, nowhere else. You can add and complete reminders there.")
            }
            Section {
                if model.agenda.isEnabled {
                    ForEach(model.agenda.lists) { list in
                        Toggle(list.tasks.name, isOn: Binding { !model.agenda.hidden.contains(list.id) } set: { shown in
                            if shown { model.agenda.hidden.remove(list.id) } else { model.agenda.hidden.insert(list.id) }
                        })
                    }
                }
            } header: {
                Text("Lists of Reminders")
            } footer: {
                Text("Your lists of the Reminders app, such as the shopping, are on the watch too. Tick there, even far from this iPhone.")
            }
        }
        .navigationTitle("Calendar and lists")
        .navigationBarTitleDisplayMode(.inline)
    }
}

struct WeatherSettingsView: View {
    @Environment(AppModel.self) private var model
    @Environment(\.openURL) private var openURL

    var body: some View {
        List {
            Section {
                Toggle("Weather on the watch", isOn: Binding { model.weather.isEnabled } set: { model.weather.setEnabled($0) })
                if model.weather.isEnabled {
                    if model.weather.isDenied {
                        Button("Allow the location in Settings") {
                            if let url = URL(string: UIApplication.openSettingsURLString) { openURL(url) }
                        }
                    } else if model.weather.hasFailed {
                        Text("The weather service did not answer. WearSync will try again.").foregroundStyle(.secondary)
                    } else if let date = model.weather.lastFetch {
                        LabeledContent("Last update") { Text(date, format: .relative(presentation: .named)) }
                    }
                }
            } footer: {
                Text("Your position, rounded to about 10 kilometres, goes to Open-Meteo, a weather service, only when this is on.")
            }
            Section { Link("Weather data by Open-Meteo.com", destination: URL(string: "https://open-meteo.com/")!) }
        }
        .navigationTitle("Weather")
        .navigationBarTitleDisplayMode(.inline)
    }
}
