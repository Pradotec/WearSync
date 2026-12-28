package com.pradotec.wearsync.health

import com.pradotec.wearsync.protocol.ByteReader
import com.pradotec.wearsync.protocol.ByteWriter
import com.pradotec.wearsync.protocol.RecordedWorkout
import com.pradotec.wearsync.protocol.WorkoutActivity
import java.time.LocalDate

data class DaySummary(val date: LocalDate, val steps: Long, val activeMinutes: Int, val hours: Int)

/** What the watch keeps of a workout to show it. The whole goes to Apple Health. */
data class WorkoutSummary(
    val startMs: Long,
    val activity: WorkoutActivity,
    val activeMs: Long,
    /** 0 when it was not measured, as for the next two. */
    val metres: Long,
    val kilocalories: Int,
    val heartRate: Int,
    val splits: List<Split> = emptyList(),
    /** See [WorkoutState.zoneMs]. */
    val zoneMs: List<Long> = emptyList(),
)

/** The last days and workouts, most recent first. */
data class History(val days: List<DaySummary> = emptyList(), val workouts: List<WorkoutSummary> = emptyList()) {
    /** Days on which nothing was measured are left out, not shown as zero. */
    fun with(day: DayActivity): History {
        if (day.steps == 0L && day.activeMs == 0L) return this
        val summary = DaySummary(day.date, day.steps, day.activeMinutes, day.hours)
        return copy(days = (days.filter { it.date != day.date } + summary).sortedByDescending { it.date }.take(KEPT))
    }

    /** Mean of the days measured in the [count] days before [today], which is not over; null with less than three. */
    fun averageSteps(today: LocalDate, count: Int): Long? =
        days.filter { it.date < today && it.date >= today.minusDays(count.toLong()) }.takeIf { it.size >= 3 }?.map { it.steps }?.average()?.toLong()

    fun with(workout: RecordedWorkout, splits: List<Split> = emptyList(), zoneMs: List<Long> = emptyList()): History {
        val summary = WorkoutSummary(
            workout.startMs, workout.activity, workout.activeMs, workout.distance.sumOf { it.value }.toLong(),
            workout.energy.sumOf { it.value }.toInt(), if (workout.heartRate.isEmpty()) 0 else workout.heartRate.map { it.value }.average().toInt(),
            splits.take(SPLITS), zoneMs,
        )
        return copy(workouts = (workouts.filter { it.startMs != workout.startMs } + summary).sortedByDescending { it.startMs }.take(WORKOUTS))
    }

    fun encode(): ByteArray = ByteWriter().apply {
        u8(days.size)
        days.forEach { u32(it.date.toEpochDay()).u32(it.steps).u16(it.activeMinutes).u8(it.hours) }
        u8(workouts.size)
        workouts.forEach { u64(it.startMs).u8(it.activity.ordinal).u64(it.activeMs).u32(it.metres).u32(it.kilocalories.toLong()).u16(it.heartRate) }
        // Since 0.13.
        workouts.forEach { workout ->
            u8(workout.splits.size)
            workout.splits.forEach { u16(it.number).u16(it.metres).u32(it.activeMs) }
            u8(workout.zoneMs.size)
            workout.zoneMs.forEach { u32(it) }
        }
    }.toByteArray()

    companion object {
        /** Shown day by day. */
        const val DAYS = 7
        private const val KEPT = 90
        private const val WORKOUTS = 20
        private const val SPLITS = 200

        fun decode(bytes: ByteArray): History = ByteReader(bytes).run {
            val days = List(u8()) { DaySummary(LocalDate.ofEpochDay(u32()), u32(), u16(), u8()) }
            val workouts = List(u8()) {
                WorkoutSummary(u64(), u8().let { WorkoutActivity.entries.getOrElse(it) { WorkoutActivity.OTHER } }, u64(), u32(), u32().toInt(), u16())
            }
            if (remaining == 0) return History(days, workouts)
            History(days, workouts.map { workout -> workout.copy(splits = List(u8()) { Split(u16(), u16(), u32()) }, zoneMs = List(u8()) { u32() }) })
        }
    }
}
