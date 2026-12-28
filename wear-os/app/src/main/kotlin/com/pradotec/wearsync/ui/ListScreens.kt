package com.pradotec.wearsync.ui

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
    ListScreen(list.name) {
        items(list.items, key = { it.id }) { item ->
            CheckboxButton(false, {
                haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                core.completeReminder(item.id)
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
    ListScreen(R.string.water) {
        line(style = { androidx.wear.compose.material3.MaterialTheme.typography.displayMedium }) { stringResource(R.string.litres, state.water.today() / 1000.0) }
        note(R.string.water_today)
        items(listOf(R.string.glass to 200, R.string.bottle to 330, R.string.big_bottle to 500)) { (name, millilitres) ->
            Entry(stringResource(name), "$millilitres ml", icon = R.drawable.ic_drop) {
                haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                core.drink(millilitres)
            }
        }
    }
}
