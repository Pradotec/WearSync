@preconcurrency import CoreBluetooth
import Foundation
import Observation
import WearSyncCore

/// WearSync's GATT service, hosted by the watch. Registered in protocol/uuid-registry.md.
enum WearSyncUUID {
    static let service = CBUUID(string: "57530001-6B1F-4E0B-9C5A-2D7E8F3A1C40")
    static let info = CBUUID(string: "57530002-6B1F-4E0B-9C5A-2D7E8F3A1C40")
    static let rx = CBUUID(string: "57530003-6B1F-4E0B-9C5A-2D7E8F3A1C40")
    static let tx = CBUUID(string: "57530004-6B1F-4E0B-9C5A-2D7E8F3A1C40")
}

/// Runs `LinkStateMachine` and `SecureChannel` against CoreBluetooth.
///
/// The iPhone app only connects and bonds: iOS then serves notifications to the watch by itself (ANCS),
/// even when this app is not running.
@MainActor @Observable
final class WatchLink: NSObject {
    struct Candidate: Identifiable, Equatable {
        let id: UUID
        var name: String
        /// Nil for a watch iOS is already connected to.
        var rssi: Int?
    }

    struct GattCharacteristic: Identifiable, Equatable {
        let id: String
        let properties: String
    }

    private(set) var state: LinkStateMachine.State = .bluetoothUnavailable
    private(set) var bluetooth: CBManagerState = .unknown
    private(set) var candidates: [Candidate] = []
    private(set) var watch: SavedWatch?
    private(set) var pairingCode: String?
    private(set) var isEstablished = false
    /// Whether iOS lets the watch read notifications ("Share System Notifications").
    private(set) var notificationsAuthorized: Bool?
    private(set) var lastError: String?
    private(set) var lastPacket: Date?
    private(set) var characteristics: [GattCharacteristic] = []
    private(set) var peerProtocol: String?
    let log: DiagnosticsLog

    @ObservationIgnored var onEstablished: () -> Void = {}
    @ObservationIgnored var onLost: () -> Void = {}
    @ObservationIgnored var onMessage: (Message) -> Void = { _ in }

    @ObservationIgnored private let storage: Storage
    @ObservationIgnored private var central: CBCentralManager?
    @ObservationIgnored private var machine: LinkStateMachine
    @ObservationIgnored private var peripheral: CBPeripheral?
    @ObservationIgnored private var discovered: [UUID: CBPeripheral] = [:]
    @ObservationIgnored private var rx: CBCharacteristic?
    @ObservationIgnored private var channel: SecureChannel?
    @ObservationIgnored private var fragmenter = Fragmenter()
    @ObservationIgnored private var reassembler = Reassembler()
    @ObservationIgnored private var outgoing: [Data] = []
    @ObservationIgnored private var writing = false
    @ObservationIgnored private var setupTimer: Task<Void, Never>?
    @ObservationIgnored private var rotationTimer: Task<Void, Never>?

    /// Pairing involves two system dialogs and comparing a code.
    private static let setupTimeout = Duration.seconds(90)
    private static let keyLifetime = Duration.seconds(12 * 3600)

    init(storage: Storage, log: DiagnosticsLog) {
        self.storage = storage
        self.log = log
        watch = storage.watch
        machine = LinkStateMachine(hasWatch: storage.watch != nil)
        super.init()
    }

    /// Creating the manager is what makes iOS ask for Bluetooth permission.
    func start() {
        guard central == nil else { return }
        central = CBCentralManager(
            delegate: self, queue: .main,
            options: [CBCentralManagerOptionRestoreIdentifierKey: "com.pradotec.wearsync.central"])
    }

    func search() { submit(.search) }
    func stopSearch() { submit(.stopSearch) }
    func pause() { submit(.pause) }

    func resume() {
        lastError = nil
        submit(.resume)
    }

    func forget() {
        send(.unpair)
        // Leave the message a chance to go out before the link closes.
        Task {
            try? await Task.sleep(for: .milliseconds(500))
            submit(.forget)
        }
    }

    func choose(_ candidate: Candidate) {
        guard let chosen = discovered[candidate.id] else { return }
        // Another watch must earn trust again.
        if storage.watch?.identifier != candidate.id { storage.trustedPeer = nil }
        peripheral = chosen
        save(SavedWatch(identifier: candidate.id, name: candidate.name))
        lastError = nil
        submit(.choseWatch)
    }

    func answerPairing(_ accept: Bool) {
        pairingCode = nil
        perform(channel?.decide(approved: accept) ?? [])
    }

    func send(_ type: MessageType, _ payload: Data = Data()) {
        guard let channel, state == .ready else { return }
        perform(channel.send(type, payload))
    }

    func updateInfo(_ info: DeviceInfo) {
        guard var current = watch else { return }
        current.info = info
        save(current)
    }

    private func save(_ value: SavedWatch?) {
        watch = value
        storage.watch = value
    }

    // MARK: State machine

    private func submit(_ event: LinkStateMachine.Event) {
        let before = machine.state
        let effects = machine.handle(event)
        if before != machine.state { log.add("\(before) → \(machine.state)") }
        state = machine.state
        effects.forEach(perform)
    }

    private func perform(_ effect: LinkStateMachine.Effect) {
        switch effect {
        case .startScan:
            candidates = []
            discovered = [:]
            listConnected()
            central?.scanForPeripherals(withServices: [WearSyncUUID.service])
        case .stopScan:
            central?.stopScan()
        case .connect(let delay):
            connect(after: delay)
        case .cancelConnection:
            if let peripheral { central?.cancelPeripheralConnection(peripheral) }
        case .discover:
            rx = nil
            peripheral?.discoverServices([WearSyncUUID.service])
        case .startHandshake:
            startHandshake()
        case .resetChannel:
            channel?.reset()
            reassembler.reset()
            outgoing = []
            writing = false
            pairingCode = nil
            if isEstablished { onLost() }
            isEstablished = false
            rotationTimer?.cancel()
        case .startSetupTimer:
            setupTimer?.cancel()
            setupTimer = Task { [weak self] in
                try? await Task.sleep(for: Self.setupTimeout)
                guard !Task.isCancelled else { return }
                self?.log.add("setup timed out")
                self?.submit(.setupFailed)
            }
        case .stopSetupTimer:
            setupTimer?.cancel()
        case .eraseWatch:
            storage.forgetWatch()
            peripheral = nil
            watch = nil
            notificationsAuthorized = nil
            characteristics = []
        }
    }

    private func connect(after delaySeconds: Int) {
        guard let central else { return }
        if peripheral == nil, let identifier = watch?.identifier {
            peripheral = central.retrievePeripherals(withIdentifiers: [identifier]).first
        }
        guard let peripheral else {
            // iOS forgot this identifier, as after a network settings reset.
            fail(String(localized: "iOS no longer knows this watch. Forget it here, then pair it again."))
            submit(.pause)
            return
        }
        peripheral.delegate = self
        // Never times out. RequiresANCS makes iOS offer to share notifications with the watch.
        var options: [String: Any] = [CBConnectPeripheralOptionRequiresANCS: true]
        if delaySeconds > 0 { options[CBConnectPeripheralOptionStartDelayKey] = delaySeconds }
        central.connect(peripheral, options: options)
    }

    /// A bonded watch may already be connected by iOS itself, and then no longer advertises.
    private func listConnected() {
        for peripheral in central?.retrieveConnectedPeripherals(withServices: [WearSyncUUID.service]) ?? [] {
            add(peripheral, name: peripheral.name, rssi: nil)
        }
    }

    private func add(_ peripheral: CBPeripheral, name: String?, rssi: Int?) {
        discovered[peripheral.identifier] = peripheral
        let candidate = Candidate(id: peripheral.identifier, name: name ?? String(localized: "Wear OS watch"), rssi: rssi)
        if let index = candidates.firstIndex(where: { $0.id == candidate.id }) {
            candidates[index] = candidate
        } else {
            candidates.append(candidate)
        }
    }

    private func fail(_ message: String) {
        lastError = message
        log.add("error shown to the user")
    }

    // MARK: Secure channel

    private func startHandshake() {
        if channel == nil {
            guard let identity = storage.identity() else {
                log.add("keychain locked")
                return submit(.setupFailed)
            }
            channel = SecureChannel(role: .initiator, identity: identity) { [storage] key in
                MainActor.assumeIsolated { storage.trustedPeer == key }
            }
        }
        perform(channel?.start() ?? [])
    }

    private func perform(_ events: [ChannelEvent]) {
        for event in events {
            switch event {
            case .transmit(let packet):
                guard let peripheral else { continue }
                guard packet.count <= Fragmenter.maxPacket else {
                    log.add("a message was too long to be sent")
                    continue
                }
                // The "without response" limit is ATT_MTU - 3. The "with response" one is 512, which
                // would make iOS use long writes that the watch refuses.
                let limit = peripheral.maximumWriteValueLength(for: .withoutResponse)
                outgoing += fragmenter.split(packet, maxFragment: max(limit, Fragmenter.minFragment))
                writeNext()
            case .approvalNeeded(let code):
                pairingCode = code
            case .established(let peerKey, let newlyPaired):
                if newlyPaired { storage.trustedPeer = peerKey }
                pairingCode = nil
                lastError = nil
                log.add("secure channel established (new=\(newlyPaired))")
                scheduleKeyRotation()
                if state == .securing {
                    submit(.channelEstablished)
                    isEstablished = true
                    onEstablished()
                }
            case .received(let message):
                onMessage(message)
            case .failed(let reason):
                log.add("secure channel failed: \(reason)")
                fail(Self.explanation(reason))
                submit(.channelFailed)
            }
        }
    }

    /// Fresh keys for links that stay up for days. Every reconnection also creates new ones.
    private func scheduleKeyRotation() {
        rotationTimer?.cancel()
        rotationTimer = Task { [weak self] in
            try? await Task.sleep(for: Self.keyLifetime)
            guard !Task.isCancelled, let self, state == .ready else { return }
            perform(channel?.start() ?? [])
            // Messages wait meanwhile. If an answer was lost, only a new connection gets them moving again.
            try? await Task.sleep(for: .seconds(30))
            guard !Task.isCancelled, state == .ready, channel?.isEstablished == false, let peripheral else { return }
            log.add("new keys were not agreed on")
            central?.cancelPeripheralConnection(peripheral)
        }
    }

    private func writeNext() {
        guard !writing, let peripheral, let rx, !outgoing.isEmpty else { return }
        writing = true
        peripheral.writeValue(outgoing.removeFirst(), for: rx, type: .withResponse)
    }

    private static func explanation(_ reason: RejectReason) -> String {
        switch reason {
        case .pairingClosed: String(localized: "The watch is not in pairing mode. On the watch, open WearSync and tap Pair iPhone, then try again.")
        case .declined: String(localized: "Pairing was declined.")
        case .tooManyAttempts: String(localized: "Too many attempts. Restart pairing on the watch.")
        case .authentication: String(localized: "The watch could not prove its identity. Forget it and pair again.")
        case .protocolError: String(localized: "The watch and iPhone apps do not understand each other. Update both.")
        }
    }
}

// The manager uses the main queue, so its callbacks already run on the main actor.
extension WatchLink: @preconcurrency CBCentralManagerDelegate {
    func centralManagerDidUpdateState(_ central: CBCentralManager) {
        bluetooth = central.state
        if central.state == .poweredOn {
            submit(.bluetoothReady)
            // Restored after a relaunch: iOS kept the link, so no connection event will come.
            if let peripheral, peripheral.state == .connected { submit(.connected) }
        } else {
            submit(.bluetoothLost)
            // Below "off", iOS invalidates every peripheral it gave: the watch must be asked for again.
            if central.state != .poweredOff { peripheral = nil }
        }
    }

    func centralManager(_ central: CBCentralManager, willRestoreState dict: [String: Any]) {
        let restored = dict[CBCentralManagerRestoredStatePeripheralsKey] as? [CBPeripheral] ?? []
        peripheral = restored.first { $0.identifier == watch?.identifier }
        peripheral?.delegate = self
        log.add("restored by iOS (watch=\(peripheral != nil))")
    }

    func centralManager(
        _ central: CBCentralManager, didDiscover peripheral: CBPeripheral, advertisementData: [String: Any], rssi: NSNumber
    ) {
        add(peripheral, name: advertisementData[CBAdvertisementDataLocalNameKey] as? String ?? peripheral.name, rssi: rssi.intValue)
    }

    func centralManager(_ central: CBCentralManager, didConnect peripheral: CBPeripheral) {
        guard peripheral == self.peripheral else { return }
        notificationsAuthorized = peripheral.ancsAuthorized
        submit(.connected)
    }

    func centralManager(_ central: CBCentralManager, didFailToConnect peripheral: CBPeripheral, error: Error?) {
        guard peripheral == self.peripheral else { return }
        log.add("connection failed: \((error as NSError?)?.code ?? 0)")
        explainMissingKey(error)
        submit(.connectionFailed)
    }

    /// OnePlus and Oppo watches lose it from memory only, and have it again once their Bluetooth was off: so this iPhone goes on
    /// trying, less and less often.
    private func explainMissingKey(_ error: Error?) {
        guard (error as? CBError)?.code == .peerRemovedPairingInformation else { return }
        fail(String(localized: "The watch does not find this iPhone's Bluetooth key. On the watch, turn Bluetooth off, wait five seconds and turn it on again. This iPhone then reconnects by itself. Only if that fails, forget the watch in Settings > Bluetooth and pair it again."))
    }

    func centralManager(_ central: CBCentralManager, didDisconnectPeripheral peripheral: CBPeripheral, error: Error?) {
        guard peripheral == self.peripheral else { return }
        log.add("disconnected: \((error as NSError?)?.code ?? 0)")
        explainMissingKey(error)
        submit(.disconnected)
    }

    func centralManager(_ central: CBCentralManager, didUpdateANCSAuthorizationFor peripheral: CBPeripheral) {
        guard peripheral == self.peripheral else { return }
        notificationsAuthorized = peripheral.ancsAuthorized
        log.add("notification sharing: \(peripheral.ancsAuthorized)")
    }
}

extension WatchLink: @preconcurrency CBPeripheralDelegate {
    func peripheral(_ peripheral: CBPeripheral, didDiscoverServices error: Error?) {
        guard let service = peripheral.services?.first(where: { $0.uuid == WearSyncUUID.service }) else {
            log.add("WearSync service missing")
            return submit(.setupFailed)
        }
        peripheral.discoverCharacteristics([WearSyncUUID.info, WearSyncUUID.rx, WearSyncUUID.tx], for: service)
    }

    func peripheral(_ peripheral: CBPeripheral, didDiscoverCharacteristicsFor service: CBService, error: Error?) {
        let found = service.characteristics ?? []
        characteristics = found.map { GattCharacteristic(id: $0.uuid.uuidString, properties: Self.describe($0.properties)) }
        rx = found.first { $0.uuid == WearSyncUUID.rx }
        guard rx != nil, let info = found.first(where: { $0.uuid == WearSyncUUID.info }) else {
            return submit(.setupFailed)
        }
        // Encrypted, so reading it makes iOS bond with the watch.
        peripheral.readValue(for: info)
    }

    func peripheral(_ peripheral: CBPeripheral, didUpdateValueFor characteristic: CBCharacteristic, error: Error?) {
        if let error {
            log.add("read failed: \((error as NSError).code)")
            let refusals: [CBATTError.Code] = [.insufficientAuthentication, .insufficientEncryption]
            if storage.trustedPeer == nil, let code = (error as? CBATTError)?.code, refusals.contains(code) {
                // Trying again by itself would only bring the same request back.
                fail(String(localized: "Bluetooth pairing was not accepted. Tap Reconnect, then accept the request on both devices."))
                return submit(.channelFailed)
            }
            return submit(.setupFailed)
        }
        let value = characteristic.value ?? Data()
        switch characteristic.uuid {
        case WearSyncUUID.info:
            onInfo(value, from: peripheral)
        case WearSyncUUID.tx:
            lastPacket = .now
            do {
                if let packet = try reassembler.feed(value) { perform(channel?.receive(packet) ?? []) }
            } catch {
                log.add("fragment dropped")
            }
        default:
            break
        }
    }

    private func onInfo(_ value: Data, from peripheral: CBPeripheral) {
        guard value.count >= 2 else { return submit(.setupFailed) }
        let versions = (Int(value[value.startIndex]), Int(value[value.startIndex + 1]))
        peerProtocol = "\(versions.0)–\(versions.1)"
        guard ProtocolVersion.negotiate(peerMin: versions.0, peerMax: versions.1) != nil else {
            fail(Self.explanation(.protocolError))
            return submit(.channelFailed)
        }
        guard let tx = peripheral.services?.first(where: { $0.uuid == WearSyncUUID.service })?
            .characteristics?.first(where: { $0.uuid == WearSyncUUID.tx })
        else { return submit(.setupFailed) }
        // Still on when iOS relaunched the app over a link it had kept. It may then not answer the request.
        if tx.isNotifying { return submit(.characteristicsReady) }
        peripheral.setNotifyValue(true, for: tx)
    }

    func peripheral(_ peripheral: CBPeripheral, didUpdateNotificationStateFor characteristic: CBCharacteristic, error: Error?) {
        guard characteristic.uuid == WearSyncUUID.tx else { return }
        submit(error == nil && characteristic.isNotifying ? .characteristicsReady : .setupFailed)
    }

    func peripheral(_ peripheral: CBPeripheral, didWriteValueFor characteristic: CBCharacteristic, error: Error?) {
        writing = false
        if let error {
            // The packet is incomplete, so the stream cannot continue: reconnect.
            log.add("write failed: \((error as NSError).code)")
            outgoing = []
            central?.cancelPeripheralConnection(peripheral)
            return
        }
        writeNext()
    }

    /// The watch app restarted: its service was removed, then published again.
    func peripheral(_ peripheral: CBPeripheral, didModifyServices invalidatedServices: [CBService]) {
        guard invalidatedServices.contains(where: { $0.uuid == WearSyncUUID.service }) || rx == nil else { return }
        log.add("watch services changed")
        rx = nil
        peripheral.discoverServices([WearSyncUUID.service])
    }

    private static func describe(_ properties: CBCharacteristicProperties) -> String {
        [(CBCharacteristicProperties.read, "read"), (.write, "write"), (.notify, "notify")]
            .filter { properties.contains($0.0) }.map(\.1).joined(separator: ", ")
    }
}
