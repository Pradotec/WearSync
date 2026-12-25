package com.pradotec.wearsync.health

import com.pradotec.wearsync.protocol.Quantity

/** One stretch of [metres], the [number]th from the start, and the active time it took. */
data class Split(val number: Int, val metres: Int, val activeMs: Long)

/**
 * Times each stretch of [metres]. The moment a boundary is crossed is estimated between two measurements.
 * After a restart of the app, the stretch under way has no known beginning: it is left out rather than guessed.
 */
internal class Splits(private val metres: Int, private val fromStart: Boolean) {
    private var last: Pair<Long, Double>? = if (fromStart) 0L to 0.0 else null
    private var boundary = 0
    private var beganMs: Long? = if (fromStart) 0L else null

    fun onProgress(activeMs: Long, distance: Double): List<Split> {
        val (lastMs, lastDistance) = last ?: run {
            last = activeMs to distance
            boundary = (distance / metres).toInt()
            return emptyList()
        }
        if (distance <= lastDistance || activeMs < lastMs) return emptyList()
        last = activeMs to distance
        return buildList {
            while ((boundary + 1.0) * metres <= distance) {
                boundary++
                val part = (boundary.toDouble() * metres - lastDistance) / (distance - lastDistance)
                val crossedMs = lastMs + (part * (activeMs - lastMs)).toLong()
                beganMs?.let { add(Split(boundary, metres, crossedMs - it)) }
                beganMs = crossedMs
            }
        }
    }
}

/** Five equal zones above half of the maximum heart rate, which only the wearer knows. */
object HeartZones {
    const val COUNT = 5
    val MAXIMUM = 140..220

    /** From 1 to [COUNT], or 0 below. Null when [maximum] is not set. */
    fun of(heartRate: Int, maximum: Int): Int? = if (maximum <= 0) null else (heartRate * 10 / maximum - 4).coerceIn(0, COUNT)

    /** Time in each zone. A measurement holds until the next one, but not for longer than [HOLD_MS]. */
    fun times(heartRate: List<Quantity>, endMs: Long, maximum: Int): List<Long> {
        if (maximum <= 0) return emptyList()
        val times = LongArray(COUNT)
        heartRate.forEachIndexed { i, beat ->
            val until = minOf(heartRate.getOrNull(i + 1)?.startMs ?: endMs, beat.startMs + HOLD_MS)
            val zone = of(beat.value.toInt(), maximum) ?: 0
            if (zone > 0) times[zone - 1] += (until - beat.startMs).coerceAtLeast(0)
        }
        return times.toList()
    }

    private const val HOLD_MS = 15_000L
}
