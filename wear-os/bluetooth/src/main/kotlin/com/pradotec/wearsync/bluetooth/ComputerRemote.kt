package com.pradotec.wearsync.bluetooth

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHidDevice
import android.bluetooth.BluetoothHidDeviceAppSdpSettings
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.os.Handler
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class RemoteState(
    val status: Status = Status.CLOSED,
    /** The computer controlled. */
    val host: String? = null,
    /** Those already paired with the watch: address and name. */
    val computers: List<Pair<String, String>> = emptyList(),
) {
    enum class Status {
        CLOSED, STARTING,
        /** This watch does not let an app be a keyboard. */
        UNSUPPORTED,
        READY, CONNECTING, CONNECTED,
    }
}

/**
 * Makes the watch a Bluetooth keyboard and mouse for a computer, only while its screen is in use. It sends the keys
 * the user touches and nothing else. Call it from [handler]'s thread.
 */
@SuppressLint("MissingPermission") // A missing permission is reported as an unsupported watch.
class ComputerRemote(private val context: Context, private val handler: Handler, private val phoneAddress: () -> String?) {
    private val adapter: BluetoothAdapter? = context.getSystemService(BluetoothManager::class.java)?.adapter
    private val mutable = MutableStateFlow(RemoteState())
    val state: StateFlow<RemoteState> = mutable.asStateFlow()

    private var profile: BluetoothHidDevice? = null
    private var host: BluetoothDevice? = null
    private val leave = Runnable { release() }
    private val tooLong = Runnable { if (mutable.value.status == RemoteState.Status.STARTING) unsupported("no answer") }

    fun open() {
        handler.removeCallbacks(leave)
        if (mutable.value.status > RemoteState.Status.UNSUPPORTED) return update { it.copy(computers = computers()) }
        update { RemoteState(RemoteState.Status.STARTING) }
        handler.postDelayed(tooLong, ANSWER_MS)
        guarded { if (adapter?.getProfileProxy(context, service, BluetoothProfile.HID_DEVICE) != true) unsupported("no profile") }
    }

    /** The user left the screen, maybe only to accept the pairing or to rest their eyes. */
    fun close() {
        handler.removeCallbacks(leave)
        handler.postDelayed(leave, LEAVE_MS)
    }

    fun connect(address: String) = guarded {
        val device = adapter?.getRemoteDevice(address) ?: return@guarded
        if (profile?.connect(device) == true) update { it.copy(status = RemoteState.Status.CONNECTING, host = name(device)) }
    }

    fun disconnect() = guarded { host?.let { profile?.disconnect(it) } }

    fun press(key: RemoteKey) = send(key.report, HidReports.press(key))
    fun click(button: MouseButton) = send(HidReports.MOUSE, HidReports.click(button))
    fun move(x: Int, y: Int, wheel: Int = 0) = send(HidReports.MOUSE, HidReports.move(x, y, wheel))

    private fun send(report: Int, contents: List<ByteArray>) = guarded {
        val target = host ?: return@guarded
        contents.forEach { profile?.sendReport(target, report, it) }
    }

    private val service = object : BluetoothProfile.ServiceListener {
        override fun onServiceConnected(kind: Int, proxy: BluetoothProfile) {
            handler.post {
                // The screen may have closed meanwhile.
                if (mutable.value.status != RemoteState.Status.STARTING) return@post adapter?.closeProfileProxy(kind, proxy) ?: Unit
                profile = proxy as BluetoothHidDevice
                guarded {
                    val description = BluetoothHidDeviceAppSdpSettings(
                        "WearSync", "Remote control", "WearSync", BluetoothHidDevice.SUBCLASS1_COMBO, HidReports.DESCRIPTOR,
                    )
                    if (!proxy.registerApp(description, null, null, handler::post, callback)) unsupported("refused")
                }
            }
        }

        override fun onServiceDisconnected(kind: Int) {
            handler.post { release() }
        }
    }

    private val callback = object : BluetoothHidDevice.Callback() {
        override fun onAppStatusChanged(pluggedDevice: BluetoothDevice?, registered: Boolean) {
            if (profile == null) return
            LinkLog.add("computer remote: registered=$registered")
            if (!registered) return release()
            handler.removeCallbacks(tooLong)
            update { it.copy(status = RemoteState.Status.READY, computers = computers()) }
        }

        override fun onConnectionStateChanged(device: BluetoothDevice, state: Int) {
            if (profile == null) return
            LinkLog.add("computer remote: connection state $state")
            when (state) {
                // With a keyboard, an iPhone would hide its own.
                BluetoothProfile.STATE_CONNECTED -> if (device.address == phoneAddress()) guarded { profile?.disconnect(device) } else {
                    host = device
                    update { RemoteState(RemoteState.Status.CONNECTED, name(device), computers()) }
                }
                BluetoothProfile.STATE_DISCONNECTED -> if (host == null || device == host) {
                    host = null
                    update { RemoteState(RemoteState.Status.READY, computers = computers()) }
                }
            }
        }

        /** Computers ask it when they connect: nothing is pressed. */
        override fun onGetReport(device: BluetoothDevice, type: Byte, id: Byte, bufferSize: Int) {
            val size = when (id.toInt()) {
                HidReports.KEYBOARD -> 8
                HidReports.MEDIA -> 2
                HidReports.MOUSE -> 4
                else -> 0
            }
            guarded { if (size > 0) profile?.replyReport(device, type, id, ByteArray(size)) else profile?.reportError(device, BluetoothHidDevice.ERROR_RSP_INVALID_RPT_ID) }
        }

        /** The lights of a keyboard. */
        override fun onSetReport(device: BluetoothDevice, type: Byte, id: Byte, data: ByteArray) {
            guarded { profile?.reportError(device, BluetoothHidDevice.ERROR_RSP_SUCCESS) }
        }
    }

    private fun release() {
        handler.removeCallbacks(tooLong)
        val open = profile
        profile = null
        host = null
        if (open != null) guarded {
            open.unregisterApp()
            adapter?.closeProfileProxy(BluetoothProfile.HID_DEVICE, open)
        }
        if (mutable.value.status != RemoteState.Status.UNSUPPORTED) update { RemoteState() }
    }

    private fun unsupported(reason: String) {
        LinkLog.add("computer remote: $reason")
        update { RemoteState(RemoteState.Status.UNSUPPORTED) }
        release()
    }

    private fun computers(): List<Pair<String, String>> = try {
        adapter?.bondedDevices.orEmpty().filter { it.isComputer() }.map { it.address to name(it) }.sortedBy { it.second }
    } catch (_: SecurityException) {
        emptyList()
    }

    private fun BluetoothDevice.isComputer() = when (bluetoothClass?.majorDeviceClass) {
        BluetoothClass.Device.Major.COMPUTER -> true
        // Televisions and their boxes, but not earphones.
        BluetoothClass.Device.Major.AUDIO_VIDEO -> bluetoothClass.deviceClass in SCREENS
        else -> false
    }

    private fun name(device: BluetoothDevice) = device.name ?: device.address
    private fun update(change: (RemoteState) -> RemoteState) { mutable.value = change(mutable.value) }

    private fun guarded(action: () -> Unit) {
        try {
            action()
        } catch (_: SecurityException) {
            unsupported("not permitted")
        }
    }

    private companion object {
        const val ANSWER_MS = 8_000L
        /** Longer than the two minutes during which computers see the watch, whose screen turns off meanwhile. */
        const val LEAVE_MS = 150_000L
        val SCREENS = setOf(
            BluetoothClass.Device.AUDIO_VIDEO_SET_TOP_BOX, BluetoothClass.Device.AUDIO_VIDEO_VIDEO_MONITOR,
            BluetoothClass.Device.AUDIO_VIDEO_VIDEO_DISPLAY_AND_LOUDSPEAKER,
        )
    }
}
