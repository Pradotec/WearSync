package com.pradotec.wearsync.ui

import android.os.SystemClock
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.rotary.onRotaryScrollEvent
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.wear.compose.material3.CircularProgressIndicator
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ProgressIndicatorDefaults
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.Text
import com.pradotec.wearsync.R
import com.pradotec.wearsync.WatchCore
import com.pradotec.wearsync.WatchState
import com.pradotec.wearsync.bluetooth.LinkStateMachine
import com.pradotec.wearsync.media.NowPlaying
import com.pradotec.wearsync.media.RemoteCommand
import kotlinx.coroutines.delay

/** Everything on one screen: the edge shows how far the track is, and the crown changes the volume. */
@Composable
internal fun MusicScreen(state: WatchState, core: WatchCore) {
    val media = state.media
    if (state.link != LinkStateMachine.State.READY) return ListScreen(R.string.music) { empty(R.drawable.ic_music, null, R.string.not_connected) }
    val haptics = LocalHapticFeedback.current
    val focus = remember { FocusRequester() }
    val turned = remember { FloatArray(1) }
    var touched by remember { mutableIntStateOf(0) }
    val volume = { louder: Boolean ->
        haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
        touched++
        core.media(if (louder) RemoteCommand.VOLUME_UP else RemoteCommand.VOLUME_DOWN)
    }
    LaunchedEffect(Unit) { focus.requestFocus() }
    ScreenScaffold {
        Box(
            Modifier.fillMaxSize().onRotaryScrollEvent { event ->
                turned[0] += event.verticalScrollPixels / PIXELS_PER_NOTCH
                val notches = turned[0].toInt()
                turned[0] -= notches
                if (notches != 0 && media.accepts(RemoteCommand.VOLUME_UP)) volume(notches > 0)
                true
            }.focusRequester(focus).focusable(),
            contentAlignment = Alignment.Center,
        ) {
            Progress(media)
            Column(Modifier.fillMaxSize().padding(horizontal = 18.dp), Arrangement.Center, Alignment.CenterHorizontally) {
                val empty = media.isEmpty
                Text(
                    if (empty) stringResource(R.string.start_music) else media.title, Modifier.fillMaxWidth(0.82f), textAlign = TextAlign.Center,
                    maxLines = 2, overflow = TextOverflow.Ellipsis, style = if (empty) MaterialTheme.typography.bodySmall else MaterialTheme.typography.titleMedium,
                )
                // For a moment, what the crown or the buttons changed.
                Text(
                    volumeText(media, touched) ?: media.artist, Modifier.fillMaxWidth(0.8f), textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(Modifier.padding(vertical = 8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                    Round(R.drawable.ic_previous, stringResource(R.string.previous), size = 48, enabled = media.accepts(RemoteCommand.PREVIOUS)) { core.media(RemoteCommand.PREVIOUS) }
                    val command = if (media.playing) RemoteCommand.PAUSE else RemoteCommand.PLAY
                    Round(if (media.playing) R.drawable.ic_pause else R.drawable.ic_play, stringResource(if (media.playing) R.string.pause else R.string.play), filled = true, size = 64, enabled = media.accepts(command)) { core.media(command) }
                    Round(R.drawable.ic_next, stringResource(R.string.next), size = 48, enabled = media.accepts(RemoteCommand.NEXT)) { core.media(RemoteCommand.NEXT) }
                }
                if (media.accepts(RemoteCommand.VOLUME_UP)) Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                    Round(R.drawable.ic_minus, stringResource(R.string.volume_down), size = 44) { volume(false) }
                    Round(R.drawable.ic_plus, stringResource(R.string.volume_up), size = 44) { volume(true) }
                }
            }
        }
    }
}

@Composable
private fun volumeText(media: NowPlaying, touched: Int): String? {
    val shown by produceState(false, touched) {
        value = touched > 0
        delay(1_500)
        value = false
    }
    return if (shown) stringResource(R.string.volume_at, ((media.volume ?: return null) * 100).toInt()) else null
}

@Composable
private fun Progress(media: NowPlaying) {
    val duration = media.durationMs?.takeIf { it > 0 } ?: return
    val now by produceState(SystemClock.elapsedRealtime(), media) {
        while (true) {
            value = SystemClock.elapsedRealtime()
            if (!media.playing) break
            delay(1_000)
        }
    }
    val position = media.positionMs + if (media.playing) ((now - media.positionAtMs) * media.rate).toLong() else 0
    CircularProgressIndicator(
        progress = { (position.toFloat() / duration).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxSize().padding(2.dp), strokeWidth = 4.dp,
        colors = ProgressIndicatorDefaults.colors(indicatorColor = MaterialTheme.colorScheme.primary, trackColor = MaterialTheme.colorScheme.surfaceContainerHigh),
    )
}

private const val PIXELS_PER_NOTCH = 48f
