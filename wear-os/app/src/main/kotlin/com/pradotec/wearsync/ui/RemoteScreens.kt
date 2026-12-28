package com.pradotec.wearsync.ui

import android.bluetooth.BluetoothAdapter
import android.content.ActivityNotFoundException
import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.rotary.onRotaryScrollEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.wear.compose.foundation.lazy.TransformingLazyColumnScope
import androidx.wear.compose.material3.FilledTonalIconButton
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Text
import com.pradotec.wearsync.R
import com.pradotec.wearsync.WatchCore
import com.pradotec.wearsync.bluetooth.LinkLog
import com.pradotec.wearsync.bluetooth.MouseButton
import com.pradotec.wearsync.bluetooth.RemoteKey
import com.pradotec.wearsync.bluetooth.RemoteState
import kotlin.math.roundToInt

/** The watch as the keyboard and mouse of a computer: slides, music, pointer. The iPhone has no part in it. */
@Composable
internal fun RemoteScreen(core: WatchCore, openPad: () -> Unit) {
    val context = LocalContext.current
    val remote by core.remote.state.collectAsStateWithLifecycle()
    // The answer does not matter: a computer that finds the watch shows up by itself.
    val visible = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {}
    WhileRemote(core)
    ListScreen(remote.host?.takeIf { remote.status == RemoteState.Status.CONNECTED } ?: stringResource(R.string.computer)) {
        when (remote.status) {
            RemoteState.Status.CLOSED, RemoteState.Status.STARTING -> note(R.string.starting)
            RemoteState.Status.UNSUPPORTED -> empty(R.drawable.ic_computer, null, R.string.remote_unsupported)
            RemoteState.Status.CONNECTING -> note { stringResource(R.string.remote_connecting, remote.host.orEmpty()) }
            RemoteState.Status.READY -> {
                remote.computers.forEach { (address, name) -> action({ name }, primary = true, icon = R.drawable.ic_computer) { core.connectComputer(address) } }
                action(R.string.remote_visible, primary = remote.computers.isEmpty()) {
                    try {
                        visible.launch(Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE).putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, VISIBLE_S))
                    } catch (e: ActivityNotFoundException) {
                        LinkLog.add("no page to make the watch visible: ${e.javaClass.simpleName}")
                        // Android makes the watch visible while this page is open.
                        runCatching { context.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) }
                    }
                }
                note(R.string.remote_pairing)
            }
            RemoteState.Status.CONNECTED -> {
                action(R.string.remote_pad, primary = true, onClick = openPad)
                note(R.string.remote_slides)
                keys(core, Key(R.drawable.ic_left, R.string.previous, RemoteKey.LEFT), Key(R.drawable.ic_right, R.string.next, RemoteKey.RIGHT))
                keys(core, Key(R.drawable.ic_play, R.string.remote_start_slides, RemoteKey.F5), Key(R.drawable.ic_stop, R.string.remote_escape, RemoteKey.ESCAPE))
                note(R.string.music)
                keys(core, Key(R.drawable.ic_previous, R.string.remote_previous_track, RemoteKey.PREVIOUS_TRACK), Key(R.drawable.ic_play_pause, R.string.remote_play, RemoteKey.PLAY_PAUSE), Key(R.drawable.ic_next, R.string.remote_next_track, RemoteKey.NEXT_TRACK))
                keys(core, Key(R.drawable.ic_minus, R.string.volume_down, RemoteKey.QUIETER), Key(R.drawable.ic_mute, R.string.remote_mute, RemoteKey.MUTE), Key(R.drawable.ic_plus, R.string.volume_up, RemoteKey.LOUDER))
                action(R.string.remote_disconnect, icon = R.drawable.ic_power) { core.disconnectComputer() }
            }
        }
    }
}

private class Key(val icon: Int, val name: Int, val key: RemoteKey)

private fun TransformingLazyColumnScope.keys(core: WatchCore, vararg keys: Key) = item {
    val haptics = LocalHapticFeedback.current
    Row(bare().padding(vertical = 2.dp), Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
        keys.forEach { key ->
            Round(key.icon, stringResource(key.name), size = if (keys.size == 2) 64 else 54) {
                haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                core.remoteKey(key.key)
            }
        }
    }
}

/** The whole screen moves the pointer. Its left edge still goes back, as everywhere on the watch. */
@Composable
internal fun RemotePadScreen(core: WatchCore, close: () -> Unit) {
    val remote by core.remote.state.collectAsStateWithLifecycle()
    val haptics = LocalHapticFeedback.current
    val focus = remember { FocusRequester() }
    WhileRemote(core)
    LaunchedEffect(remote.status) { if (remote.status != RemoteState.Status.CONNECTED) close() else focus.requestFocus() }
    val turned = remember { FloatArray(1) }
    Box(
        Modifier.fillMaxSize()
            .onRotaryScrollEvent { event ->
                turned[0] += event.verticalScrollPixels / PIXELS_PER_NOTCH
                val notches = turned[0].toInt()
                turned[0] -= notches
                if (notches != 0) core.movePointer(0, 0, -notches)
                true
            }
            .focusRequester(focus).focusable()
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    if (down.position.x < size.width * EDGE) return@awaitEachGesture
                    down.consume()
                    var rest = Offset.Zero
                    var moved = false
                    var released = false
                    withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                        while (!released && !moved) {
                            val change = awaitPointerEvent().changes.first()
                            change.consume()
                            released = !change.pressed
                            moved = (change.position - down.position).getDistance() > viewConfiguration.touchSlop
                        }
                    }
                    if (released) {
                        core.click(MouseButton.LEFT)
                        return@awaitEachGesture
                    }
                    if (!moved) {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        core.click(MouseButton.RIGHT)
                    }
                    while (true) {
                        val change = awaitPointerEvent().changes.first()
                        val step = change.position - change.previousPosition
                        change.consume()
                        if (!change.pressed) break
                        if (!moved) continue
                        rest += step * SPEED
                        val x = rest.x.roundToInt()
                        val y = rest.y.roundToInt()
                        rest -= Offset(x.toFloat(), y.toFloat())
                        if (x != 0 || y != 0) core.movePointer(x, y)
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            stringResource(R.string.remote_pad_help), Modifier.padding(horizontal = 32.dp), textAlign = TextAlign.Center,
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** The watch is a keyboard as long as one of these screens is there, and it stays lit. */
@Composable
private fun WhileRemote(core: WatchCore) {
    val view = LocalView.current
    LifecycleStartEffect(Unit) {
        core.openRemote()
        onStopOrDispose { core.closeRemote() }
    }
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
}

private const val VISIBLE_S = 120
private const val EDGE = 0.12f
private const val SPEED = 1.6f
private const val PIXELS_PER_NOTCH = 48f
