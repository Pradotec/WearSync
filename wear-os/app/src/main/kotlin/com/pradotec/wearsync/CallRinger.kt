package com.pradotec.wearsync

import android.app.NotificationManager
import android.content.Context
import android.os.Handler
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.VibratorManager
import com.pradotec.wearsync.bluetooth.LinkLog

/** Vibrates without interruption while a call rings. Use from [handler]'s thread only. */
class CallRinger(context: Context, private val handler: Handler, private val onChange: (Int?) -> Unit) {
    private val vibrator = context.getSystemService(VibratorManager::class.java).defaultVibrator
    private val notifications = context.getSystemService(NotificationManager::class.java)
    private val timeout = Runnable { stop() }

    /** Item of the ringing call. */
    var ringing: Int? = null
        private set

    fun start(id: Int) {
        ringing = id
        handler.removeCallbacks(timeout)
        handler.postDelayed(timeout, MAX_RING_MS)
        // Vibrating directly bypasses Do Not Disturb, so check it.
        if (notifications.currentInterruptionFilter <= NotificationManager.INTERRUPTION_FILTER_ALL) {
            vibrator.vibrate(
                VibrationEffect.createWaveform(PATTERN, 0),
                VibrationAttributes.createForUsage(VibrationAttributes.USAGE_RINGTONE),
            )
        } else {
            LinkLog.add("call not vibrating: Do Not Disturb")
        }
        onChange(id)
    }

    /** Stops for [id], or whatever rings when null. */
    fun stop(id: Int? = null) {
        if (ringing == null || (id != null && id != ringing)) return
        ringing = null
        handler.removeCallbacks(timeout)
        vibrator.cancel()
        onChange(null)
    }

    private companion object {
        /** Some apps leave their notification behind after the call. */
        const val MAX_RING_MS = 60_000L
        val PATTERN = longArrayOf(0, 600, 300, 600, 1_000)
    }
}
