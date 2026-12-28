package com.pradotec.wearsync.protocol

/** What the iPhone fetched, if the user turned it on. Temperatures in tenths of a degree Celsius, codes of the WMO. */
data class Weather(
    val atMs: Long,
    val temperature: Int,
    val apparent: Int,
    val code: Int,
    val isDay: Boolean,
    val hours: List<Hour> = emptyList(),
    val days: List<Day> = emptyList(),
    val today: Today? = null,
) {
    /** 0 when unknown for the times, null for the others. [wind] in kilometres per hour, [uv] in tenths, [soon] in tenths of a millimetre for each of the next quarters of an hour. */
    data class Today(val sunriseMs: Long, val sunsetMs: Long, val wind: Int?, val gusts: Int?, val uv: Int?, val soon: List<Int> = emptyList()) {
        /** In how many minutes it starts to rain, 0 if it already does, null if it stays dry. */
        val rainIn get() = soon.indexOfFirst { it >= 1 }.takeIf { it >= 0 }?.let { it * 15 }
    }

    /** [rain] is a probability in percent, null when it is unknown. */
    data class Hour(val startMs: Long, val temperature: Int, val code: Int, val rain: Int?, val isDay: Boolean = true)

    /** [noonMs] tells the day whatever the time zone of the watch. */
    data class Day(val noonMs: Long, val code: Int, val low: Int, val high: Int, val rain: Int?)

    fun isFresh(nowMs: Long) = nowMs - atMs in -HOUR_MS..FRESH_MS

    fun encode(): ByteArray = ByteWriter().apply {
        u8(SHARED).u64(atMs).u16(temperature).u16(apparent).u8(code).u8(if (isDay) 1 else 0)
        u8(hours.size)
        hours.forEach { u64(it.startMs).u16(it.temperature).u8(if (it.isDay) it.code else it.code or NIGHT).u8(it.rain ?: UNKNOWN) }
        u8(days.size)
        days.forEach { u64(it.noonMs).u8(it.code).u16(it.low).u16(it.high).u8(it.rain ?: UNKNOWN) }
        today?.let { today ->
            u64(today.sunriseMs).u64(today.sunsetMs).u8(today.wind ?: UNKNOWN).u8(today.gusts ?: UNKNOWN).u8(today.uv ?: UNKNOWN).u8(today.soon.size)
            today.soon.forEach(::u8)
        }
    }.toByteArray()

    companion object {
        private const val SHARED = 1
        private const val UNKNOWN = 0xFF
        /** Codes stop at 99. */
        private const val NIGHT = 0x80
        private const val HOUR_MS = 3_600_000L
        private const val FRESH_MS = 6 * HOUR_MS

        /** Null when the user turned it off. */
        fun decode(bytes: ByteArray): Weather? = ByteReader(bytes).run {
            if (u8() and SHARED == 0) return null
            fun degrees() = u16().toShort().toInt()
            fun rain() = u8().takeIf { it <= 100 }
            Weather(
                u64(), degrees(), degrees(), u8(), u8() == 1,
                List(u8()) {
                    val start = u64()
                    val temperature = degrees()
                    val code = u8()
                    Hour(start, temperature, code and NIGHT.inv(), rain(), isDay = code and NIGHT == 0)
                },
                List(u8()) { Day(u64(), u8(), degrees(), degrees(), rain()) },
                // Since version 0.26.
                if (remaining == 0) null else {
                    fun known() = u8().takeIf { it != UNKNOWN }
                    Today(u64(), u64(), known(), known(), known(), List(u8()) { u8() })
                },
            )
        }
    }
}
