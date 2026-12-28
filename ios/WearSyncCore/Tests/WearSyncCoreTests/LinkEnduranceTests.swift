import Foundation
import Testing
@testable import WearSyncCore

/// Years of bad luck: whatever happens, in whatever order, the iPhone never stays stuck and comes back.
struct LinkEnduranceTests {
    private struct Seeded: RandomNumberGenerator {
        var state: UInt64
        mutating func next() -> UInt64 {
            state &+= 0x9E37_79B9_7F4A_7C15
            var z = state
            z = (z ^ (z >> 30)) &* 0xBF58_476D_1CE4_E5B9
            z = (z ^ (z >> 27)) &* 0x94D0_49BB_1331_11EB
            return z ^ (z >> 31)
        }
    }

    private struct World {
        var machine = LinkStateMachine(hasWatch: false)
        var scanning = false, connection = false, timer = false

        mutating func handle(_ event: LinkStateMachine.Event) {
            // What only comes while there is a connection, asked for or made.
            if [.connected, .connectionFailed, .disconnected].contains(event), !connection { return }
            if event != .connected, event == .disconnected || event == .connectionFailed || event == .bluetoothLost { connection = false }
            if event == .bluetoothLost { scanning = false }
            for effect in machine.handle(event) {
                switch effect {
                case .startScan: scanning = true
                case .stopScan: scanning = false
                case .connect(let delay):
                    connection = true
                    #expect(delay <= 900)
                case .startSetupTimer: timer = true
                case .stopSetupTimer: timer = false
                default: break // a cancelled connection still tells that it ended
                }
            }
        }
    }

    private static let events: [LinkStateMachine.Event] = [
        .bluetoothReady, .bluetoothReady, .bluetoothLost, .search, .stopSearch, .choseWatch, .choseWatch, .connected, .connected, .disconnected, .connectionFailed,
        .characteristicsReady, .characteristicsReady, .setupFailed, .channelEstablished, .channelEstablished, .channelFailed, .pause, .resume, .resume, .forget,
    ]

    private func helpful(_ state: LinkStateMachine.State) -> LinkStateMachine.Event? {
        switch state {
        case .bluetoothUnavailable: .bluetoothReady
        case .unpaired: .search
        case .searching: .choseWatch
        case .connecting: .connected
        case .discovering: .characteristicsReady
        case .securing: .channelEstablished
        case .paused: .resume
        case .ready: nil
        }
    }

    @Test func randomEventsNeverLeaveItStuck() {
        var random = Seeded(state: 42), world = World(), failed = 0
        for step in 0..<300_000 {
            world.handle(Self.events.randomElement(using: &random)!)
            let state = world.machine.state
            if world.scanning != (state == .searching) { failed += 1 }
            if state == .connecting, !world.connection { failed += 1 }
            if state == .ready || state == .connecting || state == .paused || state == .unpaired, world.timer { failed += 1 }
            guard step % 50 == 0 else { continue }
            var steps = 0
            while let next = helpful(world.machine.state), steps < 10 {
                world.handle(next)
                steps += 1
            }
            if world.machine.state != .ready { failed += 1 }
        }
        #expect(failed == 0)
    }
}
