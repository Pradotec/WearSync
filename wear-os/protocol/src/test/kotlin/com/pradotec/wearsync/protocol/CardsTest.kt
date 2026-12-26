package com.pradotec.wearsync.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class CardsTest {
    private val cards = listOf(Card("Été", Card.Format.QR, "a"), Card("B", Card.Format.EAN_13, "4006381333931"))

    /** The same bytes as in CardsTests.swift. */
    @Test
    fun `reads what the iPhone sends`() {
        val hex = "0002" + "010005c38974c3a9000161" + "0600014200" + "0d34303036333831333333393331"
        assertEquals(hex, Cards.encode(cards).joinToString("") { "%02x".format(it) })
        assertEquals(cards, Cards.decode(Cards.encode(cards)))
    }

    @Test
    fun `leaves out unknown formats and refuses cut messages`() {
        val bytes = Cards.encode(cards).also { it[2] = 99 }
        assertEquals(cards.drop(1), Cards.decode(bytes))
        assertThrows(WireException::class.java) { Cards.decode(bytes.copyOf(20)) }
        assertEquals(emptyList<Card>(), Cards.decode(byteArrayOf(0, 0)))
    }
}
