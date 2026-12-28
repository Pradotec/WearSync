package com.pradotec.wearsync.health

import com.pradotec.wearsync.protocol.Quantity
import com.pradotec.wearsync.protocol.SleepSegment
import com.pradotec.wearsync.protocol.SleepSession
import com.pradotec.wearsync.protocol.SleepStage

/**
 * Health Services may report the heart rate every second and steps every few seconds, which would drain
 * the battery over Bluetooth and flood Apple Health. These reducers only select or add up what was
 * measured: they never average, interpolate or fill gaps.
 */
internal class SampleThinner(private val intervalMs: Long = 60_000) {
    private companion object { const val BACK = 60 }

    private var lastSlot = Long.MIN_VALUE

    /** Keeps the first real sample of each interval. */
    fun reduce(samples: List<Quantity>): List<Quantity> = samples.sortedBy { it.startMs }.filter {
        val slot = it.startMs / intervalMs
        // The clock of the watch was put back.
        if (slot < lastSlot - BACK) lastSlot = Long.MIN_VALUE
        (slot > lastSlot).also { keep -> if (keep) lastSlot = slot }
    }
}

/** Adds up increments (steps, distance, floors) that belong to the same few minutes. */
internal class IncrementSummer(private val intervalMs: Long = 300_000) {
    private var open: Quantity? = null

    /** The sum that may still grow. */
    val current: Quantity? get() = open

    /** Returns the sums that can no longer change. */
    fun add(increments: List<Quantity>): List<Quantity> = buildList {
        increments.filter { it.value > 0 && it.endMs >= it.startMs }.sortedBy { it.startMs }.forEach { next ->
            val current = open
            open = if (current != null && current.startMs / intervalMs == next.startMs / intervalMs) {
                Quantity(current.startMs, maxOf(current.endMs, next.endMs), current.value + next.value)
            } else {
                current?.let(::add)
                next
            }
        }
    }

    /** Closes the current sum once its interval is over, or at once when [force]d. */
    fun flush(nowMs: Long, force: Boolean = false): Quantity? =
        open?.takeIf { force || nowMs / intervalMs > it.startMs / intervalMs }?.also { open = null }
}

/**
 * Derives sleep periods from the system's own asleep/awake state. The state survives restarts through
 * [State]. If the watch switches off during the night, sleep ends at the last sign of life: the time it
 * was off is unknown and is not reported as sleep.
 */
internal class SleepTracker(private val load: () -> State, private val save: (State) -> Unit) {
    data class State(val asleepSinceMs: Long? = null, val lastSeenMs: Long = 0)

    fun onState(asleep: Boolean, changedAtMs: Long): SleepSession? {
        val state = load()
        val since = state.asleepSinceMs
        if (asleep) {
            save(State(since ?: changedAtMs, maxOf(state.lastSeenMs, changedAtMs)))
            return null
        }
        save(State(null, maxOf(state.lastSeenMs, changedAtMs)))
        return since?.let { session(it, changedAtMs) }
    }

    /** Any measurement proves that the watch was still running. */
    fun onSignOfLife(atMs: Long) {
        val state = load()
        if (state.asleepSinceMs != null && atMs > state.lastSeenMs) save(state.copy(lastSeenMs = atMs))
    }

    fun onInterrupted(): SleepSession? {
        val state = load()
        val since = state.asleepSinceMs ?: return null
        save(State(null, state.lastSeenMs))
        return session(since, state.lastSeenMs)
    }

    private fun session(startMs: Long, endMs: Long): SleepSession? {
        if (endMs - startMs !in MIN_MS..MAX_MS) return null
        return SleepSession("state-$startMs", 0, detailed = false, listOf(SleepSegment(SleepStage.ASLEEP, startMs, endMs)))
    }

    private companion object {
        const val MIN_MS = 60_000L
        const val MAX_MS = 24 * 3_600_000L
    }
}
