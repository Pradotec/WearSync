import SwiftUI
import WearSyncCore

extension Color {
    /// The accent, dark enough for white text on it.
    static let action = Color(red: 0.04, green: 0.42, blue: 0.83)
}

/// A dark card, the building block of the dashboard.
struct Card<Content: View>: View {
    @ViewBuilder var content: Content

    var body: some View {
        VStack(alignment: .leading, spacing: 12) { content }
            .padding(18)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(Color(.secondarySystemBackground), in: .rect(cornerRadius: 22, style: .continuous))
    }
}

/// Symbol, title and explanation of the connection, shared by the dashboard and the device screen.
struct LinkDescription {
    let title: LocalizedStringKey
    let detail: LocalizedStringKey
    let symbol: String
    let color: Color

    @MainActor init(_ link: WatchLink) {
        switch link.state {
        case .ready:
            (title, detail, symbol, color) = ("Connected", "Your watch is linked and encrypted.", "checkmark.circle.fill", .accentColor)
        case .connecting:
            (title, detail, symbol, color) = ("Waiting for your watch", "It connects by itself when it is nearby.", "dot.radiowaves.left.and.right", .orange)
        case .discovering, .securing:
            (title, detail, symbol, color) = ("Connecting", "Setting up a secure channel.", "lock.rotation", .orange)
        case .searching:
            (title, detail, symbol, color) = ("Searching", "Looking for watches in pairing mode.", "magnifyingglass", .orange)
        case .paused:
            (title, detail, symbol, color) = ("Disconnected", "Automatic reconnection is off until you reconnect.", "pause.circle.fill", .secondary)
        case .unpaired:
            (title, detail, symbol, color) = ("No watch yet", "Pair your Wear OS watch to get started.", "applewatch.slash", .secondary)
        case .bluetoothUnavailable:
            symbol = "antenna.radiowaves.left.and.right.slash"
            color = .red
            switch link.bluetooth {
            case .poweredOff: (title, detail) = ("Bluetooth is off", "Turn it on in Control Center or Settings.")
            case .unauthorized: (title, detail) = ("Bluetooth not allowed", "Allow WearSync to use Bluetooth in Settings.")
            case .unsupported: (title, detail) = ("Bluetooth unavailable", "This device does not support Bluetooth LE.")
            default: (title, detail) = ("Starting", "Waiting for Bluetooth.")
            }
        }
    }
}

struct ErrorBanner: View {
    let message: String

    var body: some View {
        Label(message, systemImage: "exclamationmark.triangle.fill")
            .font(.subheadline)
            .foregroundStyle(.orange)
            .frame(maxWidth: .infinity, alignment: .leading)
    }
}
