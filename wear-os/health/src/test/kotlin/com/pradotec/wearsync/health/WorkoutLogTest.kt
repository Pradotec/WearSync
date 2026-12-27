package com.pradotec.wearsync.health

import com.pradotec.wearsync.protocol.Pause
import com.pradotec.wearsync.protocol.Quantity
import com.pradotec.wearsync.protocol.RecordedWorkout
import com.pradotec.wearsync.protocol.TrackPoint
import com.pradotec.wearsync.protocol.WorkoutActivity
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class WorkoutLogTest {
    private val start = 1_800_000_000_000L
    private fun log() = WorkoutLog(RecordedWorkout("w", WorkoutActivity.RUNNING, false, start, start))
    private fun part(from: Long, to: Long, value: Double) = Quantity(start + from, start + to, value)

    @Test
    fun `adds up, selects, and goes on after a restart`() {
        val first = log()
        first.onDistance(List(90) { part(it * 1_000L, it * 1_000L + 1_000, 3.0) })
        first.onHeartRate(List(10) { part(it * 1_000L, it * 1_000L, 120.0 + it) } + part(9_500, 9_500, 0.0))
        first.onAscent(12.5)
        first.onAscent(-3.0)
        val second = WorkoutLog(RecordedWorkout.decode(first.build(start + 90_000).encode()))
        second.onAscent(2.0)
        assertEquals(14.5, second.build(start + 91_000).ascentMetres, 0.01)
        second.onDistance(listOf(part(90_000, 91_000, 3.0)))
        val done = second.build(start + 91_000)
        assertEquals(273.0, done.distance.sumOf { it.value }, 0.01)
        assertEquals(273.0, second.distanceMetres, 0.01)
        assertEquals(listOf(120.0, 125.0), done.heartRate.map { it.value })
    }

    @Test
    fun `pauses do not count, even the one at the end`() {
        val log = log()
        log.onPaused(start + 10_000)
        log.onPaused(start + 11_000)
        log.onResumed(start + 20_000)
        log.onResumed(start + 21_000)
        log.onPaused(start + 60_000)
        val done = log.build(start + 100_000)
        assertEquals(listOf(Pause(start + 10_000, start + 20_000), Pause(start + 60_000, start + 100_000)), done.pauses)
        assertEquals(50_000, done.activeMs)
    }

    @Test
    fun `vague places are left out`() {
        val log = log()
        log.onRoute(listOf(TrackPoint(start, 1.0, 1.0, 0f, 200f), TrackPoint(start + 1_000, 1.0, 1.0, 0f, 5f), TrackPoint(start + 2_000, 1.0, 1.0, 0f, 5f), TrackPoint(start + 4_000, 1.0, 1.0, 0f, 5f)))
        assertEquals(listOf(start + 1_000, start + 4_000), log.build(start + 5_000).route.map { it.atMs })
    }

    @Test
    fun `a day counts brisk minutes and moving hours`() {
        val date = LocalDate.of(2026, 12, 23)
        val nine = date.atTime(9, 0).toInstant(ZoneOffset.UTC).toEpochMilli()
        val brisk = Quantity(nine, nine + 180_000, 360.0)
        val slow = Quantity(nine + 3_600_000, nine + 4_200_000, 100.0)
        val yesterday = Quantity(nine - 86_400_000, nine - 86_300_000, 500.0)
        val day = DayActivity(date).withSteps(listOf(brisk, slow, yesterday), ZoneOffset.UTC, emptyList())
        assertEquals(460, day.steps)
        assertEquals(3 to 1, day.activeMinutes to day.hours)
        assertEquals(1, DayActivity(date).withSteps(listOf(brisk), ZoneOffset.UTC, listOf(nine + 60_000..Long.MAX_VALUE)).activeMinutes)
        assertEquals("overlapping measurements", 3, DayActivity(date).withSteps(listOf(brisk, brisk), ZoneOffset.UTC, emptyList()).activeMinutes)
        assertEquals(2_000, day.withTotal(Quantity(nine, nine + 5_000_000, 2_000.0), ZoneOffset.UTC).steps)
        assertEquals(day, DayActivity.decode(day.encode()))
        assertEquals(0, day.on(date.plusDays(1)).steps)
    }
}
