package com.pradotec.wearsync

import com.pradotec.wearsync.LowBattery.Change
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneOffset

class EverydayTest {
    @Test
    fun `a low battery warns once, until it is charged`() {
        val battery = LowBattery()
        assertEquals(Change.NONE, battery.update(null, charging = false))
        assertEquals(Change.NONE, battery.update(21, charging = false))
        assertEquals(Change.WARN, battery.update(20, charging = false))
        assertEquals(Change.NONE, battery.update(19, charging = false))
        assertEquals(Change.NONE, battery.update(22, charging = false))
        assertEquals(Change.CLEAR, battery.update(18, charging = true))
        assertEquals(Change.NONE, battery.update(19, charging = true))
        assertEquals(Change.WARN, battery.update(19, charging = false))
        assertEquals(Change.CLEAR, battery.update(25, charging = false))
    }

    @Test
    fun `reminder times are always ahead`() {
        fun at(day: Int, hour: Int, minute: Int = 0) = LocalDateTime.of(2026, 12, day, hour, minute).toInstant(ZoneOffset.UTC).toEpochMilli()
        fun times(now: Long) = ReminderTime.entries.associateWith { it.at(now, ZoneOffset.UTC) }
        assertEquals(
            mapOf(ReminderTime.IN_AN_HOUR to at(24, 11, 20), ReminderTime.TONIGHT to at(24, 19), ReminderTime.TOMORROW to at(25, 9), ReminderTime.NO_DATE to 0L),
            times(at(24, 10, 20)),
        )
        assertEquals(null, times(at(24, 19))[ReminderTime.TONIGHT])
        assertEquals(at(25, 0, 30), times(at(24, 23, 30))[ReminderTime.IN_AN_HOUR])
    }
}
