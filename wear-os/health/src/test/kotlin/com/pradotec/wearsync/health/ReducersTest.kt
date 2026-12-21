package com.pradotec.wearsync.health

import com.pradotec.wearsync.protocol.Quantity
import com.pradotec.wearsync.protocol.SleepSegment
import com.pradotec.wearsync.protocol.SleepStage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

private const val MINUTE = 60_000L
private const val HOUR = 60 * MINUTE

class ReducersTest {
    private fun beat(atMs: Long, bpm: Double) = Quantity(atMs, atMs, bpm)
    private fun steps(startMs: Long, count: Double) = Quantity(startMs, startMs + 5_000, count)

    @Test
    fun `one real heart rate sample is kept per minute, across deliveries`() {
        val thinner = SampleThinner()
        assertEquals(listOf(beat(1_000, 60.0), beat(MINUTE, 70.0)), thinner.reduce(listOf(beat(2_000, 61.0), beat(1_000, 60.0), beat(MINUTE, 70.0))))
        assertEquals(emptyList<Quantity>(), thinner.reduce(listOf(beat(MINUTE + 1, 71.0))))
    }

    @Test
    fun `increments are added up without losing or counting any twice`() {
        val summer = IncrementSummer()
        assertEquals(emptyList<Quantity>(), summer.add(listOf(steps(0, 3.0), steps(5_000, 0.0), steps(10_000, 4.0))))
        assertNull(summer.flush(4 * MINUTE))
        assertEquals(listOf(Quantity(0, 15_000, 7.0)), summer.add(listOf(steps(6 * MINUTE, 9.0))))
        assertEquals(Quantity(6 * MINUTE, 6 * MINUTE + 5_000, 9.0), summer.flush(10 * MINUTE))
        assertNull(summer.flush(20 * MINUTE))
    }
}

class SleepTrackerTest {
    private var state = SleepTracker.State()
    private val tracker get() = SleepTracker({ state }, { state = it })

    @Test
    fun `a night runs from falling asleep to waking, even across process restarts`() {
        assertNull(tracker.onState(asleep = true, changedAtMs = HOUR))
        assertNull(tracker.onState(asleep = true, changedAtMs = 2 * HOUR))
        val night = tracker.onState(asleep = false, changedAtMs = 8 * HOUR)!!
        assertEquals(listOf(SleepSegment(SleepStage.ASLEEP, HOUR, 8 * HOUR)), night.segments)
        assertEquals(false, night.detailed)
        assertNull(tracker.onState(asleep = false, changedAtMs = 9 * HOUR))
    }

    @Test
    fun `time spent switched off is not reported as sleep`() {
        tracker.onState(asleep = true, changedAtMs = HOUR)
        tracker.onSignOfLife(3 * HOUR)
        assertEquals(3 * HOUR, tracker.onInterrupted()!!.segments.single().endMs)
        assertNull(tracker.onState(asleep = false, changedAtMs = 8 * HOUR))
    }

    @Test
    fun `implausible periods are discarded`() {
        tracker.onState(asleep = true, changedAtMs = HOUR)
        assertNull(tracker.onState(asleep = false, changedAtMs = HOUR + 1_000))
        tracker.onState(asleep = true, changedAtMs = 2 * HOUR)
        assertNull(tracker.onState(asleep = false, changedAtMs = 40 * HOUR))
    }
}
