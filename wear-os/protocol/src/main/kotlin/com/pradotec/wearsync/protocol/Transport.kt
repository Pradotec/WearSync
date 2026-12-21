package com.pradotec.wearsync.protocol

/** Highest and lowest protocol versions this build speaks. */
object ProtocolVersion {
    const val MIN = 1
    const val MAX = 1

    /** The version both sides should use, or null when there is none in common. */
    fun negotiate(peerMin: Int, peerMax: Int): Int? = minOf(MAX, peerMax).takeIf { it >= maxOf(MIN, peerMin) }
}

/** The unit carried by the transport: `version | kind | body | crc32`. */
class Packet(val kind: Int, val body: ByteArray) {
    fun encode(): ByteArray {
        val head = ByteWriter().u8(ProtocolVersion.MAX).u8(kind).raw(body).toByteArray()
        return ByteWriter().raw(head).u32(crc32(head)).toByteArray()
    }

    companion object {
        const val CLIENT_HELLO = 0x01
        const val SERVER_HELLO = 0x02
        const val CLIENT_REVEAL = 0x03
        const val SERVER_FINISHED = 0x04
        const val REJECT = 0x05
        const val SEALED = 0x10

        const val MAX_SIZE = 65_536
        private const val OVERHEAD = 6

        fun decode(bytes: ByteArray): Packet {
            if (bytes.size < OVERHEAD) throw WireException("packet too short")
            val end = bytes.size - 4
            val expected = ByteReader(bytes.copyOfRange(end, bytes.size)).u32()
            if (crc32(bytes, end) != expected) throw WireException("packet checksum mismatch")
            val version = bytes[0].toInt() and 0xFF
            if (version !in ProtocolVersion.MIN..ProtocolVersion.MAX) throw WireException("unsupported version $version")
            return Packet(bytes[1].toInt() and 0xFF, bytes.copyOfRange(2, end))
        }
    }
}

/**
 * Splits packets into GATT-sized fragments: `0x1F(version<<4 | flags) | sequence | index u16`,
 * the first one followed by the total packet length (u32).
 */
class Fragmenter {
    private var sequence = 0

    fun split(packet: ByteArray, maxFragment: Int): List<ByteArray> {
        require(maxFragment >= MIN_FRAGMENT) { "fragment size too small" }
        require(packet.size in 1..Packet.MAX_SIZE) { "packet size out of range" }
        val seq = sequence
        sequence = (sequence + 1) and 0xFF

        val fragments = mutableListOf<ByteArray>()
        var offset = 0
        while (offset < packet.size) {
            val first = offset == 0
            val room = maxFragment - HEADER - if (first) LENGTH else 0
            val end = minOf(offset + room, packet.size)
            var flags = WIRE_VERSION shl 4
            if (first) flags = flags or START
            if (end == packet.size) flags = flags or END
            val writer = ByteWriter().u8(flags).u8(seq).u16(fragments.size)
            if (first) writer.u32(packet.size.toLong())
            fragments += writer.raw(packet.copyOfRange(offset, end)).toByteArray()
            offset = end
        }
        return fragments
    }

    companion object {
        const val WIRE_VERSION = 1
        const val START = 1
        const val END = 2
        const val HEADER = 4
        const val LENGTH = 4

        /** ATT_MTU 23 minus the 3-byte ATT header. */
        const val MIN_FRAGMENT = 20
    }
}

/**
 * Rebuilds packets from fragments. GATT delivers in order, so any gap means data was lost: the packet
 * is dropped, and fragments are ignored until the next start.
 */
class Reassembler {
    private var buffer: ByteArray? = null
    private var filled = 0
    private var sequence = 0
    private var nextIndex = 0

    /** Returns a complete packet, or null while more fragments are needed. */
    fun feed(fragment: ByteArray): ByteArray? {
        try {
            return accept(ByteReader(fragment))
        } catch (e: WireException) {
            reset()
            throw e
        }
    }

    fun reset() {
        buffer = null
        filled = 0
        nextIndex = 0
    }

    private fun accept(reader: ByteReader): ByteArray? {
        val head = reader.u8()
        if (head ushr 4 != Fragmenter.WIRE_VERSION) throw WireException("unsupported fragment version")
        val seq = reader.u8()
        val index = reader.u16()

        if (head and Fragmenter.START != 0) {
            reset()
            if (index != 0) throw WireException("bad start index")
            val total = reader.u32()
            if (total !in 1..Packet.MAX_SIZE.toLong()) throw WireException("packet size out of range")
            buffer = ByteArray(total.toInt())
            sequence = seq
        }
        val target = buffer ?: throw WireException("fragment without start")
        if (seq != sequence || index != nextIndex) throw WireException("fragment out of order")

        val data = reader.rest()
        if (filled + data.size > target.size) throw WireException("fragment overflow")
        data.copyInto(target, filled)
        filled += data.size
        nextIndex++

        if (head and Fragmenter.END == 0) return null
        if (filled != target.size) throw WireException("packet incomplete")
        reset()
        return target
    }
}
