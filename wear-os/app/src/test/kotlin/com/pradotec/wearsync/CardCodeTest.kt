package com.pradotec.wearsync

import com.google.zxing.BinaryBitmap
import com.google.zxing.LuminanceSource
import com.google.zxing.MultiFormatReader
import com.google.zxing.common.BitMatrix
import com.google.zxing.common.GlobalHistogramBinarizer
import com.pradotec.wearsync.protocol.Card
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CardCodeTest {
    /** Drawn as on the screen: whole pixels per module, a white border, and tall enough when it is made of lines. */
    private class Drawing(private val modules: BitMatrix, private val border: Int = 12, private val scale: Int = 4) :
        LuminanceSource((modules.width + 2 * border) * scale, (maxOf(modules.height, 20) + 2 * border) * scale) {
        override fun getRow(y: Int, row: ByteArray?): ByteArray = ByteArray(width) { x ->
            val column = x / scale - border
            val line = (y / scale - border).let { if (modules.height == 1 && it in 0 until 20) 0 else it }
            val dark = column in 0 until modules.width && line in 0 until modules.height && modules.get(column, line)
            if (dark) 0 else -1
        }
        override fun getMatrix(): ByteArray = ByteArray(width * height).also { all -> for (y in 0 until height) getRow(y, null).copyInto(all, y * width) }
    }

    @Test
    fun `every format reads back as what was written`() {
        val values = mapOf(
            Card.Format.QR to "https://exemple.fr/é?a=1", Card.Format.AZTEC to "BILLET 1234", Card.Format.PDF417 to "PASS-0099",
            Card.Format.DATA_MATRIX to "DM 42", Card.Format.CODE_128 to "ABC-1234", Card.Format.EAN_13 to "4006381333931",
            Card.Format.EAN_8 to "96385074", Card.Format.CODE_39 to "CODE39", Card.Format.ITF to "12345678901231",
        )
        assertEquals(Card.Format.entries.toSet(), values.keys)
        values.forEach { (format, value) ->
            val modules = checkNotNull(CardCode.modules(Card("x", format, value))) { "$format" }
            assertEquals("$format", value, MultiFormatReader().decode(BinaryBitmap(GlobalHistogramBinarizer(Drawing(modules)))).text)
        }
    }

    @Test
    fun `a value that does not suit its format is not drawn`() {
        assertNull(CardCode.modules(Card("x", Card.Format.EAN_13, "4006381333932")))
        assertNull(CardCode.modules(Card("x", Card.Format.ITF, "abc")))
    }
}
