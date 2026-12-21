package com.pradotec.wearsync.protocol

import java.security.SecureRandom

/** Outcome of feeding the channel. The host performs them in order. */
sealed interface ChannelEvent {
    /** Fragment and transmit this packet. */
    class Transmit(val packet: ByteArray) : ChannelEvent

    /** Show [code] and call [SecureChannel.decide] with the user's answer. */
    class ApprovalNeeded(val code: String) : ChannelEvent

    /** Both sides trust each other. [newlyPaired] means [peerKey] must be stored as trusted. */
    class Established(val peerKey: ByteArray, val newlyPaired: Boolean) : ChannelEvent

    class Received(val message: Message) : ChannelEvent

    /** The attempt is over; the channel is closed until another handshake. */
    class Failed(val reason: RejectReason) : ChannelEvent
}

enum class RejectReason(val code: Int) {
    PROTOCOL(1), PAIRING_CLOSED(2), AUTHENTICATION(3), DECLINED(4), TOO_MANY_ATTEMPTS(5);

    companion object {
        fun of(code: Int) = entries.firstOrNull { it.code == code } ?: PROTOCOL
    }
}

/** Random material of one handshake. Injected so the cross-platform test vectors are reproducible. */
class HandshakeSecrets(val ephemeral: P256KeyPair, val nonce: ByteArray) {
    companion object {
        fun random() = HandshakeSecrets(P256KeyPair.generate(), ByteArray(32).also(SecureRandom()::nextBytes))
    }
}

/** Keys and pairing code derived from a finished exchange (specification.md, "Key schedule"). */
internal class KeySchedule(shared: ByteArray, val transcript: ByteArray) {
    val initiatorKey = derive(shared, "i2w key", 32)
    val responderKey = derive(shared, "w2i key", 32)
    private val initiatorConfirm = derive(shared, "i2w confirm", 32)
    private val responderConfirm = derive(shared, "w2i confirm", 32)

    val code: String = ByteReader(derive(shared, "pairing code", 4)).u32().let { "%06d".format(java.util.Locale.ROOT, it % 1_000_000) }

    fun initiatorMac(flag: Int) = hmacSha256(initiatorConfirm, transcript, byteArrayOf(flag.toByte()))
    fun responderMac(flag: Int) = hmacSha256(responderConfirm, transcript, byteArrayOf(flag.toByte()))

    private fun derive(shared: ByteArray, label: String, length: Int) =
        hkdfSha256(shared, transcript, "WearSync v1 $label".toByteArray(Charsets.US_ASCII), length)

    companion object {
        fun commitment(nonce: ByteArray, identity: ByteArray, ephemeral: ByteArray) =
            sha256("WearSync v1 commit".toByteArray(Charsets.US_ASCII), nonce, identity, ephemeral)

        fun transcript(clientHello: ByteArray, serverHello: ByteArray, clientNonce: ByteArray) =
            sha256("WearSync v1 transcript".toByteArray(Charsets.US_ASCII), clientHello, serverHello, clientNonce)
    }
}

/**
 * The WearSync secure channel, independent of Bluetooth. The iPhone is the initiator and the watch the
 * responder. Not thread-safe: use it from one serialized context.
 *
 * Mirrors `SecureChannel.swift`; both are checked against `protocol/vectors/handshake-v1.txt`.
 */
class SecureChannel(
    private val role: Role,
    private val identity: P256KeyPair,
    private val isTrusted: (ByteArray) -> Boolean,
    private val secrets: () -> HandshakeSecrets = HandshakeSecrets::random,
) {
    enum class Role { INITIATOR, RESPONDER }

    private class Handshake(val secrets: HandshakeSecrets, val hello: ByteArray, val peerIdentity: ByteArray = ByteArray(0)) {
        var reply = ByteArray(0)
        var keys: KeySchedule? = null
        var peerKey = peerIdentity
        var needsApproval = false
    }

    private var handshake: Handshake? = null
    private var cipher: SessionCipher? = null
    private var peerKey = ByteArray(0)
    private var needsApproval = false
    private var localApproved = false
    private var peerApproved = false
    /** The current cipher completed its approval. Stays true on the initiator while it rotates keys. */
    private var sessionOpen = false
    private var nextId = 1L
    private var unknownAttempts = 0
    private val queue = ArrayDeque<Message>()

    var isEstablished = false
        private set

    /** Responder only: whether an unknown iPhone may start pairing. */
    var pairingOpen = false
        set(value) {
            field = value
            unknownAttempts = 0
        }

    /** Initiator only: starts pairing, reconnection or key rotation. */
    fun start(): List<ChannelEvent> {
        check(role == Role.INITIATOR)
        val own = secrets()
        val commitment = KeySchedule.commitment(own.nonce, identity.publicKey, own.ephemeral.publicKey)
        val hello = identity.publicKey + own.ephemeral.publicKey + commitment
        handshake = Handshake(own, hello)
        isEstablished = false
        return listOf(transmit(Packet.CLIENT_HELLO, hello))
    }

    /** Forgets the session (link lost). Trust is unaffected. */
    fun reset() {
        handshake = null
        cipher = null
        isEstablished = false
        sessionOpen = false
        needsApproval = false
        localApproved = false
        peerApproved = false
        queue.clear()
    }

    /** Queued until the channel is established; oldest messages are dropped beyond a small backlog. */
    fun send(type: Int, payload: ByteArray = ByteArray(0), timestampMs: Long? = null): List<ChannelEvent> {
        val message = Message(type, nextId++ and 0xFFFF_FFFFL, payload, timestampMs)
        if (isEstablished) return listOf(seal(message))
        if (queue.size >= MAX_QUEUED) queue.removeFirst()
        queue.addLast(message)
        return emptyList()
    }

    /** The user's answer to [ChannelEvent.ApprovalNeeded]. */
    fun decide(approved: Boolean): List<ChannelEvent> {
        if (cipher == null || !needsApproval || localApproved) return emptyList()
        val decision = seal(decisionMessage(approved))
        if (!approved) {
            reset()
            return listOf(decision, ChannelEvent.Failed(RejectReason.DECLINED))
        }
        localApproved = true
        return listOf(decision) + establishIfReady()
    }

    /** Feeds one reassembled packet. Malformed or unauthenticated input never throws. */
    fun receive(bytes: ByteArray): List<ChannelEvent> = try {
        val packet = Packet.decode(bytes)
        when (packet.kind) {
            Packet.CLIENT_HELLO -> onClientHello(packet.body)
            Packet.SERVER_HELLO -> onServerHello(packet.body)
            Packet.CLIENT_REVEAL -> onClientReveal(packet.body)
            Packet.SERVER_FINISHED -> onServerFinished(packet.body)
            Packet.REJECT -> onReject(ByteReader(packet.body).u8())
            Packet.SEALED -> onSealed(packet.body)
            else -> emptyList()
        }
    } catch (_: WireException) {
        // A bad packet must not tear down a working session, or anyone able to write could do so.
        if (isEstablished) emptyList() else fail(RejectReason.PROTOCOL)
    }

    private fun onClientHello(body: ByteArray): List<ChannelEvent> {
        if (role != Role.RESPONDER) return emptyList()
        if (body.size != HELLO_SIZE) throw WireException("bad hello")
        val peer = body.copyOf(KEY)
        P256.decodePublic(peer)
        P256.decodePublic(body.copyOfRange(KEY, 2 * KEY))
        if (!isTrusted(peer)) {
            if (!pairingOpen) return reject(RejectReason.PAIRING_CLOSED)
            // Each attempt is one guess at a 6-digit code for an attacker in the middle.
            if (++unknownAttempts > MAX_UNKNOWN_ATTEMPTS) return reject(RejectReason.TOO_MANY_ATTEMPTS)
        }
        val own = secrets()
        val reply = identity.publicKey + own.ephemeral.publicKey + own.nonce
        handshake = Handshake(own, body, peer).also { it.reply = reply }
        return listOf(transmit(Packet.SERVER_HELLO, reply))
    }

    private fun onServerHello(body: ByteArray): List<ChannelEvent> {
        val current = handshake?.takeIf { role == Role.INITIATOR && it.keys == null } ?: return emptyList()
        if (body.size != HELLO_SIZE) throw WireException("bad hello")
        val peerIdentity = body.copyOf(KEY)
        val peerEphemeral = body.copyOfRange(KEY, 2 * KEY)
        val own = current.secrets
        val shared = own.ephemeral.agree(peerEphemeral) + identity.agree(peerEphemeral) + own.ephemeral.agree(peerIdentity)
        val keys = KeySchedule(shared, KeySchedule.transcript(current.hello, body, own.nonce))
        current.keys = keys
        current.peerKey = peerIdentity
        current.needsApproval = !isTrusted(peerIdentity)
        val flag = if (current.needsApproval) 1 else 0
        return listOf(transmit(Packet.CLIENT_REVEAL, own.nonce + flag.toByte() + keys.initiatorMac(flag)))
    }

    private fun onClientReveal(body: ByteArray): List<ChannelEvent> {
        val current = handshake?.takeIf { role == Role.RESPONDER } ?: return emptyList()
        handshake = null
        val reader = ByteReader(body)
        val nonce = reader.raw(NONCE)
        val peerNeedsApproval = reader.u8() != 0
        val mac = reader.raw(MAC)

        val peerIdentity = current.peerIdentity
        val peerEphemeral = current.hello.copyOfRange(KEY, 2 * KEY)
        val commitment = current.hello.copyOfRange(2 * KEY, HELLO_SIZE)
        if (!constantTimeEquals(commitment, KeySchedule.commitment(nonce, peerIdentity, peerEphemeral))) {
            return reject(RejectReason.AUTHENTICATION)
        }
        val own = current.secrets
        val shared = own.ephemeral.agree(peerEphemeral) + own.ephemeral.agree(peerIdentity) + identity.agree(peerEphemeral)
        val keys = KeySchedule(shared, KeySchedule.transcript(current.hello, current.reply, nonce))
        if (!constantTimeEquals(mac, keys.initiatorMac(if (peerNeedsApproval) 1 else 0))) {
            return reject(RejectReason.AUTHENTICATION)
        }
        val approval = peerNeedsApproval || !isTrusted(peerIdentity)
        if (approval && !pairingOpen) return reject(RejectReason.PAIRING_CLOSED)
        val flag = if (approval) 1 else 0
        return listOf(transmit(Packet.SERVER_FINISHED, byteArrayOf(flag.toByte()) + keys.responderMac(flag))) +
            begin(keys, peerIdentity, approval)
    }

    private fun onServerFinished(body: ByteArray): List<ChannelEvent> {
        val current = handshake?.takeIf { role == Role.INITIATOR } ?: return emptyList()
        val keys = current.keys ?: return emptyList()
        handshake = null
        val reader = ByteReader(body)
        val flag = reader.u8()
        if (!constantTimeEquals(reader.raw(MAC), keys.responderMac(flag))) return fail(RejectReason.AUTHENTICATION)
        return begin(keys, current.peerKey, current.needsApproval || flag != 0)
    }

    private fun begin(keys: KeySchedule, peer: ByteArray, approval: Boolean): List<ChannelEvent> {
        cipher = if (role == Role.INITIATOR) {
            SessionCipher(keys.initiatorKey, keys.responderKey, I2W, W2I)
        } else {
            SessionCipher(keys.responderKey, keys.initiatorKey, W2I, I2W)
        }
        peerKey = peer
        needsApproval = approval
        localApproved = !approval
        peerApproved = false
        isEstablished = false
        sessionOpen = false
        return listOf(if (approval) ChannelEvent.ApprovalNeeded(keys.code) else seal(decisionMessage(true)))
    }

    private fun onSealed(body: ByteArray): List<ChannelEvent> {
        val session = cipher ?: return emptyList()
        val message = Message.decode(session.open(body))
        if (message.type == MessageType.PAIRING_DECISION) {
            if (ByteReader(message.payload).u8() == 0) {
                reset()
                return listOf(ChannelEvent.Failed(RejectReason.DECLINED))
            }
            peerApproved = true
            return establishIfReady()
        }
        return if (sessionOpen) listOf(ChannelEvent.Received(message)) else emptyList()
    }

    private fun establishIfReady(): List<ChannelEvent> {
        if (isEstablished || !localApproved || !peerApproved) return emptyList()
        isEstablished = true
        sessionOpen = true
        val pending = queue.toList()
        queue.clear()
        return listOf(ChannelEvent.Established(peerKey, needsApproval)) + pending.map(::seal)
    }

    private fun onReject(code: Int): List<ChannelEvent> {
        // Not authenticated: only meaningful while a handshake is waiting for an answer.
        if (handshake == null || role != Role.INITIATOR) return emptyList()
        return fail(RejectReason.of(code))
    }

    private fun reject(reason: RejectReason): List<ChannelEvent> {
        handshake = null
        val packet = transmit(Packet.REJECT, byteArrayOf(reason.code.toByte()))
        // An established session survives a stranger's failed attempt.
        return if (isEstablished) listOf(packet) else listOf(packet) + fail(reason)
    }

    private fun fail(reason: RejectReason): List<ChannelEvent> {
        reset()
        return listOf(ChannelEvent.Failed(reason))
    }

    private fun decisionMessage(approved: Boolean) =
        Message(MessageType.PAIRING_DECISION, nextId++ and 0xFFFF_FFFFL, byteArrayOf(if (approved) 1 else 0))

    private fun seal(message: Message) = transmit(Packet.SEALED, cipher!!.seal(message.encode()))

    private fun transmit(kind: Int, body: ByteArray) = ChannelEvent.Transmit(Packet(kind, body).encode())

    private companion object {
        const val KEY = P256.PUBLIC_KEY_SIZE
        const val NONCE = 32
        const val MAC = 32
        const val HELLO_SIZE = 2 * KEY + 32
        const val MAX_QUEUED = 32
        const val MAX_UNKNOWN_ATTEMPTS = 5
        val I2W = "I2W ".toByteArray(Charsets.US_ASCII)
        val W2I = "W2I ".toByteArray(Charsets.US_ASCII)
    }
}
