import SwiftUI

/// The first time only: what the app does, and what it needs.
struct WelcomeView: View {
    let finish: () -> Void
    @State private var page = 0

    private struct Page {
        let symbol: String
        let title: LocalizedStringKey
        let text: LocalizedStringKey
    }

    private let pages = [
        Page(symbol: "applewatch.radiowaves.left.and.right", title: "Your Wear OS watch, with your iPhone", text: "WearSync links the two directly over Bluetooth. No account, no server."),
        Page(symbol: "bell.badge.fill", title: "Every notification", text: "iOS sends them to the watch by itself: messages, mail, and calls from any app that notifies. WearSync never sees them."),
        Page(symbol: "heart.fill", title: "Your health, in Apple Health", text: "Steps, heart, sleep and workouts of the watch are written there, and nowhere else."),
        Page(symbol: "checkmark.seal.fill", title: "Ready before the watch", text: "You can connect Apple Health, your calendar, mail and home now. Pairing takes a minute once you have the watch."),
    ]

    var body: some View {
        VStack(spacing: 20) {
            TabView(selection: $page) {
                ForEach(pages.indices, id: \.self) { index in
                    ScrollView {
                        VStack(spacing: 22) {
                            Image(systemName: pages[index].symbol).font(.system(size: 76)).foregroundStyle(.tint).padding(.top, 72).accessibilityHidden(true)
                            Text(pages[index].title).font(.title.bold())
                            Text(pages[index].text).font(.body).foregroundStyle(.secondary)
                        }
                        .multilineTextAlignment(.center)
                        .padding(.horizontal, 30)
                        .padding(.bottom, 60)
                    }
                    .tag(index)
                }
            }
            .tabViewStyle(.page(indexDisplayMode: .always))
            Button { if page < pages.count - 1 { withAnimation { page += 1 } } else { finish() } } label: {
                Text(page < pages.count - 1 ? "Continue" : "Start").frame(maxWidth: .infinity)
            }
            .buttonStyle(.borderedProminent)
            .tint(.action)
            .controlSize(.large)
            .padding(.horizontal, 24)
            Button("Skip", action: finish).opacity(page < pages.count - 1 ? 1 : 0).disabled(page == pages.count - 1)
        }
        .padding(.bottom, 16)
    }
}
