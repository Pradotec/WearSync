package com.pradotec.wearsync.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.SystemClock
import android.text.format.DateUtils
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.material3.FilledTonalButton
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Text
import com.pradotec.wearsync.NoteFolder
import com.pradotec.wearsync.R
import com.pradotec.wearsync.VoiceNote
import com.pradotec.wearsync.VoiceNotes
import com.pradotec.wearsync.WatchCore
import com.pradotec.wearsync.WatchState
import kotlinx.coroutines.delay

/** Recording goes on only while this screen is shown: nothing is ever recorded out of sight. */
@Composable
internal fun NotesScreen(state: WatchState, core: WatchCore, open: (Long) -> Unit) {
    val context = LocalContext.current
    val view = LocalView.current
    val since = state.notes.recordingSinceMs
    var refused by remember { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        refused = !granted
        if (granted) core.recordNote()
    }
    LifecycleStartEffect(Unit) { onStopOrDispose { core.stopRecordingNote() } }
    DisposableEffect(view, since != null) {
        view.keepScreenOn = since != null
        onDispose { view.keepScreenOn = false }
    }
    ListScreen(R.string.voice_notes) {
        if (since != null) {
            item { Elapsed(since) }
            action(R.string.stop, primary = true) { core.stopRecordingNote() }
            return@ListScreen note { stringResource(R.string.note_recording, VoiceNotes.MAX_DURATION_MS / 60_000) }
        }
        if (state.notes.isFull) {
            note { stringResource(R.string.notes_full, NoteFolder.MAX_NOTES) }
        } else {
            action(R.string.record, primary = true, icon = R.drawable.ic_mic) {
                if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) core.recordNote()
                else permission.launch(Manifest.permission.RECORD_AUDIO)
            }
        }
        if (refused) note(R.string.note_needs_access) else if (state.notes.failed) note(R.string.note_failed)
        if (state.notes.notes.isEmpty()) return@ListScreen empty(R.drawable.ic_mic, null, R.string.notes_empty)
        items(state.notes.notes) { recorded ->
            Entry(date(recorded), detail(recorded), icon = R.drawable.ic_mic) { open(recorded.id) }
        }
    }
}

@Composable
internal fun NoteScreen(recorded: VoiceNote?, state: WatchState, core: WatchCore, close: () -> Unit) {
    val view = LocalView.current
    val playing = recorded != null && state.notes.playing == recorded.id
    var asking by remember { mutableStateOf(false) }
    LifecycleStartEffect(Unit) { onStopOrDispose { core.stopPlayingNote() } }
    // Android stops the screen, and so the note, when nobody touches it.
    DisposableEffect(view, playing) {
        view.keepScreenOn = playing
        onDispose { view.keepScreenOn = false }
    }
    ListScreen(R.string.voice_note) {
        if (recorded == null) return@ListScreen
        note { date(recorded) }
        note { detail(recorded) }
        if (playing) action(R.string.stop, primary = true) { core.stopPlayingNote() }
        else action(R.string.listen, primary = true) { core.playNote(recorded.id) }
        if (!recorded.copied) note(R.string.note_only_here)
        action(R.string.delete, icon = R.drawable.ic_delete, danger = true) { asking = true }
    }
    Confirm(asking, R.string.delete_note_question, if (recorded?.copied == false) R.string.note_only_here else null, { asking = false }) {
        recorded?.let { core.deleteNote(it.id) }
        close()
    }
}

@Composable
private fun Elapsed(sinceMs: Long) {
    val seconds by produceState(0L, sinceMs) {
        while (true) {
            value = (SystemClock.elapsedRealtime() - sinceMs) / 1_000
            delay(250)
        }
    }
    Text(DateUtils.formatElapsedTime(seconds), Modifier.fillMaxWidth(), textAlign = TextAlign.Center, color = Orange, style = MaterialTheme.typography.displayMedium)
}

@Composable
private fun date(recorded: VoiceNote) =
    DateUtils.formatDateTime(LocalContext.current, recorded.id, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_ALL or DateUtils.FORMAT_NO_YEAR)

@Composable
private fun detail(recorded: VoiceNote) =
    DateUtils.formatElapsedTime(recorded.durationMs / 1_000) + " · " + stringResource(if (recorded.copied) R.string.note_copied else R.string.note_waiting)
