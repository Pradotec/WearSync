package com.pradotec.wearsync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.random.Random

class ClockTest {
    private val paris = ZoneId.of("Europe/Paris")
    private fun at(month: Int, day: Int, hour: Int, minute: Int = 0) = LocalDateTime.of(2026, month, day, hour, minute).atZone(paris).toInstant().toEpochMilli()

    @Test
    fun `an alarm rings the next time, on its days`() {
        val once = Alarm(1, 7 * 60)
        assertEquals(at(12, 28, 7), once.next(at(12, 28, 6), paris))
        assertEquals(at(12, 29, 7), once.next(at(12, 28, 7), paris))
        assertNull(once.copy(enabled = false).next(at(12, 28, 6), paris))
        // 28 December 2026 is a Monday.
        assertEquals(at(12, 28, 7), once.copy(days = setOf(DayOfWeek.MONDAY)).next(at(12, 22, 8), paris))
        assertEquals(at(12, 28, 7) + 7 * 86_400_000L, once.copy(days = setOf(DayOfWeek.MONDAY)).next(at(12, 28, 7), paris))
    }

    @Test
    fun `an alarm keeps its hour when daylight saving changes`() {
        val alarm = Alarm(1, 7 * 60, DayOfWeek.entries.toSet())
        assertEquals(at(3, 29, 7), alarm.next(at(3, 28, 7), paris))
        assertEquals(at(3, 29, 7) - at(3, 28, 7), 23 * 3_600_000L)
        // 2:30 does not exist that night.
        assertEquals(at(3, 29, 3, 30), Alarm(2, 150).next(at(3, 29, 1), paris))
    }

    @Test
    fun `what is due rings once`() {
        val now = at(12, 28, 7)
        val state = ClockState(alarms = listOf(Alarm(1, 420), Alarm(2, 420, setOf(DayOfWeek.MONDAY))), checkedMs = now - 60_000).tick(now, paris)
        assertEquals(Ring(0, 420), state.ringing)
        assertEquals(listOf(false, true), state.alarms.map { it.enabled })
        assertNull(state.copy(ringing = null).tick(now + 1_000, paris).ringing)
        val timer = ClockState(timers = listOf(Countdown(1, 5_000, now, 5_000), Countdown(2, 9_000, now + 4_000, 9_000)), checkedMs = now - 5_000)
        assertEquals(now, timer.nextMs(paris))
        assertEquals(listOf(2), timer.tick(now, paris).timers.map { it.id })
    }

    @Test
    fun `what is long past does not ring, nor twice when the clock goes back`() {
        val now = at(12, 28, 12)
        val off = ClockState(alarms = listOf(Alarm(1, 420)), timers = listOf(Countdown(1, 5_000, now - 3_600_000, 5_000)), checkedMs = now - 86_400_000).tick(now, paris)
        assertNull(off.ringing)
        assertEquals(Ring(5_000, null), off.missed)
        assertEquals(false, off.alarms.single().enabled)
        val back = ClockState(alarms = listOf(Alarm(1, 420, DayOfWeek.entries.toSet())), checkedMs = now).tick(at(12, 28, 6, 59), paris)
        assertNull(back.ringing)
        assertEquals(at(12, 28, 7), back.nextMs(paris))
    }

    @Test
    fun `it is read back as it was written`() {
        val state = ClockState(
            listOf(Alarm(3, 1_439, setOf(DayOfWeek.SUNDAY, DayOfWeek.TUESDAY), false)), listOf(Countdown(1, 60_000, null, 12_345), Countdown(2, 60_000, 99_999_999, 60_000, 420)),
            listOf("Asia/Tokyo"), sound = false, checkedMs = 42,
        )
        assertEquals(state, ClockState.decode(state.encode()))
    }

    /** Months of random days: every daily alarm rings exactly once a day, however irregular the checks. */
    @Test
    fun `no alarm is lost or doubled`() {
        val random = Random(7)
        var state = ClockState(alarms = listOf(Alarm(1, 420, DayOfWeek.entries.toSet())), checkedMs = at(1, 1, 0))
        var rung = 0
        repeat(360) {
            while (true) {
                val next = state.nextMs(paris)!!
                val now = if (random.nextBoolean()) next + random.nextLong(500) else minOf(next - 1, state.checkedMs + random.nextLong(1, 40_000_000))
                if (now <= state.checkedMs) { state = state.copy(checkedMs = state.checkedMs); if (next - state.checkedMs <= 1) state = state.tick(next, paris) }
                else state = state.tick(now, paris)
                if (state.ringing != null) break
            }
            state = state.copy(ringing = null)
            rung++
        }
        val days = java.time.Duration.ofMillis(state.checkedMs - at(1, 1, 0)).toDays()
        assertEquals(rung.toLong(), days + 1)
    }

    @Test
    fun `the calculator counts as on paper`() {
        fun type(keys: String) = keys.fold("", Calculator::type)
        assertEquals("0,3", Calculator.solve(type("0,1+0,2")))
        assertEquals("14", Calculator.solve(type("2+3×4")))
        assertEquals("0,3333333333", Calculator.solve(type("1÷3")))
        assertEquals("−4", Calculator.solve(type("−8÷2")))
        assertEquals("7", Calculator.solve(type("7+")))
        assertNull(Calculator.solve(type("5÷0")))
        assertNull(Calculator.solve(""))
        assertEquals("3×", type("3+×"))
        assertEquals("0,5", type(",,5"))
        repeat(20_000) { seed ->
            val random = Random(seed)
            Calculator.solve(type(String(CharArray(random.nextInt(30)) { "0123456789,+−×÷".random(random) })))
        }
    }
}
