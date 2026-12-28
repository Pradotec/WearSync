package com.pradotec.wearsync

import androidx.core.content.edit
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.SystemClock
import com.pradotec.wearsync.bluetooth.LinkLog
import com.pradotec.wearsync.protocol.ByteReader
import com.pradotec.wearsync.protocol.ByteWriter
import com.pradotec.wearsync.protocol.WireException
import com.pradotec.wearsync.ui.MainActivity
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId

/** Rings at [minute] of the day, on [days], or only the next time when there is none. */
data class Alarm(val id: Int, val minute: Int, val days: Set<DayOfWeek> = emptySet(), val enabled: Boolean = true) {
    /** Strictly after [afterMs]. An hour that daylight saving skips comes one hour later. */
    fun next(afterMs: Long, zone: ZoneId): Long? {
        if (!enabled) return null
        val today = Instant.ofEpochMilli(afterMs).atZone(zone).toLocalDate()
        return (0L..7L).asSequence().map(today::plusDays).filter { days.isEmpty() || it.dayOfWeek in days }
            .map { it.atTime(minute / 60, minute % 60).atZone(zone).toInstant().toEpochMilli() }.firstOrNull { it > afterMs }
    }
}

/** Paused when [endsAtMs] is null, with [leftMs] to go. [alarmMinute] is set when it brings an alarm back. */
data class Countdown(val id: Int, val totalMs: Long, val endsAtMs: Long?, val leftMs: Long, val alarmMinute: Int? = null) {
    fun leftAt(nowMs: Long) = endsAtMs?.let { (it - nowMs).coerceAtLeast(0) } ?: leftMs
}

/** In elapsed time, which no change of the clock moves. Lost when the watch restarts. */
data class Stopwatch(val startedAtMs: Long? = null, val beforeMs: Long = 0, val laps: List<Long> = emptyList()) {
    fun at(elapsedMs: Long) = beforeMs + (startedAtMs?.let { elapsedMs - it } ?: 0)
}

/** What rings: the end of a timer of [totalMs], or an alarm. */
data class Ring(val totalMs: Long, val alarmMinute: Int?)

data class ClockState(
    val alarms: List<Alarm> = emptyList(),
    val timers: List<Countdown> = emptyList(),
    val cities: List<String> = emptyList(),
    /** Otherwise the watch only vibrates. */
    val sound: Boolean = true,
    /** Everything due until then has rung. */
    val checkedMs: Long = 0,
    val stopwatch: Stopwatch = Stopwatch(),
    val ringing: Ring? = null,
    /** Too late to ring: the wearer is only told. */
    val missed: Ring? = null,
) {
    fun nextMs(zone: ZoneId): Long? = (alarms.mapNotNull { it.next(checkedMs, zone) } + timers.mapNotNull { it.endsAtMs }).minOrNull()

    fun nextAlarm(nowMs: Long, zone: ZoneId): Long? = alarms.mapNotNull { it.next(nowMs, zone) }.minOrNull()

    /** What has become due rings, unless it is long past: the watch was off, or its clock jumped. */
    fun tick(nowMs: Long, zone: ZoneId): ClockState {
        // The clock went back: nothing rings twice for that, and nothing is forgotten either.
        val since = if (checkedMs == 0L || checkedMs > nowMs) nowMs else checkedMs
        val alarmsDue = alarms.mapNotNull { alarm -> alarm.next(since, zone)?.takeIf { it <= nowMs }?.let { alarm to it } }
        val timersDue = timers.filter { it.endsAtMs != null && it.endsAtMs <= nowMs }
        val due = alarmsDue.map { Ring(0, it.first.minute) to it.second } + timersDue.map { Ring(it.totalMs, it.alarmMinute) to it.endsAtMs!! }
        val (rings, late) = due.partition { nowMs - it.second < LATE_MS }
        val once = alarmsDue.map { it.first }.filter { it.days.isEmpty() }
        return copy(
            alarms = alarms.map { if (it in once) it.copy(enabled = false) else it }, timers = timers - timersDue.toSet(), checkedMs = nowMs,
            ringing = rings.firstOrNull()?.first ?: ringing, missed = late.maxByOrNull { it.second }?.first,
        )
    }

    fun encode(): ByteArray = ByteWriter().apply {
        u8(1).u64(checkedMs).u8(if (sound) 1 else 0)
        u8(alarms.size)
        alarms.forEach { u32(it.id.toLong()).u16(it.minute).u8(it.days.fold(0) { mask, day -> mask or (1 shl day.ordinal) }).u8(if (it.enabled) 1 else 0) }
        u8(timers.size)
        timers.forEach { u32(it.id.toLong()).u64(it.totalMs).u64(it.endsAtMs ?: 0).u64(it.leftMs).u16(it.alarmMinute ?: NO_ALARM) }
        u8(cities.size)
        cities.forEach(::string)
    }.toByteArray()

    companion object {
        private const val LATE_MS = 10 * 60_000L
        private const val NO_ALARM = 0xFFFF

        fun decode(bytes: ByteArray): ClockState = ByteReader(bytes).run {
            if (u8() != 1) throw WireException("unknown clock")
            val checked = u64()
            val sound = u8() == 1
            ClockState(
                checkedMs = checked, sound = sound,
                alarms = List(u8()) {
                    val (id, minute, mask) = Triple(u32().toInt(), u16(), u8())
                    Alarm(id, minute, DayOfWeek.entries.filter { mask shr it.ordinal and 1 == 1 }.toSet(), u8() == 1)
                },
                timers = List(u8()) { Countdown(u32().toInt(), u64(), u64().takeIf { it > 0 }, u64(), u16().takeIf { it != NO_ALARM }) },
                cities = List(u8()) { string() },
            )
        }
    }
}

/** Timers, alarms and the stopwatch, which work without the iPhone. Everything runs on [handler]'s thread. */
class Clock(
    private val context: Context, private val storage: Storage, private val handler: Handler,
    private val onChange: (ClockState) -> Unit, private val ring: (Ring?, Boolean) -> Unit, private val missed: (Ring) -> Unit,
) {
    private var state = ClockState()
    private val alarms = context.getSystemService(AlarmManager::class.java)

    /** When each timer ends in elapsed time, to follow a change of the clock. */
    private val ends = mutableMapOf<Int, Long>()
    private val tooLong = Runnable { stop(answered = false) }

    fun load() = handler.post {
        state = storage.clock
        // What rang while the watch was still locked after a restart must not ring again.
        LockedClock.rungMs(context).takeIf { it > state.checkedMs }?.let { state = state.tick(it, ZoneId.systemDefault()).copy(ringing = null, missed = null) }
        followClock()
        check()
    }

    /** At the time of the next one, at start-up, and each time the clock or the time zone changes. */
    fun tick(done: () -> Unit = {}) {
        handler.post {
            followClock()
            check()
            done()
        }
    }

    fun startTimer(ms: Long) = change { it.copy(timers = (it.timers + countdown(ms)).takeLast(MAX)) }

    fun toggleTimer(id: Int) = change { state ->
        val now = System.currentTimeMillis()
        ends.remove(id)
        state.copy(timers = state.timers.map { timer ->
            if (timer.id != id) timer else if (timer.endsAtMs != null) timer.copy(endsAtMs = null, leftMs = timer.leftAt(now)) else timer.copy(endsAtMs = now + timer.leftMs)
        })
    }

    fun cancelTimer(id: Int) = change { state -> state.copy(timers = state.timers.filter { it.id != id }) }

    fun setAlarm(alarm: Alarm) = change { state ->
        state.copy(alarms = (state.alarms.filter { it.id != alarm.id } + alarm).sortedBy { it.minute }.take(MAX))
    }

    /** From its present state: two quick touches must not undo each other. */
    fun editAlarm(id: Int, edit: (Alarm) -> Alarm) = change { state -> state.copy(alarms = state.alarms.map { if (it.id == id) edit(it) else it }.sortedBy { it.minute }) }

    fun deleteAlarm(id: Int) = change { state -> state.copy(alarms = state.alarms.filter { it.id != id }) }
    fun setSound(sound: Boolean) = change { it.copy(sound = sound) }
    fun toggleCity(zone: String) = change { it.copy(cities = if (zone in it.cities) it.cities - zone else (it.cities + zone).takeLast(MAX)) }

    fun startStopwatch() = change { it.copy(stopwatch = it.stopwatch.copy(startedAtMs = it.stopwatch.startedAtMs ?: SystemClock.elapsedRealtime())) }
    fun pauseStopwatch() = change { it.copy(stopwatch = it.stopwatch.copy(startedAtMs = null, beforeMs = it.stopwatch.at(SystemClock.elapsedRealtime()))) }
    fun lap() = change { it.copy(stopwatch = it.stopwatch.copy(laps = (it.stopwatch.laps + it.stopwatch.at(SystemClock.elapsedRealtime())).takeLast(MAX_LAPS))) }
    fun resetStopwatch() = change { it.copy(stopwatch = Stopwatch()) }

    fun stopRinging() = handler.post { stop(answered = true) }

    /** An alarm comes back in nine minutes, a timer goes on for one more. */
    fun again() = handler.post {
        val ringing = state.ringing ?: return@post
        stop(answered = true)
        val ms = if (ringing.alarmMinute != null) SNOOZE_MS else MORE_MS
        change { it.copy(timers = (it.timers + countdown(ms).copy(alarmMinute = ringing.alarmMinute)).takeLast(MAX)) }
    }

    private fun countdown(ms: Long) = Countdown((state.timers.maxOfOrNull { it.id } ?: 0) + 1, ms, System.currentTimeMillis() + ms, ms)

    private fun change(update: (ClockState) -> ClockState) {
        handler.post {
            state = update(state)
            check()
        }
    }

    /** A timer lasts as long as it was asked to, whatever time the watch thinks it is. */
    private fun followClock() {
        val (now, elapsed) = System.currentTimeMillis() to SystemClock.elapsedRealtime()
        state = state.copy(timers = state.timers.map { timer -> ends[timer.id]?.let { timer.copy(endsAtMs = now + it - elapsed) } ?: timer })
    }

    private fun check() {
        val before = state.ringing
        state = state.tick(System.currentTimeMillis(), ZoneId.systemDefault())
        val (now, elapsed) = System.currentTimeMillis() to SystemClock.elapsedRealtime()
        ends.keys.retainAll(state.timers.filter { it.endsAtMs != null }.map { it.id }.toSet())
        state.timers.forEach { timer -> timer.endsAtMs?.let { ends.putIfAbsent(timer.id, elapsed + it - now) } }
        if (state.ringing != null && state.ringing !== before) {
            LinkLog.add("clock: rings")
            ring(state.ringing, state.sound)
            handler.removeCallbacks(tooLong)
            handler.postDelayed(tooLong, Notifier.ALARM_MS)
        }
        state.missed?.let(missed)
        state = state.copy(missed = null)
        // Drawn first: writing takes a moment.
        onChange(state)
        save()
        schedule()
    }

    private fun stop(answered: Boolean) {
        // Also what a former process left ringing.
        ring(null, state.sound)
        val ringing = state.ringing ?: return
        handler.removeCallbacks(tooLong)
        state = state.copy(ringing = null)
        if (!answered) missed(ringing)
        onChange(state)
    }

    private var saved: Pair<ClockState, Long?>? = null

    /** Not for the stopwatch, nor for the time of the check alone, unless something became due since the last one. */
    private fun save() {
        val kept = ClockState(state.alarms, state.timers, state.cities, state.sound) to state.nextMs(ZoneId.systemDefault())
        if (kept == saved) return
        saved = kept
        storage.clock = state
    }

    private fun schedule() {
        val pending = PendingIntent.getBroadcast(
            context, 0, Intent(context, ActionReceiver::class.java).setAction(ActionReceiver.CLOCK), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val next = state.nextMs(ZoneId.systemDefault())
        LockedClock.remember(context, next, state.sound)
        if (next == null) return alarms.cancel(pending)
        val show = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java).setAction(MainActivity.ACTION_CLOCK), PendingIntent.FLAG_IMMUTABLE)
        try {
            alarms.setAlarmClock(AlarmManager.AlarmClockInfo(next, show), pending)
        } catch (e: SecurityException) { // rather late than never
            LinkLog.add("no exact alarms: ${e.javaClass.simpleName}")
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, pending)
        }
    }

    private companion object {
        const val MAX = 20
        const val MAX_LAPS = 99
        const val SNOOZE_MS = 9 * 60_000L
        const val MORE_MS = 60_000L
    }
}

/**
 * After a restart, nothing of WearSync can be read until the first unlock, and Android has forgotten its alarms. The time of
 * the next one alone is kept where it can be read, so that it rings all the same.
 */
object LockedClock {
    private const val NEXT = "next"
    private const val SOUND = "sound"
    private const val RUNG = "rung"

    private fun store(context: Context) = context.createDeviceProtectedStorageContext().getSharedPreferences("next-alarm", Context.MODE_PRIVATE)

    fun remember(context: Context, nextMs: Long?, sound: Boolean) = store(context).edit { putLong(NEXT, nextMs ?: 0).putBoolean(SOUND, sound) }
    fun nextMs(context: Context) = store(context).getLong(NEXT, 0)
    fun hasSound(context: Context) = store(context).getBoolean(SOUND, true)
    fun rungMs(context: Context) = store(context).getLong(RUNG, 0)
    fun rung(context: Context) = store(context).edit { putLong(RUNG, System.currentTimeMillis()).putLong(NEXT, 0) }
}
