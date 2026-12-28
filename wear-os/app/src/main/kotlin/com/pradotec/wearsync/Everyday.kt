package com.pradotec.wearsync

import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import com.pradotec.wearsync.protocol.PhoneClock
import java.time.Instant
import kotlin.math.abs

/** Drunk on [date], in millilitres. */
data class Water(val date: LocalDate = LocalDate.MIN, val millilitres: Int = 0) {
    fun today(now: LocalDate = LocalDate.now()) = if (date == now) millilitres else 0
    fun plus(more: Int, now: LocalDate = LocalDate.now()) = Water(now, today(now) + more)
}

/** Kept to go back to it. */
data class Place(val latitude: Double, val longitude: Double, val atMs: Long)

/** Whether notifications come without vibrating. Calls and alarms are not concerned. */
data class Quiet(/** Asked for by a Focus of the iPhone. */ val phone: Boolean = false, val here: Boolean = false) {
    val active get() = phone || here
}

/** Without a network of its own, a watch may be wrong about the time, and so about everything it measures. */
object ClockCheck {
    enum class Verdict { RIGHT, TIME, ZONE }

    fun verdict(phone: PhoneClock, nowMs: Long, zone: ZoneId): Verdict = when {
        abs(phone.atMs - nowMs) > LIMIT_MS -> Verdict.TIME
        zone.rules.getOffset(Instant.ofEpochMilli(nowMs)) != ZoneOffset.ofTotalSeconds(phone.offsetSeconds.coerceIn(-64_800, 64_800)) -> Verdict.ZONE
        else -> Verdict.RIGHT
    }

    private const val LIMIT_MS = 90_000L
}
