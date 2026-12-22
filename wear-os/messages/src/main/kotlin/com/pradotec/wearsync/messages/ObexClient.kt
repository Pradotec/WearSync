package com.pradotec.wearsync.messages

import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.util.UUID

/** The iPhone answered, and said no. */
class ObexRefusedException(val code: Int) : IOException("refused: 0x%02x".format(code))

/** The part of OBEX 1.5 that the phone book (PBAP) and message (MAP) profiles need. Calls block. */
class ObexClient(private val input: InputStream, private val output: OutputStream) {
    private var peerMaxPacket = MIN_PACKET
    private var connection = ByteArray(0)

    fun connect(target: UUID) {
        val id = ByteBuffer.allocate(16).putLong(target.mostSignificantBits).putLong(target.leastSignificantBits).array()
        val response = exchange(CONNECT, byteArrayOf(0x10, 0) + be16(MAX_PACKET) + bytesHeader(TARGET, id), fixed = 4)
        response.requireSuccess()
        peerMaxPacket = u16(response.fixed, 2).coerceIn(MIN_PACKET, MAX_PACKET)
        connection = response.headers.firstOrNull { it.first == CONNECTION_ID }?.let { byteArrayOf(CONNECTION_ID.toByte()) + it.second } ?: connection
    }

    /** Enters a folder below the current one. */
    fun enter(folder: String) = exchange(SET_PATH, byteArrayOf(DO_NOT_CREATE, 0) + connection + textHeader(NAME, folder)).requireSuccess()

    fun get(name: String, type: String, parameters: ByteArray): ByteArray {
        val body = ByteArrayOutputStream()
        var response = exchange(GET, connection + textHeader(NAME, name) + typeHeader(type) + bytesHeader(PARAMETERS, parameters))
        while (true) {
            response.headers.filter { it.first == BODY || it.first == END_OF_BODY }.forEach { body.write(it.second) }
            if (body.size() > MAX_BODY) throw IOException("answer too large")
            if (response.code != CONTINUE) break
            response = exchange(GET, connection)
        }
        response.requireSuccess()
        return body.toByteArray()
    }

    fun put(name: String, type: String, parameters: ByteArray, content: ByteArray) {
        var headers = connection + textHeader(NAME, name) + typeHeader(type) + bytesHeader(PARAMETERS, parameters)
        var offset = 0
        while (true) {
            val room = peerMaxPacket - PACKET_HEAD - headers.size - HEADER_HEAD
            check(room > 0) { "headers too large" }
            val end = minOf(offset + room, content.size)
            val last = end == content.size
            val chunk = bytesHeader(if (last) END_OF_BODY else BODY, content.copyOfRange(offset, end))
            val response = exchange(if (last) PUT_FINAL else PUT, headers + chunk)
            if (last) return response.requireSuccess()
            if (response.code != CONTINUE) throw ObexRefusedException(response.code)
            offset = end
            headers = connection
        }
    }

    fun disconnect() {
        exchange(DISCONNECT, connection)
    }

    private class Response(val code: Int, val fixed: ByteArray, val headers: List<Pair<Int, ByteArray>>) {
        fun requireSuccess() {
            if (code != SUCCESS) throw ObexRefusedException(code)
        }
    }

    private fun exchange(opcode: Int, content: ByteArray, fixed: Int = 0): Response {
        output.write(byteArrayOf(opcode.toByte()) + be16(PACKET_HEAD + content.size) + content)
        output.flush()
        val head = read(PACKET_HEAD)
        val length = u16(head, 1) - PACKET_HEAD
        if (length < 0) throw IOException("malformed answer")
        val rest = read(length)
        val code = head[0].toInt() and 0xFF
        // A refusal may come without the fixed part.
        if (rest.size < fixed) {
            if (code != SUCCESS) throw ObexRefusedException(code)
            throw IOException("malformed answer")
        }
        return Response(code, rest.copyOf(fixed), parseHeaders(rest, fixed))
    }

    private fun read(count: Int): ByteArray {
        val bytes = input.readNBytes(count)
        if (bytes.size < count) throw EOFException("connection closed")
        return bytes
    }

    private fun parseHeaders(data: ByteArray, start: Int): List<Pair<Int, ByteArray>> = buildList {
        var at = start
        while (at < data.size) {
            val id = data[at].toInt() and 0xFF
            val headSize = if (id and 0x80 == 0) HEADER_HEAD else 1
            if (at + headSize > data.size) throw IOException("malformed header")
            // The two high bits of the identifier tell how the value is encoded.
            val end = at + when (id and 0xC0) {
                0x00, 0x40 -> u16(data, at + 1)
                0x80 -> 2
                else -> 5
            }
            if (end < at + headSize || end > data.size) throw IOException("malformed header")
            add(id to data.copyOfRange(at + headSize, end))
            at = end
        }
    }

    companion object {
        /** Tag, length and value, repeated. */
        fun parameters(vararg entries: Pair<Int, ByteArray>): ByteArray =
            entries.fold(ByteArray(0)) { all, (tag, value) -> all + byteArrayOf(tag.toByte(), value.size.toByte()) + value }

        private const val CONNECT = 0x80
        private const val DISCONNECT = 0x81
        private const val PUT = 0x02
        private const val PUT_FINAL = 0x82
        private const val GET = 0x83
        private const val SET_PATH = 0x85
        private const val DO_NOT_CREATE: Byte = 0x02

        private const val CONTINUE = 0x90
        private const val SUCCESS = 0xA0

        private const val NAME = 0x01
        private const val TYPE = 0x42
        private const val TARGET = 0x46
        private const val BODY = 0x48
        private const val END_OF_BODY = 0x49
        private const val PARAMETERS = 0x4C
        private const val CONNECTION_ID = 0xCB

        private const val PACKET_HEAD = 3
        private const val HEADER_HEAD = 3
        private const val MIN_PACKET = 255
        private const val MAX_PACKET = 0x3FFE
        private const val MAX_BODY = 16 * 1024 * 1024

        private fun be16(value: Int) = byteArrayOf((value shr 8).toByte(), value.toByte())
        private fun u16(data: ByteArray, at: Int) = ((data[at].toInt() and 0xFF) shl 8) or (data[at + 1].toInt() and 0xFF)
        private fun bytesHeader(id: Int, value: ByteArray) = byteArrayOf(id.toByte()) + be16(HEADER_HEAD + value.size) + value
        private fun textHeader(id: Int, value: String) = bytesHeader(id, (value + "\u0000").toByteArray(Charsets.UTF_16BE))
        private fun typeHeader(value: String) = bytesHeader(TYPE, (value + "\u0000").toByteArray(Charsets.US_ASCII))
    }
}
