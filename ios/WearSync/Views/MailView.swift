import SwiftUI
import WearSyncCore

struct MailView: View {
    @Environment(AppModel.self) private var model
    @State private var isAdding = false

    var body: some View {
        List {
            Section {
                ForEach(model.mail.accounts) { account in
                    LabeledContent {
                        if let failure = model.mail.failures[account.id] { Text(failure == .refused ? "Password refused" : "Not reachable").foregroundStyle(.orange) }
                    } label: {
                        Text(account.name)
                        Text(account.address).font(.caption)
                    }
                }
                .onDelete { offsets in offsets.map { model.mail.accounts[$0] }.forEach(model.mail.remove) }
                Button("Add an account", systemImage: "plus") { isAdding = true }
            } footer: {
                Text("The watch shows the latest mails of these inboxes, where you can read, answer, archive and delete them. Notifications of your mail apps reach the watch without this.")
            }
            Section {
                Label("Mails go from their server to this iPhone, then to the watch, and are not kept on either. The passwords stay in this iPhone's Keychain.", systemImage: "lock.fill")
            }
        }
        .navigationTitle("Mail")
        .sheet(isPresented: $isAdding) { AddMailView() }
    }
}

private struct AddMailView: View {
    private enum Service: String, CaseIterable { case gmail = "Gmail", yahoo = "Yahoo Mail", other = "Other" }

    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    @State private var service = Service.gmail
    @State private var address = ""
    @State private var password = ""
    @State private var imap = ""
    @State private var smtp = ""
    @State private var isConnecting = false
    @State private var failure: MailFailure?

    private var account: MailAccount {
        switch service {
        case .gmail: MailAccount(name: "Gmail", address: address, password: password, imapHost: "imap.gmail.com", smtpHost: "smtp.gmail.com")
        case .yahoo: MailAccount(name: "Yahoo Mail", address: address, password: password, imapHost: "imap.mail.yahoo.com", smtpHost: "smtp.mail.yahoo.com")
        case .other: MailAccount(name: address.split(separator: "@").last.map(String.init) ?? "", address: address, password: password, imapHost: imap, smtpHost: smtp)
        }
    }

    var body: some View {
        NavigationStack {
            Form {
                Picker("Service", selection: $service) { ForEach(Service.allCases, id: \.self) { Text(LocalizedStringKey($0.rawValue)).tag($0) } }
                Section {
                    TextField("Mail address", text: $address).keyboardType(.emailAddress).textInputAutocapitalization(.never).autocorrectionDisabled()
                    SecureField("App password", text: $password)
                    if service == .other {
                        TextField("IMAP server (port 993)", text: $imap).keyboardType(.URL).textInputAutocapitalization(.never).autocorrectionDisabled()
                        TextField("SMTP server (port 465)", text: $smtp).keyboardType(.URL).textInputAutocapitalization(.never).autocorrectionDisabled()
                    }
                    if let failure { Text(explanation(failure)).foregroundStyle(.orange) }
                } footer: {
                    switch service {
                    case .gmail: Text("Not your usual password: Google makes one for WearSync alone, once two-step verification is on. Work and school accounts often forbid it.")
                    case .yahoo: Text("Not your usual password: Yahoo makes one for WearSync alone, under Account security > External connections.")
                    case .other: Text("If your service offers app passwords, use one. Outlook.com and Microsoft 365 do not allow this kind of access any more.")
                    }
                }
                if let page { Link("Create an app password", destination: page) }
            }
            .navigationTitle("Add an account")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Cancel", role: .cancel) { dismiss() } }
                ToolbarItem(placement: .confirmationAction) {
                    if isConnecting { ProgressView() } else {
                        Button("Add") {
                            Task {
                                isConnecting = true
                                failure = await model.mail.add(account)
                                isConnecting = false
                                if failure == nil { dismiss() }
                            }
                        }
                        .disabled(!address.contains("@") || password.isEmpty || service == .other && (imap.isEmpty || smtp.isEmpty))
                    }
                }
            }
        }
    }

    private var page: URL? {
        switch service {
        case .gmail: URL(string: "https://myaccount.google.com/apppasswords")
        case .yahoo: URL(string: "https://login.yahoo.com/account/security")
        case .other: nil
        }
    }

    private func explanation(_ failure: MailFailure) -> LocalizedStringKey {
        switch failure {
        case .refused: "The server refuses this address or password."
        case .unreachable: "The mail server does not answer."
        case .rejected: "The mail server does not work as expected."
        }
    }
}
