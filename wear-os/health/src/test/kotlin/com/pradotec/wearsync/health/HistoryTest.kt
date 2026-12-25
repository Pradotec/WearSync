package com.pradotec.wearsync.health

import com.pradotec.wearsync.protocol.Quantity
import com.pradotec.wearsync.protocol.RecordedWorkout
import com.pradotec.wearsync.protocol.WorkoutActivity
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class HistoryTest {
    private val today = LocalDate.of(2026, 12, 24)

    @Test
    fun `keeps the last seven measured days, each once`() {
        var history = History()
        for (ago in 9L downTo 0L) history = history.with(DayActivity(today.minusDays(ago), steps = if (ago == 3L) 0 else 1_000 + ago))
        history = history.with(DayActivity(today, steps = 5_000, activeMs = 150_000))
        assertEquals(listOf(0L, 1, 2, 4, 5, 6, 7).map(today::minusDays), history.days.map { it.date })
        assertEquals(DaySummary(today, 5_000, 2, 0), history.days.first())
    }

    @Test
    fun `sums up workouts and survives storage`() {
        fun workout(startMs: Long, beats: List<Quantity> = emptyList()) = RecordedWorkout(
            "id", WorkoutActivity.RUNNING, false, startMs, startMs + 60_000,
            energy = listOf(Quantity(startMs, startMs + 9, 10.6)), distance = listOf(Quantity(startMs, startMs + 9, 120.0), Quantity(startMs + 9, startMs + 20, 80.0)),
            heartRate = beats,
        )
        val history = History().with(DayActivity(today, steps = 9)).with(workout(1_000)).with(workout(90_000, listOf(Quantity(1, 1, 100.0), Quantity(2, 2, 121.0))))
        assertEquals(
            listOf(WorkoutSummary(90_000, WorkoutActivity.RUNNING, 60_000, 200, 10, 110), WorkoutSummary(1_000, WorkoutActivity.RUNNING, 60_000, 200, 10, 0)),
            history.workouts,
        )
        assertEquals(history, History.decode(history.encode()))
        val detailed = History().with(workout(5), listOf(Split(1, 1_000, 300_000), Split(3, 1_000, 290_000)), listOf(0, 9_000, 0, 0, 1_000))
        assertEquals(detailed, History.decode(detailed.encode()))
        // As version 0.12 wrote it, without the details.
        assertEquals(history, History.decode(history.encode().dropLast(2 * history.workouts.size).toByteArray()))
        assertEquals(20, (1L..30).fold(History()) { all, i -> all.with(workout(i)) }.workouts.size)
    }
}
