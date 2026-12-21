package com.pradotec.wearsync

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.os.Handler
import android.telecom.TelecomManager
import android.telephony.TelephonyManager
import com.pradotec.wearsync.bluetooth.LinkLog

/**
 * Phone calls with their sound on the watch.
 *
 * When iOS uses the watch as a Bluetooth hands-free device, the watch's own phone system rings too, and
 * answering there moves the sound to the watch. Only Wear OS can make that connection: this class uses it
 * when it exists. Use from [handler]'s thread, except [status] and [allowed].
 */
@SuppressLint("MissingPermission") // `allowed` checks them.
class HandsFree(private val context: Context, private val handler: Handler, private val onCall: (String?) -> Unit) {
    enum class Status { NOT_ALLOWED, NOT_CONNECTED, CONNECTED }

    private val telecom: TelecomManager? = context.getSystemService(TelecomManager::class.java)
    private val telephony: TelephonyManager? = context.getSystemService(TelephonyManager::class.java)
    private var caller: String? = null
    private var absences = 0
    private val check = Runnable { follow() }

    val allowed get() = PERMISSIONS.all { context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

    /** Android registers a phone account for each iPhone it is a hands-free device of. */
    val status: Status
        get() {
            if (!allowed) return Status.NOT_ALLOWED
            val accounts = attempt { telecom?.callCapablePhoneAccounts }.orEmpty()
            return if (accounts.any { "hfpclient" in it.componentName.className.lowercase() }) Status.CONNECTED else Status.NOT_CONNECTED
        }

    @Suppress("DEPRECATION") // Its replacement ignores calls that are not from the watch's own SIM.
    val isRinging: Boolean get() = allowed && attempt { telephony?.callState } == TelephonyManager.CALL_STATE_RINGING

    /** False when the watch does not have the call. */
    @Suppress("DEPRECATION") // The replacement is reserved to the default phone app.
    fun answer(name: String): Boolean {
        if (!isRinging || attempt { telecom?.acceptRingingCall() } == null) return false
        LinkLog.add("call answered on the watch")
        caller = name
        absences = 0
        onCall(name)
        handler.removeCallbacks(check)
        handler.postDelayed(check, CHECK_MS)
        return true
    }

    /** Declines a ringing call or ends the current one. */
    @Suppress("DEPRECATION")
    fun end(): Boolean = allowed && attempt { telecom?.endCall() } == true

    fun stop() {
        handler.removeCallbacks(check)
        if (caller == null) return
        caller = null
        onCall(null)
    }

    /** The call may also end from the iPhone or by the other person. */
    private fun follow() {
        absences = if (attempt { telecom?.isInCall } == true) 0 else absences + 1
        if (absences >= 2) stop() else handler.postDelayed(check, CHECK_MS)
    }

    /** Some watches lack the phone system, or let only their own app use it. */
    private fun <T> attempt(action: () -> T?): T? = try {
        action()
    } catch (e: RuntimeException) {
        LinkLog.add("phone system refused: ${e.javaClass.simpleName}")
        null
    }

    companion object {
        val PERMISSIONS = listOf(Manifest.permission.READ_PHONE_STATE, Manifest.permission.ANSWER_PHONE_CALLS)
        /** Internet calls reach a hands-free device for an instant only, so they stay on the iPhone. */
        const val PHONE_APP = "com.apple.mobilephone"
        private const val CHECK_MS = 1_500L
    }
}
