package com.pradotec.wearsync.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class HealthSummaryTest {
    private val full = HealthSummary(1_000, 8_000, 5_200, 310, 62, 1_000, 54, Night(1_000, 2_000, 450, 60, 90))

    @Test
    fun `round trips, with the bytes the Swift tests expect`() {
        assertEquals(
            "7f00000000000003e800001f4000001450" + "00000136" + "003e00000000000003e8" + "0036" + "00000000000003e800000000000007d001c2003c005a",
            full.encode().joinToString("") { "%02x".format(it) },
        )
        val one = HealthSummary(1_000, restingHeartRate = 54)
        assertEquals("2100000000000003e80036", one.encode().joinToString("") { "%02x".format(it) })
        listOf(full, one).forEach { assertEquals(it, HealthSummary.decode(it.encode())) }
    }

    @Test
    fun `nothing shared, nothing measured and nonsense differ`() {
        assertNull(HealthSummary.decode(byteArrayOf(0)))
        assertTrue(HealthSummary.decode(HealthSummary(1_000).encode())!!.isEmpty)
        assertThrows(WireException::class.java) { HealthSummary.decode(full.encode().copyOf(30)) }
        assertThrows(WireException::class.java) { HealthSummary.decode(full.copy(sleep = Night(2, 1, 0, 0, 0)).encode()) }
    }
}
