package com.pradotec.wearsync.ui

import kotlinx.coroutines.delay
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.DisposableEffect
import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.res.pluralStringResource
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.material3.CheckboxButton
import androidx.wear.compose.material3.Text
import com.pradotec.wearsync.R
import com.pradotec.wearsync.WatchCore
import com.pradotec.wearsync.WatchState

/** The lists of the iPhone's Reminders app, such as the shopping. */
@Composable
internal fun ListsScreen(state: WatchState, open: (Int) -> Unit) = ListScreen(R.string.lists) {
    if (state.lists.isEmpty()) empty(R.drawable.ic_list, null, if (state.appConnected) R.string.lists_empty else R.string.agenda_needs_app)
    state.lists.forEachIndexed { index, list ->
        action({ list.name.ifBlank { stringResource(R.string.lists) } }, { pluralStringResource(R.plurals.to_do, list.items.size, list.items.size) }, icon = R.drawable.ic_list) { open(index) }
    }
}

/** What is ticked leaves the iPhone's list at once, or when it is back in range. */
@Composable
internal fun TasksScreen(index: Int?, state: WatchState, core: WatchCore) {
    val list = index?.let(state.lists::getOrNull) ?: return ListScreen(R.string.lists) { empty(R.drawable.ic_list, null, R.string.lists_empty) }
    val haptics = LocalHapticFeedback.current
    // Ticked for a moment first, which a second touch takes back.
    val ticked = remember { mutableStateMapOf<String, Long>() }
    LaunchedEffect(ticked.toMap()) {
        val first = ticked.minByOrNull { it.value } ?: return@LaunchedEffect
        delay(first.value - SystemClock.elapsedRealtime())
        core.completeReminder(first.key)
        ticked.remove(first.key)
    }
    DisposableEffect(Unit) { onDispose { ticked.keys.forEach(core::completeReminder) } }
    ListScreen(list.name) {
        items(list.items, key = { it.id }) { item ->
            CheckboxButton(item.id in ticked, {
                haptics.performHapticFeedback(if (it) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff)
                if (it) ticked[item.id] = SystemClock.elapsedRealtime() + UNDO_MS else ticked.remove(item.id)
            }, full(), transformation = edge()) { Text(item.title, maxLines = 3, overflow = TextOverflow.Ellipsis) }
        }
        if (list.items.isEmpty()) empty(R.drawable.ic_list, R.string.all_done) { "" }
        if (!state.appConnected) note(R.string.ticked_later)
    }
}

/** What is drunk goes to Apple Health, as the breathing does. */
@Composable
internal fun WaterScreen(state: WatchState, core: WatchCore) {
    val haptics = LocalHapticFeedback.current
    var added by remember { mutableIntStateOf(0) }
    val latest by rememberUpdatedState(added)
    LaunchedEffect(added) {
        if (added == 0) return@LaunchedEffect
        delay(UNDO_MS)
        core.drink(added)
        added = 0
    }
    DisposableEffect(Unit) { onDispose { if (latest > 0) core.drink(latest) } }
    ListScreen(R.string.water) {
        line(style = { androidx.wear.compose.material3.MaterialTheme.typography.displayMedium }) { stringResource(R.string.litres, (state.water.today() + added) / 1000.0) }
        note(R.string.water_today)
        if (added > 0) action(R.string.undo, icon = R.drawable.ic_reset) { added = 0 }
        items(listOf(R.string.glass to 200, R.string.bottle to 330, R.string.big_bottle to 500)) { (name, millilitres) ->
            Entry(stringResource(name), "$millilitres ml", icon = R.drawable.ic_drop) {
                haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                added += millilitres
            }
        }
    }
}

private const val UNDO_MS = 4_000L
