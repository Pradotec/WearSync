import SwiftUI
import UniformTypeIdentifiers
import WearSyncCore

/// GPX files to follow on the watch during a workout.
struct RoutesView: View {
    @Environment(AppModel.self) private var model
    @State private var isChoosing = false

    var body: some View {
        @Bindable var model = model
        List {
            Section {
                ForEach(model.routes) { route in
                    LabeledContent(route.name) { Text(Measurement(value: route.metres, unit: UnitLength.meters), format: .measurement(width: .abbreviated, usage: .road)) }
                }
                .onDelete { model.routes.remove(atOffsets: $0) }
                .onMove { model.routes.move(fromOffsets: $0, toOffset: $1) }
                if model.routes.count < Routes.maxCount {
                    Button("Add a GPX file", systemImage: "plus") { isChoosing = true }
                }
            } footer: {
                Text("On the watch, choose the route before an outdoor workout. It shows the way ahead and vibrates when you leave it, without the iPhone. A file received in another app can be shared to WearSync.")
            }
        }
        .navigationTitle("Routes")
        .toolbar { EditButton() }
        .fileImporter(isPresented: $isChoosing, allowedContentTypes: [UTType(filenameExtension: "gpx"), .xml].compactMap { $0 }) { result in
            if case .success(let file) = result { model.addRoute(from: file) }
        }
    }
}
