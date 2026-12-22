package com.pradotec.wearsync

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.MediaMetadata
import android.media.VolumeProvider
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Handler
import com.pradotec.wearsync.media.NowPlaying
import com.pradotec.wearsync.media.RemoteCommand
import com.pradotec.wearsync.ui.MainActivity
import kotlin.math.roundToInt

/**
 * Shows the iPhone's music in the watch's own media controls. Use from [handler]'s thread only, on which
 * [send] is called too.
 */
class MediaControls(private val context: Context, private val handler: Handler, private val send: (RemoteCommand) -> Unit) {
    private val notifications = context.getSystemService(NotificationManager::class.java)
    private var session: MediaSession? = null

    init {
        notifications.createNotificationChannel(NotificationChannel(CHANNEL, context.getString(R.string.music), NotificationManager.IMPORTANCE_LOW))
    }

    fun update(playing: NowPlaying) {
        if (playing.isEmpty) return stop()
        val session = session ?: open().also { session = it }
        session.setMetadata(
            MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, playing.title)
                .putString(MediaMetadata.METADATA_KEY_ARTIST, playing.artist)
                .putString(MediaMetadata.METADATA_KEY_ALBUM, playing.album)
                .putLong(MediaMetadata.METADATA_KEY_DURATION, playing.durationMs ?: -1)
                .build(),
        )
        session.setPlaybackState(
            PlaybackState.Builder()
                .setState(
                    if (playing.playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED,
                    playing.positionMs, if (playing.playing) playing.rate else 0f, playing.positionAtMs,
                )
                .setActions(ACTIONS.filterKeys(playing::accepts).values.fold(0L, Long::or))
                .build(),
        )
        session.setPlaybackToRemote(volume(playing))
        session.isActive = true
        notifications.notify(ID, notification(session, playing))
    }

    fun stop() {
        session?.release() ?: return
        session = null
        notifications.cancel(ID)
    }

    private fun open() = MediaSession(context, "WearSync").apply {
        setCallback(
            object : MediaSession.Callback() {
                override fun onPlay() = send(RemoteCommand.PLAY)
                override fun onPause() = send(RemoteCommand.PAUSE)
                override fun onSkipToNext() = send(RemoteCommand.NEXT)
                override fun onSkipToPrevious() = send(RemoteCommand.PREVIOUS)
            },
            handler,
        )
    }

    /** The watch's volume control then acts on the iPhone. */
    private fun volume(playing: NowPlaying): VolumeProvider {
        val adjustable = playing.accepts(RemoteCommand.VOLUME_UP)
        val control = if (adjustable) VolumeProvider.VOLUME_CONTROL_RELATIVE else VolumeProvider.VOLUME_CONTROL_FIXED
        return object : VolumeProvider(control, VOLUME_STEPS, ((playing.volume ?: 0f) * VOLUME_STEPS).roundToInt()) {
            override fun onAdjustVolume(direction: Int) {
                if (direction > 0) send(RemoteCommand.VOLUME_UP) else if (direction < 0) send(RemoteCommand.VOLUME_DOWN)
            }
        }
    }

    private fun notification(session: MediaSession, playing: NowPlaying): Notification {
        val open = Intent(context, MainActivity::class.java).setAction(MainActivity.ACTION_MUSIC)
        return Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_play)
            .setContentTitle(playing.title)
            .setContentText(playing.artist)
            .setStyle(Notification.MediaStyle().setMediaSession(session.sessionToken))
            .setContentIntent(PendingIntent.getActivity(context, 0, open, PendingIntent.FLAG_IMMUTABLE))
            .setOngoing(playing.playing)
            .setLocalOnly(true)
            .build()
    }

    private companion object {
        const val ID = 1_000_000_003
        const val CHANNEL = "music"
        /** As many as iOS has. */
        const val VOLUME_STEPS = 16
        val ACTIONS = mapOf(
            RemoteCommand.PLAY to PlaybackState.ACTION_PLAY,
            RemoteCommand.PAUSE to PlaybackState.ACTION_PAUSE,
            RemoteCommand.NEXT to PlaybackState.ACTION_SKIP_TO_NEXT,
            RemoteCommand.PREVIOUS to PlaybackState.ACTION_SKIP_TO_PREVIOUS,
        )
    }
}
