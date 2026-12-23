package com.pradotec.wearsync.ancs

import java.io.ByteArrayOutputStream
import java.util.UUID

/** Apple Notification Center Service identifiers. Defined by Apple, unrelated to WearSync's own UUIDs. */
object AncsUuids {
    val SERVICE: UUID = UUID.fromString("7905F431-B5CE-4E99-A40F-4B1E122D00D0")
    val NOTIFICATION_SOURCE: UUID = UUID.fromString("9FBF120D-6301-42D9-8C58-25E699A21DBD")
    val CONTROL_POINT: UUID = UUID.fromString("69D1D8F3-45E1-49A8-9821-9BBDFDAAD9D9")
    val DATA_SOURCE: UUID = UUID.fromString("22EAC6E9-24D6-4BB5-BE44-B36ACE7C7BFB")
}

enum class Category {
    OTHER, INCOMING_CALL, MISSED_CALL, VOICEMAIL, SOCIAL, SCHEDULE, EMAIL, NEWS,
    HEALTH_AND_FITNESS, BUSINESS_AND_FINANCE, LOCATION, ENTERTAINMENT;

    companion object {
        /** Apple reserves the right to add categories; unknown ones are treated as [OTHER]. */
        fun of(id: Int) = entries.getOrElse(id) { OTHER }
    }
}

/** One 8-byte Notification Source value. Multi-byte ANCS integers are little-endian. */
data class SourceEvent(val kind: Kind, val flags: Int, val category: Category, val uid: Long) {
    enum class Kind { ADDED, MODIFIED, REMOVED }

    val silent get() = flags and 0x01 != 0
    val important get() = flags and 0x02 != 0
    val preExisting get() = flags and 0x04 != 0
    val hasPositiveAction get() = flags and 0x08 != 0
    val hasNegativeAction get() = flags and 0x10 != 0

    companion object {
        /** Null for malformed values and reserved event IDs, which consumers must ignore. */
        fun parse(bytes: ByteArray): SourceEvent? {
            if (bytes.size < 8) return null
            val kind = Kind.entries.getOrNull(bytes[0].toInt() and 0xFF) ?: return null
            return SourceEvent(kind, bytes[1].toInt() and 0xFF, Category.of(bytes[2].toInt() and 0xFF), le32(bytes, 4))
        }
    }
}

internal object Attribute {
    const val APP_IDENTIFIER = 0
    const val TITLE = 1
    const val SUBTITLE = 2
    const val MESSAGE = 3
    const val DATE = 5
    const val POSITIVE_LABEL = 6
    const val NEGATIVE_LABEL = 7

    const val APP_DISPLAY_NAME = 0
}

/** A Control Point command that expects an answer on the Data Source. */
internal sealed interface Request {
    val attributes: List<Int>

    /** [brief] keeps the answer within one packet, see [MAX_BRIEF_MESSAGE]. */
    fun encode(brief: Boolean = false): ByteArray

    class Notification(val event: SourceEvent) : Request {
        override val attributes = buildList {
            add(Attribute.APP_IDENTIFIER)
            add(Attribute.TITLE)
            add(Attribute.SUBTITLE)
            add(Attribute.MESSAGE)
            add(Attribute.DATE)
            if (event.hasPositiveAction) add(Attribute.POSITIVE_LABEL)
            if (event.hasNegativeAction) add(Attribute.NEGATIVE_LABEL)
        }

        override fun encode(brief: Boolean): ByteArray = ByteArrayOutputStream().apply {
            write(0)
            writeLe32(event.uid)
            attributes.forEach { id ->
                write(id)
                when (id) {
                    Attribute.TITLE, Attribute.SUBTITLE -> writeLe16(if (brief) MAX_BRIEF_TITLE else MAX_TITLE)
                    Attribute.MESSAGE -> writeLe16(if (brief) MAX_BRIEF_MESSAGE else MAX_MESSAGE)
                }
            }
        }.toByteArray()
    }

    class App(val appId: String) : Request {
        override val attributes = listOf(Attribute.APP_DISPLAY_NAME)

        override fun encode(brief: Boolean): ByteArray = ByteArrayOutputStream().apply {
            write(1)
            write(appId.toByteArray(Charsets.UTF_8))
            write(0)
            write(Attribute.APP_DISPLAY_NAME)
        }.toByteArray()
    }

    companion object {
        const val MAX_TITLE = 128
        const val MAX_MESSAGE = 1024

        /**
         * Android imposes an MTU of 517, which allows packets of 514 bytes, but silently discards those of
         * more than 512. Should an iPhone send such packets, only an answer that fits in one gets through.
         */
        const val MAX_BRIEF_TITLE = 64
        const val MAX_BRIEF_MESSAGE = 180
    }
}

/** Perform Notification Action. It has no Data Source answer, only the write response. */
internal fun encodeAction(uid: Long, positive: Boolean): ByteArray = ByteArrayOutputStream().apply {
    write(2)
    writeLe32(uid)
    write(if (positive) 0 else 1)
}.toByteArray()

/**
 * Rebuilds the answer to one [request]. ANCS splits answers across notifications without announcing a
 * total size: the answer is complete once every requested attribute has been read.
 */
internal class ResponseAssembler(private val request: Request) {
    sealed interface Result {
        data object Incomplete : Result
        class Complete(val values: Map<Int, String>) : Result
        data object Invalid : Result
    }

    private val buffer = ByteArrayOutputStream()

    fun append(fragment: ByteArray): Result {
        if (buffer.size() + fragment.size > MAX_RESPONSE) return Result.Invalid
        buffer.write(fragment, 0, fragment.size)
        return parse(buffer.toByteArray())
    }

    private fun parse(data: ByteArray): Result {
        val header = when (request) {
            is Request.Notification -> request.encode().copyOf(5)
            is Request.App -> request.encode().let { it.copyOf(it.size - 1) }
        }
        val known = minOf(header.size, data.size)
        if (!data.copyOf(known).contentEquals(header.copyOf(known))) return Result.Invalid

        var offset = header.size
        val values = mutableMapOf<Int, String>()
        while (values.size < request.attributes.size) {
            if (data.size < offset + 3) return Result.Incomplete
            val id = data[offset].toInt() and 0xFF
            if (id !in request.attributes || id in values) return Result.Invalid
            val length = (data[offset + 1].toInt() and 0xFF) or ((data[offset + 2].toInt() and 0xFF) shl 8)
            offset += 3
            if (data.size < offset + length) return Result.Incomplete
            values[id] = String(data, offset, length, Charsets.UTF_8)
            offset += length
        }
        return Result.Complete(values)
    }

    private companion object {
        const val MAX_RESPONSE = 16 * 1024
    }
}

private fun le32(bytes: ByteArray, offset: Int): Long =
    (0..3).fold(0L) { acc, i -> acc or ((bytes[offset + i].toLong() and 0xFF) shl (8 * i)) }

private fun ByteArrayOutputStream.writeLe16(value: Int) { write(value); write(value ushr 8) }
private fun ByteArrayOutputStream.writeLe32(value: Long) { for (i in 0..3) write((value ushr (8 * i)).toInt()) }
