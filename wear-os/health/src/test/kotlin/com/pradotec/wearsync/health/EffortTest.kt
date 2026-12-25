package com.pradotec.wearsync.health

import com.pradotec.wearsync.protocol.Quantity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EffortTest {
    @Test
    fun `times each kilometre, between two measurements`() {
        val splits = Splits(1_000, fromStart = true)
        assertEquals(emptyList<Split>(), splits.onProgress(290_000, 950.0))
        assertEquals(listOf(Split(1, 1_000, 300_000)), splits.onProgress(310_000, 1_050.0))
        assertEquals(emptyList<Split>(), splits.onProgress(310_000, 1_050.0))
        // Measurements that arrive together, after a rest of the processor.
        assertEquals(listOf(Split(2, 1_000, 200_000), Split(3, 1_000, 200_000)), splits.onProgress(710_000, 3_050.0))
    }

    @Test
    fun `leaves out the kilometre under way when the app restarted`() {
        val splits = Splits(1_000, fromStart = false)
        assertEquals(emptyList<Split>(), splits.onProgress(400_000, 1_400.0))
        assertEquals(emptyList<Split>(), splits.onProgress(600_000, 2_000.0))
        assertEquals(listOf(Split(3, 1_000, 300_000)), splits.onProgress(900_000, 3_000.0))
    }

    @Test
    fun `heart zones follow the maximum the wearer chose`() {
        assertNull(HeartZones.of(150, 0))
        assertEquals(listOf(0, 1, 2, 3, 4, 5, 5), listOf(99, 100, 120, 159, 160, 180, 230).map { HeartZones.of(it, 200) })
    }

    @Test
    fun `time in zones does not fill the gaps`() {
        val beats = listOf(0L to 110.0, 5_000L to 130.0, 10_000L to 90.0, 15_000L to 185.0, 100_000L to 185.0).map { (at, value) -> Quantity(at, at, value) }
        assertEquals(listOf(5_000L, 5_000L, 0L, 0L, 17_000L), HeartZones.times(beats, 102_000, 200))
        assertEquals(emptyList<Long>(), HeartZones.times(beats, 102_000, 0))
    }
}
