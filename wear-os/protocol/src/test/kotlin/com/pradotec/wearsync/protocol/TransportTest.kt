package com.pradotec.wearsync.protocol

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class TransportTest {
    private fun bytes(size: Int) = ByteArray(size) { (it * 31).toByte() }

    @Test
    fun `every size survives fragmentation at every common MTU`() {
        for (mtu in listOf(20, 21, 182, 244, 509, 512)) {
            val fragmenter = Fragmenter()
            val reassembler = Reassembler()
            for (size in listOf(1, 11, 12, 13, 28, 29, 181, 512, 5_000, Packet.MAX_SIZE)) {
                val fragments = fragmenter.split(bytes(size), mtu)
                assertTrue(fragments.all { it.size <= mtu })
                fragments.dropLast(1).forEach { assertNull(reassembler.feed(it)) }
                assertArrayEquals("mtu $mtu size $size", bytes(size), reassembler.feed(fragments.last()))
            }
        }
    }

    @Test
    fun `a lost fragment drops the packet and the next one is received`() {
        val fragmenter = Fragmenter()
        val reassembler = Reassembler()
        val broken = fragmenter.split(bytes(100), 20)
        reassembler.feed(broken[0])
        assertThrows(WireException::class.java) { reassembler.feed(broken[2]) }
        assertThrows(WireException::class.java) { reassembler.feed(broken[3]) }
        val good = fragmenter.split(bytes(50), 20)
        assertArrayEquals(bytes(50), good.mapNotNull(reassembler::feed).single())
    }

    @Test
    fun `duplicated and foreign fragments are rejected`() {
        val fragmenter = Fragmenter()
        val first = fragmenter.split(bytes(100), 20)
        val second = fragmenter.split(bytes(100), 20)
        val duplicate = Reassembler().apply { feed(first[0]); feed(first[1]) }
        assertThrows(WireException::class.java) { duplicate.feed(first[1]) }
        val mixed = Reassembler().apply { feed(first[0]) }
        assertThrows(WireException::class.java) { mixed.feed(second[1]) }
    }

    @Test
    fun `an announced size beyond the limit allocates nothing`() {
        val huge = ByteWriter().u8(0x11).u8(0).u16(0).u32(0xFFFF_FFFFL).toByteArray()
        assertThrows(WireException::class.java) { Reassembler().feed(huge) }
    }

    @Test
    fun `any flipped bit is detected`() {
        val encoded = Packet(Packet.SEALED, bytes(40)).encode()
        for (bit in 0 until encoded.size * 8) {
            val damaged = encoded.copyOf().also { it[bit / 8] = (it[bit / 8].toInt() xor (1 shl bit % 8)).toByte() }
            assertThrows(WireException::class.java) { Packet.decode(damaged) }
        }
    }

    @Test
    fun `version negotiation picks the newest common version`() {
        assertEquals(1, ProtocolVersion.negotiate(1, 1))
        assertEquals(1, ProtocolVersion.negotiate(1, 9))
        assertNull(ProtocolVersion.negotiate(2, 9))
    }
}
