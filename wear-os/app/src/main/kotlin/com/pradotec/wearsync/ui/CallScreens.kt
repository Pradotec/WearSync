package com.pradotec.wearsync.ui

import android.text.format.DateUtils
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.TransformingLazyColumnItemScope
import androidx.wear.compose.foundation.lazy.TransformingLazyColumnScope
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.material3.CompactButton
import androidx.wear.compose.material3.FilledTonalButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.Text
import com.pradotec.wearsync.CallProblem
import com.pradotec.wearsync.Favourite
import com.pradotec.wearsync.HandsFree
import com.pradotec.wearsync.Notifier
import com.pradotec.wearsync.R
import com.pradotec.wearsync.Reading
import com.pradotec.wearsync.WatchCore
import com.pradotec.wearsync.WatchState
import com.pradotec.wearsync.messages.Contact
import com.pradotec.wearsync.messages.NumberKind
import com.pradotec.wearsync.messages.PhoneNumber
import com.pradotec.wearsync.messages.RecentCall
import kotlinx.coroutines.delay
import java.text.Normalizer
import java.time.ZoneId

/** Someone to call, with every number known. [name] is blank for a bare number. */
internal data class Callee(val name: String, val numbers: List<PhoneNumber>)

@Composable
internal fun CallsScreen(state: WatchState, allowed: Boolean, core: WatchCore, onRequest: () -> Unit, open: (String) -> Unit, choose: (Callee) -> Unit) {
    // Nothing announces that iOS connected or left: look again while the screen is open.
    val status by produceState(core.handsFree.status, allowed) {
        while (true) {
            value = core.handsFree.status
            delay(3_000)
        }
    }
    ListScreen(R.string.calls) {
        when (status) {
            HandsFree.Status.NOT_ALLOWED -> {
                note(R.string.calls_permission)
                action(R.string.allow, primary = true, onClick = onRequest)
            }
            HandsFree.Status.NOT_CONNECTED -> {
                note(R.string.calls_not_connected)
                note(if (HandsFree.mayBeReserved) R.string.calls_reserved else R.string.calls_connect)
            }
            HandsFree.Status.CONNECTED -> {
                items(state.favourites) { favourite ->
                    CallRow(favourite.name.ifBlank { favourite.phone.number }, stringResource(label(favourite.phone.kind))) {
                        choose(Callee(favourite.name, listOf(favourite.phone)))
                    }
                }
                action(R.string.recent_calls, icon = R.drawable.ic_call_line) { open(Route.RECENTS) }
                action(R.string.contacts, icon = R.drawable.ic_message) { open(Route.CONTACTS) }
                action(R.string.keypad, icon = R.drawable.ic_tools) { open(Route.KEYPAD) }
                note(R.string.calls_ready)
            }
        }
        note(R.string.calls_internet)
    }
}

@Composable
internal fun ContactsScreen(contacts: Reading<Contact>, core: WatchCore, choose: (Callee) -> Unit) {
    var search by rememberSaveable { mutableStateOf("") }
    val label = stringResource(R.string.search)
    val ask = rememberTextInput(label) { search = it }
    LaunchedEffect(contacts) { if (contacts == Reading.None) core.readContacts() }
    ListScreen(R.string.contacts) {
        reading(contacts, core::readContacts) { all ->
            action({ search.ifEmpty { label } }, primary = true, onClick = ask)
            if (search.isNotEmpty()) action(R.string.show_all) { search = "" }
            val words = plain(search).split(' ')
            val found = all.filter { contact -> plain(contact.name).let { name -> words.all(name::contains) } }
            if (found.isEmpty()) empty(R.drawable.ic_message, null, R.string.no_contact)
            items(found) { contact -> CallRow(contact.name, null) { choose(Callee(contact.name, contact.numbers)) } }
        }
    }
}

@Composable
internal fun RecentsScreen(recents: Reading<RecentCall>, core: WatchCore, choose: (Callee) -> Unit) {
    // Always the latest calls, unlike contacts, which take longer to read.
    LaunchedEffect(Unit) { core.readRecents() }
    ListScreen(R.string.recent_calls) {
        reading(recents, core::readRecents) { calls ->
            if (calls.isEmpty()) note(R.string.no_recent_calls)
            items(calls) { call ->
                val kind = when (call.kind) {
                    RecentCall.Kind.MISSED -> R.string.call_missed
                    RecentCall.Kind.RECEIVED -> R.string.call_received
                    RecentCall.Kind.MADE -> R.string.call_made
                    RecentCall.Kind.UNKNOWN -> R.string.call
                }
                val at = call.at?.atZone(ZoneId.systemDefault())?.toInstant()?.toEpochMilli()
                val ago = at?.let { DateUtils.getRelativeTimeSpanString(it, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS) }
                CallRow(call.name.ifEmpty { call.number }, listOfNotNull(stringResource(kind), ago).joinToString(" · ")) {
                    choose(Callee(call.name, listOf(PhoneNumber(call.number))))
                }
            }
        }
    }
}

@Composable
internal fun CalleeScreen(callee: Callee?, state: WatchState, core: WatchCore) {
    if (callee == null) return ListScreen(R.string.calls) {}
    var address by rememberSaveable { mutableStateOf("") }
    val write = rememberTextInput(stringResource(R.string.write_message), state.quickReplies) { core.write(address, it) }
    LaunchedEffect(callee) { core.clearWritten() }
    ListScreen(callee.name.ifBlank { callee.numbers.first().number }) {
        state.callProblem?.let { note(describe(it)) }
        for (phone in callee.numbers) {
            action(R.string.call_action, detail = { phone.number }, primary = true, icon = R.drawable.ic_call_line) { core.dial(callee.name, phone.number) }
            val written = state.written?.takeIf { it.address == phone.number }
            if (written != null) {
                note { written.text }
                note(written.result?.let(Notifier::describe) ?: R.string.reply_sending)
            }
            if (written == null || written.result != null) action(R.string.write_message, detail = { phone.number }, icon = R.drawable.ic_message) {
                address = phone.number
                write()
            }
            val favourite = Favourite(callee.name, phone)
            action(if (favourite in state.favourites) R.string.remove_favourite else R.string.add_favourite, detail = { stringResource(label(phone.kind)) }) {
                core.toggleFavourite(favourite)
            }
        }
    }
}

@Composable
internal fun KeypadScreen(problem: CallProblem?, core: WatchCore) {
    var number by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(Unit) { core.clearCallProblem() }
    // There is no room for a sentence above the keys.
    if (problem != null) {
        ListScreen(R.string.keypad) {
            note(describe(problem))
            action(R.string.start_again, primary = true) { core.clearCallProblem() }
        }
        return
    }
    val haptics = LocalHapticFeedback.current
    // Without the time, which leaves its place to the keys.
    ScreenScaffold(timeText = {}) {
        Column(Modifier.fillMaxSize().padding(horizontal = 22.dp, vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.weight(0.9f).fillMaxWidth(0.7f), contentAlignment = Alignment.BottomCenter) {
                // The end matters while typing.
                Text(number, maxLines = 1, overflow = TextOverflow.StartEllipsis, style = MaterialTheme.typography.titleMedium)
            }
            for (row in listOf("123", "456", "789", "+0<")) {
                Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    for (key in row) {
                        Key(key, Modifier.weight(1f)) {
                            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                            number = if (key == '<') number.dropLast(1) else if (number.length < MAX_DIGITS) number + key else number
                        }
                    }
                }
            }
            CompactButton({ core.dial("", number) }, enabled = number.any(Char::isDigit)) {
                Icon(painterResource(R.drawable.ic_call), stringResource(R.string.call_action))
            }
        }
    }
}

@Composable
private fun Key(key: Char, modifier: Modifier, onClick: () -> Unit) {
    val erase = stringResource(R.string.erase)
    Box(modifier.fillMaxHeight().clickable(role = Role.Button, onClick = onClick), contentAlignment = Alignment.Center) {
        if (key == '<') {
            Icon(painterResource(R.drawable.ic_backspace), erase)
        } else {
            Text(key.toString(), Modifier.semantics { contentDescription = key.toString() }, style = MaterialTheme.typography.titleLarge)
        }
    }
}

@Composable
private fun TransformingLazyColumnItemScope.CallRow(title: String, detail: String?, onClick: () -> Unit) = Entry(title, detail, icon = R.drawable.ic_call_line, onClick = onClick)

private fun <T> TransformingLazyColumnScope.reading(
    reading: Reading<T>,
    retry: () -> Unit,
    content: TransformingLazyColumnScope.(List<T>) -> Unit,
) = when (reading) {
    Reading.None, Reading.Busy -> waiting { stringResource(R.string.reading_iphone) }
    Reading.Failed -> {
        note(R.string.reading_failed)
        action(R.string.start_again, primary = true, onClick = retry)
    }
    is Reading.Done -> content(reading.items)
}

@StringRes
private fun label(kind: NumberKind): Int = when (kind) {
    NumberKind.MOBILE -> R.string.number_mobile
    NumberKind.HOME -> R.string.number_home
    NumberKind.WORK -> R.string.number_work
    NumberKind.OTHER -> R.string.number_other
}

@StringRes
private fun describe(problem: CallProblem): Int = when (problem) {
    CallProblem.NOT_CONNECTED -> R.string.calls_not_connected
    CallProblem.OTHER_PHONE -> R.string.call_other_phone
    CallProblem.EMERGENCY -> R.string.call_emergency
    CallProblem.BUSY -> R.string.call_busy
    CallProblem.REFUSED -> R.string.call_refused
    CallProblem.NOT_STARTED -> R.string.call_not_started
}

private fun plain(text: String) = Normalizer.normalize(text, Normalizer.Form.NFD).replace(MARKS, "").lowercase()

private val MARKS = Regex("\\p{Mn}+")
private const val MAX_DIGITS = 20
