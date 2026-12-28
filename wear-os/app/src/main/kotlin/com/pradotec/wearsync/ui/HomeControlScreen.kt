package com.pradotec.wearsync.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.FilledIconButton
import androidx.wear.compose.material3.FilledTonalButton
import androidx.wear.compose.material3.FilledTonalIconButton
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Text
import com.pradotec.wearsync.R
import com.pradotec.wearsync.WatchCore
import com.pradotec.wearsync.WatchState
import com.pradotec.wearsync.protocol.Home
import com.pradotec.wearsync.protocol.HomeCommand
import com.pradotec.wearsync.protocol.HomeItem

/** Home Assistant, through the iPhone. Lit buttons are on; the state shown is what the home answered, never a guess. */
@Composable
internal fun HomeControlScreen(state: WatchState, core: WatchCore) {
    LaunchedEffect(state.appConnected) { core.requestHome() }
    ListScreen(R.string.home) {
        when {
            state.home.status == Home.Status.OFF -> return@ListScreen note(R.string.home_off)
            !state.appConnected -> return@ListScreen note(R.string.home_needs_app)
            state.home.status == Home.Status.UNREACHABLE -> note(R.string.home_unreachable)
            state.home.status == Home.Status.REFUSED -> note(R.string.home_refused)
            state.home.items.isEmpty() -> note(R.string.home_empty)
        }
        items(state.home.items) { item ->
            when (item.kind) {
                HomeItem.Kind.SENSOR -> Text("${item.name}\n${shown(item)}", Modifier.fillMaxWidth(), textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium)
                HomeItem.Kind.COVER -> Steps(item, listOf(Triple("▲", R.string.open, HomeCommand.UP), Triple("■", R.string.stop, HomeCommand.STOP), Triple("▼", R.string.close, HomeCommand.DOWN)), core)
                HomeItem.Kind.CLIMATE -> Steps(item, listOf(Triple("−", R.string.cooler, HomeCommand.DOWN), Triple("+", R.string.warmer, HomeCommand.UP)), core)
                HomeItem.Kind.LEVEL -> Steps(
                    item, listOf(Triple("−", R.string.less, HomeCommand.DOWN), Triple("⏻", R.string.turn_on_off, HomeCommand.MAIN), Triple("+", R.string.more, HomeCommand.UP)), core,
                )
                HomeItem.Kind.TOGGLE, HomeItem.Kind.ACTION, HomeItem.Kind.LOCK -> {
                    val click: () -> Unit = { core.controlHome(item.id, HomeCommand.MAIN) }
                    val label: @Composable RowScope.() -> Unit = { Text(item.name, Modifier.fillMaxWidth(), textAlign = TextAlign.Center) }
                    val detail: (@Composable RowScope.() -> Unit)? =
                        shown(item).ifEmpty { null }?.let { { Text(it, Modifier.fillMaxWidth(), textAlign = TextAlign.Center) } }
                    if (item.isOn) Button(click, Modifier.fillMaxWidth(), secondaryLabel = detail, label = label)
                    else FilledTonalButton(click, Modifier.fillMaxWidth(), secondaryLabel = detail, label = label)
                }
            }
        }
    }
}

@Composable
private fun Steps(item: HomeItem, buttons: List<Triple<String, Int, HomeCommand>>, core: WatchCore) =
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(listOf(item.name, shown(item)).filter(String::isNotEmpty).joinToString("\n"), textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            buttons.forEach { (symbol, name, command) ->
                val description = "${item.name}, ${stringResource(name)}"
                val click = { core.controlHome(item.id, command); Unit }
                val modifier = Modifier.semantics { contentDescription = description }
                if (command == HomeCommand.MAIN && item.isOn) FilledIconButton(click, modifier) { Text(symbol) } else FilledTonalIconButton(click, modifier) { Text(symbol) }
            }
        }
    }

/** Home Assistant's own words are English; measurements stay as they are. */
@Composable
private fun shown(item: HomeItem): String = when (item.state) {
    "on" -> stringResource(R.string.home_state_on)
    "off" -> stringResource(R.string.home_state_off)
    "open" -> stringResource(R.string.state_open)
    "closed" -> stringResource(R.string.state_closed)
    "opening" -> stringResource(R.string.state_opening)
    "closing" -> stringResource(R.string.state_closing)
    "locked" -> stringResource(R.string.state_locked)
    "unlocked" -> stringResource(R.string.state_unlocked)
    "playing" -> stringResource(R.string.state_playing)
    "paused" -> stringResource(R.string.paused)
    "home" -> stringResource(R.string.state_home)
    "not_home" -> stringResource(R.string.state_away)
    "cleaning" -> stringResource(R.string.state_cleaning)
    "docked" -> stringResource(R.string.state_docked)
    "returning" -> stringResource(R.string.state_returning)
    "idle", "standby" -> stringResource(R.string.state_idle)
    "unavailable", "unknown" -> stringResource(R.string.state_unavailable)
    else -> item.state
}
