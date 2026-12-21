import Foundation

/// Outcome of feeding the channel. The host performs them in order.
public enum ChannelEvent: Equatable, Sendable {
    /// Fragment and transmit this packet.
    case transmit(Data)
    /// Show the code and call `decide` with the user's answer.
    case approvalNeeded(code: String)
    /// Both sides trust each other. `newlyPaired` means the key must be stored as trusted.
    case established(peerKey: Data, newlyPaired: Bool)
    case received(Message)
    /// The attempt is over; the channel is closed until another handshake.
    case failed(RejectReason)
}

public enum RejectReason: Int, Sendable {
    case protocolError = 1, pairingClosed, authentication, declined, tooManyAttempts
}

/// The WearSync secure channel, independent of Bluetooth. The iPhone is the initiator and the watch the
/// responder. Not thread-safe: use it from one isolation domain.
///
/// Mirrors `SecureChannel.kt`; both are checked against `protocol/vectors/handshake-v1.txt`.
public final class SecureChannel {
    public enum Role { case initiator, responder }

    private struct Handshake {
        let secrets: HandshakeSecrets
        let hello: Data
        var reply = Data()
        var keys: KeySchedule?
        var peerKey = Data()
        var needsApproval = false
    }

    private static let keySize = 65
    private static let helloSize = 2 * 65 + 32
    private static let maxQueued = 32
    private static let maxUnknownAttempts = 5

    private let role: Role
    private let identity: P256KeyPair
    private let isTrusted: (Data) -> Bool
    private let secrets: () -> HandshakeSecrets

    private var handshake: Handshake?
    private var cipher: SessionCipher?
    private var peerKey = Data()
    private var needsApproval = false
    private var localApproved = false
    private var peerApproved = false
    /// The current cipher completed its approval. Stays true on the initiator while it rotates keys.
    private var sessionOpen = false
    private var nextId: UInt32 = 1
    private var unknownAttempts = 0
    private var queue: [Message] = []

    public private(set) var isEstablished = false

    /// Responder only: whether an unknown iPhone may start pairing.
    public var pairingOpen = false {
        didSet { unknownAttempts = 0 }
    }

    public convenience init(role: Role, identity: P256KeyPair, isTrusted: @escaping (Data) -> Bool) {
        self.init(role: role, identity: identity, isTrusted: isTrusted, secrets: { HandshakeSecrets() })
    }

    init(
        role: Role, identity: P256KeyPair, isTrusted: @escaping (Data) -> Bool,
        secrets: @escaping () -> HandshakeSecrets
    ) {
        self.role = role
        self.identity = identity
        self.isTrusted = isTrusted
        self.secrets = secrets
    }

    /// Initiator only: starts pairing, reconnection or key rotation.
    public func start() -> [ChannelEvent] {
        precondition(role == .initiator)
        let own = secrets()
        let commitment = KeySchedule.commitment(
            nonce: own.nonce, identity: identity.publicKey, ephemeral: own.ephemeral.publicKey)
        let hello = identity.publicKey + own.ephemeral.publicKey + commitment
        handshake = Handshake(secrets: own, hello: hello)
        isEstablished = false
        return [transmit(Packet.Kind.clientHello, hello)]
    }

    /// Forgets the session (link lost). Trust is unaffected.
    public func reset() {
        handshake = nil
        cipher = nil
        isEstablished = false
        sessionOpen = false
        needsApproval = false
        localApproved = false
        peerApproved = false
        queue = []
    }

    /// Queued until the channel is established; oldest messages are dropped beyond a small backlog.
    public func send(_ type: MessageType, _ payload: Data = Data(), timestampMs: UInt64? = nil) -> [ChannelEvent] {
        let message = Message(type: type, id: takeId(), payload: payload, timestampMs: timestampMs)
        if isEstablished { return seal([message]) }
        if queue.count >= Self.maxQueued { queue.removeFirst() }
        queue.append(message)
        return []
    }

    /// The user's answer to `approvalNeeded`.
    public func decide(approved: Bool) -> [ChannelEvent] {
        guard cipher != nil, needsApproval, !localApproved else { return [] }
        let decision = seal([decisionMessage(approved)])
        guard approved else {
            reset()
            return decision + [.failed(.declined)]
        }
        localApproved = true
        return decision + establishIfReady()
    }

    /// Feeds one reassembled packet. Malformed or unauthenticated input never throws.
    public func receive(_ bytes: Data) -> [ChannelEvent] {
        do {
            let packet = try Packet(decoding: bytes)
            switch packet.kind {
            case Packet.Kind.clientHello: return try onClientHello(packet.body)
            case Packet.Kind.serverHello: return try onServerHello(packet.body)
            case Packet.Kind.clientReveal: return try onClientReveal(packet.body)
            case Packet.Kind.serverFinished: return try onServerFinished(packet.body)
            case Packet.Kind.reject: return try onReject(packet.body)
            case Packet.Kind.sealed: return try onSealed(packet.body)
            default: return []
            }
        } catch {
            // A bad packet must not tear down a working session, or anyone able to write could do so.
            return isEstablished ? [] : fail(.protocolError)
        }
    }

    private func onClientHello(_ body: Data) throws -> [ChannelEvent] {
        guard role == .responder else { return [] }
        guard body.count == Self.helloSize else { throw WireError("bad hello") }
        var reader = ByteReader(body)
        let peer = try reader.raw(Self.keySize)
        if !isTrusted(peer) {
            guard pairingOpen else { return reject(.pairingClosed) }
            // Each attempt is one guess at a 6-digit code for an attacker in the middle.
            unknownAttempts += 1
            guard unknownAttempts <= Self.maxUnknownAttempts else { return reject(.tooManyAttempts) }
        }
        let own = secrets()
        let reply = identity.publicKey + own.ephemeral.publicKey + own.nonce
        handshake = Handshake(secrets: own, hello: body, reply: reply, peerKey: peer)
        return [transmit(Packet.Kind.serverHello, reply)]
    }

    private func onServerHello(_ body: Data) throws -> [ChannelEvent] {
        guard role == .initiator, var current = handshake, current.keys == nil else { return [] }
        guard body.count == Self.helloSize else { throw WireError("bad hello") }
        var reader = ByteReader(body)
        let peerIdentity = try reader.raw(Self.keySize)
        let peerEphemeral = try reader.raw(Self.keySize)
        let own = current.secrets
        let shared = try own.ephemeral.agree(peerEphemeral) + identity.agree(peerEphemeral)
            + own.ephemeral.agree(peerIdentity)
        let keys = KeySchedule(
            shared: shared,
            transcript: KeySchedule.transcript(clientHello: current.hello, serverHello: body, clientNonce: own.nonce))
        current.keys = keys
        current.peerKey = peerIdentity
        current.needsApproval = !isTrusted(peerIdentity)
        handshake = current
        let flag = current.needsApproval ? 1 : 0
        return [transmit(Packet.Kind.clientReveal, own.nonce + [UInt8(flag)] + keys.initiatorMac(flag: flag))]
    }

    private func onClientReveal(_ body: Data) throws -> [ChannelEvent] {
        guard role == .responder, let current = handshake else { return [] }
        handshake = nil
        var reader = ByteReader(body)
        let nonce = try reader.raw(32)
        let peerNeedsApproval = try reader.u8() != 0
        let mac = try reader.raw(32)

        var hello = ByteReader(current.hello)
        let peerIdentity = try hello.raw(Self.keySize)
        let peerEphemeral = try hello.raw(Self.keySize)
        guard hello.rest() == KeySchedule.commitment(nonce: nonce, identity: peerIdentity, ephemeral: peerEphemeral)
        else { return reject(.authentication) }

        let own = current.secrets
        let shared = try own.ephemeral.agree(peerEphemeral) + own.ephemeral.agree(peerIdentity)
            + identity.agree(peerEphemeral)
        let keys = KeySchedule(
            shared: shared,
            transcript: KeySchedule.transcript(clientHello: current.hello, serverHello: current.reply, clientNonce: nonce))
        guard keys.isValidInitiatorMac(mac, flag: peerNeedsApproval ? 1 : 0) else { return reject(.authentication) }

        let approval = peerNeedsApproval || !isTrusted(peerIdentity)
        if approval && !pairingOpen { return reject(.pairingClosed) }
        let flag = approval ? 1 : 0
        return [transmit(Packet.Kind.serverFinished, Data([UInt8(flag)]) + keys.responderMac(flag: flag))]
            + begin(keys, peer: peerIdentity, approval: approval)
    }

    private func onServerFinished(_ body: Data) throws -> [ChannelEvent] {
        guard role == .initiator, let current = handshake, let keys = current.keys else { return [] }
        handshake = nil
        var reader = ByteReader(body)
        let flag = try reader.u8()
        guard keys.isValidResponderMac(try reader.raw(32), flag: flag) else { return fail(.authentication) }
        return begin(keys, peer: current.peerKey, approval: current.needsApproval || flag != 0)
    }

    private func begin(_ keys: KeySchedule, peer: Data, approval: Bool) -> [ChannelEvent] {
        cipher = role == .initiator
            ? SessionCipher(sendKey: keys.initiatorKey, receiveKey: keys.responderKey, sendPrefix: "I2W ", receivePrefix: "W2I ")
            : SessionCipher(sendKey: keys.responderKey, receiveKey: keys.initiatorKey, sendPrefix: "W2I ", receivePrefix: "I2W ")
        peerKey = peer
        needsApproval = approval
        localApproved = !approval
        peerApproved = false
        isEstablished = false
        sessionOpen = false
        return approval ? [.approvalNeeded(code: keys.code)] : seal([decisionMessage(true)])
    }

    private func onSealed(_ body: Data) throws -> [ChannelEvent] {
        guard let plaintext = try cipher?.open(body) else { return [] }
        let message = try Message(decoding: plaintext)
        if message.type == .pairingDecision {
            var reader = ByteReader(message.payload)
            guard try reader.u8() != 0 else { return fail(.declined) }
            peerApproved = true
            return establishIfReady()
        }
        return sessionOpen ? [.received(message)] : []
    }

    private func establishIfReady() -> [ChannelEvent] {
        guard !isEstablished, localApproved, peerApproved else { return [] }
        isEstablished = true
        sessionOpen = true
        let pending = queue
        queue = []
        return [.established(peerKey: peerKey, newlyPaired: needsApproval)] + seal(pending)
    }

    private func onReject(_ body: Data) throws -> [ChannelEvent] {
        // Not authenticated: only meaningful while a handshake is waiting for an answer.
        guard role == .initiator, handshake != nil else { return [] }
        var reader = ByteReader(body)
        return fail(RejectReason(rawValue: try reader.u8()) ?? .protocolError)
    }

    private func reject(_ reason: RejectReason) -> [ChannelEvent] {
        handshake = nil
        let packet = transmit(Packet.Kind.reject, Data([UInt8(reason.rawValue)]))
        // An established session survives a stranger's failed attempt.
        return isEstablished ? [packet] : [packet] + fail(reason)
    }

    private func fail(_ reason: RejectReason) -> [ChannelEvent] {
        reset()
        return [.failed(reason)]
    }

    private func decisionMessage(_ approved: Bool) -> Message {
        Message(type: .pairingDecision, id: takeId(), payload: Data([approved ? 1 : 0]))
    }

    private func takeId() -> UInt32 {
        defer { nextId &+= 1 }
        return nextId
    }

    private func seal(_ messages: [Message]) -> [ChannelEvent] {
        messages.compactMap { message in
            guard let body = try? cipher?.seal(message.encoded()) else { return nil }
            return transmit(Packet.Kind.sealed, body)
        }
    }

    private func transmit(_ kind: Int, _ body: Data) -> ChannelEvent {
        .transmit(Packet(kind: kind, body: body).encoded())
    }
}
