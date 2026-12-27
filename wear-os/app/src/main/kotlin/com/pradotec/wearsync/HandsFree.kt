package com.pradotec.wearsync

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import android.telephony.TelephonyManager
import com.pradotec.wearsync.bluetooth.LinkLog
import com.pradotec.wearsync.messages.Contacts

/** [dialled] is false for a call answered here. */
data class OngoingCall(val name: String, val dialled: Boolean)

enum class CallProblem { NOT_CONNECTED, OTHER_PHONE, EMERGENCY, BUSY, REFUSED, NOT_STARTED }

/**
 * Phone calls with their sound on the watch.
 *
 * When iOS uses the watch as a Bluetooth hands-free device, the watch's own phone system rings too, and
 * answering there moves the sound to the watch. A call placed there is dialled by the iPhone. Only Wear OS can make that connection: this class uses it
 * when it exists. Use from [handler]'s thread, except [status] and [allowed].
 */
@SuppressLint("MissingPermission") // `allowed` checks them.
class HandsFree(
    private val context: Context,
    private val handler: Handler,
    private val phoneAddress: () -> String?,
    private val isOnlyPhone: () -> Boolean,
    private val onCall: (OngoingCall?) -> Unit,
    private val onProblem: (CallProblem) -> Unit,
) {
    enum class Status { NOT_ALLOWED, NOT_CONNECTED, CONNECTED }

    private val telecom: TelecomManager? = context.getSystemService(TelecomManager::class.java)
    private val telephony: TelephonyManager? = context.getSystemService(TelephonyManager::class.java)
    private var call: OngoingCall? = null
    private var seen = false
    private var absences = 0
    private val check = Runnable { follow() }

    val allowed get() = PERMISSIONS.all { context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

    /** Android registers a phone account for each iPhone it is a hands-free device of. */
    val status: Status
        get() {
            if (!allowed) return Status.NOT_ALLOWED
            return if (accounts().isEmpty()) Status.NOT_CONNECTED else Status.CONNECTED
        }

    private fun accounts(): List<PhoneAccountHandle> =
        attempt { telecom?.callCapablePhoneAccounts }.orEmpty().filter { "hfpclient" in it.componentName.className.lowercase() }

    @Suppress("DEPRECATION") // Its replacement ignores calls that are not from the watch's own SIM.
    val isRinging: Boolean get() = allowed && attempt { telephony?.callState } == TelephonyManager.CALL_STATE_RINGING

    /** False when the watch does not have the call. */
    @Suppress("DEPRECATION") // The replacement is reserved to the default phone app.
    fun answer(name: String): Boolean {
        if (!isRinging || attempt { telecom?.acceptRingingCall() } == null) return false
        LinkLog.add("call answered on the watch")
        begin(OngoingCall(name, dialled = false))
        return true
    }

    /** Has the iPhone call [number], never the watch's own line. */
    fun dial(name: String, number: String) {
        val problem = tryToDial(name, number) ?: return
        LinkLog.add("call not placed: $problem")
        onProblem(problem)
    }

    private fun tryToDial(name: String, number: String): CallProblem? {
        val digits = Contacts.dialable(number) ?: return CallProblem.REFUSED
        // Android does not let an app dial them, and the iPhone's own way also gives the position.
        if (digits in EMERGENCY || attempt { telephony?.isEmergencyNumber(digits) } == true) return CallProblem.EMERGENCY
        if (!allowed) return CallProblem.NOT_CONNECTED
        val lines = accounts().ifEmpty { return CallProblem.NOT_CONNECTED }
        // Another phone must not make the call. Android names the line after the phone's address, but Wear OS has a
        // single line, "hfp", for whichever phone is connected: then the iPhone must be the only one it can be.
        val account = lines.firstOrNull { it.id.equals(phoneAddress(), ignoreCase = true) }
            ?: lines.singleOrNull()?.takeIf { !BluetoothAdapter.checkBluetoothAddress(it.id.uppercase()) && isOnlyPhone() }
            ?: return CallProblem.OTHER_PHONE
        if (call != null || attempt { telecom?.isInCall } == true) return CallProblem.BUSY
        val extras = Bundle().apply { putParcelable(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, account) }
        if (attempt { telecom?.placeCall(Uri.fromParts("tel", digits, null), extras) } == null) return CallProblem.REFUSED
        LinkLog.add("call placed from the watch")
        begin(OngoingCall(name, dialled = true))
        return null
    }

    private fun begin(call: OngoingCall) {
        this.call = call
        seen = false
        // The iPhone takes a moment to dial.
        absences = if (call.dialled) -DIAL_CHECKS else 0
        onCall(call)
        handler.removeCallbacks(check)
        handler.postDelayed(check, CHECK_MS)
    }

    /** Declines a ringing call or ends the current one. */
    @Suppress("DEPRECATION")
    fun end(): Boolean = allowed && attempt { telecom?.endCall() } == true

    fun stop() {
        handler.removeCallbacks(check)
        if (call == null) return
        call = null
        onCall(null)
    }

    /** The call may also end from the iPhone or by the other person. */
    private fun follow() {
        val present = attempt { telecom?.isInCall } == true
        seen = seen || present
        absences = if (present) 0 else absences + 1
        if (absences >= 2) {
            val failed = call?.dialled == true && !seen
            stop()
            if (failed) onProblem(CallProblem.NOT_STARTED)
        } else handler.postDelayed(check, CHECK_MS)
    }

    /** Some watches lack the phone system, or let only their own app use it. */
    private fun <T> attempt(action: () -> T?): T? = try {
        action()
    } catch (e: RuntimeException) {
        LinkLog.add("phone system refused: ${e.javaClass.simpleName}")
        null
    }

    companion object {
        /** Seen in the emulator of Wear OS 7.1: it keeps the calls of the watch for an Android phone, and offers no other line. */
        val mayBeReserved get() = Build.VERSION.SDK_INT >= 37

        val PERMISSIONS = listOf(Manifest.permission.READ_PHONE_STATE, Manifest.permission.ANSWER_PHONE_CALLS, Manifest.permission.CALL_PHONE)
        /** Internet calls reach a hands-free device for an instant only, so they stay on the iPhone. */
        const val PHONE_APP = "com.apple.mobilephone"
        private const val CHECK_MS = 1_500L
        private const val DIAL_CHECKS = 8

        /** Android's own list depends on a SIM card, which most watches do not have. */
        private val EMERGENCY = setOf("112", "911", "999", "000", "15", "17", "18", "110", "113", "114", "115", "118", "119", "144", "191", "196", "197")
    }
}
