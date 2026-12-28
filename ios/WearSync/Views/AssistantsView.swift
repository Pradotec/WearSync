import SwiftUI
import WearSyncCore

struct AssistantsView: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        @Bindable var assistant = model.assistant
        List {
            ForEach([Assistant.claude, .chatGPT], id: \.self) { AssistantSection(assistant: $0) }
            Section {
                Toggle("Search the web for recent answers", isOn: $assistant.searchesWeb)
            } footer: {
                Text("Searches cost a little more on your account.")
            }
            Section {
                Label("Your questions go to the service you ask, and nothing else does. The keys stay in this iPhone's Keychain, never on the watch.", systemImage: "key.fill")
                Label("Home Assistant's own assistant is on the watch as soon as Home Assistant is connected.", systemImage: "house.fill")
            }
        }
        .navigationTitle("Assistants")
        .onDisappear { model.assistant.sync() }
    }
}

private struct AssistantSection: View {
    @Environment(AppModel.self) private var model
    let assistant: Assistant
    @State private var key = ""
    @State private var isConnecting = false
    @State private var failure: AssistantFailure?

    var body: some View {
        Section {
            if model.assistant.connected.contains(assistant) {
                Picker("Model", selection: Binding { model.assistant.models[assistant.rawValue] ?? assistant.models[0] } set: { model.assistant.models[assistant.rawValue] = $0 }) {
                    ForEach(assistant.models, id: \.self) { Text(verbatim: $0) }
                }
                Button("Remove the key", role: .destructive) { model.assistant.disconnect(assistant) }
            } else {
                SecureField("API key", text: $key)
                HStack {
                    Button("Connect") {
                        Task {
                            isConnecting = true
                            failure = await model.assistant.connect(assistant, key: key)
                            isConnecting = false
                            if failure == nil { key = "" }
                        }
                    }
                    .disabled(isConnecting || key.isEmpty)
                    Spacer()
                    if isConnecting { ProgressView() }
                }
                if let failure { Text(explanation(failure)).foregroundStyle(.orange) }
                Link("Create a key", destination: page)
            }
        } header: {
            Text(verbatim: assistant.name)
        } footer: {
            Text("Paid by use on your API account: a \(assistant == .claude ? "Claude" : "ChatGPT") subscription does not include it. Set a spending limit there.")
        }
    }

    private var page: URL {
        URL(string: assistant == .claude ? "https://platform.claude.com/settings/keys" : "https://platform.openai.com/api-keys")!
    }

    private func explanation(_ failure: AssistantFailure) -> LocalizedStringKey {
        switch failure {
        case .refusedKey: "This key is refused. Check that it is complete."
        case .noCredit: "This account has no credit left."
        case .busy: "The service is busy. Try again in a moment."
        case .unreachable, .declined, .unknownModel: "The service did not answer. Check the Internet connection."
        }
    }
}
