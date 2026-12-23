package com.pradotec.wearsync.protocol

import java.io.ByteArrayOutputStream
import java.nio.charset.CharacterCodingException
import java.nio.ByteBuffer
import java.util.zip.CRC32

/** Thrown when received bytes do not follow the specification. Never carries received content. */
class WireException(message: String) : Exception(message)

/** Big-endian writer for WearSync structures (ANCS is little-endian and lives in its own module). */
class ByteWriter {
    private val out = ByteArrayOutputStream()

    fun u8(value: Int) = apply { out.write(value) }
    fun u16(value: Int) = apply { u8(value ushr 8); u8(value) }
    fun u32(value: Long) = apply { u16((value ushr 16).toInt()); u16(value.toInt()) }
    fun u64(value: Long) = apply { u32(value ushr 32); u32(value) }
    fun f32(value: Float) = u32(value.toRawBits().toLong())
    fun f64(value: Double) = u64(value.toRawBits())
    fun raw(value: ByteArray) = apply { out.write(value, 0, value.size) }

    /** u16 byte length, then UTF-8. */
    fun string(value: String) = apply {
        val bytes = value.toByteArray(Charsets.UTF_8)
        require(bytes.size <= 0xFFFF) { "string too long" }
        u16(bytes.size)
        raw(bytes)
    }

    fun toByteArray(): ByteArray = out.toByteArray()
}

/** Bounds-checked big-endian reader. */
class ByteReader(private val data: ByteArray) {
    private var position = 0
    val remaining: Int get() = data.size - position

    fun u8(): Int {
        if (remaining < 1) throw WireException("truncated")
        return data[position++].toInt() and 0xFF
    }

    fun u16(): Int = (u8() shl 8) or u8()
    fun u32(): Long = (u16().toLong() shl 16) or u16().toLong()
    fun u64(): Long = (u32() shl 32) or u32()

    fun f32(): Float = Float.fromBits(u32().toInt())
    fun f64(): Double = Double.fromBits(u64())

    fun raw(count: Int): ByteArray {
        if (count < 0 || remaining < count) throw WireException("truncated")
        return data.copyOfRange(position, position + count).also { position += count }
    }

    fun rest(): ByteArray = raw(remaining)

    fun string(): String {
        val bytes = raw(u16())
        return try {
            Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString()
        } catch (_: CharacterCodingException) {
            throw WireException("invalid UTF-8")
        }
    }
}

internal fun crc32(data: ByteArray, length: Int = data.size): Long =
    CRC32().apply { update(data, 0, length) }.value
