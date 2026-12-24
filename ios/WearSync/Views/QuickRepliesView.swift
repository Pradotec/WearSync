import SwiftUI
import WearSyncCore

struct QuickRepliesView: View {
    @Environment(AppModel.self) private var model
    @State private var new = ""

    var body: some View {
        @Bindable var model = model
        List {
            Section {
                ForEach(model.quickReplies, id: \.self) { Text($0) }
                    .onDelete { model.quickReplies.remove(atOffsets: $0) }
                    .onMove { model.quickReplies.move(fromOffsets: $0, toOffset: $1) }
                if model.quickReplies.count < QuickReplies.maxCount {
                    HStack {
                        TextField("New answer", text: $new).onSubmit(add)
                        Button("Add", systemImage: "plus.circle.fill", action: add)
                            .labelStyle(.iconOnly)
                            .disabled(new.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
                    }
                }
            } footer: {
                Text("Offered on the watch when you answer in Messages. Without any here, the watch offers its own. They stay on your iPhone and your watch.")
            }
        }
        .navigationTitle("Short answers")
        .toolbar { EditButton() }
    }

    private func add() {
        model.quickReplies = QuickReplies.cleaned(model.quickReplies + [new])
        new = ""
    }
}
