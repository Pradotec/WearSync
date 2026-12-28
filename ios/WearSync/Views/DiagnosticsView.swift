import SwiftUI
import WearSyncCore

struct DiagnosticsView: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        let link = model.link
        List {
            Section("Connection") {
                LabeledContent("State", value: "\(link.state)")
                LabeledContent("Secure channel", value: link.isEstablished ? String(localized: "open") : String(localized: "closed"))
                LabeledContent("iOS shares notifications", value: link.notificationsAuthorized.map { $0 ? String(localized: "yes") : String(localized: "no") } ?? String(localized: "unknown"))
                LabeledContent("Protocol", value: "iPhone \(ProtocolVersion.min)–\(ProtocolVersion.max), watch \(link.peerProtocol ?? "?")")
                LabeledContent("Last packet", value: link.lastPacket?.formatted(date: .omitted, time: .standard) ?? String(localized: "none"))
                if let error = link.lastError { LabeledContent("Last error", value: error) }
            }
            Section("Reported by the watch") {
                LabeledContent("Notifications", value: model.linkStatus.map { "\($0.notifications)" } ?? "unknown")
                LabeledContent("Received", value: model.linkStatus.map { "\($0.received)" } ?? "—")
                LabeledContent("MTU", value: model.linkStatus.map { "\($0.mtu)" } ?? "—")
            }
            Section("Test") {
                Button("Measure round trip") { model.ping() }.disabled(link.state != .ready)
                if let roundTrip = model.roundTrip {
                    LabeledContent("Round trip", value: roundTrip.formatted(.units(allowed: [.milliseconds])))
                }
            }
            Section("WearSync GATT characteristics") {
                if link.characteristics.isEmpty { Text("None discovered").foregroundStyle(.secondary) }
                ForEach(link.characteristics) { characteristic in
                    VStack(alignment: .leading) {
                        Text(characteristic.id).font(.caption.monospaced())
                        Text(characteristic.properties).font(.caption).foregroundStyle(.secondary)
                    }
                }
            }
            Section("Events") {
                ForEach(model.log.entries.reversed()) { entry in
                    VStack(alignment: .leading) {
                        Text(entry.date, format: .dateTime.hour().minute().second()).font(.caption2).foregroundStyle(.secondary)
                        Text(entry.text).font(.caption.monospaced())
                    }
                }
            }
        }
        .navigationTitle("Diagnostics")
        .toolbar { ShareLink(item: report) }
    }

    /// Contains no identifier, name or content, so it can be attached to a public issue.
    private var report: String {
        (["WearSync \(AppModel.version)", "state \(model.link.state)"]
            + model.log.entries.map { "\($0.date.formatted(.iso8601)) \($0.text)" }).joined(separator: "\n")
    }
}
