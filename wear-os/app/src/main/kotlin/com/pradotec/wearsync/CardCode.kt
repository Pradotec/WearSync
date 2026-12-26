package com.pradotec.wearsync

import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.MultiFormatWriter
import com.google.zxing.common.BitMatrix
import com.pradotec.wearsync.protocol.Card

/** Turns a card into the modules of its code, one pixel each. */
object CardCode {
    fun isWide(format: Card.Format) = format !in setOf(Card.Format.QR, Card.Format.AZTEC, Card.Format.DATA_MATRIX)

    /** Null when the value does not suit the format, as an EAN with a wrong check digit. */
    fun modules(card: Card): BitMatrix? {
        val hints = buildMap {
            put(EncodeHintType.MARGIN, 0) // the screen adds a white border
            // Announced only when needed: some tills do not understand it.
            if (card.value.any { it.code > 0xFF }) put(EncodeHintType.CHARACTER_SET, "UTF-8")
        }
        return try {
            MultiFormatWriter().encode(card.value, format(card.format), 1, 1, hints)
        } catch (_: Exception) { // zxing throws several unrelated kinds
            null
        }
    }

    private fun format(format: Card.Format) = when (format) {
        Card.Format.QR -> BarcodeFormat.QR_CODE
        Card.Format.AZTEC -> BarcodeFormat.AZTEC
        Card.Format.PDF417 -> BarcodeFormat.PDF_417
        Card.Format.DATA_MATRIX -> BarcodeFormat.DATA_MATRIX
        Card.Format.CODE_128 -> BarcodeFormat.CODE_128
        Card.Format.EAN_13 -> BarcodeFormat.EAN_13
        Card.Format.EAN_8 -> BarcodeFormat.EAN_8
        Card.Format.CODE_39 -> BarcodeFormat.CODE_39
        Card.Format.ITF -> BarcodeFormat.ITF
    }
}
