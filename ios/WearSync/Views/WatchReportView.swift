import SwiftUI
import WearSyncCore

/// Whether the watch suits its owner, as the watch itself has seen.
struct WatchReportView: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        List {
            if let report = model.report {
                Section {
                    ForEach(report.lines, id: \.title) { line in
                        HStack(alignment: .top, spacing: 12) {
                            Image(systemName: symbol(line.grade)).foregroundStyle(color(line.grade)).accessibilityHidden(true)
                            VStack(alignment: .leading, spacing: 2) {
                                Text(line.title).font(.headline)
                                Text(line.text).font(.subheadline).foregroundStyle(.secondary)
                            }
                        }
                        .accessibilityElement(children: .combine)
                    }
                } footer: {
                    Text("Only what was really seen is marked as good. Question marks go away as you use the watch: a message, a call, a night.")
                }
            } else {
                Text("Connect the watch, with a recent version of WearSync on it.").foregroundStyle(.secondary)
            }
        }
        .navigationTitle("Check of the watch")
        .toolbar { if let text { ShareLink(item: text) } }
        .refreshable { model.requestReport() }
        .onAppear { model.requestReport() }
    }

    /// Without any name, address or number.
    private var text: String? {
        guard let report = model.report else { return nil }
        let info = model.link.watch?.info
        let marks: [WatchReport.Grade: String] = [.good: "✅", .partial: "🟠", .missing: "❌", .unknown: "❔"]
        return (["WearSync \(info?.appVersion ?? "?"), \(info?.model ?? "?"), \(info?.osVersion ?? "?")"]
            + report.lines.map { "\(marks[$0.grade] ?? "") \($0.title) : \($0.text)" }).joined(separator: "\n")
    }

    private func symbol(_ grade: WatchReport.Grade) -> String {
        switch grade {
        case .good: "checkmark.circle.fill"
        case .partial: "exclamationmark.circle.fill"
        case .missing: "xmark.circle.fill"
        case .unknown: "questionmark.circle"
        }
    }

    private func color(_ grade: WatchReport.Grade) -> Color {
        switch grade {
        case .good: .green
        case .partial: .orange
        case .missing: .red
        case .unknown: .secondary
        }
    }
}
