package com.pradotec.wearsync.health

import com.pradotec.wearsync.protocol.ByteReader
import com.pradotec.wearsync.protocol.ByteWriter
import com.pradotec.wearsync.protocol.Quantity
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** What to reach every day. */
data class Goals(val steps: Int = 8_000, val activeMinutes: Int = 30, val hours: Int = 10)

/**
 * One day of movement, for the three rings. These are WearSync's own measures, not Apple's:
 * - steps, as the watch counts them;
 * - active time: at least 100 steps a minute, the usual threshold of brisk walking, or a recorded workout;
 * - hours with at least 250 steps.
 */
data class DayActivity(
    val date: LocalDate,
    val steps: Long = 0,
    val activeMs: Long = 0,
    val hourSteps: List<Int> = List(24) { 0 },
) {
    val activeMinutes: Int get() = (activeMs / 60_000).toInt()
    val hours: Int get() = hourSteps.count { it >= HOUR_STEPS }

    fun on(today: LocalDate) = if (date == today) this else DayActivity(today)

    /** [countsAsActive] is false for steps taken during a recorded workout, whose whole duration counts already. */
    fun withSteps(items: List<Quantity>, zone: ZoneId, countsAsActive: (Quantity) -> Boolean): DayActivity {
        val hours = hourSteps.toMutableList()
        var added = 0L
        var active = activeMs
        for (item in items) {
            val end = Instant.ofEpochMilli(item.endMs).atZone(zone)
            if (end.toLocalDate() != date || item.value <= 0) continue
            added += item.value.toLong()
            hours[end.hour] += item.value.toInt()
            val duration = item.endMs - item.startMs
            if (duration > 0 && item.value * 60_000 / duration >= BRISK && countsAsActive(item)) active += duration
        }
        return copy(steps = steps + added, activeMs = active, hourSteps = hours)
    }

    /** The system's own total, which also has the steps from before WearSync was installed. */
    fun withTotal(total: Quantity, zone: ZoneId): DayActivity =
        if (Instant.ofEpochMilli(total.endMs).atZone(zone).toLocalDate() == date) copy(steps = maxOf(steps, total.value.toLong())) else this

    fun encode(): ByteArray = ByteWriter().u32(date.toEpochDay()).u32(steps).u64(activeMs).apply { hourSteps.forEach { u32(it.toLong()) } }.toByteArray()

    companion object {
        private const val BRISK = 100
        private const val HOUR_STEPS = 250

        fun decode(bytes: ByteArray) = ByteReader(bytes).run {
            DayActivity(LocalDate.ofEpochDay(u32()), u32(), u64(), List(24) { u32().toInt() })
        }
    }
}
