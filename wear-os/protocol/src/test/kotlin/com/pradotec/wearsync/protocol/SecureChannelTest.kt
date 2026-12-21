package com.pradotec.wearsync.protocol

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.HexFormat

private fun hex(value: String): ByteArray = HexFormat.of().parseHex(value)

class CryptoTest {
    @Test
    fun `HKDF matches RFC 5869 cases 1 and 3`() {
        val ikm = ByteArray(22) { 0x0b }
        assertArrayEquals(
            hex("3cb25f25faacd57a90434f64d0362f2a2d2d0a90cf1a5a4c5db02d56ecc4c5bf34007208d5b887185865"),
            hkdfSha256(ikm, hex("000102030405060708090a0b0c"), hex("f0f1f2f3f4f5f6f7f8f9"), 42),
        )
        assertArrayEquals(
            hex("8da4e775a563c18f715f802a063c5a31b8a11f5c5ee1879ec3454e5f3c738d2d9d201395faa4b61a96c8"),
            hkdfSha256(ikm, ByteArray(0), ByteArray(0), 42),
        )
    }

    @Test
    fun `keys survive export and points off the curve are refused`() {
        val pair = P256KeyPair.generate()
        val other = P256KeyPair.generate()
        assertArrayEquals(pair.agree(other.publicKey), P256KeyPair.import(pair.export()).agree(other.publicKey))
        val invalid = other.publicKey.copyOf().also { it[64] = (it[64].toInt() xor 1).toByte() }
        assertThrows(WireException::class.java) { pair.agree(invalid) }
        assertThrows(WireException::class.java) { pair.agree(ByteArray(65).also { it[0] = 4 }) }
    }
}

class SecureChannelTest {
    private val phoneKey = P256KeyPair.generate()
    private val watchKey = P256KeyPair.generate()

    /** Both ends wired together; packets are recorded so tests can replay or alter them. */
    private inner class Pair(phoneTrusts: Boolean, watchTrusts: Boolean) {
        val phone = SecureChannel(SecureChannel.Role.INITIATOR, phoneKey, { phoneTrusts })
        val watch = SecureChannel(SecureChannel.Role.RESPONDER, watchKey, { watchTrusts })
        val phoneEvents = mutableListOf<ChannelEvent>()
        val watchEvents = mutableListOf<ChannelEvent>()
        val toWatch = mutableListOf<ByteArray>()
        val toPhone = mutableListOf<ByteArray>()

        // GATT delivers in order, so packets go through one queue instead of nested calls.
        private val wire = ArrayDeque<() -> Unit>()
        private var delivering = false

        fun phoneDid(events: List<ChannelEvent>) {
            phoneEvents += events
            events.filterIsInstance<ChannelEvent.Transmit>().forEach {
                toWatch += it.packet
                wire += { watchDid(watch.receive(it.packet)) }
            }
            deliver()
        }

        fun watchDid(events: List<ChannelEvent>) {
            watchEvents += events
            events.filterIsInstance<ChannelEvent.Transmit>().forEach {
                toPhone += it.packet
                wire += { phoneDid(phone.receive(it.packet)) }
            }
            deliver()
        }

        private fun deliver() {
            if (delivering) return
            delivering = true
            while (wire.isNotEmpty()) wire.removeFirst()()
            delivering = false
        }

        fun connect() = apply { phoneDid(phone.start()) }
    }

    private inline fun <reified T> List<ChannelEvent>.only(): T = filterIsInstance<T>().single()

    @Test
    fun `first pairing needs both approvals and shows the same code`() {
        val pair = Pair(phoneTrusts = false, watchTrusts = false).apply { watch.pairingOpen = true }.connect()
        val code = pair.phoneEvents.only<ChannelEvent.ApprovalNeeded>().code
        assertEquals(code, pair.watchEvents.only<ChannelEvent.ApprovalNeeded>().code)
        assertTrue(code.matches(Regex("\\d{6}")))

        pair.watchDid(pair.watch.decide(true))
        assertFalse(pair.phone.isEstablished || pair.watch.isEstablished)
        pair.phoneDid(pair.phone.decide(true))
        assertTrue(pair.phone.isEstablished && pair.watch.isEstablished)
        assertArrayEquals(phoneKey.publicKey, pair.watchEvents.only<ChannelEvent.Established>().peerKey)
        assertTrue(pair.phoneEvents.only<ChannelEvent.Established>().newlyPaired)
    }

    @Test
    fun `trusted peers reconnect without the user and messages flow both ways`() {
        val pair = Pair(phoneTrusts = true, watchTrusts = true)
        pair.watchDid(pair.watch.send(MessageType.BATTERY, byteArrayOf(80, 1))) // queued until ready
        pair.connect()
        assertFalse(pair.phoneEvents.only<ChannelEvent.Established>().newlyPaired)
        assertEquals(MessageType.BATTERY, pair.phoneEvents.only<ChannelEvent.Received>().message.type)
        pair.phoneDid(pair.phone.send(MessageType.PING))
        assertEquals(MessageType.PING, pair.watchEvents.only<ChannelEvent.Received>().message.type)
    }

    @Test
    fun `an unknown iPhone is refused when pairing is closed`() {
        val pair = Pair(phoneTrusts = true, watchTrusts = false).connect()
        assertEquals(RejectReason.PAIRING_CLOSED, pair.phoneEvents.only<ChannelEvent.Failed>().reason)
        assertFalse(pair.watch.isEstablished)
    }

    @Test
    fun `an iPhone that no longer trusts the watch needs pairing mode too`() {
        val closed = Pair(phoneTrusts = false, watchTrusts = true).connect()
        assertEquals(RejectReason.PAIRING_CLOSED, closed.phoneEvents.only<ChannelEvent.Failed>().reason)
        val open = Pair(phoneTrusts = false, watchTrusts = true).apply { watch.pairingOpen = true }.connect()
        open.watchEvents.only<ChannelEvent.ApprovalNeeded>()
    }

    @Test
    fun `declining on either side ends pairing on both`() {
        for (byWatch in listOf(true, false)) {
            val pair = Pair(phoneTrusts = false, watchTrusts = false).apply { watch.pairingOpen = true }.connect()
            if (byWatch) pair.watchDid(pair.watch.decide(false)) else pair.phoneDid(pair.phone.decide(false))
            assertEquals(RejectReason.DECLINED, pair.phoneEvents.only<ChannelEvent.Failed>().reason)
            assertEquals(RejectReason.DECLINED, pair.watchEvents.only<ChannelEvent.Failed>().reason)
        }
    }

    @Test
    fun `pairing guesses are limited per pairing window`() {
        val pair = Pair(phoneTrusts = false, watchTrusts = false).apply { watch.pairingOpen = true }
        repeat(6) { pair.connect() }
        assertEquals(RejectReason.TOO_MANY_ATTEMPTS, pair.phoneEvents.only<ChannelEvent.Failed>().reason)
        pair.watch.pairingOpen = true
        pair.phoneEvents.clear()
        pair.connect()
        pair.phoneEvents.only<ChannelEvent.ApprovalNeeded>()
    }

    @Test
    fun `replayed and altered packets are ignored without closing the session`() {
        val pair = Pair(phoneTrusts = true, watchTrusts = true).connect()
        pair.phoneDid(pair.phone.send(MessageType.FIND_START))
        val sealed = pair.toWatch.last()
        assertTrue(pair.watch.receive(sealed).isEmpty())

        val next = (pair.phone.send(MessageType.PING).single() as ChannelEvent.Transmit).packet
        val body = Packet.decode(next).body.also { it[12] = (it[12].toInt() xor 1).toByte() }
        assertTrue(pair.watch.receive(Packet(Packet.SEALED, body).encode()).isEmpty())
        assertTrue(pair.watch.isEstablished)
        assertEquals(1, pair.watch.receive(next).filterIsInstance<ChannelEvent.Received>().size)
    }

    @Test
    fun `a replayed handshake cannot replace a live session`() {
        val pair = Pair(phoneTrusts = true, watchTrusts = true).connect()
        val (hello, reveal) = pair.toWatch
        pair.watch.receive(hello)
        pair.watch.receive(reveal) // the watch's fresh keys make the old proof invalid
        assertTrue(pair.watch.isEstablished)
        pair.phoneDid(pair.phone.send(MessageType.PING))
        pair.watchEvents.only<ChannelEvent.Received>()
    }

    @Test
    fun `someone knowing only the public key of a trusted iPhone fails`() {
        val impostor = SecureChannel(SecureChannel.Role.INITIATOR, P256KeyPair.generate(), { true })
        val watch = SecureChannel(SecureChannel.Role.RESPONDER, watchKey, { it.contentEquals(phoneKey.publicKey) })
        val hello = Packet.decode((impostor.start().single() as ChannelEvent.Transmit).packet).body
        phoneKey.publicKey.copyInto(hello)
        val answer = (watch.receive(Packet(Packet.CLIENT_HELLO, hello).encode()).single() as ChannelEvent.Transmit).packet
        val reveal = (impostor.receive(answer).single() as ChannelEvent.Transmit).packet
        assertEquals(RejectReason.AUTHENTICATION, watch.receive(reveal).only<ChannelEvent.Failed>().reason)
    }

    @Test
    fun `rotating keys keeps the session usable in both directions`() {
        val pair = Pair(phoneTrusts = true, watchTrusts = true).connect()
        val rotation = pair.phone.start()
        // Sealed with the old keys while the iPhone is already rotating.
        val late = (pair.watch.send(MessageType.FIND_START).single() as ChannelEvent.Transmit).packet
        assertEquals(1, pair.phone.receive(late).filterIsInstance<ChannelEvent.Received>().size)
        pair.phoneDid(pair.phone.send(MessageType.PING)) // queued, then sent with the new keys
        pair.phoneDid(rotation)
        assertEquals(MessageType.PING, pair.watchEvents.only<ChannelEvent.Received>().message.type)
        assertEquals(2, pair.watchEvents.filterIsInstance<ChannelEvent.Established>().size)
    }

    @Test
    fun `garbage never throws`() {
        val random = java.util.Random(1)
        val watch = SecureChannel(SecureChannel.Role.RESPONDER, watchKey, { true })
        repeat(2_000) {
            val body = ByteArray(random.nextInt(200)).also(random::nextBytes)
            watch.receive(body)
            watch.receive(Packet(random.nextInt(18), body).encode())
        }
    }

    @Test
    fun `codes differ between sessions`() {
        fun code() = Pair(phoneTrusts = false, watchTrusts = false).apply { watch.pairingOpen = true }.connect()
            .phoneEvents.only<ChannelEvent.ApprovalNeeded>().code
        assertNotEquals(listOf(code(), code()), listOf(code(), code()))
    }
}
