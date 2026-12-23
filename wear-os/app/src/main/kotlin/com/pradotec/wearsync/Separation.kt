package com.pradotec.wearsync

import android.content.Context
import android.os.Handler
import android.os.PowerManager

/**
 * Warns that the iPhone stayed behind, once it has been out of reach for a while. Use from [handler]'s thread only.
 */
class Separation(context: Context, private val handler: Handler, private val warn: (Boolean) -> Unit) {
    // The handler's clock stops while the watch sleeps.
    private val awake = context.getSystemService(PowerManager::class.java)
        .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "wearsync:separation").apply { setReferenceCounted(false) }
    private val timer = Runnable {
        warned = true
        warn(true)
        awake.release()
    }
    private var wasConnected = false
    private var warned = false

    /** [expected]: the link was lost for a known reason, such as Bluetooth being turned off, or is of no interest. */
    fun update(connected: Boolean, expected: Boolean) {
        if (connected || expected) {
            cancel()
        } else if (wasConnected) {
            awake.acquire(DELAY_MS + 5_000)
            handler.postDelayed(timer, DELAY_MS)
        }
        wasConnected = connected
    }

    fun cancel() {
        handler.removeCallbacks(timer)
        if (awake.isHeld) awake.release()
        if (warned) warn(false)
        warned = false
    }

    private companion object {
        /** Short losses are frequent, and most end by themselves. */
        const val DELAY_MS = 45_000L
    }
}
