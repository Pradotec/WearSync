import SwiftUI
import WearSyncCore

struct HomeSettingsView: View {
    @Environment(AppModel.self) private var model
    @State private var address = ""
    @State private var token = ""
    @State private var isConnecting = false
    @State private var failure: HomeAssistant.Failure?
    @State private var search = ""

    var body: some View {
        List {
            if model.home.isSetUp { connected } else { setup }
        }
        .navigationTitle("Home Assistant")
        .onAppear {
            address = model.home.address
            model.home.refresh()
        }
    }

    @ViewBuilder private var setup: some View {
        Section {
            TextField("homeassistant.local", text: $address).keyboardType(.URL).autocorrectionDisabled().textInputAutocapitalization(.never)
            SecureField("Access key", text: $token)
            HStack {
                Button("Connect") {
                    Task {
                        isConnecting = true
                        failure = await model.home.connect(address: address, token: token)
                        isConnecting = false
                        if failure == nil {
                            token = ""
                            model.assistant.sync() // its own assistant comes with it
                        }
                    }
                }
                .disabled(isConnecting || address.isEmpty || token.isEmpty)
                Spacer()
                if isConnecting { ProgressView() }
            }
            if let failure { Text(explanation(failure)).foregroundStyle(.orange) }
        } footer: {
            Text("In Home Assistant, open your profile > Security > Long-lived access tokens, and create one for WearSync. An address outside your home must begin with https.")
        }
        Section {
            Label("The key stays in this iPhone's Keychain. It goes to your Home Assistant only, never to the watch.", systemImage: "key.fill")
        }
    }

    @ViewBuilder private var connected: some View {
        @Bindable var home = model.home
        Section {
            LabeledContent("Address", value: home.address)
            LabeledContent("State") { Text(home.status == .connected ? "Connected" : home.status == .refused ? "Key refused" : "Not reachable") }
            Button("Forget Home Assistant", role: .destructive) {
                home.forget()
                model.assistant.sync()
            }
        }
        Section {
            ForEach(home.chosen, id: \.self) { id in Text(home.available.first { $0.id == id }?.name ?? id) }
                .onDelete { home.chosen.remove(atOffsets: $0) }
                .onMove { home.chosen.move(fromOffsets: $0, toOffset: $1) }
            if home.chosen.isEmpty { Text("Choose below what the watch shows.").foregroundStyle(.secondary) }
        } header: {
            Text("On the watch")
        } footer: {
            Text("The watch goes through this iPhone. Locks can be locked from it, not unlocked.")
        }
        Section("Add") {
            TextField("Search", text: $search).autocorrectionDisabled()
            ForEach(offered) { item in
                Button { home.chosen.append(item.id) } label: {
                    LabeledContent {
                        Text(item.state)
                    } label: {
                        Text(item.name).foregroundStyle(Color.primary)
                        Text(item.id).font(.caption)
                    }
                }
                .disabled(home.chosen.count >= HomeItems.maxCount)
            }
        }
    }

    private var offered: [HomeItem] {
        let words = search.trimmingCharacters(in: .whitespaces)
        return Array(model.home.available.filter {
            !model.home.chosen.contains($0.id) && (words.isEmpty || $0.name.localizedStandardContains(words) || $0.id.localizedStandardContains(words))
        }.prefix(100))
    }

    private func explanation(_ failure: HomeAssistant.Failure) -> LocalizedStringKey {
        switch failure {
        case .address: "Check the address and the key. Outside your home, the address must begin with https."
        case .unreachable: "Nothing answers at this address. If iOS asked to find devices on your network, it must be allowed."
        case .refused: "Home Assistant refuses this key."
        case .answer: "This address does not answer like Home Assistant."
        }
    }
}
