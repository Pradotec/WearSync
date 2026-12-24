package com.pradotec.wearsync

import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/** When a reminder made on the watch comes back. */
enum class ReminderTime {
    IN_AN_HOUR, TONIGHT, TOMORROW, NO_DATE;

    /** Null when it is too late for it, 0 for no date. */
    fun at(nowMs: Long, zone: ZoneId): Long? {
        val now = Instant.ofEpochMilli(nowMs).atZone(zone)
        fun ms(time: LocalDateTime) = time.atZone(zone).toInstant().toEpochMilli()
        return when (this) {
            IN_AN_HOUR -> nowMs + 3_600_000
            TONIGHT -> ms(now.toLocalDate().atTime(19, 0)).takeIf { it > nowMs }
            TOMORROW -> ms(now.toLocalDate().plusDays(1).atTime(9, 0))
            NO_DATE -> 0
        }
    }
}
