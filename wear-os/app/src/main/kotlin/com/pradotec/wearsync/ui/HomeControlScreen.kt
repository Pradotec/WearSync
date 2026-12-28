package com.pradotec.wearsync.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.TransformingLazyColumnItemScope
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.material3.Card
import androidx.wear.compose.material3.CardDefaults
import androidx.wear.compose.material3.CircularProgressIndicator
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Text
import com.pradotec.wearsync.R
import com.pradotec.wearsync.WatchCore
import com.pradotec.wearsync.WatchState
import com.pradotec.wearsync.protocol.Home
import com.pradotec.wearsync.protocol.HomeCommand
import com.pradotec.wearsync.protocol.HomeItem
import kotlinx.coroutines.delay

/** Home Assistant, through the iPhone. The state shown is what the home answered, never a guess. */
@Composable
internal fun HomeControlScreen(state: WatchState, core: WatchCore) {
    LaunchedEffect(state.appConnected) { core.requestHome() }
    ListScreen(R.string.home) {
        when {
            state.home.status == Home.Status.OFF -> return@ListScreen empty(R.drawable.ic_home, null, R.string.home_off)
            !state.appConnected -> return@ListScreen empty(R.drawable.ic_home, null, R.string.home_needs_app)
            state.home.status == Home.Status.UNREACHABLE -> note(R.string.home_unreachable)
            state.home.status == Home.Status.REFUSED -> note(R.string.home_refused)
            state.home.items.isEmpty() -> empty(R.drawable.ic_home, null, R.string.home_empty)
        }
        items(state.home.items, key = { it.id }) { Device(it, core) }
    }
}

/** One card for each: its name, its state, and what can be done with it. */
@Composable
private fun TransformingLazyColumnItemScope.Device(item: HomeItem, core: WatchCore) {
    val haptics = LocalHapticFeedback.current
    // Asked for, and not answered yet.
    var pending by remember(item) { mutableStateOf(false) }
    val send = { command: HomeCommand ->
        haptics.performHapticFeedback(if (command != HomeCommand.MAIN) HapticFeedbackType.SegmentTick else if (item.isOn) HapticFeedbackType.ToggleOff else HapticFeedbackType.ToggleOn)
        pending = true
        core.controlHome(item.id, command)
    }
    LaunchedEffect(pending) {
        delay(PATIENCE_MS)
        pending = false
    }
    val steps = when (item.kind) {
        HomeItem.Kind.COVER -> listOf(Triple(R.drawable.ic_up, R.string.open, HomeCommand.UP), Triple(R.drawable.ic_stop, R.string.stop, HomeCommand.STOP), Triple(R.drawable.ic_down, R.string.close, HomeCommand.DOWN))
        HomeItem.Kind.CLIMATE -> listOf(Triple(R.drawable.ic_minus, R.string.cooler, HomeCommand.DOWN), Triple(R.drawable.ic_plus, R.string.warmer, HomeCommand.UP))
        HomeItem.Kind.LEVEL -> listOf(Triple(R.drawable.ic_minus, R.string.less, HomeCommand.DOWN), Triple(R.drawable.ic_power, R.string.turn_on_off, HomeCommand.MAIN), Triple(R.drawable.ic_plus, R.string.more, HomeCommand.UP))
        else -> emptyList()
    }
    val lit = item.isOn && item.kind != HomeItem.Kind.SENSOR && item.kind != HomeItem.Kind.LOCK
    val scheme = MaterialTheme.colorScheme
    val colors = CardDefaults.cardColors(
        containerColor = if (lit) scheme.primaryContainer else scheme.surfaceContainer, contentColor = if (lit) scheme.onPrimaryContainer else scheme.onSurface,
    )
    val touchable = item.kind !in listOf(HomeItem.Kind.SENSOR, HomeItem.Kind.COVER, HomeItem.Kind.CLIMATE)
    Card({ if (touchable) send(HomeCommand.MAIN) }, full(), enabled = touchable || steps.isNotEmpty(), transformation = edge(), colors = colors) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(painterResource(icon(item)), null, Modifier.size(22.dp), tint = if (lit) scheme.onPrimaryContainer else scheme.primaryDim)
            Column(Modifier.weight(1f)) {
                Text(item.name, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val text = shown(item)
                if (text.isNotEmpty()) Text(text, style = MaterialTheme.typography.bodySmall, color = if (lit) scheme.onPrimaryContainer else scheme.onSurfaceVariant)
            }
            if (pending) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 3.dp)
        }
        if (steps.isNotEmpty()) Row(Modifier.fillMaxWidth().padding(top = 6.dp), Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
            steps.forEach { (icon, name, command) -> Round(icon, "${item.name}, ${stringResource(name)}", filled = command == HomeCommand.MAIN && item.isOn, size = 46) { send(command) } }
        }
    }
}

private fun icon(item: HomeItem) = when (item.kind) {
    HomeItem.Kind.TOGGLE, HomeItem.Kind.LEVEL -> when (item.id.substringBefore('.')) {
        "light" -> R.drawable.ic_bulb
        "media_player" -> R.drawable.ic_music
        "fan" -> R.drawable.ic_breathe
        else -> R.drawable.ic_power
    }
    HomeItem.Kind.ACTION -> R.drawable.ic_play
    HomeItem.Kind.COVER -> R.drawable.ic_blind
    HomeItem.Kind.CLIMATE -> R.drawable.ic_thermometer
    HomeItem.Kind.SENSOR -> R.drawable.ic_pulse
    HomeItem.Kind.LOCK -> R.drawable.ic_lock
}

private const val PATIENCE_MS = 6_000L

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
