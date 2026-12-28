package com.pradotec.wearsync.bluetooth

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class HidReportsTest {
    /** Follows the descriptor as a computer does, and measures each report. */
    @Test fun `the descriptor matches the reports`() {
        val bits = mutableMapOf<Int, Int>()
        var at = 0
        var size = 0
        var count = 0
        var report = 0
        var depth = 0
        val bytes = HidReports.DESCRIPTOR.map { it.toInt() and 0xFF }
        while (at < bytes.size) {
            val item = bytes[at]
            val length = intArrayOf(0, 1, 2, 4)[item and 3]
            val value = (0 until length).sumOf { bytes[at + 1 + it] shl (8 * it) }
            when (item and 0xFC) {
                0x84 -> report = value
                0x74 -> size = value
                0x94 -> count = value
                0x80 -> bits.merge(report, size * count, Int::plus)
                0xA0 -> depth++
                0xC0 -> depth--
            }
            at += 1 + length
        }
        assertEquals(0, depth)
        val sizes = RemoteKey.entries.flatMap { key -> HidReports.press(key).map { key.report to it.size * 8 } } +
            (HidReports.click(MouseButton.LEFT) + HidReports.move(1, 1, 1)).map { HidReports.MOUSE to it.size * 8 }
        assertEquals(bits.toMap(), sizes.toMap())
        assertEquals(3, sizes.toSet().size)
    }

    @Test fun `keys are released`() {
        assertArrayEquals(byteArrayOf(0, 0, 0x4F, 0, 0, 0, 0, 0), HidReports.press(RemoteKey.RIGHT)[0])
        assertArrayEquals(byteArrayOf(0xE9.toByte(), 0), HidReports.press(RemoteKey.LOUDER)[0])
        RemoteKey.entries.forEach { key -> assertEquals(0, HidReports.press(key).last().sumOf { it.toInt() }) }
    }

    @Test fun `a long move takes several reports`() {
        val reports = HidReports.move(300, -130, 2)
        assertEquals(listOf(300, -130, 2), (1..3).map { axis -> reports.sumOf { it[axis].toInt() } })
        assertEquals(3, reports.size)
        assertEquals(0, HidReports.move(0, 0, 0).size)
    }
}
