package com.pradotec.wearsync.health

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class IntervalsTest {
    @Test
    fun `efforts and recoveries follow each other`() {
        val plan = Intervals(3, 60, 30)
        assertEquals(Intervals.Part(1, true, 60_000), plan.at(0))
        assertEquals(Intervals.Part(1, true, 1), plan.at(59_999))
        assertEquals(Intervals.Part(1, false, 30_000), plan.at(60_000))
        assertEquals(Intervals.Part(3, true, 60_000), plan.at(180_000))
        assertNull(plan.at(240_000))
        assertNull(plan.at(Long.MAX_VALUE / 4))
        assertNull(Intervals().at(0))
    }

    @Test
    fun `following each announcement goes through every part once`() {
        val plan = Intervals(20, 15, 600)
        var at = 0L
        var parts = 0
        while (true) {
            val part = plan.at(at) ?: break
            parts++
            at += part.leftMs
        }
        assertEquals(39, parts)
    }

    @Test
    fun `the average leaves out today and days without a measurement`() {
        val today = LocalDate.of(2026, 12, 28)
        fun history(vararg steps: Pair<Long, Long>) = History(steps.map { (ago, count) -> DaySummary(today.minusDays(ago), count, 0, 0) })
        assertEquals(2_000L, history(0L to 90_000, 1L to 1_000, 2L to 2_000, 9L to 3_000, 40L to 99_000).averageSteps(today, 30))
        assertNull(history(1L to 1_000, 2L to 2_000).averageSteps(today, 30))
    }
}
