import Foundation
import Testing
@testable import WearSyncCore

private func bytes(_ count: Int) -> Data { Data((0..<count).map { UInt8(truncatingIfNeeded: $0 * 31) }) }

@Suite struct TransportTests {
    @Test(arguments: [20, 21, 182, 244, 509, 512])
    func everySizeSurvivesFragmentation(mtu: Int) throws {
        var fragmenter = Fragmenter()
        var reassembler = Reassembler()
        for size in [1, 11, 12, 13, 28, 29, 181, 512, 5_000, Packet.maxSize] {
            let fragments = fragmenter.split(bytes(size), maxFragment: mtu)
            #expect(fragments.allSatisfy { $0.count <= mtu })
            for fragment in fragments.dropLast() { #expect(try reassembler.feed(fragment) == nil) }
            #expect(try reassembler.feed(fragments.last!) == bytes(size))
        }
    }

    @Test func aLostFragmentDropsThePacketOnly() throws {
        var fragmenter = Fragmenter()
        var reassembler = Reassembler()
        let broken = fragmenter.split(bytes(100), maxFragment: 20)
        _ = try reassembler.feed(broken[0])
        #expect(throws: WireError.self) { try reassembler.feed(broken[2]) }
        #expect(throws: WireError.self) { try reassembler.feed(broken[3]) }
        let good = fragmenter.split(bytes(50), maxFragment: 20)
        #expect(try good.compactMap { try reassembler.feed($0) } == [bytes(50)])
    }

    @Test func corruptionAndOversizeAreRejected() {
        let encoded = Packet(kind: Packet.Kind.sealed, body: bytes(40)).encoded()
        for bit in 0..<encoded.count * 8 {
            var damaged = encoded
            damaged[bit / 8] ^= 1 << UInt8(bit % 8)
            #expect(throws: WireError.self) { try Packet(decoding: damaged) }
        }
        var reassembler = Reassembler()
        #expect(throws: WireError.self) { try reassembler.feed(Data([0x11, 0, 0, 0, 0xFF, 0xFF, 0xFF, 0xFF])) }
    }

    @Test func versionNegotiation() {
        #expect(ProtocolVersion.negotiate(peerMin: 1, peerMax: 9) == 1)
        #expect(ProtocolVersion.negotiate(peerMin: 2, peerMax: 9) == nil)
    }
}

@Suite struct MessageTests {
    @Test func messagesRoundTrip() throws {
        for timestamp in [nil, UInt64(1_790_000_000_123)] {
            let message = Message(type: .ping, id: .max, payload: Data([1, 2]), timestampMs: timestamp)
            #expect(try Message(decoding: message.encoded()) == message)
            #expect(throws: WireError.self) { try Message(decoding: message.encoded().dropLast()) }
        }
    }

    @Test func payloadsRoundTrip() throws {
        let info = DeviceInfo(model: "OnePlus Watch 4", osVersion: "Wear OS 6", appVersion: "0.1.0")
        #expect(try DeviceInfo(decoding: info.encoded()) == info)
        for battery in [BatteryStatus(percent: 83, state: .charging), BatteryStatus(percent: nil, state: .unknown)] {
            #expect(try BatteryStatus(decoding: battery.encoded()) == battery)
        }
        var settings = NotificationSettings()
        settings.vibration = .strong
        settings.hideContent = true
        settings.blockedApps = ["com.a", "com.é"]
        #expect(try NotificationSettings(decoding: settings.encoded()) == settings)
        let apps = [KnownApp(id: "net.whatsapp.WhatsApp", name: "WhatsApp")]
        #expect(try KnownApp.decodeAll(KnownApp.encodeAll(apps)) == apps)
        let status = LinkStatus(notifications: .active, received: 42, mtu: 517)
        #expect(try LinkStatus(decoding: status.encoded()) == status)
    }

    @Test func newerPeersMayAppendFields() throws {
        #expect(try BatteryStatus(decoding: Data([50, 99, 1, 2])) == BatteryStatus(percent: 50, state: .unknown))
        #expect(throws: WireError.self) { try BatteryStatus(decoding: Data([101, 0])) }
    }
}

/// Both ends wired together, delivering packets in order as GATT does.
private final class ChannelPair {
    let phone: SecureChannel
    let watch: SecureChannel
    var phoneEvents: [ChannelEvent] = []
    var watchEvents: [ChannelEvent] = []
    var toWatch: [Data] = []

    init(phoneTrusts: Bool, watchTrusts: Bool) {
        phone = SecureChannel(role: .initiator, identity: P256KeyPair(), isTrusted: { _ in phoneTrusts })
        watch = SecureChannel(role: .responder, identity: P256KeyPair(), isTrusted: { _ in watchTrusts })
    }

    func run(phone fromPhone: [ChannelEvent] = [], watch fromWatch: [ChannelEvent] = []) {
        var wire: [(fromPhone: Bool, packet: Data)] = []
        func record(_ events: [ChannelEvent], fromPhone: Bool) {
            if fromPhone { phoneEvents += events } else { watchEvents += events }
            for case .transmit(let packet) in events {
                if fromPhone { toWatch.append(packet) }
                wire.append((fromPhone, packet))
            }
        }
        record(fromPhone, fromPhone: true)
        record(fromWatch, fromPhone: false)
        while !wire.isEmpty {
            let next = wire.removeFirst()
            record(next.fromPhone ? watch.receive(next.packet) : phone.receive(next.packet), fromPhone: !next.fromPhone)
        }
    }

    static func code(_ events: [ChannelEvent]) -> String? {
        events.lazy.compactMap { if case .approvalNeeded(let code) = $0 { code } else { nil } }.first
    }

    static func messages(_ events: [ChannelEvent]) -> [MessageType] {
        events.compactMap { if case .received(let message) = $0 { message.type } else { nil } }
    }
}

@Suite struct SecureChannelTests {
    @Test func firstPairingNeedsBothApprovals() {
        let pair = ChannelPair(phoneTrusts: false, watchTrusts: false)
        pair.watch.pairingOpen = true
        pair.run(phone: pair.phone.start())
        let code = ChannelPair.code(pair.phoneEvents)
        #expect(code?.count == 6 && code == ChannelPair.code(pair.watchEvents))
        pair.run(phone: pair.phone.decide(approved: true))
        #expect(!pair.phone.isEstablished && !pair.watch.isEstablished)
        pair.run(watch: pair.watch.decide(approved: true))
        #expect(pair.phone.isEstablished && pair.watch.isEstablished)
    }

    @Test func trustedPeersReconnectAlone() {
        let pair = ChannelPair(phoneTrusts: true, watchTrusts: true)
        _ = pair.phone.send(.battery, Data([80, 1]))
        pair.run(phone: pair.phone.start())
        #expect(ChannelPair.code(pair.phoneEvents) == nil)
        #expect(ChannelPair.messages(pair.watchEvents) == [.battery])
    }

    @Test func refusalsReachThePhone() {
        let closed = ChannelPair(phoneTrusts: true, watchTrusts: false)
        closed.run(phone: closed.phone.start())
        #expect(closed.phoneEvents.last == .failed(.pairingClosed))
        let declined = ChannelPair(phoneTrusts: false, watchTrusts: false)
        declined.watch.pairingOpen = true
        declined.run(phone: declined.phone.start())
        declined.run(watch: declined.watch.decide(approved: false))
        #expect(declined.phoneEvents.last == .failed(.declined))
    }

    @Test func replaysAreIgnoredAndRotationKeepsWorking() {
        let pair = ChannelPair(phoneTrusts: true, watchTrusts: true)
        pair.run(phone: pair.phone.start())
        pair.run(phone: pair.phone.send(.findStart))
        #expect(pair.watch.receive(pair.toWatch.last!).isEmpty)
        #expect(pair.watch.isEstablished)
        pair.run(phone: pair.phone.start())
        pair.run(phone: pair.phone.send(.ping))
        #expect(ChannelPair.messages(pair.watchEvents) == [.findStart, .ping])
    }

    @Test func garbageNeverCrashes() {
        let phone = SecureChannel(role: .initiator, identity: P256KeyPair(), isTrusted: { _ in true })
        for index in 0..<1_000 {
            _ = phone.start()
            _ = phone.receive(bytes(index % 200))
            _ = phone.receive(Packet(kind: index % 18, body: bytes(index % 200)).encoded())
        }
    }
}

/// The bytes produced here must equal the Kotlin implementation's.
@Suite struct VectorTests {
    @Test func aFirstPairingProducesTheDocumentedBytes() throws {
        let file = URL(filePath: #filePath).appending(path: "../../../../../protocol/vectors/handshake-v1.txt").standardizedFileURL
        var given: [String: String] = [:]
        for line in try String(contentsOf: file, encoding: .utf8).split(separator: "\n") {
            let parts = line.split(separator: "=", maxSplits: 1)
            if parts.count == 2 { given[String(parts[0])] = String(parts[1]) }
        }
        func data(_ name: String) throws -> Data {
            let hex = Array(try #require(given[name]).utf8)
            return Data(try stride(from: 0, to: hex.count, by: 2).map {
                try #require(UInt8(String(decoding: hex[$0..<$0 + 2], as: UTF8.self), radix: 16))
            })
        }
        func key(_ name: String) throws -> P256KeyPair { try P256KeyPair(importing: data(name).prefix(32)) }
        func packet(_ events: [ChannelEvent]) -> Data? {
            events.lazy.compactMap { if case .transmit(let packet) = $0 { packet } else { nil } }.first
        }

        let phoneSecrets = HandshakeSecrets(ephemeral: try key("phoneEphemeral"), nonce: try data("phoneNonce"))
        let watchSecrets = HandshakeSecrets(ephemeral: try key("watchEphemeral"), nonce: try data("watchNonce"))
        let phone = SecureChannel(role: .initiator, identity: try key("phoneIdentity"), isTrusted: { _ in false }, secrets: { phoneSecrets })
        let watch = SecureChannel(role: .responder, identity: try key("watchIdentity"), isTrusted: { _ in false }, secrets: { watchSecrets })
        watch.pairingOpen = true

        #expect(packet(phone.start()) == (try data("clientHello")))
        #expect(packet(watch.receive(try data("clientHello"))) == (try data("serverHello")))
        #expect(packet(phone.receive(try data("serverHello"))) == (try data("clientReveal")))
        let finished = watch.receive(try data("clientReveal"))
        #expect(packet(finished) == (try data("serverFinished")))
        #expect(ChannelPair.code(finished) == given["code"])
        #expect(ChannelPair.code(phone.receive(try data("serverFinished"))) == given["code"])
        #expect(packet(watch.decide(approved: true)) == (try data("watchDecision")))
        #expect(packet(phone.decide(approved: true)) == (try data("phoneDecision")))
        _ = phone.receive(try data("watchDecision"))
        _ = watch.receive(try data("phoneDecision"))
        #expect(packet(phone.send(.findStart, timestampMs: 1_790_000_000_123)) == (try data("phoneMessage")))
        #expect(packet(watch.send(.battery, BatteryStatus(percent: 83, state: .charging).encoded())) == (try data("watchMessage")))
    }
}

@Suite struct LinkStateMachineTests {
    private func machine(_ events: LinkStateMachine.Event..., hasWatch: Bool = true) -> LinkStateMachine {
        var machine = LinkStateMachine(hasWatch: hasWatch)
        for event in events { _ = machine.handle(event) }
        return machine
    }

    @Test func firstPairing() {
        var link = machine(.bluetoothReady, hasWatch: false)
        #expect(link.state == .unpaired)
        #expect(link.handle(.search) == [.startScan])
        #expect(link.handle(.choseWatch) == [.stopScan, .connect(delaySeconds: 0)])
        #expect(link.handle(.connected) == [.startSetupTimer, .discover])
        #expect(link.handle(.characteristicsReady).contains(.startHandshake))
        #expect(link.handle(.channelEstablished) == [.stopSetupTimer])
        #expect(link.state == .ready)
    }

    @Test func aKnownWatchReconnectsAfterRangeLossAndBluetoothToggle() {
        var link = machine(.bluetoothReady, .connected, .characteristicsReady, .channelEstablished)
        #expect(link.handle(.disconnected) == [.stopSetupTimer, .resetChannel, .connect(delaySeconds: 0)])
        #expect(link.state == .connecting)
        _ = link.handle(.bluetoothLost)
        #expect(link.state == .bluetoothUnavailable)
        #expect(link.handle(.bluetoothReady) == [.connect(delaySeconds: 0)])
    }

    @Test func pausingSticksUntilResumed() {
        var link = machine(.bluetoothReady, .connected, .pause)
        #expect(link.handle(.disconnected).isEmpty)
        _ = link.handle(.bluetoothLost)
        #expect(link.handle(.bluetoothReady).isEmpty)
        #expect(link.state == .paused)
        #expect(link.handle(.resume) == [.connect(delaySeconds: 0)])
    }

    @Test func failedAttemptsAreSpacedOutUntilOneWorks() {
        var link = machine(.bluetoothReady)
        let delays = (0..<7).map { _ -> LinkStateMachine.Effect? in
            _ = link.handle(.connected)
            #expect(link.handle(.setupFailed) == [.stopSetupTimer, .cancelConnection])
            return link.handle(.disconnected).last
        }
        #expect(delays == [2, 10, 60, 300, 900, 900, 900].map { .connect(delaySeconds: $0) })
        for event in [LinkStateMachine.Event.connected, .characteristicsReady, .channelEstablished] { _ = link.handle(event) }
        #expect(link.handle(.disconnected).last == .connect(delaySeconds: 0))
    }

    @Test func fragmentsNeverExceedWhatBluetoothAllows() throws {
        var fragmenter = Fragmenter(), reassembler = Reassembler()
        let packet = Data((0..<3_000).map { UInt8(truncatingIfNeeded: $0) })
        let fragments = fragmenter.split(packet, maxFragment: 524) // what iOS offers for an MTU of 527
        #expect(fragments.map(\.count).max() == 512)
        #expect(try fragments.compactMap { try reassembler.feed($0) } == [packet])
    }

    @Test func aRefusedPairingDoesNotLoop() {
        var link = machine(.bluetoothReady, .connected, .characteristicsReady)
        #expect(link.handle(.channelFailed).contains(.cancelConnection))
        #expect(link.handle(.disconnected).isEmpty)
        #expect(link.state == .paused)
    }

    @Test func stalledSetupDropsTheLinkAndRetries() {
        var link = machine(.bluetoothReady, .connected)
        #expect(link.handle(.setupFailed) == [.stopSetupTimer, .cancelConnection])
        #expect(link.handle(.disconnected).last == .connect(delaySeconds: 2))
        var ready = machine(.bluetoothReady, .connected, .characteristicsReady, .channelEstablished)
        #expect(ready.handle(.setupFailed).isEmpty)
    }

    @Test func forgettingErasesAndStops() {
        var link = machine(.bluetoothReady, .connected)
        #expect(link.handle(.forget).last == .eraseWatch)
        #expect(link.handle(.disconnected).isEmpty)
        #expect(link.state == .unpaired)
    }

    @Test func aRestartedWatchAppIsNegotiatedAgain() {
        var link = machine(.bluetoothReady, .connected, .characteristicsReady, .channelEstablished)
        #expect(link.handle(.characteristicsReady).contains(.startHandshake))
        #expect(link.state == .securing)
    }
}
