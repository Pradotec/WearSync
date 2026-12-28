package com.pradotec.wearsync

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaDataSource
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.Handler
import android.os.SystemClock
import com.pradotec.wearsync.bluetooth.LinkLog
import com.pradotec.wearsync.health.Vault
import com.pradotec.wearsync.health.replaceWith
import com.pradotec.wearsync.protocol.MessageType
import java.io.File
import java.io.IOException
import java.util.concurrent.Executors
import com.pradotec.wearsync.protocol.VoiceNotes as Transfer

/** [id] is when the recording began. [copied]: the iPhone has it. */
data class VoiceNote(val id: Long, val durationMs: Long, val copied: Boolean)

data class NotesState(
    /** The latest first. */
    val notes: List<VoiceNote> = emptyList(),
    /** On the clock of [SystemClock.elapsedRealtime], or null when nothing is being recorded. */
    val recordingSinceMs: Long? = null,
    val playing: Long? = null,
    /** The last recording could not be made. */
    val failed: Boolean = false,
) {
    /** A note that the iPhone does not have is never removed to make room. */
    val isFull get() = notes.count { !it.copied } >= NoteFolder.MAX_NOTES
}

/** The recordings kept on the watch, each in an encrypted file whose name holds the rest. */
class NoteFolder(private val folder: File, private val vault: Vault) {
    fun list(): List<VoiceNote> = files().mapNotNull(::read).sortedByDescending { it.id }

    fun add(id: Long, durationMs: Long, audio: ByteArray) {
        folder.mkdirs()
        File(folder, "$id-$durationMs.$WAITING").replaceWith(vault.seal(audio))
        list().drop(MAX_NOTES).filter { it.copied }.forEach { delete(it.id) }
    }

    fun audio(id: Long): ByteArray? = file(id)?.let { vault.open(it.readBytes()) }

    fun markCopied(id: Long) {
        file(id)?.let { it.renameTo(File(folder, "${it.nameWithoutExtension}.$COPIED")) }
    }

    fun delete(id: Long) {
        file(id)?.delete()
    }

    fun clear() {
        folder.deleteRecursively()
    }

    private fun files() = folder.listFiles().orEmpty().toList()
    private fun file(id: Long) = files().firstOrNull { read(it)?.id == id }

    private fun read(file: File): VoiceNote? {
        if (file.extension != WAITING && file.extension != COPIED) return null
        val numbers = file.nameWithoutExtension.split("-").mapNotNull(String::toLongOrNull)
        return if (numbers.size == 2) VoiceNote(numbers[0], numbers[1], file.extension == COPIED) else null
    }

    companion object {
        const val MAX_NOTES = 20
        private const val WAITING = "waiting"
        private const val COPIED = "copied"
    }
}

/**
 * Records, plays and hands voice notes to the iPhone. Use from [handler]'s thread only; [onChange] and [send] are
 * called there. Encryption takes a moment, so it has its own thread.
 */
class VoiceNotes(
    private val context: Context,
    vault: Vault,
    private val handler: Handler,
    private val onChange: (NotesState) -> Unit,
    private val send: (type: Int, payload: ByteArray) -> Unit,
) {
    private val folder = NoteFolder(File(context.noBackupFilesDir, "notes"), vault)

    /** Not encrypted, as Android writes it: gone as soon as the recording ends, or here if the app was killed. */
    private val recorded = File(context.cacheDir, "note.m4a")
    private val files = Executors.newSingleThreadExecutor()
    private val limit = Runnable { stopRecording() }
    private var state = NotesState()
    private var recorder: MediaRecorder? = null
    private var startedAt = 0L
    private var player: MediaPlayer? = null

    /** The note being copied, for [files]'s thread only. */
    private var outgoing: Pair<Long, ByteArray>? = null

    init {
        onFiles { recorded.delete() }
    }

    /** Without the permission to record, this only says that it failed. */
    fun record() {
        if (recorder != null || state.isFull) return
        stopPlaying()
        val created = MediaRecorder(context)
        try {
            created.setAudioSource(MediaRecorder.AudioSource.MIC)
            created.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            created.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            created.setAudioChannels(1)
            created.setAudioSamplingRate(16_000)
            created.setAudioEncodingBitRate(24_000)
            created.setOutputFile(recorded)
            created.prepare()
            created.start()
        } catch (e: Exception) { // of many kinds, for a microphone already in use or absent
            LinkLog.add("voice note not recorded: ${e.javaClass.simpleName}")
            created.release()
            return change(state.copy(failed = true))
        }
        recorder = created
        startedAt = System.currentTimeMillis()
        handler.postDelayed(limit, MAX_DURATION_MS)
        change(state.copy(recordingSinceMs = SystemClock.elapsedRealtime(), failed = false))
    }

    fun stopRecording() {
        val current = recorder ?: return
        val durationMs = SystemClock.elapsedRealtime() - (state.recordingSinceMs ?: 0)
        recorder = null
        handler.removeCallbacks(limit)
        val complete = try {
            current.stop()
            true
        } catch (_: RuntimeException) { // stopped before any sound
            false
        }
        current.release()
        change(state.copy(recordingSinceMs = null, failed = !complete))
        val id = startedAt
        onFiles {
            if (complete) folder.add(id, durationMs, recorded.readBytes())
            recorded.delete()
            offer()
        }
    }

    fun play(id: Long) {
        stopPlaying()
        if (recorder != null) return
        change(state.copy(playing = id))
        onFiles {
            val audio = folder.audio(id)
            handler.post { if (state.playing == id) start(audio) }
        }
    }

    private fun start(audio: ByteArray?) {
        if (audio == null) return stopPlaying()
        val created = MediaPlayer()
        player = created
        created.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
        created.setOnCompletionListener { stopPlaying() }
        created.setOnErrorListener { _, what, _ ->
            LinkLog.add("voice note not played: $what")
            stopPlaying()
            true
        }
        try {
            created.setDataSource(InMemory(audio))
            created.prepare()
            created.start()
        } catch (e: IOException) {
            LinkLog.add("voice note not played: ${e.javaClass.simpleName}")
            stopPlaying()
        }
    }

    fun stopPlaying() {
        player?.release()
        player = null
        if (state.playing != null) change(state.copy(playing = null))
    }

    fun delete(id: Long) {
        if (state.playing == id) stopPlaying()
        onFiles {
            folder.delete(id)
            if (outgoing?.first == id) outgoing = null
        }
    }

    /** When the iPhone app is there, or a note is ready. */
    fun onConnected() = onFiles { offer() }

    fun onRequest(id: Long, offset: Long) = onFiles {
        val audio = outgoing?.takeIf { it.first == id }?.second ?: folder.audio(id)?.also { outgoing = id to it }
        // Deleted here meanwhile: another one, then.
        val part = audio?.let { Transfer.part(id, offset, it) }
        if (part == null) offer() else reply(MessageType.VOICE_NOTE_PART, part)
    }

    fun onSaved(id: Long) = onFiles {
        folder.markCopied(id)
        outgoing = null
        LinkLog.add("voice note copied to the iPhone")
        offer()
    }

    fun clear() {
        stopRecording()
        stopPlaying()
        onFiles {
            folder.clear()
            outgoing = null
        }
    }

    /** One at a time, the oldest first. One that cannot be read any more must not hold back the others. */
    private fun offer() {
        val (note, audio) = folder.list().filter { !it.copied }.asReversed().firstNotNullOfOrNull { note ->
            (outgoing?.takeIf { it.first == note.id }?.second ?: folder.audio(note.id))?.let { note to it }
        } ?: return
        outgoing = note.id to audio
        reply(MessageType.VOICE_NOTE, Transfer.offer(note.id, note.durationMs, audio.size))
    }

    private fun reply(type: Int, payload: ByteArray) {
        handler.post { send(type, payload) }
    }

    /** What is kept is shown again after each action. */
    private fun onFiles(action: () -> Unit) = files.execute {
        val failed = try {
            action()
            false
        } catch (e: Exception) { // a full storage, or the Keystore
            LinkLog.add("voice note file: ${e.javaClass.simpleName}")
            true
        }
        val notes = folder.list()
        handler.post { change(state.copy(notes = notes, failed = state.failed || failed)) }
    }

    private fun change(next: NotesState) {
        if (next == state) return
        state = next
        onChange(next)
    }

    /** So that nothing is written in clear to be played. */
    private class InMemory(private val audio: ByteArray) : MediaDataSource() {
        override fun getSize() = audio.size.toLong()
        override fun close() = Unit

        override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
            if (position >= audio.size) return -1
            val count = minOf(size, audio.size - position.toInt())
            audio.copyInto(buffer, offset, position.toInt(), position.toInt() + count)
            return count
        }
    }

    companion object {
        const val MAX_DURATION_MS = 300_000L
    }
}
