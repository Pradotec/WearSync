package com.pradotec.wearsync.ui

import android.os.SystemClock
import android.text.format.DateUtils
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.TransformingLazyColumnScope
import androidx.wear.compose.material3.CardDefaults
import androidx.wear.compose.material3.FilledIconButton
import androidx.wear.compose.material3.FilledTonalIconButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.TitleCard
import com.pradotec.wearsync.R
import com.pradotec.wearsync.WatchCore
import com.pradotec.wearsync.WatchState
import com.pradotec.wearsync.bluetooth.LinkProblem
import com.pradotec.wearsync.bluetooth.LinkStateMachine
import com.pradotec.wearsync.bluetooth.Pairing
import com.pradotec.wearsync.health.WorkoutState
import com.pradotec.wearsync.protocol.Home
import com.pradotec.wearsync.protocol.MailList
import java.text.NumberFormat
import java.time.LocalDate

/** What is looked at most needs no scrolling; the rest is two taps away at most. */
@Composable
internal fun HomeScreen(state: WatchState, workout: WorkoutState?, core: WatchCore, permissionsMissing: Boolean, onRequestPermissions: () -> Unit, open: (String) -> Unit) = ListScreen(null) {
    statusLine(state)
    if (permissionsMissing) {
        note(R.string.needs_access)
        action(R.string.allow, primary = true, onClick = onRequestPermissions)
    } else {
        help(state)?.let { note(it) }
    }
    if (state.paired) quick(state, open)
    now(state, workout, core, open)
    // Notifications may be refused: the rest works without them.
    if (!state.paired && state.problem != LinkProblem.PERMISSION_MISSING) {
        action(R.string.pair_iphone, primary = !permissionsMissing) {
            core.startPairing(Pairing.WITH_APP)
            open(Route.PAIRING)
        }
        note(R.string.pair_hint)
    }
    val weather = state.weather?.takeIf { it.isFresh(System.currentTimeMillis()) }
    if (state.paired) {
        action(R.string.new_message, icon = R.drawable.ic_message) { open(Route.CONTACTS) }
        if (state.assistants.isNotEmpty()) action(R.string.assistant, detail = state.assistants.singleOrNull()?.let { { it.name } }, icon = R.drawable.ic_assistant) {
            open(state.assistants.singleOrNull()?.let { "${Route.TALK}/${it.code}" } ?: Route.ASSISTANTS)
        }
        if (state.home.status != Home.Status.OFF) action(R.string.home, icon = R.drawable.ic_home) { open(Route.HOME_CONTROL) }
        if (state.mail.state != MailList.State.NOT_SET_UP) {
            val unread = state.mail.mails.count { it.unread }
            action(R.string.mail, detail = if (unread > 0) ({ stringResource(R.string.mail_unread, unread) }) else null, icon = R.drawable.ic_mail) { open(Route.MAILS) }
        }
        action(R.string.agenda, detail = nextTitle(state)?.let { title -> { title } }, icon = R.drawable.ic_calendar) { open(Route.AGENDA) }
        if (state.lists.isNotEmpty()) action(R.string.lists, detail = { state.lists.joinToString { it.name } }, icon = R.drawable.ic_list) { open(Route.LISTS) }
        if (weather != null) action(R.string.weather, detail = { "${degrees(weather.temperature)} · ${stringResource(sky(weather.code))}" }, icon = R.drawable.ic_cloud) { open(Route.WEATHER) }
        if (state.cards.isNotEmpty()) action(R.string.cards_short, icon = R.drawable.ic_card) { open(Route.CARDS) }
        header(R.string.more_things)
    }
    action(R.string.fitness, detail = { stringResource(R.string.steps_short, NumberFormat.getIntegerInstance().format(state.day.on(LocalDate.now()).steps)) }, icon = R.drawable.ic_rings) { open(Route.FITNESS) }
    action(R.string.clock, icon = R.drawable.ic_clock) { open(Route.CLOCK) }
    action(R.string.tools, icon = R.drawable.ic_tools) { open(Route.TOOLS) }
    action(R.string.settings, icon = R.drawable.ic_settings) { open(Route.SETTINGS) }
}

@Composable
internal fun FitnessScreen(open: (String) -> Unit) = ListScreen(R.string.fitness) {
    action(R.string.activity, icon = R.drawable.ic_rings) { open(Route.ACTIVITY) }
    action(R.string.workout, icon = R.drawable.ic_dumbbell) { open(Route.WORKOUT) }
    action(R.string.health, icon = R.drawable.ic_heart) { open(Route.HEALTH) }
    action(R.string.measure_heart, icon = R.drawable.ic_pulse) { open(Route.HEART) }
    action(R.string.breathe, icon = R.drawable.ic_breathe) { open(Route.BREATHE) }
    action(R.string.water, icon = R.drawable.ic_drop) { open(Route.WATER) }
}

/** With what the home screen leaves out while it is not set up, so that it can still be found. */
@Composable
internal fun ToolsScreen(state: WatchState, core: WatchCore, open: (String) -> Unit) = ListScreen(R.string.tools) {
    if (state.appConnected) {
        action(if (state.ringingPhone) R.string.stop_ringing else R.string.find_iphone, primary = state.ringingPhone, icon = R.drawable.ic_find_phone) { core.ringPhone(!state.ringingPhone) }
        action(R.string.camera, icon = R.drawable.ic_camera) { open(Route.CAMERA) }
    }
    action(R.string.compass, icon = R.drawable.ic_compass) { open(Route.COMPASS) }
    action(R.string.flashlight, icon = R.drawable.ic_flashlight) { open(Route.FLASHLIGHT) }
    action(R.string.calculator, icon = R.drawable.ic_calculator) { open(Route.CALCULATOR) }
    action(R.string.voice_notes, icon = R.drawable.ic_mic) { open(Route.NOTES) }
    action(R.string.login_codes, icon = R.drawable.ic_key) { open(Route.LOGIN_CODES) }
    action(R.string.computer, icon = R.drawable.ic_computer) { open(Route.REMOTE) }
    if (state.weather?.isFresh(System.currentTimeMillis()) != true) action(R.string.weather, icon = R.drawable.ic_cloud) { open(Route.WEATHER) }
    if (state.lists.isEmpty()) action(R.string.lists, icon = R.drawable.ic_list) { open(Route.LISTS) }
    if (state.cards.isEmpty()) action(R.string.cards_short, icon = R.drawable.ic_card) { open(Route.CARDS) }
    if (state.mail.state == MailList.State.NOT_SET_UP) action(R.string.mail, icon = R.drawable.ic_mail) { open(Route.MAILS) }
    if (state.assistants.isEmpty()) action(R.string.assistant, icon = R.drawable.ic_assistant) { open(Route.ASSISTANTS) }
    if (state.home.status == Home.Status.OFF) action(R.string.home, icon = R.drawable.ic_home) { open(Route.HOME_CONTROL) }
}

private fun TransformingLazyColumnScope.statusLine(state: WatchState) = item {
    val ready = state.link == LinkStateMachine.State.READY
    val color = if (ready) Green else if (state.paired || state.link == LinkStateMachine.State.LIMITED) Orange else Quiet
    val battery = state.phoneBattery?.let { stringResource(if (state.phoneCharging) R.string.phone_charging else R.string.phone_battery, it) }
    val connection = stringResource(status(state))
    val quiet = if (state.quiet.active) stringResource(R.string.quiet) else null
    val description = listOfNotNull(connection, battery, quiet).joinToString()
    Row(bare().padding(vertical = 4.dp).clearAndSetSemantics { contentDescription = description }, Arrangement.Center, Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).background(color, CircleShape))
        Spacer(Modifier.size(6.dp))
        Text(listOfNotNull(if (ready && battery != null) battery else connection, quiet).joinToString(" · "), style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

private fun TransformingLazyColumnScope.quick(state: WatchState, open: (String) -> Unit) = item {
    Row(bare().padding(vertical = 4.dp), Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
        val count = state.notifications.size
        Box {
            Round(R.drawable.ic_bell, stringResource(R.string.notifications) + ", " + stringResource(R.string.on_iphone, count)) { open(Route.NOTIFICATIONS) }
            if (count > 0) Box(Modifier.align(Alignment.TopEnd).offset(3.dp, (-3).dp).size(20.dp).background(MaterialTheme.colorScheme.primary, CircleShape).clearAndSetSemantics {}, Alignment.Center) {
                Text(if (count > 9) "9+" else "$count", color = MaterialTheme.colorScheme.onPrimary, textAlign = TextAlign.Center, style = MaterialTheme.typography.labelSmall)
            }
        }
        Round(R.drawable.ic_call_line, stringResource(R.string.calls)) { open(Route.CALLS) }
        Round(R.drawable.ic_music, stringResource(R.string.music), filled = state.media.playing) { open(Route.MUSIC) }
    }
}

/** A round button with a drawing: [description] is what TalkBack says. */
@Composable
internal fun Round(@DrawableRes icon: Int, description: String, modifier: Modifier = Modifier, filled: Boolean = false, enabled: Boolean = true, size: Int = 52, onClick: () -> Unit) {
    val named = modifier.size(size.dp).semantics { contentDescription = description }
    val drawing: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit = { Icon(painterResource(icon), null, Modifier.size((size * 0.48f).dp)) }
    if (filled) FilledIconButton(onClick, named, enabled = enabled, content = drawing) else FilledTonalIconButton(onClick, named, enabled = enabled, content = drawing)
}

/** The one thing that matters most right now, if any. */
private fun TransformingLazyColumnScope.now(state: WatchState, workout: WorkoutState?, core: WatchCore, open: (String) -> Unit) {
    val nowMs = System.currentTimeMillis()
    val next = state.agenda.next(nowMs)?.takeIf { !it.allDay && it.startMs - nowMs in 0..NEAR_MS }
    val timer = state.clock.timers.filter { it.endsAtMs != null }.minByOrNull { it.endsAtMs!! }
    when {
        workout?.running == true -> present({ stringResource(title(workout.activity)) + " · " + DateUtils.formatElapsedTime(workout.activeMsAt(SystemClock.elapsedRealtime()) / 1_000) },
            workout.heartRate?.let { { stringResource(R.string.current_heart_rate, it) } }) { open(Route.WORKOUT) }
        state.ringingPhone -> present({ stringResource(R.string.iphone_rings) }, { stringResource(R.string.stop_ringing) }) { core.ringPhone(false) }
        timer != null -> present({ stringResource(R.string.timer) }, { stringResource(R.string.ends_at, DateUtils.formatDateTime(LocalContext.current, timer.endsAtMs!!, DateUtils.FORMAT_SHOW_TIME)) }) { open(Route.TIMERS) }
        state.media.playing && state.media.title.isNotBlank() -> present({ state.media.title }, state.media.artist.ifBlank { null }?.let { { it } }) { open(Route.MUSIC) }
        next != null -> present({ next.title }, { DateUtils.getRelativeTimeSpanString(next.startMs, nowMs, DateUtils.MINUTE_IN_MILLIS).toString() }) { open(Route.AGENDA) }
    }
}

private fun TransformingLazyColumnScope.present(title: @Composable () -> String, detail: (@Composable () -> String)?, onClick: () -> Unit) = item {
    TitleCard(
        onClick, { Text(title(), maxLines = 1, overflow = TextOverflow.Ellipsis) }, full(), transformation = edge(),
        subtitle = detail?.let { { Text(it(), maxLines = 1, overflow = TextOverflow.Ellipsis) } },
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh, titleColor = Color.White, subtitleColor = MaterialTheme.colorScheme.primaryDim),
    )
}

@StringRes
internal fun status(state: WatchState): Int = when (state.link) {
    LinkStateMachine.State.READY -> R.string.connected
    LinkStateMachine.State.LIMITED -> R.string.connected_limited
    LinkStateMachine.State.STOPPED -> R.string.not_running
    LinkStateMachine.State.UNAVAILABLE -> R.string.bluetooth_unavailable
    LinkStateMachine.State.ADVERTISING -> if (state.paired) R.string.looking else R.string.not_paired
    LinkStateMachine.State.RECOVERING -> R.string.retrying
    else -> R.string.connecting
}

@StringRes
internal fun help(state: WatchState): Int? = when (state.problem) {
    LinkProblem.BLUETOOTH_OFF -> R.string.help_bluetooth_off
    LinkProblem.PERMISSION_MISSING -> R.string.help_permission
    LinkProblem.ADVERTISING_UNSUPPORTED -> R.string.help_advertising
    LinkProblem.BONDING_FAILED -> R.string.help_bonding
    LinkProblem.BOND_LOST -> R.string.help_bond_lost
    LinkProblem.NOTIFICATIONS_NOT_SHARED -> R.string.help_not_shared
    LinkProblem.SETUP_FAILED -> R.string.help_setup
    null -> null
}

private fun nextTitle(state: WatchState) = state.agenda.next(System.currentTimeMillis())?.title?.ifBlank { null }

private const val NEAR_MS = 2 * DateUtils.HOUR_IN_MILLIS
