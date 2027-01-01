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

    @Test
    fun `the clock of the watch is compared to that of the iPhone`() {
        val zone = java.time.ZoneId.of("Europe/Paris")
        val now = 1_800_000_000_000
        fun verdict(gapMs: Long, offset: Int) = ClockCheck.verdict(com.pradotec.wearsync.protocol.PhoneClock(now + gapMs, offset), now, zone)
        assertEquals(ClockCheck.Verdict.RIGHT, verdict(-3_000, 3_600))
        assertEquals(ClockCheck.Verdict.TIME, verdict(-100_000, 3_600))
        assertEquals(ClockCheck.Verdict.ZONE, verdict(0, 0))
        assertEquals(ClockCheck.Verdict.ZONE, verdict(0, Int.MAX_VALUE))
    }

    @Test
    fun `water starts again each day`() {
        val monday = java.time.LocalDate.of(2026, 12, 28)
        val drunk = Water().plus(200, monday).plus(330, monday)
        assertEquals(530, drunk.today(monday))
        assertEquals(0, drunk.today(monday.plusDays(1)))
        assertEquals(200, drunk.plus(200, monday.plusDays(1)).millilitres)
    }

    /** The repository ignores such files, except this one. */
    @Test
    fun `the watch face is in the app, with its token`() {
        for (face in FaceDesign.entries) assertEquals("PK", java.io.File("src/main/assets/faces/${face.id}.apk").readBytes().take(2).toByteArray().decodeToString())
        assertEquals(true, java.io.File("src/main/res/values/watch_face.xml").readText().contains(Regex(">[A-Za-z0-9+/=]{40,}:[A-Za-z0-9+/=]+<")))
    }
}
