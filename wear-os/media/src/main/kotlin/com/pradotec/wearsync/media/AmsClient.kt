package com.pradotec.wearsync.media

import java.util.UUID

/** Apple Media Service, which iOS offers to bonded accessories for whatever app is playing. */
object AmsUuids {
    val SERVICE: UUID = UUID.fromString("89D3502B-0F36-433A-8EF4-C502AD55F8DC")
    val REMOTE_COMMAND: UUID = UUID.fromString("9B3C81D8-57B1-4A8A-B8DF-0E56F7CA51C2")
    val ENTITY_UPDATE: UUID = UUID.fromString("2F7CABCE-808D-411F-9A0C-BB92BA96C102")
    val ENTITY_ATTRIBUTE: UUID = UUID.fromString("C6B2F38C-23AB-46D8-A6AB-A3A870BBD5D7")
}

enum class RemoteCommand(val id: Int) { PLAY(0), PAUSE(1), NEXT(3), PREVIOUS(4), VOLUME_UP(5), VOLUME_DOWN(6) }

data class NowPlaying(
    val app: String = "",
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val durationMs: Long? = null,
    val playing: Boolean = false,
    val rate: Float = 0f,
    /** Position at [positionAtMs], on the clock given to [AmsClient]. */
    val positionMs: Long = 0,
    val positionAtMs: Long = 0,
    /** From 0 to 1. */
    val volume: Float? = null,
    /** Null until iOS tells which commands the player accepts. */
    val commands: Set<RemoteCommand>? = null,
) {
    val isEmpty get() = title.isBlank() && artist.isBlank()
    fun accepts(command: RemoteCommand) = commands == null || command in commands
}

/** Turns AMS values into [NowPlaying]. Not thread-safe. */
class AmsClient(private val clock: () -> Long, private val listener: Listener) {
    interface Listener {
        fun onNowPlaying(state: NowPlaying)
        /** The value was cut to fit the packet: read it whole, then call [onAttribute]. */
        fun readAttribute(entity: Int, attribute: Int)
        /** iOS does not always announce a new track, but always a new position. */
        fun onTrackMayHaveChanged()
    }

    var state = NowPlaying()
        private set

    fun reset() = change(NowPlaying())

    /** A notification of the Entity Update characteristic. */
    fun onEntityUpdate(value: ByteArray) {
        if (value.size < 3) return
        val entity = value[0].toInt()
        val attribute = value[1].toInt()
        if (value[2].toInt() and TRUNCATED != 0) return listener.readAttribute(entity, attribute)
        onAttribute(entity, attribute, value.decodeToString(startIndex = 3))
        if (entity == PLAYER && attribute == PLAYBACK) listener.onTrackMayHaveChanged()
    }

    fun onAttribute(entity: Int, attribute: Int, value: String) = when (entity to attribute) {
        // Without a player, iOS sends empty values.
        PLAYER to NAME -> change(if (value.isEmpty()) NowPlaying(volume = state.volume, commands = state.commands) else state.copy(app = value))
        PLAYER to PLAYBACK -> onPlayback(value)
        PLAYER to VOLUME -> change(state.copy(volume = value.toFloatOrNull()?.coerceIn(0f, 1f)))
        TRACK to ARTIST -> change(state.copy(artist = value))
        TRACK to ALBUM -> change(state.copy(album = value))
        TRACK to TITLE -> change(state.copy(title = value))
        TRACK to DURATION -> change(state.copy(durationMs = milliseconds(value)?.takeIf { it > 0 }))
        else -> Unit
    }

    /** A notification of the Remote Command characteristic: the accepted commands. */
    fun onCommands(value: ByteArray) {
        val ids = value.map { it.toInt() }
        change(state.copy(commands = RemoteCommand.entries.filterTo(mutableSetOf()) { it.id in ids }))
    }

    /** "state,rate,elapsed seconds" */
    private fun onPlayback(value: String) {
        val parts = value.split(',')
        val mode = parts.first().toIntOrNull()
        change(
            state.copy(
                playing = mode != null && mode != PAUSED,
                rate = parts.getOrNull(1)?.toFloatOrNull()?.takeIf(Float::isFinite) ?: 0f,
                positionMs = parts.getOrNull(2)?.let(::milliseconds) ?: 0,
                positionAtMs = clock(),
            ),
        )
    }

    private fun milliseconds(seconds: String): Long? =
        seconds.toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0 }?.let { (it * 1000).toLong() }

    private fun change(new: NowPlaying) {
        if (new == state) return
        state = new
        listener.onNowPlaying(new)
    }

    companion object {
        private const val PLAYER = 0
        private const val TRACK = 2
        private const val NAME = 0
        private const val PLAYBACK = 1
        private const val VOLUME = 2
        private const val ARTIST = 0
        private const val ALBUM = 1
        private const val TITLE = 2
        private const val DURATION = 3
        private const val PAUSED = 0
        private const val TRUNCATED = 1

        /** Written to Entity Update to follow these attributes: an entity, then its attributes. */
        val REGISTRATIONS = listOf(byteArrayOf(0, 0, 1, 2), byteArrayOf(2, 0, 1, 2, 3))
        val TRACK_ATTRIBUTES = listOf(TITLE, ARTIST, ALBUM, DURATION).map { TRACK to it }
    }
}
