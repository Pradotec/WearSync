package com.pradotec.wearsync.health

import com.pradotec.wearsync.protocol.Quantity

/**
 * Notices from the steps alone that the wearer has been walking or running for a while, to offer to record it.
 * Cycling makes no steps, so it goes unnoticed. Times are wall clock milliseconds.
 */
internal class ActivityDetector {
    private var recent = emptyList<Quantity>()
    private var lastEffortMs = Long.MIN_VALUE / 2

    /** [recording]: a workout is under way. Says something once per outing. */
    fun onSteps(items: List<Quantity>, nowMs: Long, recording: Boolean): HealthReminder.Exercise? {
        recent = (recent + items.filter { it.value > 0 && it.endMs <= nowMs + MINUTE }).sortedBy { it.endMs }
        val end = recent.lastOrNull()?.endMs ?: return null
        recent = recent.filter { it.endMs > end - WALK_MS }
        val running = steps(end - RUN_MS, end) >= RUN_STEPS
        if (!running && steps(end - WALK_MS, end) < WALK_STEPS) return null
        val again = end - lastEffortMs > PAUSE_MS
        lastEffortMs = maxOf(lastEffortMs, end)
        // Measurements may be delivered late: the outing may be over.
        return if (again && !recording && nowMs - end <= LATE_MS) HealthReminder.Exercise(running) else null
    }

    /** The share of each measurement within these times, without the bursts that no legs can make. */
    private fun steps(fromMs: Long, toMs: Long) = recent.sumOf {
        val duration = maxOf(it.endMs - it.startMs, 1_000L)
        val inside = (minOf(it.endMs, toMs) - maxOf(it.endMs - duration, fromMs)).coerceAtLeast(0)
        minOf(it.value / duration, MAX_PER_MS) * inside
    }

    private companion object {
        const val MINUTE = 60_000L
        const val WALK_MS = 10 * MINUTE
        const val WALK_STEPS = 850
        const val RUN_MS = 5 * MINUTE
        const val RUN_STEPS = 700
        const val PAUSE_MS = 20 * MINUTE
        const val LATE_MS = 5 * MINUTE
        const val MAX_PER_MS = 240.0 / MINUTE
    }
}
