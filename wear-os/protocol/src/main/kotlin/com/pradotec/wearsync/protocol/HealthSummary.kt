package com.pradotec.wearsync.protocol

/** The longest sleep since yesterday evening. Stages are zero when they are not known. */
data class Night(val startMs: Long, val endMs: Long, val asleepMinutes: Int, val deepMinutes: Int, val remMinutes: Int)

/** The user's day in Apple Health, all sources together. Null values were not measured, or are not shared. */
data class HealthSummary(
    val atMs: Long,
    val steps: Long? = null,
    val distanceMetres: Long? = null,
    val activeKilocalories: Long? = null,
    val heartRate: Int? = null,
    val heartRateAtMs: Long = 0,
    val restingHeartRate: Int? = null,
    val sleep: Night? = null,
) {
    val isEmpty get() = steps == null && distanceMetres == null && activeKilocalories == null && heartRate == null && restingHeartRate == null && sleep == null

    fun encode(): ByteArray {
        val present = listOf(steps, distanceMetres, activeKilocalories, heartRate, restingHeartRate, sleep)
        return ByteWriter().u8(present.foldIndexed(SHARED) { index, flags, value -> if (value == null) flags else flags or (STEPS shl index) }).u64(atMs).apply {
            listOfNotNull(steps, distanceMetres, activeKilocalories).forEach { u32(it) }
            heartRate?.let { u16(it).u64(heartRateAtMs) }
            restingHeartRate?.let { u16(it) }
            sleep?.let { u64(it.startMs).u64(it.endMs).u16(it.asleepMinutes).u16(it.deepMinutes).u16(it.remMinutes) }
        }.toByteArray()
    }

    companion object {
        private const val SHARED = 1
        private const val STEPS = 2

        /** Null when the user stopped sharing it. */
        fun decode(bytes: ByteArray): HealthSummary? = ByteReader(bytes).run {
            val flags = u8()
            if (flags and SHARED == 0) return null
            fun has(index: Int) = flags and (STEPS shl index) != 0
            val at = u64()
            val steps = if (has(0)) u32() else null
            val distance = if (has(1)) u32() else null
            val energy = if (has(2)) u32() else null
            val heartRate = if (has(3)) u16() else null
            val heartRateAt = if (has(3)) u64() else 0
            val resting = if (has(4)) u16() else null
            val sleep = if (has(5)) Night(u64(), u64(), u16(), u16(), u16()) else null
            if (sleep != null && sleep.endMs < sleep.startMs) throw WireException("night ends before it starts")
            HealthSummary(at, steps, distance, energy, heartRate, heartRateAt, resting, sleep)
        }
    }
}
