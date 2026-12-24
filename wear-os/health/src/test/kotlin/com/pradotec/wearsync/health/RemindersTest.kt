package com.pradotec.wearsync.health

import com.pradotec.wearsync.protocol.Quantity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.ZoneOffset

private const val MINUTE = 60_000L
private const val HOUR = 60 * MINUTE

class RemindersTest {
    private val zone = ZoneOffset.UTC
    private val stand = listOf(HealthReminder.Stand)
    private fun beats(fromMin: Long, toMin: Long, bpm: Double) = (fromMin..toMin).map { Quantity(it * MINUTE, it * MINUTE, bpm) }
    private fun walk(endMs: Long, steps: Double = 60.0) = listOf(Quantity(endMs - MINUTE, endMs, steps))
    private fun reminders(startMs: Long = 0, settings: ReminderSettings) = Reminders(startMs).also { it.settings = settings }

    @Test
    fun `nothing happens unless it is turned on`() {
        val off = reminders(settings = ReminderSettings())
        assertNull(off.nextMs(12 * HOUR, zone))
        assertEquals(emptyList<HealthReminder>(), off.due(12 * HOUR, zone, idle = false))
        assertNull(off.onHeartBeats(beats(700, 720, 180.0), 720 * MINUTE))
    }

    @Test
    fun `an hour without walking reminds, and walking starts it again`() {
        val sitting = reminders(10 * HOUR, ReminderSettings(stand = true))
        assertEquals(11 * HOUR, sitting.nextMs(10 * HOUR, zone))
        sitting.onSteps(walk(10 * HOUR + 30 * MINUTE))
        assertEquals(emptyList<HealthReminder>(), sitting.due(11 * HOUR, zone, idle = false))
        assertEquals(11 * HOUR + 30 * MINUTE, sitting.nextMs(11 * HOUR, zone))
        sitting.onSteps(walk(11 * HOUR + 10 * MINUTE, steps = 12.0)) // not a break
        assertEquals(stand, sitting.due(11 * HOUR + 30 * MINUTE, zone, idle = false))
        assertEquals(emptyList<HealthReminder>(), sitting.due(11 * HOUR + 31 * MINUTE, zone, idle = false))
    }

    @Test
    fun `a watch that nobody wears reminds only once`() {
        val table = reminders(10 * HOUR, ReminderSettings(stand = true))
        assertEquals(stand, table.due(11 * HOUR, zone, idle = false))
        assertEquals(emptyList<HealthReminder>(), table.due(12 * HOUR, zone, idle = false))
        table.onHeartBeats(beats(13 * 60 - 5, 13 * 60 - 5, 70.0), 13 * HOUR)
        assertEquals(stand, table.due(13 * HOUR, zone, idle = false))
    }

    @Test
    fun `nights, sleep and workouts are left in peace`() {
        val quiet = reminders(20 * HOUR + 30 * MINUTE, ReminderSettings(stand = true))
        assertEquals(24 * HOUR + 9 * HOUR, quiet.nextMs(20 * HOUR + 30 * MINUTE, zone))
        assertEquals(emptyList<HealthReminder>(), quiet.due(22 * HOUR, zone, idle = false))
        assertEquals(33 * HOUR, quiet.nextMs(26 * HOUR, zone))
        assertEquals(emptyList<HealthReminder>(), quiet.due(34 * HOUR, zone, idle = true))
        assertEquals(35 * HOUR, quiet.nextMs(34 * HOUR, zone))
    }

    @Test
    fun `breathing comes once a day, at its hour`() {
        val breathe = reminders(8 * HOUR, ReminderSettings(breatheAt = 15))
        assertEquals(15 * HOUR, breathe.nextMs(8 * HOUR, zone))
        assertEquals(emptyList<HealthReminder>(), breathe.due(15 * HOUR, zone, idle = true))
        assertEquals(15 * HOUR + 10 * MINUTE, breathe.nextMs(15 * HOUR, zone))
        assertEquals(listOf(HealthReminder.Breathe), breathe.due(15 * HOUR + 10 * MINUTE, zone, idle = false))
        assertEquals(39 * HOUR, breathe.nextMs(15 * HOUR + 10 * MINUTE, zone))
        assertEquals(emptyList<HealthReminder>(), breathe.due(15 * HOUR + 20 * MINUTE, zone, idle = false))
    }

    @Test
    fun `a fast heart at rest warns after ten minutes, at most once an hour`() {
        val heart = reminders(settings = ReminderSettings(heartRateAbove = 120))
        assertNull(heart.onHeartBeats(beats(100, 109, 125.0), 109 * MINUTE))
        assertEquals(HealthReminder.HighHeartRate(125), heart.onHeartBeats(beats(110, 110, 125.0), 110 * MINUTE))
        assertNull(heart.onHeartBeats(beats(111, 160, 125.0), 160 * MINUTE))
        assertNotNull(heart.onHeartBeats(beats(161, 171, 125.0), 171 * MINUTE))
    }

    @Test
    fun `movement, a normal beat, gaps and late news do not warn`() {
        val settings = ReminderSettings(heartRateAbove = 120)
        val walking = reminders(settings = settings)
        walking.onSteps(walk(105 * MINUTE, steps = 5.0))
        assertNull(walking.onHeartBeats(beats(100, 120, 130.0), 120 * MINUTE))
        assertNotNull(walking.onHeartBeats(beats(121, 125, 130.0), 125 * MINUTE))

        val normal = reminders(settings = settings)
        assertNull(normal.onHeartBeats(beats(100, 106, 130.0) + beats(107, 107, 90.0) + beats(108, 115, 130.0), 115 * MINUTE))
        val gap = reminders(settings = settings)
        assertNull(gap.onHeartBeats(beats(100, 105, 130.0) + beats(130, 133, 130.0), 133 * MINUTE))
        val late = reminders(settings = settings)
        assertNull(late.onHeartBeats(beats(100, 120, 130.0), 200 * MINUTE))
    }
}
