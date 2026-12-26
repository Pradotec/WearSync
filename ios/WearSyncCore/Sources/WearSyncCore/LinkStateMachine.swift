import Foundation

/// The iPhone's side of the connection, without CoreBluetooth: what to do for each event.
///
/// Reconnection relies on CoreBluetooth's pending connections: `connect` never times out, costs no
/// battery and works while the app is suspended, so there is no polling. After attempts that failed, iOS itself
/// waits before the next one: a watch without the app, or a refused request, must not cause an endless loop.
public struct LinkStateMachine: Sendable {
    public enum State: Equatable, Sendable {
        case bluetoothUnavailable
        /// No watch is known.
        case unpaired
        case searching
        /// Waiting for the watch to come into range, for as long as it takes.
        case connecting
        case discovering
        /// The secure channel is being negotiated, or waits for the user's approval.
        case securing
        case ready
        /// The user chose to disconnect.
        case paused
    }

    public enum Event: Equatable, Sendable {
        case bluetoothReady, bluetoothLost
        case search, stopSearch, choseWatch
        case connected, disconnected, connectionFailed
        case characteristicsReady, setupFailed
        case channelEstablished, channelFailed
        case pause, resume, forget
    }

    public enum Effect: Equatable, Sendable {
        case startScan, stopScan
        case connect(delaySeconds: Int), cancelConnection
        case discover, startHandshake, resetChannel
        /// Fires `setupFailed` unless `ready` is reached first.
        case startSetupTimer, stopSetupTimer
        case eraseWatch
    }

    public private(set) var state: State = .bluetoothUnavailable
    public private(set) var hasWatch: Bool
    private var isPaused = false
    /// Attempts that ended before `ready`, since the last one that did not.
    private var failures = 0
    private static let delays = [0, 2, 10, 60, 300, 900]

    public init(hasWatch: Bool) { self.hasWatch = hasWatch }

    public mutating func handle(_ event: Event) -> [Effect] {
        switch event {
        case .bluetoothReady:
            guard state == .bluetoothUnavailable else { return [] }
            return idle()
        case .bluetoothLost:
            state = .bluetoothUnavailable
            return [.stopSetupTimer, .resetChannel]

        case .search:
            guard state != .bluetoothUnavailable, state != .searching else { return [] }
            let wasLinked = isLinked || state == .connecting
            state = .searching
            return (wasLinked ? [.stopSetupTimer, .resetChannel, .cancelConnection] : []) + [.startScan]
        case .stopSearch:
            guard state == .searching else { return [] }
            return [.stopScan] + idle()
        case .choseWatch:
            guard state == .searching else { return [] }
            hasWatch = true
            isPaused = false
            failures = 0
            state = .connecting
            return [.stopScan, .connect(delaySeconds: 0)]

        case .connected:
            guard state == .connecting else { return [] }
            state = .discovering
            return [.startSetupTimer, .discover]
        case .disconnected, .connectionFailed:
            guard isLinked || state == .connecting else { return [] }
            failures = state == .ready ? 0 : failures + 1
            return [.stopSetupTimer, .resetChannel] + idle()

        case .characteristicsReady:
            // Also from `ready`: the watch app restarted and republished its service.
            guard isLinked else { return [] }
            state = .securing
            return [.resetChannel, .startSetupTimer, .startHandshake]
        case .setupFailed:
            // Dropping the link brings `disconnected`, which connects again.
            guard isLinked, state != .ready else { return [] }
            return [.stopSetupTimer, .cancelConnection]
        case .channelEstablished:
            guard state == .securing else { return [] }
            failures = 0
            state = .ready
            return [.stopSetupTimer]
        case .channelFailed:
            // Retrying by itself would only repeat a refusal: wait for the user.
            guard isLinked else { return [] }
            isPaused = true
            state = .paused
            return [.stopSetupTimer, .resetChannel, .cancelConnection]

        case .pause:
            guard hasWatch, state != .bluetoothUnavailable, state != .searching else { return [] }
            isPaused = true
            state = .paused
            return [.stopSetupTimer, .resetChannel, .cancelConnection]
        case .resume:
            guard state == .paused else { return [] }
            isPaused = false
            failures = 0
            return idle()
        case .forget:
            let effects: [Effect] = state == .bluetoothUnavailable
                ? [.eraseWatch] : [.stopSetupTimer, .stopScan, .resetChannel, .cancelConnection, .eraseWatch]
            hasWatch = false
            isPaused = false
            if state != .bluetoothUnavailable { state = .unpaired }
            return effects
        }
    }

    private var isLinked: Bool { [.discovering, .securing, .ready].contains(state) }

    private mutating func idle() -> [Effect] {
        guard hasWatch else {
            state = .unpaired
            return []
        }
        guard !isPaused else {
            state = .paused
            return []
        }
        state = .connecting
        return [.connect(delaySeconds: Self.delays[min(failures, Self.delays.count - 1)])]
    }
}
