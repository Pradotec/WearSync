package com.pradotec.wearsync.protocol

/** A loyalty card or ticket: what its code says, and how it is drawn. Never a payment card. */
data class Card(val name: String, val format: Format, val value: String) {
    /** In the order of the protocol. */
    enum class Format { QR, AZTEC, PDF417, DATA_MATRIX, CODE_128, EAN_13, EAN_8, CODE_39, ITF }
}

/** The cards the user put on the watch. Each CARDS message replaces them all. */
object Cards {
    private const val MAX = 30

    fun encode(cards: List<Card>): ByteArray =
        ByteWriter().u16(cards.size).apply { cards.forEach { u8(it.format.ordinal + 1).string(it.name).string(it.value) } }.toByteArray()

    /** Cards of a format from a newer version are left out. */
    fun decode(bytes: ByteArray): List<Card> = ByteReader(bytes).run {
        List(u16()) { Triple(u8(), string(), string()) }
    }.mapNotNull { (format, name, value) -> Card.Format.entries.getOrNull(format - 1)?.takeIf { value.isNotEmpty() }?.let { Card(name, it, value) } }.take(MAX)
}
