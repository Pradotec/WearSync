import PhotosUI
import SwiftUI
import WearSyncCore

/// Loyalty cards and tickets for the watch.
struct CardsView: View {
    @Environment(AppModel.self) private var model
    @State private var draft: PassCard?

    var body: some View {
        @Bindable var model = model
        List {
            Section {
                ForEach(model.cards) { card in
                    LabeledContent(card.name.isEmpty ? card.value : card.name) { Text(card.format.name) }
                }
                .onDelete { model.cards.remove(atOffsets: $0) }
                .onMove { model.cards.move(fromOffsets: $0, toOffset: $1) }
                if model.cards.count < PassCards.maxCount {
                    Button("Add a card", systemImage: "plus") { draft = PassCard(name: "", format: .qr, value: "") }
                }
            } footer: {
                Text("The watch shows their code full screen, even without the iPhone. They stay on your iPhone and your watch. Not for bank cards: a shop cannot take a payment from a picture.")
            }
        }
        .navigationTitle("Cards and tickets")
        .toolbar { EditButton() }
        .sheet(item: $draft) { AddCardView(card: $0) { model.cards.append($0) } }
    }
}

private struct AddCardView: View {
    @Environment(\.dismiss) private var dismiss
    @State var card: PassCard
    let save: (PassCard) -> Void
    @State private var photo: PhotosPickerItem?
    @State private var isScanning = false
    @State private var foundNothing = false

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    if CodeScanner.isAvailable { Button("Scan with the camera", systemImage: "barcode.viewfinder") { isScanning = true } }
                    PhotosPicker(selection: $photo, matching: .images) { Label("Choose a picture or screenshot", systemImage: "photo") }
                    if foundNothing { Text("No code that the watch can show was found.").foregroundStyle(.orange) }
                }
                Section {
                    TextField("Name", text: $card.name)
                    TextField("Number or text of the code", text: typed, axis: .vertical).autocorrectionDisabled().textInputAutocapitalization(.never)
                    Picker("Kind of code", selection: $card.format) {
                        ForEach(PassCard.Format.allCases, id: \.self) { Text($0.name).tag($0) }
                    }
                } footer: {
                    if !card.value.isEmpty, !card.isValid { Text("This kind of code cannot hold this value. Check the number.").foregroundStyle(.orange) }
                }
            }
            .navigationTitle("Add a card")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Cancel", role: .cancel) { dismiss() } }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Add") {
                        save(card)
                        dismiss()
                    }
                    .disabled(!card.isValid)
                }
            }
            .fullScreenCover(isPresented: $isScanning) {
                CodeScanner { code in
                    fill(code)
                    isScanning = false
                }
                .ignoresSafeArea()
                .overlay(alignment: .bottom) { Button("Cancel") { isScanning = false }.buttonStyle(.borderedProminent).controlSize(.large).padding(40) }
            }
            .onChange(of: photo) { _, chosen in
                guard let chosen else { return }
                Task {
                    let image = try? await chosen.loadTransferable(type: Data.self)
                    let code = if let image { try? await ScannedCode.read(image) } else { ScannedCode?.none }
                    fill(code)
                    photo = nil
                }
            }
        }
    }

    /// Typing the number of a shop's card picks its kind of code. A scanned code already has its own.
    private var typed: Binding<String> {
        Binding { card.value } set: { value in
            card.value = value
            if card.format == .qr, let likely = PassCard.likelyFormat(of: value) { card.format = likely }
        }
    }

    private func fill(_ code: ScannedCode?) {
        foundNothing = code == nil
        guard let code else { return }
        (card.format, card.value) = (code.format, code.value)
    }
}

extension PassCard.Format {
    /// Proper names, the same in every language.
    var name: String {
        switch self {
        case .qr: "QR"
        case .aztec: "Aztec"
        case .pdf417: "PDF417"
        case .dataMatrix: "Data Matrix"
        case .code128: "Code 128"
        case .ean13: "EAN-13"
        case .ean8: "EAN-8"
        case .code39: "Code 39"
        case .itf: "ITF"
        }
    }
}
