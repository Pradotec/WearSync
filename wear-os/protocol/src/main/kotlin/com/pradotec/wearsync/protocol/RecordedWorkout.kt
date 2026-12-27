package com.pradotec.wearsync.protocol

import kotlin.math.roundToInt

/** A place on the way. [altitude] is NaN when unknown, [accuracy] a radius; both in metres. */
data class TrackPoint(val atMs: Long, val latitude: Double, val longitude: Double, val altitude: Float, val accuracy: Float)

data class Pause(val startMs: Long, val endMs: Long)

/** A workout recorded by WearSync on the watch. */
data class RecordedWorkout(
    val id: String,
    val activity: WorkoutActivity,
    val indoor: Boolean,
    val startMs: Long,
    val endMs: Long,
    val pauses: List<Pause> = emptyList(),
    /** Kilocalories, including those the body burns at rest: Health Services gives nothing else. */
    val energy: List<Quantity> = emptyList(),
    /** Metres. */
    val distance: List<Quantity> = emptyList(),
    /** Beats per minute, instantaneous. */
    val heartRate: List<Quantity> = emptyList(),
    val route: List<TrackPoint> = emptyList(),
    /** Climbed in all, 0 when it was not measured. */
    val ascentMetres: Double = 0.0,
) {
    val activeMs: Long get() = (endMs - startMs - pauses.sumOf { it.endMs - it.startMs }).coerceAtLeast(0)

    /** Times are u32 milliseconds since the start. Long workouts are thinned, never cut, to fit in one packet. */
    fun encode(): ByteArray = ByteWriter().apply {
        fun offset(atMs: Long) = u32((atMs - startMs).coerceIn(0, 0xFFFF_FFFFL))
        fun sums(items: List<Quantity>) = merged(items).let { kept ->
            u16(kept.size)
            kept.forEach { offset(it.startMs); offset(it.endMs); f32(it.value.toFloat()) }
        }
        string(id).u8(activity.ordinal).u8(if (indoor) 1 else 0).u64(startMs).u64(endMs)
        pauses.take(MAX_PAUSES).let { kept ->
            u16(kept.size)
            kept.forEach { offset(it.startMs); offset(it.endMs) }
        }
        sums(energy)
        sums(distance)
        thinned(heartRate).let { kept ->
            u16(kept.size)
            kept.forEach { offset(it.startMs); f32(it.value.toFloat()) }
        }
        thinned(route).let { kept ->
            u16(kept.size)
            kept.forEach { offset(it.atMs); degrees(it.latitude); degrees(it.longitude); f32(it.altitude); f32(it.accuracy) }
        }
        f32(ascentMetres.toFloat()) // since 0.21
    }.toByteArray()

    private fun ByteWriter.degrees(value: Double) = u32((value * DEGREE).roundToInt().toLong())

    companion object {
        private const val DEGREE = 1e7
        private const val MAX_PAUSES = 200
        private const val MAX_SUMS = 480
        private const val MAX_SAMPLES = 1_400

        fun decode(bytes: ByteArray) = read(ByteReader(bytes))

        internal fun read(reader: ByteReader): RecordedWorkout = reader.run {
            val id = string()
            val activity = WorkoutActivity.entries.getOrElse(u8()) { WorkoutActivity.OTHER }
            val indoor = u8() and 1 != 0
            val start = u64()
            val end = u64()
            fun <T> many(read: () -> T): List<T> = (0 until u16()).map { read() }
            fun time() = start + u32()
            fun sums() = many { Quantity(time(), time(), f32().toDouble()) }
            fun degrees() = u32().toInt() / DEGREE
            RecordedWorkout(
                id, activity, indoor, start, end,
                pauses = many { Pause(time(), time()) },
                energy = sums(),
                distance = sums(),
                heartRate = many { time().let { Quantity(it, it, f32().toDouble()) } },
                route = many { TrackPoint(time(), degrees(), degrees(), f32(), f32()) },
                ascentMetres = if (remaining >= 4) f32().toDouble() else 0.0,
            )
        }

        /** One in so many, with the last one. */
        private fun <T> thinned(items: List<T>): List<T> {
            if (items.size <= MAX_SAMPLES) return items
            val step = (items.size + MAX_SAMPLES - 2) / (MAX_SAMPLES - 1)
            return items.filterIndexed { index, _ -> index % step == 0 || index == items.lastIndex }.take(MAX_SAMPLES)
        }

        /** Adds up neighbours, so that the total stays the same. */
        private fun merged(items: List<Quantity>): List<Quantity> {
            if (items.size <= MAX_SUMS) return items
            return items.chunked((items.size + MAX_SUMS - 1) / MAX_SUMS) { part -> Quantity(part.first().startMs, part.last().endMs, part.sumOf { it.value }) }
        }
    }
}
