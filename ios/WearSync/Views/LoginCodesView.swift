import PhotosUI
import SwiftUI
import WearSyncCore

/// Second factors for the watch. Shown here as well, to check them against the site.
struct LoginCodesView: View {
    @Environment(AppModel.self) private var model
    @State private var isAdding = false

    var body: some View {
        @Bindable var model = model
        List {
            Section {
                TimelineView(.periodic(from: .now, by: 1)) { context in
                    ForEach(model.loginCodes) { code in
                        LabeledContent {
                            Text(code.code(at: context.date)).font(.title3.monospacedDigit()).privacySensitive()
                        } label: {
                            Text(code.issuer.isEmpty ? code.account : code.issuer)
                            if !code.issuer.isEmpty, !code.account.isEmpty { Text(code.account) }
                        }
                        .swipeActions {
                            Button("Delete", role: .destructive) { model.loginCodes.removeAll { $0.id == code.id } }
                        }
                    }
                }
                if model.loginCodes.count < LoginCodes.maxCount { Button("Add an account", systemImage: "plus") { isAdding = true } }
            } footer: {
                Text("The watch works these codes out by itself, and shows them only if it has a screen lock. Keep the site's recovery codes elsewhere: a lost phone and watch must not lock you out.")
            }
        }
        .navigationTitle("Login codes")
        .sheet(isPresented: $isAdding) { AddLoginCodeView { model.loginCodes.append($0) } }
    }
}

private struct AddLoginCodeView: View {
    @Environment(\.dismiss) private var dismiss
    let save: (LoginCode) -> Void
    @State private var issuer = ""
    @State private var secret = ""
    @State private var photo: PhotosPickerItem?
    @State private var isScanning = false
    @State private var foundNothing = false

    private var typed: LoginCode? {
        guard let data = LoginCode.base32(secret), data.count >= 10, !issuer.isEmpty else { return nil }
        return LoginCode(issuer: issuer, account: "", secret: data)
    }

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    if CodeScanner.isAvailable { Button("Scan with the camera", systemImage: "qrcode.viewfinder") { isScanning = true } }
                    PhotosPicker(selection: $photo, matching: .images) { Label("Choose a picture or screenshot", systemImage: "photo") }
                    if foundNothing { Text("This is not the code of a login that changes with time.").foregroundStyle(.orange) }
                } footer: {
                    Text("Use the QR code that the site shows when you turn on two-step login with an authenticator app.")
                }
                Section("Or type the key of the site") {
                    TextField("Name of the site", text: $issuer)
                    TextField("Key", text: $secret).autocorrectionDisabled().textInputAutocapitalization(.characters)
                }
            }
            .navigationTitle("Add an account")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Cancel", role: .cancel) { dismiss() } }
                ToolbarItem(placement: .confirmationAction) { Button("Add") { typed.map(finish) }.disabled(typed == nil) }
            }
            .fullScreenCover(isPresented: $isScanning) {
                CodeScanner { code in
                    isScanning = false
                    read(code)
                }
                .ignoresSafeArea()
                .overlay(alignment: .bottom) { Button("Cancel") { isScanning = false }.buttonStyle(.borderedProminent).controlSize(.large).padding(40) }
            }
            .onChange(of: photo) { _, chosen in
                guard let chosen else { return }
                Task {
                    let image = try? await chosen.loadTransferable(type: Data.self)
                    let code = if let image { try? await ScannedCode.read(image) } else { ScannedCode?.none }
                    read(code)
                    photo = nil
                }
            }
        }
    }

    private func read(_ code: ScannedCode?) {
        guard let code, let login = LoginCode(uri: code.value) else { return foundNothing = true }
        finish(login)
    }

    private func finish(_ code: LoginCode) {
        save(code)
        dismiss()
    }
}
