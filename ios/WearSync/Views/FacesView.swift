import SwiftUI
import WearSyncCore

/// Changes the watch face from the iPhone, among WearSync's own.
struct FacesView: View {
    @Environment(AppModel.self) private var model

    private var isReady: Bool { model.link.state == .ready }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 20) {
                if let message { Label(message, systemImage: "info.circle.fill").font(.subheadline).foregroundStyle(.secondary) }
                LazyVGrid(columns: [GridItem(.adaptive(minimum: 140), spacing: 16)], spacing: 20) {
                    ForEach(FaceDesign.allCases) { design in
                        Button { model.changeFace(design) } label: { FaceTile(design: design, isChosen: model.face?.design == design, isChanging: model.changingFace == design) }
                            .buttonStyle(.plain)
                            .disabled(!isReady || model.changingFace != nil || model.face == nil || model.face?.state == .unsupported)
                    }
                }
                Text("Hold the face on the watch to change its colors and what it shows. Wear OS lets no app change to the faces of other apps: choose those on the watch too.")
                    .font(.footnote).foregroundStyle(.secondary)
            }
            .padding()
        }
        .navigationTitle("Watch faces")
        .onAppear(perform: model.requestFace)
        .onChange(of: isReady) { if isReady { model.requestFace() } }
    }

    private var message: LocalizedStringKey? {
        guard isReady else { return "Connect the watch to change its face." }
        return switch model.face?.state {
        case nil: "The watch has not answered. It needs WearSync 0.28 or later."
        case .unsupported: "These faces need Wear OS 6 on the watch."
        case .refused: "The watch did not accept this face."
        case .installed: "Installed. On the watch, hold the present face, then choose WearSync."
        case .absent, .active: nil
        }
    }
}

private struct FaceTile: View {
    let design: FaceDesign
    let isChosen: Bool
    let isChanging: Bool

    var body: some View {
        VStack(spacing: 10) {
            Image("face-\(design.rawValue)").resizable().scaledToFit().clipShape(.circle)
                .overlay { Circle().strokeBorder(isChosen ? Color.accentColor : Color.secondary.opacity(0.3), lineWidth: isChosen ? 4 : 1) }
                .overlay { if isChanging { ProgressView().controlSize(.large).padding().background(.ultraThinMaterial, in: .circle) } }
                .accessibilityHidden(true)
            HStack(spacing: 4) {
                if isChosen { Image(systemName: "checkmark.circle.fill").foregroundStyle(.tint).accessibilityHidden(true) }
                Text(verbatim: design.title).font(.subheadline.weight(isChosen ? .semibold : .regular))
            }
        }
        .accessibilityElement(children: .combine)
        .accessibilityAddTraits(isChosen ? .isSelected : [])
    }
}

extension FaceDesign {
    var title: String { title(isFrench: Bundle.main.preferredLocalizations.first == "fr") }
}
