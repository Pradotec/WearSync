package com.pradotec.wearsync.health

import com.pradotec.wearsync.protocol.Quantity
import java.time.Instant
import java.time.ZoneId

/** What the user turned on. Everything is off at first. */
data class ReminderSettings(
    val stand: Boolean = false,
    /** Hour of the day of the breathing session. */
    val breatheAt: Int? = null,
    /** Beats per minute at rest from which to warn. */
    val heartRateAbove: Int? = null,
    /** Offer to record a walk or a run that goes on. */
    val workouts: Boolean = false,
) {
    companion object {
        val HEART_RATES = 100..150 step 10
        val BREATHE_HOURS = 8..21
    }
}

sealed interface HealthReminder {
    data object Stand : HealthReminder
    data object Breathe : HealthReminder
    data class HighHeartRate(val bpm: Int) : HealthReminder
    data class Exercise(val running: Boolean) : HealthReminder
}

/**
 * Decides when to remind. It only looks at what was measured: these are habits, not medical advice.
 * Times are wall clock milliseconds. After a restart of the app, sitting time counts from zero.
 */
internal class Reminders(startMs: Long) {
    var settings = ReminderSettings()
        set(value) {
            if (value.heartRateAbove != field.heartRateAbove) highSinceMs = null
            if (value.breatheAt != field.breatheAt) breathedOn = null
            field = value
        }

    private var sittingSinceMs = startMs
    private var remindedSitting = false
    private var beatAtMs = 0L
    private var recentSteps = emptyList<Quantity>()

    private var movedAtMs = 0L
    private var highSinceMs: Long? = null
    private var highSamples = 0
    private var warnedAtMs = Long.MIN_VALUE / 2
    private var breathedOn: Long? = null

    fun onSteps(items: List<Quantity>) {
        val steps = items.filter { it.value > 0 }
        if (steps.isEmpty()) return
        recentSteps = (recentSteps + steps).sortedBy { it.endMs }.let { all -> all.filter { it.endMs > all.last().endMs - WALK_MS } }
        val end = recentSteps.last().endMs
        movedAtMs = maxOf(movedAtMs, end)
        // A few steps to a drawer are not a break.
        if (recentSteps.sumOf { it.value } >= WALK_STEPS) onMoved(end)
    }

    /** Walking, or a workout, until [untilMs]. */
    fun onMoved(untilMs: Long) {
        movedAtMs = maxOf(movedAtMs, untilMs)
        if (untilMs > sittingSinceMs) {
            sittingSinceMs = untilMs
            remindedSitting = false
        }
    }

    /** Give the steps of the same delivery first: a heart that beats fast after walking is no surprise. */
    fun onHeartBeats(beats: List<Quantity>, nowMs: Long): HealthReminder.HighHeartRate? {
        val threshold = settings.heartRateAbove
        for (beat in beats.sortedBy { it.startMs }) {
            val at = beat.startMs
            val gap = at - beatAtMs
            beatAtMs = maxOf(beatAtMs, at)
            if (threshold == null || beat.value < threshold || at < movedAtMs + REST_MS) {
                highSinceMs = null
                continue
            }
            if (highSinceMs == null || gap > MAX_GAP_MS) {
                highSinceMs = at
                highSamples = 0
            }
            highSamples++
        }
        val since = highSinceMs ?: return null
        val last = beats.maxByOrNull { it.startMs } ?: return null
        val lasted = last.startMs - since >= REST_MS && highSamples >= MIN_SAMPLES
        // Measurements may be delivered late: a warning about the past would only confuse.
        if (!lasted || nowMs - last.startMs > MAX_GAP_MS || nowMs - warnedAtMs < WARN_AGAIN_MS) return null
        warnedAtMs = nowMs
        return HealthReminder.HighHeartRate(last.value.toInt())
    }

    /** [idle]: nobody to remind, as during sleep, on the charger or in a workout. */
    fun due(nowMs: Long, zone: ZoneId, idle: Boolean): List<HealthReminder> = buildList {
        val now = Instant.ofEpochMilli(nowMs).atZone(zone)
        val today = now.toLocalDate().toEpochDay()
        if (idle) onMoved(nowMs)
        if (settings.breatheAt == now.hour && breathedOn != today && !idle) {
            breathedOn = today
            add(HealthReminder.Breathe)
        }
        if (!settings.stand || idle || now.hour !in DAY || nowMs - sittingSinceMs < SITTING_MS) return@buildList
        // A watch left on a table counts no steps either. Without a recent heartbeat, one reminder is enough.
        if (!remindedSitting || nowMs - beatAtMs < WORN_MS) add(HealthReminder.Stand)
        remindedSitting = true
        sittingSinceMs = nowMs
    }

    /** When to call [due] next, so that the watch can sleep until then. */
    fun nextMs(nowMs: Long, zone: ZoneId): Long? {
        val now = Instant.ofEpochMilli(nowMs).atZone(zone)
        fun at(hour: Int, days: Long) = now.toLocalDate().plusDays(days).atTime(hour, 0).atZone(zone).toInstant().toEpochMilli()
        val stand = if (!settings.stand) null else {
            val due = maxOf(sittingSinceMs + SITTING_MS, nowMs + MIN_WAIT_MS)
            val hour = Instant.ofEpochMilli(due).atZone(zone).hour
            when {
                hour in DAY -> due
                hour < DAY.first && due < at(DAY.first, 0) -> at(DAY.first, 0)
                else -> at(DAY.first, 1)
            }
        }
        val breathe = settings.breatheAt?.let { hour ->
            when {
                now.hour < hour -> at(hour, 0)
                // Asleep, on the charger or busy: again a little later in the same hour.
                now.hour == hour && breathedOn != now.toLocalDate().toEpochDay() -> nowMs + RETRY_MS
                else -> at(hour, 1)
            }
        }
        return listOfNotNull(stand, breathe).minOrNull()
    }

    private companion object {
        const val MINUTE = 60_000L
        const val SITTING_MS = 60 * MINUTE
        const val WALK_MS = 5 * MINUTE
        const val WALK_STEPS = 50
        const val WORN_MS = 30 * MINUTE
        const val REST_MS = 10 * MINUTE
        const val MAX_GAP_MS = 10 * MINUTE
        const val MIN_SAMPLES = 3
        const val WARN_AGAIN_MS = 60 * MINUTE
        const val MIN_WAIT_MS = MINUTE
        const val RETRY_MS = 10 * MINUTE
        val DAY = 9..20
    }
}
