package com.pradotec.wearsync

import android.app.NotificationManager
import android.content.Context
import android.os.Handler
import android.os.PowerManager
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.VibratorManager
import com.pradotec.wearsync.bluetooth.LinkLog

/** Vibrates without interruption while a call rings. Use from [handler]'s thread only. */
class CallRinger(context: Context, private val handler: Handler, private val onChange: (Int?) -> Unit) {
    private val vibrator = context.getSystemService(VibratorManager::class.java).defaultVibrator
    private val notifications = context.getSystemService(NotificationManager::class.java)
    private val power = context.getSystemService(PowerManager::class.java)
    private val timeout = Runnable { stop() }
    private val wake = Runnable { wakeScreen() }

    val isScreenOn: Boolean get() = power.isInteractive

    /** Item of the ringing call. */
    var ringing: Int? = null
        private set

    /** Vibrates at once, and turns the screen on after [wakeInMs]. */
    fun start(id: Int, wakeInMs: Long) {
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
        handler.removeCallbacks(wake)
        if (wakeInMs == 0L) {
            wakeScreen()
        } else {
            power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "wearsync:call-soon").acquire(wakeInMs + 1_000)
            handler.postDelayed(wake, wakeInMs)
        }
        onChange(id)
    }

    /** Stops for [id], or whatever rings when null. */
    fun stop(id: Int? = null) {
        if (ringing == null || (id != null && id != ringing)) return
        ringing = null
        handler.removeCallbacks(timeout)
        handler.removeCallbacks(wake)
        vibrator.cancel()
        onChange(null)
    }

    /** Turns the screen on after [wakeInMs], and keeps the watch awake until then and a little after. */
    fun wake(wakeInMs: Long) {
        power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "wearsync:alarm-soon").acquire(wakeInMs + WAKE_MS)
        handler.postDelayed(::wakeScreen, wakeInMs)
    }

    /** For an alarm that no notification may announce. */
    fun buzz(on: Boolean) {
        if (on) vibrator.vibrate(VibrationEffect.createWaveform(PATTERN, 0), VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM))
        else if (ringing == null) vibrator.cancel()
    }

    /** The call screen keeps it on afterwards. */
    @Suppress("DEPRECATION") // Its replacement needs an activity already on screen.
    private fun wakeScreen() = power
        .newWakeLock(PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP, "wearsync:call")
        .acquire(WAKE_MS)

    companion object {
        private const val WAKE_MS = 10_000L

        /** Some apps leave their notification behind after the call. */
        private const val MAX_RING_MS = 60_000L
        val PATTERN = longArrayOf(0, 600, 300, 600, 1_000)
    }
}
