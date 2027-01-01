package com.pradotec.wearsync.bluetooth

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Handler
import android.os.PowerManager
import com.pradotec.wearsync.bluetooth.LinkStateMachine.Effect
import com.pradotec.wearsync.bluetooth.LinkStateMachine.Event
import com.pradotec.wearsync.media.RemoteCommand

/**
 * Runs [LinkStateMachine] against the real Bluetooth stack. Everything happens on [handler]'s thread:
 * callers on other threads must post to it.
 */
@SuppressLint("MissingPermission")
class LinkController(private val context: Context, private val handler: Handler, private val host: Host) {

    interface Host {
        /** Address of the paired iPhone. Private storage only, never logged. */
        var phoneAddress: String?

        /** Android removed the keys of that iPhone. Kept, as the service may restart meanwhile. */
        var keysLost: Boolean

        fun onLinkChanged(state: LinkStateMachine.State, problem: LinkProblem?)
        fun onAncsReady()
        fun onAncsReset()
        fun onNotificationSource(value: ByteArray)
        fun onDataSource(value: ByteArray)
        fun onControlPointRefused(command: ByteArray)
        fun onPhoneBattery(percent: Int)
        fun onMediaUpdate(value: ByteArray)
        fun onMediaCommands(value: ByteArray)
        fun onMediaAttribute(entity: Int, attribute: Int, value: String)
        /** The iPhone app opened or closed its channel. */
        fun onAppChannel(open: Boolean)
        fun onFragment(fragment: ByteArray)
    }

    private val manager = context.getSystemService(BluetoothManager::class.java)
    private val machine = LinkStateMachine()
    private val peripheral = WatchPeripheral(context, handler, PeripheralEvents())
    private val records = ClassicRecords(manager?.adapter)
    private var client: IphoneClient? = null
    private var device: BluetoothDevice? = null
    private var appDevice: BluetoothDevice? = null
    // The handler's clock stops while the watch sleeps: without this, one failure at night could last until the morning.
    private val awake = context.getSystemService(PowerManager::class.java)
        .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "wearsync:link").apply { setReferenceCounted(false) }
    private val timer = Runnable {
        if (awake.isHeld) awake.release() // the next step takes it again
        submit(Event.TimerFired)
    }
    private var receiverRegistered = false

    /** Bonded devices that turned out not to be the iPhone. */
    private val others = mutableSetOf<String>()

    val state get() = machine.state

    /** Accept an unknown iPhone, and be easy to find. */
    var pairing = Pairing.CLOSED
        private set

    val mtu: Int get() = (appDevice ?: device)?.let { peripheral.maxFragment(it) + 3 } ?: 0

    fun start() {
        registerReceiver()
        val problem = currentProblem()
        if (problem == null) records.publish()
        submit(Event.Start(problem))
    }

    fun stop() {
        submit(Event.Stop)
        records.withdraw()
        if (receiverRegistered) context.unregisterReceiver(receiver)
        receiverRegistered = false
    }

    fun setPairing(mode: Pairing) {
        if (pairing == mode) return
        pairing = mode
        // Keep a working link: the iPhone app can find a watch that is already connected.
        if (machine.state != LinkStateMachine.State.READY) submit(Event.Restart)
    }

    fun restart() = submit(Event.Restart)

    fun writeControlPoint(command: ByteArray) {
        client?.writeControlPoint(command)
    }

    fun registerMedia() = client?.registerMedia()
    fun sendMediaCommand(command: RemoteCommand) = client?.sendMediaCommand(command)
    fun readMedia(entity: Int, attribute: Int) = client?.readMedia(entity, attribute)

    /** Sends one packet to the iPhone app, split for the current MTU. */
    fun send(split: (maxFragment: Int) -> List<ByteArray>) {
        val target = appDevice ?: return
        peripheral.send(target, split(peripheral.maxFragment(target)))
    }

    private fun currentProblem(): LinkProblem? = when {
        PERMISSIONS.any { context.checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED } -> LinkProblem.PERMISSION_MISSING
        manager?.adapter?.isEnabled != true -> LinkProblem.BLUETOOTH_OFF
        else -> null
    }

    private fun submit(event: Event) {
        val before = machine.state to machine.problem
        val effects = machine.handle(event)
        if (before != machine.state to machine.problem) {
            LinkLog.add("${before.first} -> ${machine.state}${machine.problem?.let { " ($it)" }.orEmpty()}")
        }
        effects.forEach(::perform)
        host.onLinkChanged(machine.state, machine.problem)
        if (event == Event.Subscribed && machine.state == LinkStateMachine.State.READY) host.onAncsReady()
    }

    private fun perform(effect: Effect) {
        when (effect) {
            Effect.OpenServer -> peripheral.open()
            Effect.CloseServer -> {
                peripheral.close()
                forgetDevice()
            }
            Effect.StartAdvertising -> {
                peripheral.startAdvertising(pairing)
                adoptExistingLink()
                handler.post(::checkKeys)
            }
            Effect.StopAdvertising -> peripheral.stopAdvertising()
            Effect.RequestBond -> device?.createBond()
            Effect.OpenClient -> device?.let {
                client?.close()
                client = IphoneClient(context, it, handler, ClientEvents(it))
            }
            Effect.CloseClient -> {
                client?.close()
                client = null
            }
            Effect.Discover -> client?.discover()
            Effect.Subscribe -> client?.subscribe()
            Effect.ResetAncs -> host.onAncsReset()
            Effect.DropCentral -> {
                device?.let(peripheral::disconnect)
                forgetDevice()
            }
            is Effect.StartTimer -> {
                handler.removeCallbacks(timer)
                handler.postDelayed(timer, effect.delayMs)
                if (effect.delayMs <= AWAKE_MS) awake.acquire(effect.delayMs + 2_000) else if (awake.isHeld) awake.release()
            }
            Effect.StopTimer -> {
                handler.removeCallbacks(timer)
                if (awake.isHeld) awake.release()
            }
        }
    }

    private fun forgetDevice() {
        device = null
        if (appDevice != null) {
            appDevice = null
            host.onAppChannel(open = false)
        }
    }

    /**
     * iOS keeps the link of a bonded accessory even when this app restarts, and then no connection
     * event ever comes.
     */
    private fun adoptExistingLink() {
        val linked = manager.getConnectedDevices(BluetoothProfile.GATT).firstOrNull(::mayBePhone) ?: return
        handler.post {
            if (machine.state == LinkStateMachine.State.ADVERTISING) {
                LinkLog.add("adopting an existing link")
                accept(linked)
            }
        }
    }

    private fun mayBePhone(candidate: BluetoothDevice) = mayBePhone(
        address = candidate.address,
        bonded = candidate.bondState == BluetoothDevice.BOND_BONDED,
        audio = candidate.bluetoothClass?.majorDeviceClass == BluetoothClass.Device.Major.AUDIO_VIDEO,
        known = host.phoneAddress,
        bondedAddresses = bondedAddresses(),
        others = others,
    )

    private fun bondedAddresses() = manager.adapter?.bondedDevices.orEmpty().mapTo(mutableSetOf()) { it.address }

    private fun keysMissing() = keysAreMissing(
        host.phoneAddress, bondedAddresses(), host.keysLost,
    )

    private fun keysAreMissing(known: String?, bonded: Set<String>, lossSeen: Boolean): Boolean {
        val audio = manager.adapter?.bondedDevices.orEmpty().filter { it.bluetoothClass?.majorDeviceClass == BluetoothClass.Device.Major.AUDIO_VIDEO }.map { it.address }
        return keysAreMissing(known, bonded, others + audio, lossSeen)
    }

    /** OnePlus and Oppo watches drop them while the link works. Switching Bluetooth off and on brings them back. */
    private fun checkKeys() {
        if (manager.adapter?.isEnabled != true || host.phoneAddress == null) return
        val missing = pairing == Pairing.CLOSED && keysMissing()
        if (!missing && host.phoneAddress in bondedAddresses() && host.keysLost) {
            LinkLog.add("the keys are back")
            host.keysLost = false
        }
        submit(Event.Keys(present = !missing))
    }

    private fun accept(candidate: BluetoothDevice) {
        device = candidate
        submit(Event.CentralConnected(candidate.bondState == BluetoothDevice.BOND_BONDED, known = pairing == Pairing.CLOSED))
    }

    private inner class PeripheralEvents : WatchPeripheral.Listener {
        override fun onCentral(device: BluetoothDevice, connected: Boolean) {
            val controller = this@LinkController
            if (!connected) {
                if (device == controller.device || device == appDevice) submit(Event.CentralDisconnected)
                return
            }
            // Android reports every LE link of the watch here, including those of other apps.
            // Without its keys, the iPhone cannot be told from a stranger: iOS alone may then ask for a new bond.
            val stranger = device.bondState != BluetoothDevice.BOND_BONDED && keysMissing()
            if (pairing == Pairing.CLOSED && !mayBePhone(device) && !stranger) return LinkLog.add("ignored another device")
            if (machine.state == LinkStateMachine.State.ADVERTISING) accept(device)
        }

        override fun onAppSubscribed(device: BluetoothDevice, subscribed: Boolean) {
            if (!subscribed) {
                if (device == appDevice) {
                    appDevice = null
                    host.onAppChannel(open = false)
                }
                return
            }
            // While pairing, a device that is not the iPhone may have connected first. Otherwise a
            // different address is no evidence of another device: bonding replaces the iPhone's random
            // address with its permanent one, and Android may report either for the same link.
            if (pairing != Pairing.CLOSED && machine.state == LinkStateMachine.State.LIMITED && this@LinkController.device != device) {
                submit(Event.Restart)
            }
            if (machine.state == LinkStateMachine.State.ADVERTISING) accept(device)
            appDevice = device
            host.onAppChannel(open = true)
        }

        override fun onFragment(device: BluetoothDevice, fragment: ByteArray) {
            if (device == appDevice) host.onFragment(fragment)
        }

        override fun onSendFailed() = submit(Event.Restart)

        override fun onAdvertisingFailed(unsupported: Boolean) {
            handler.post { submit(Event.AdvertisingFailed(unsupported)) }
        }
    }

    private inner class ClientEvents(private val phone: BluetoothDevice) : IphoneClient.Listener {
        override fun onClientOpened() = submit(Event.ClientOpened)
        override fun onClientLost(status: Int) {
            LinkLog.add("client link closed: $status")
            submit(Event.ClientLost)
        }
        override fun onDiscovered(hasAncs: Boolean) {
            if (hasAncs) {
                host.phoneAddress = phone.address
                host.keysLost = false
                others -= phone.address
            } else if (pairing == Pairing.CLOSED && host.phoneAddress != null && phone.address != host.phoneAddress && appDevice == null) {
                // The tablet that set the watch up, for example. Waiting for it would keep the iPhone away.
                LinkLog.add("another device was taken for the iPhone")
                others += phone.address
                return submit(Event.Restart)
            }
            submit(Event.Discovered(hasAncs))
        }
        override fun onServicesChanged() = submit(Event.ServicesChanged)
        override fun onSubscribed() = submit(Event.Subscribed)
        override fun onOperationFailed(what: String, status: Int) = submit(Event.OperationFailed)
        override fun onMtu(mtu: Int) = peripheral.recordMtu(phone, mtu)
        override fun onNotificationSource(value: ByteArray) = host.onNotificationSource(value)
        override fun onDataSource(value: ByteArray) = host.onDataSource(value)
        override fun onControlPointRefused(command: ByteArray, status: Int) = host.onControlPointRefused(command)
        override fun onPhoneBattery(percent: Int) = host.onPhoneBattery(percent)
        override fun onMediaUpdate(value: ByteArray) = host.onMediaUpdate(value)
        override fun onMediaCommands(value: ByteArray) = host.onMediaCommands(value)
        override fun onMediaAttribute(entity: Int, attribute: Int, value: String) = host.onMediaAttribute(entity, attribute, value)
    }

    private fun registerReceiver() {
        if (receiverRegistered) return
        val filter = IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED).apply { addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED); addAction(KEY_MISSING) }
        context.registerReceiver(receiver, filter, null, handler, Context.RECEIVER_EXPORTED)
        receiverRegistered = true
    }

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                BluetoothAdapter.ACTION_STATE_CHANGED -> when (intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, -1)) {
                    BluetoothAdapter.STATE_ON -> if (currentProblem() == null) {
                        records.publish()
                        submit(Event.RadioOn)
                    }
                    BluetoothAdapter.STATE_TURNING_OFF, BluetoothAdapter.STATE_OFF -> {
                        records.withdraw()
                        submit(Event.RadioOff)
                    }
                }
                BluetoothDevice.ACTION_BOND_STATE_CHANGED -> onBondChanged(intent)
                KEY_MISSING -> LinkLog.add("the other side no longer has the keys")
            }
        }
    }

    private fun onBondChanged(intent: Intent) {
        val changed = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java) ?: return
        val state = intent.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, BluetoothDevice.BOND_NONE)
        val previous = intent.getIntExtra(BluetoothDevice.EXTRA_PREVIOUS_BOND_STATE, BluetoothDevice.BOND_NONE)
        // Bonding reveals the iPhone's permanent address, so `changed` may not equal `device`.
        if (device?.bondState == BluetoothDevice.BOND_BONDED) {
            submit(Event.Bonded)
        } else if (changed == device && previous == BluetoothDevice.BOND_BONDING && state == BluetoothDevice.BOND_NONE) {
            submit(Event.BondFailed)
        } else if (changed == device && previous == BluetoothDevice.BOND_BONDED && state == BluetoothDevice.BOND_NONE) {
            // Reported on OnePlus and Oppo watches. The current session goes on; the next one may fail.
            LinkLog.add("the watch lost the bond while connected")
        }
        if (changed.address == host.phoneAddress && previous == BluetoothDevice.BOND_BONDED && state == BluetoothDevice.BOND_NONE) {
            LinkLog.add("Android removed the keys of the iPhone")
            host.keysLost = true
            checkKeys()
        }
    }

    companion object {
        /** Longer waits are not worth the energy. */
        private const val AWAKE_MS = 65_000L

        /** `BluetoothDevice.ACTION_KEY_MISSING`, from Android 16. */
        private const val KEY_MISSING = "android.bluetooth.device.action.KEY_MISSING"

        val PERMISSIONS = listOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_ADVERTISE)
    }
}
