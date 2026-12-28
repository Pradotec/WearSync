package com.pradotec.wearsync.ui

import androidx.wear.compose.foundation.lazy.TransformingLazyColumnScope
import androidx.wear.compose.material3.Dialog
import android.icu.text.TimeZoneNames
import android.os.Bundle
import android.os.SystemClock
import android.text.format.DateFormat
import android.text.format.DateUtils
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.wear.compose.foundation.lazy.TransformingLazyColumnItemScope
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.material3.Card
import androidx.wear.compose.material3.CardDefaults
import androidx.wear.compose.material3.CircularProgressIndicator
import androidx.wear.compose.material3.IconToggleButton
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.SwitchButton
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.TimePicker
import androidx.wear.compose.material3.TimePickerType
import com.pradotec.wearsync.Alarm
import com.pradotec.wearsync.Clock
import com.pradotec.wearsync.ClockState
import com.pradotec.wearsync.Countdown
import com.pradotec.wearsync.R
import com.pradotec.wearsync.Ring
import com.pradotec.wearsync.core
import java.time.DayOfWeek
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.TextStyle
import java.util.Locale

@Composable
internal fun ClockScreen(clock: ClockState, open: (String) -> Unit) {
    val context = LocalContext.current
    val now by ticking(1_000) { System.currentTimeMillis() }
    ListScreen(R.string.clock) {
        val timer = clock.timers.filter { it.endsAtMs != null }.minByOrNull { it.endsAtMs!! }
        action(R.string.timer, detail = timer?.let { { duration(it.leftAt(now)) } }, icon = R.drawable.ic_timer) { open(Route.TIMERS) }
        val alarm = clock.nextAlarm(now, ZoneId.systemDefault())
        action(R.string.alarms, detail = alarm?.let { { DateUtils.formatDateTime(context, it, DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_ABBREV_WEEKDAY or DateUtils.FORMAT_SHOW_TIME) } }, icon = R.drawable.ic_alarm) { open(Route.ALARMS) }
        action(R.string.stopwatch, icon = R.drawable.ic_clock) { open(Route.STOPWATCH) }
        action(R.string.world_clock, icon = R.drawable.ic_globe) { open(Route.WORLD) }
    }
}

@Composable
internal fun TimersScreen(state: ClockState, clock: Clock, mayRing: Boolean, allow: () -> Unit) {
    var choosing by remember { mutableStateOf(false) }
    Picker(choosing, LocalTime.of(0, 10), TimePickerType.HoursMinutesSeconds24H, { choosing = false }) {
        if (it.toSecondOfDay() > 0) clock.startTimer(it.toSecondOfDay() * 1_000L)
    }
    val now by ticking(250) { System.currentTimeMillis() }
    ListScreen(R.string.timer) {
        if (!mayRing) mayNotRing(allow)
        items(state.timers, key = { it.id }) { TimerCard(it, now, clock) }
        items(PRESETS) { minutes -> Entry(stringResource(R.string.minutes_short, minutes)) { clock.startTimer(minutes * DateUtils.MINUTE_IN_MILLIS) } }
        action(R.string.other_duration, icon = R.drawable.ic_plus) { choosing = true }
        toggle(state.sound, R.string.alarm_sound, R.string.alarm_sound_detail) { clock.setSound(it) }
    }
}

@Composable
private fun TransformingLazyColumnItemScope.TimerCard(timer: Countdown, now: Long, clock: Clock) =
    Card({ if (timer.alarmMinute == null) clock.toggleTimer(timer.id) }, full(), transformation = edge(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(duration(timer.leftAt(now)), style = MaterialTheme.typography.numeralSmall, color = if (timer.endsAtMs == null) Orange else MaterialTheme.colorScheme.primaryDim, maxLines = 1)
                Text(
                    timer.alarmMinute?.let { stringResource(R.string.alarm_again) } ?: stringResource(if (timer.endsAtMs == null) R.string.workout_paused else R.string.timer_of, duration(timer.totalMs)),
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Round(R.drawable.ic_delete, stringResource(R.string.cancel), size = 52) { clock.cancelTimer(timer.id) }
        }
    }

@Composable
internal fun AlarmsScreen(state: ClockState, clock: Clock, mayRing: Boolean, allow: () -> Unit, open: (Int) -> Unit) {
    var choosing by remember { mutableStateOf(false) }
    Picker(choosing, LocalTime.of(7, 0), hourType(), { choosing = false }) {
        val id = (state.alarms.maxOfOrNull { alarm -> alarm.id } ?: 0) + 1
        clock.setAlarm(Alarm(id, it.hour * 60 + it.minute))
        open(id)
    }
    ListScreen(R.string.alarms) {
        if (!mayRing) mayNotRing(allow)
        if (state.alarms.isEmpty()) empty(R.drawable.ic_alarm, null, R.string.no_alarms)
        items(state.alarms, key = { it.id }) { alarm ->
            Entry(clockTime(alarm.minute), if (alarm.enabled) days(alarm.days) else stringResource(R.string.off), icon = if (alarm.enabled) R.drawable.ic_alarm else R.drawable.ic_bell_off) { open(alarm.id) }
        }
        action(R.string.new_alarm, primary = state.alarms.isEmpty(), icon = R.drawable.ic_plus) { choosing = true }
        toggle(state.sound, R.string.alarm_sound, R.string.alarm_sound_detail) { clock.setSound(it) }
    }
}

@Composable
internal fun AlarmScreen(alarm: Alarm?, clock: Clock, close: () -> Unit) {
    var choosing by remember { mutableStateOf(false) }
    if (alarm == null) return ListScreen(R.string.alarms) { waiting() }
    Picker(choosing, LocalTime.of(alarm.minute / 60, alarm.minute % 60), hourType(), { choosing = false }) {
        clock.editAlarm(alarm.id) { alarm -> alarm.copy(minute = it.hour * 60 + it.minute, enabled = true) }
    }
    ListScreen(null) {
        action({ clockTime(alarm.minute) }, { stringResource(R.string.change_time) }, icon = R.drawable.ic_alarm) { choosing = true }
        item {
            SwitchButton(alarm.enabled, { on -> clock.editAlarm(alarm.id) { it.copy(enabled = on) } }, full(), transformation = edge(), secondaryLabel = { Text(days(alarm.days)) }) { Text(stringResource(R.string.alarm_on)) }
        }
        item { Days(bare(), alarm.days) { day, on -> clock.editAlarm(alarm.id) { it.copy(days = if (on) it.days + day else it.days - day, enabled = true) } } }
        action(R.string.delete, icon = R.drawable.ic_delete, danger = true) {
            close()
            clock.deleteAlarm(alarm.id)
        }
    }
}

@Composable
private fun Days(modifier: Modifier, chosen: Set<DayOfWeek>, change: (DayOfWeek, Boolean) -> Unit) {
    val haptics = LocalHapticFeedback.current
    FlowRow(modifier.padding(horizontal = 6.dp, vertical = 4.dp), Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally), Arrangement.spacedBy(6.dp), maxItemsInEachRow = 4) {
        DayOfWeek.entries.forEach { day ->
            val name = day.getDisplayName(TextStyle.FULL, Locale.getDefault())
            IconToggleButton(day in chosen, {
                haptics.performHapticFeedback(if (it) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff)
                change(day, it)
            }, Modifier.size(42.dp).semantics { contentDescription = name }) { Text(day.getDisplayName(TextStyle.NARROW, Locale.getDefault()), style = MaterialTheme.typography.labelMedium) }
        }
    }
}

@Composable
internal fun StopwatchScreen(state: ClockState, clock: Clock) {
    val watch = state.stopwatch
    val running = watch.startedAtMs != null
    val now by if (running) ticking(100) { SystemClock.elapsedRealtime() } else remember(watch) { mutableStateOf(SystemClock.elapsedRealtime()) }
    val haptics = LocalHapticFeedback.current
    val touch = { haptics.performHapticFeedback(HapticFeedbackType.Confirm) }
    ListScreen(R.string.stopwatch) {
        item { Text(precise(watch.at(now)), bare(), textAlign = TextAlign.Center, style = MaterialTheme.typography.displayMedium, color = MaterialTheme.colorScheme.primaryDim, maxLines = 1) }
        item {
            Row(bare().padding(vertical = 6.dp), Arrangement.spacedBy(18.dp, Alignment.CenterHorizontally)) {
                if (running) Round(R.drawable.ic_flag, stringResource(R.string.lap), size = 60) { touch(); clock.lap() }
                else Round(R.drawable.ic_reset, stringResource(R.string.reset), size = 60, enabled = watch.at(now) > 0) { touch(); clock.resetStopwatch() }
                if (running) Round(R.drawable.ic_pause, stringResource(R.string.pause), filled = true, size = 60) { touch(); clock.pauseStopwatch() }
                else Round(R.drawable.ic_play, stringResource(R.string.start), filled = true, size = 60) { touch(); clock.startStopwatch() }
            }
        }
        items(watch.laps.indices.reversed().toList()) { index ->
            Row(bare().padding(horizontal = 18.dp, vertical = 3.dp), Arrangement.SpaceBetween) {
                Text("${index + 1}", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                Text(precise(watch.laps[index] - (watch.laps.getOrNull(index - 1) ?: 0)), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
internal fun WorldClockScreen(state: ClockState, choose: () -> Unit) {
    val now by ticking(1_000) { System.currentTimeMillis() }
    ListScreen(R.string.world_clock) {
        if (state.cities.isEmpty()) empty(R.drawable.ic_globe, null, R.string.no_cities)
        items(state.cities) { zone ->
            val there = ZonedDateTime.ofInstant(java.time.Instant.ofEpochMilli(now), ZoneId.of(zone))
            val minutes = (there.offset.totalSeconds - ZonedDateTime.now().offset.totalSeconds) / 60
            val gap = (if (minutes < 0) "−" else "+") + kotlin.math.abs(minutes) / 60 + " h" + (kotlin.math.abs(minutes) % 60).let { if (it > 0) " %02d".format(it) else "" }
            Row(bare().padding(horizontal = 14.dp, vertical = 5.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(city(zone), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(there.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault()) + " · " + gap, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text(clockTime(there.hour * 60 + there.minute), style = MaterialTheme.typography.titleLarge)
            }
        }
        action(R.string.choose_cities, icon = R.drawable.ic_plus, onClick = choose)
    }
}

@Composable
internal fun CitiesScreen(state: ClockState, clock: Clock) {
    val cities = remember { CITIES.map { it to city(it) }.sortedBy { it.second } }
    ListScreen(R.string.choose_cities) {
        items(cities) { (zone, name) -> SwitchButton(zone in state.cities, { clock.toggleCity(zone) }, full(), transformation = edge()) { Text(name) } }
    }
}

/** The system knows the name of each city in the user's language. */
private fun city(zone: String): String = TimeZoneNames.getInstance(android.icu.util.ULocale.getDefault()).getExemplarLocationName(zone) ?: zone.substringAfterLast('/').replace('_', ' ')

@Composable
private fun Picker(visible: Boolean, initial: LocalTime, type: TimePickerType, dismiss: () -> Unit, picked: (LocalTime) -> Unit) = Dialog(visible, dismiss) {
    TimePicker(initial, {
        dismiss()
        picked(it)
    }, Modifier.fillMaxSize(), type)
}

private fun TransformingLazyColumnScope.mayNotRing(allow: () -> Unit) {
    note(R.string.alarms_need_notifications)
    action(R.string.allow, primary = true, onClick = allow)
}

@Composable
private fun hourType() = if (DateFormat.is24HourFormat(LocalContext.current)) TimePickerType.HoursMinutes24H else TimePickerType.HoursMinutesAmPm12H

@Composable
internal fun clockTime(minute: Int): String {
    val context = LocalContext.current
    return remember(minute) { DateFormat.getTimeFormat(context).run { timeZone = java.util.TimeZone.getTimeZone("UTC"); format(minute * DateUtils.MINUTE_IN_MILLIS) } }
}

@Composable
private fun days(days: Set<DayOfWeek>): String = when (days.size) {
    0 -> stringResource(R.string.once)
    7 -> stringResource(R.string.every_day)
    5 -> if (days.none { it >= DayOfWeek.SATURDAY }) stringResource(R.string.weekdays) else null
    else -> null
} ?: days.sorted().joinToString(" ") { it.getDisplayName(TextStyle.SHORT, Locale.getDefault()) }

/** Rounded up, so that a timer shows 0 only once it is over. */
internal fun duration(ms: Long): String = DateUtils.formatElapsedTime((ms + 999) / 1_000)

private fun precise(ms: Long) = DateUtils.formatElapsedTime(ms / 1_000) + "," + ms / 100 % 10

/** Over the watch face, only while a timer or an alarm rings. */
class RingActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContent {
            val state by core.state.collectAsStateWithLifecycle()
            // What rang stays drawn while the screen closes.
            var ring by remember { mutableStateOf(state.clock.ringing) }
            LaunchedEffect(state.clock.ringing) { state.clock.ringing?.let { ring = it } ?: finish() }
            WearSyncTheme { AppScaffold { ring?.let { RingScreen(it, core.clock) } } }
        }
    }

    /** Swiped away, it must not go on without its buttons: an alarm comes back later, a timer is over. */
    override fun onDestroy() {
        val ringing = core.state.value.clock.ringing
        if (isFinishing && ringing != null) if (ringing.alarmMinute != null) core.clock.again() else core.clock.stopRinging()
        super.onDestroy()
    }
}

@Composable
internal fun RingScreen(ring: Ring, clock: Clock) = ScreenScaffold {
    CircularProgressIndicator({ 1f }, Modifier.fillMaxSize().padding(2.dp), strokeWidth = 5.dp)
    Column(Modifier.fillMaxSize().padding(24.dp), Arrangement.spacedBy(6.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
        Text(stringResource(if (ring.alarmMinute != null) R.string.alarm else R.string.timer_over), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primaryDim)
        Text(ring.alarmMinute?.let { clockTime(it) } ?: duration(ring.totalMs), style = MaterialTheme.typography.displayLarge, maxLines = 1)
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), Arrangement.spacedBy(18.dp, Alignment.CenterHorizontally)) {
            Labelled(stringResource(if (ring.alarmMinute != null) R.string.snooze else R.string.one_more_minute)) {
                Round(R.drawable.ic_reset, stringResource(if (ring.alarmMinute != null) R.string.snooze_long else R.string.one_more_minute), size = 58) { clock.again() }
            }
            Labelled(stringResource(R.string.stop)) { Round(R.drawable.ic_stop, stringResource(R.string.stop), filled = true, size = 58) { clock.stopRinging() } }
        }
    }
}

@Composable
private fun Labelled(text: String, button: @Composable () -> Unit) = Column(horizontalAlignment = Alignment.CenterHorizontally) {
    button()
    Text(text, Modifier.padding(top = 2.dp), style = MaterialTheme.typography.labelSmall, maxLines = 1)
}

private val PRESETS = listOf(1, 3, 5, 10, 15, 30, 60)

private val CITIES = listOf(
    "Europe/Paris", "Europe/London", "Europe/Madrid", "Europe/Lisbon", "Europe/Berlin", "Europe/Rome", "Europe/Brussels", "Europe/Athens", "Europe/Istanbul", "Europe/Moscow",
    "Africa/Casablanca", "Africa/Algiers", "Africa/Tunis", "Africa/Cairo", "Africa/Dakar", "Africa/Abidjan", "Africa/Johannesburg", "Africa/Nairobi", "Indian/Reunion", "Indian/Mauritius",
    "Asia/Dubai", "Asia/Jerusalem", "Asia/Kolkata", "Asia/Bangkok", "Asia/Ho_Chi_Minh", "Asia/Singapore", "Asia/Hong_Kong", "Asia/Shanghai", "Asia/Seoul", "Asia/Tokyo",
    "Australia/Sydney", "Pacific/Auckland", "Pacific/Noumea", "Pacific/Tahiti", "Pacific/Honolulu", "America/New_York", "America/Montreal", "America/Chicago", "America/Denver",
    "America/Los_Angeles", "America/Mexico_City", "America/Martinique", "America/Cayenne", "America/Bogota", "America/Sao_Paulo", "America/Argentina/Buenos_Aires",
)
