package com.pradotec.wearsync.health

import com.pradotec.wearsync.protocol.Quantity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

private const val MINUTE = 60_000L

class ActivityDetectorTest {
    private val walk = HealthReminder.Exercise(running = false)
    private val run = HealthReminder.Exercise(running = true)

    /** What is said at each minute, for a cadence per minute. */
    private fun ActivityDetector.move(from: Int, to: Int, cadence: Int, recording: Boolean = false) = (from until to).mapNotNull { minute ->
        val end = (minute + 1) * MINUTE
        onSteps(listOf(Quantity(end - MINUTE, end, cadence.toDouble())), end, recording)?.let { minute + 1 to it }
    }

    @Test fun `ten minutes of walking are noticed once`() {
        val detector = ActivityDetector()
        assertEquals(listOf(9 to walk), detector.move(0, 40, 100))
        assertEquals("a short stop", emptyList<Any>(), detector.move(45, 70, 100))
        assertEquals("another outing", listOf(109 to walk), detector.move(100, 120, 100))
    }

    @Test fun `running is noticed sooner`() = assertEquals(listOf(5 to run), ActivityDetector().move(0, 30, 160))

    @Test fun `housework is no outing`() = assertEquals(emptyList<Any>(), ActivityDetector().move(0, 60, 60))

    @Test fun `nothing is said during a recorded workout or right after it`() {
        val detector = ActivityDetector()
        assertEquals(emptyList<Any>(), detector.move(0, 30, 110, recording = true))
        assertEquals(emptyList<Any>(), detector.move(30, 45, 110))
    }

    @Test fun `one measurement may cover the whole walk`() =
        assertEquals(walk, ActivityDetector().onSteps(listOf(Quantity(0, 20 * MINUTE, 2_000.0)), 20 * MINUTE, false))

    @Test fun `an old walk or an impossible burst is ignored`() {
        assertNull(ActivityDetector().onSteps(listOf(Quantity(0, 20 * MINUTE, 2_000.0)), 40 * MINUTE, false))
        assertNull(ActivityDetector().onSteps(listOf(Quantity(0, 2_000, 3_000.0)), 2_000, false))
    }
}
