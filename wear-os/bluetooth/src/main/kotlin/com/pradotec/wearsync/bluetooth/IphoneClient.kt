package com.pradotec.wearsync.bluetooth

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.content.Context
import android.os.Handler
import com.pradotec.wearsync.ancs.AncsUuids
import com.pradotec.wearsync.media.AmsClient
import com.pradotec.wearsync.media.AmsUuids
import com.pradotec.wearsync.media.RemoteCommand
import java.util.UUID

/**
 * GATT client for the services iOS itself exposes: ANCS, AMS and the standard Battery Service. Every
 * operation goes through one queue, because Android silently drops overlapping ones.
 */
@SuppressLint("MissingPermission")
internal class IphoneClient(
    context: Context,
    private val device: BluetoothDevice,
    private val handler: Handler,
    private val listener: Listener,
) {
    interface Listener {
        fun onClientOpened()
        fun onClientLost(status: Int)
        fun onDiscovered(hasAncs: Boolean)
        fun onServicesChanged()
        fun onSubscribed()
        fun onOperationFailed(what: String, status: Int)
        fun onMtu(mtu: Int)
        fun onNotificationSource(value: ByteArray)
        fun onDataSource(value: ByteArray)
        fun onControlPointRefused(command: ByteArray, status: Int)
        fun onPhoneBattery(percent: Int)
        fun onMediaUpdate(value: ByteArray)
        fun onMediaCommands(value: ByteArray)
        fun onMediaAttribute(entity: Int, attribute: Int, value: String)
    }

    private class Operation(val name: String, val required: Boolean, val start: (BluetoothGatt) -> Boolean, val done: (Int) -> Unit)

    private val queue = ArrayDeque<Operation>()
    private var running: Operation? = null
    private var retries = 0
    private var closed = false
    private var mediaValue: ByteArray? = null
    private val timeout = Runnable { complete(GATT_TIMEOUT) }

    // The overload with a handler delivers every callback on the link thread.
    private val gatt: BluetoothGatt? = device.connectGatt(
        context, false, Callback(), BluetoothDevice.TRANSPORT_LE, BluetoothDevice.PHY_LE_1M_MASK, handler,
    )

    init {
        if (gatt == null) handler.post { if (!closed) listener.onClientLost(BluetoothGatt.GATT_FAILURE) }
    }

    fun close() {
        closed = true
        handler.removeCallbacks(timeout)
        queue.clear()
        running = null
        // Without this Android keeps one of its few client slots for ever.
        gatt?.disconnect()
        gatt?.close()
    }

    fun discover() {
        queue.clear()
        enqueue(Operation("discover", true, { it.discoverServices() }) { listener.onDiscovered(ancs != null) })
    }

    /** Data Source first: events may arrive as soon as the Notification Source is enabled. */
    fun subscribe() {
        val service = ancs ?: return listener.onOperationFailed("ANCS missing", BluetoothGatt.GATT_FAILURE)
        enableNotifications(service.getCharacteristic(AncsUuids.DATA_SOURCE), "data source", required = true)
        enableNotifications(service.getCharacteristic(AncsUuids.NOTIFICATION_SOURCE), "notification source", required = true) {
            listener.onSubscribed()
        }
        subscribeBattery()
        subscribeMedia()
    }

    private fun subscribeBattery() {
        val battery = gatt?.getService(BATTERY_SERVICE)?.getCharacteristic(BATTERY_LEVEL) ?: return
        enqueue(Operation("read battery", false, { it.readCharacteristic(battery) }) {})
        enableNotifications(battery, "battery", required = false)
    }

    private fun subscribeMedia() {
        enableNotifications(ams?.getCharacteristic(AmsUuids.REMOTE_COMMAND), "media commands", required = false)
        enableNotifications(ams?.getCharacteristic(AmsUuids.ENTITY_UPDATE), "media", required = false) { registerMedia() }
    }

    /** Chooses what iOS reports. Harmless to repeat. */
    fun registerMedia() {
        val updates = ams?.getCharacteristic(AmsUuids.ENTITY_UPDATE) ?: return
        AmsClient.REGISTRATIONS.forEach { write(updates, it, "media registration") }
    }

    fun sendMediaCommand(command: RemoteCommand) {
        val remote = ams?.getCharacteristic(AmsUuids.REMOTE_COMMAND) ?: return
        write(remote, byteArrayOf(command.id.toByte()), "media command")
    }

    /** AMS reads take two steps: choose the attribute, then read it. The queue keeps them together. */
    fun readMedia(entity: Int, attribute: Int) {
        val characteristic = ams?.getCharacteristic(AmsUuids.ENTITY_ATTRIBUTE) ?: return
        var chosen = false
        write(characteristic, byteArrayOf(entity.toByte(), attribute.toByte()), "media attribute") { chosen = true }
        enqueue(Operation("read media", false, {
            mediaValue = null
            it.readCharacteristic(characteristic)
        }) { status ->
            val value = mediaValue
            when {
                !chosen -> Unit // the value of another attribute
                status == BluetoothGatt.GATT_SUCCESS && value != null -> listener.onMediaAttribute(entity, attribute, value.decodeToString())
                status == AMS_EMPTY -> listener.onMediaAttribute(entity, attribute, "")
            }
        })
    }

    private fun write(target: BluetoothGattCharacteristic, value: ByteArray, name: String, then: () -> Unit = {}) =
        enqueue(Operation(name, false, {
            it.writeCharacteristic(target, value, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT) == BluetoothStatusCodes.SUCCESS
        }) { status -> if (status == BluetoothGatt.GATT_SUCCESS) then() })

    fun writeControlPoint(command: ByteArray) {
        val control = ancs?.getCharacteristic(AncsUuids.CONTROL_POINT) ?: return
        enqueue(Operation("control point", false, {
            it.writeCharacteristic(control, command, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT) == BluetoothStatusCodes.SUCCESS
        }) { status -> if (status != BluetoothGatt.GATT_SUCCESS) listener.onControlPointRefused(command, status) })
    }

    private val ancs get() = gatt?.getService(AncsUuids.SERVICE)
    private val ams get() = gatt?.getService(AmsUuids.SERVICE)

    private fun enableNotifications(characteristic: BluetoothGattCharacteristic?, name: String, required: Boolean, then: () -> Unit = {}) {
        val descriptor = characteristic?.getDescriptor(CLIENT_CONFIG)
        if (descriptor == null) {
            if (required) listener.onOperationFailed("$name missing", BluetoothGatt.GATT_FAILURE)
            return
        }
        enqueue(Operation("subscribe $name", required, {
            it.setCharacteristicNotification(characteristic, true) &&
                it.writeDescriptor(descriptor, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE) == BluetoothStatusCodes.SUCCESS
        }) { status -> if (status == BluetoothGatt.GATT_SUCCESS) then() })
    }

    private fun enqueue(operation: Operation) {
        queue.addLast(operation)
        startNext()
    }

    private fun startNext() {
        if (closed || running != null) return
        val next = queue.removeFirstOrNull() ?: return
        running = next
        attempt(next)
    }

    private fun attempt(operation: Operation) {
        if (closed || running !== operation) return
        if (gatt != null && operation.start(gatt)) {
            retries = 0
            handler.postDelayed(timeout, OPERATION_TIMEOUT_MS)
        } else if (retries++ < MAX_RETRIES) {
            // The stack is busy, for example while iOS is negotiating the link.
            handler.postDelayed({ attempt(operation) }, RETRY_DELAY_MS)
        } else {
            retries = 0
            complete(BluetoothGatt.GATT_FAILURE)
        }
    }

    private fun complete(status: Int) {
        val finished = running ?: return
        handler.removeCallbacks(timeout)
        running = null
        if (status != BluetoothGatt.GATT_SUCCESS && status != AMS_EMPTY) {
            LinkLog.add("${finished.name} failed: $status")
            if (finished.required || status == GATT_TIMEOUT) {
                return listener.onOperationFailed(finished.name, status)
            }
        }
        finished.done(status)
        startNext()
    }

    private inner class Callback : BluetoothGattCallback() {
        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            if (closed) return
            when (newState) {
                BluetoothProfile.STATE_CONNECTED -> {
                    // A refused MTU is not a problem: every layer above adapts to the current one.
                    enqueue(Operation("MTU", false, { it.requestMtu(MTU) }) { listener.onClientOpened() })
                }
                BluetoothProfile.STATE_DISCONNECTED -> listener.onClientLost(status)
            }
        }

        override fun onMtuChanged(gatt: BluetoothGatt, mtu: Int, status: Int) {
            if (closed) return
            if (status == BluetoothGatt.GATT_SUCCESS) listener.onMtu(mtu)
            // iOS may also change the MTU by itself, which must not complete another operation.
            if (running?.name == "MTU") complete(status)
        }

        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
            if (!closed && running?.name == "discover") complete(status)
        }

        override fun onServiceChanged(gatt: BluetoothGatt) {
            if (!closed) listener.onServicesChanged()
        }

        override fun onDescriptorWrite(gatt: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) {
            if (!closed) complete(status)
        }

        override fun onCharacteristicWrite(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int) {
            if (!closed) complete(status)
        }

        override fun onCharacteristicRead(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, value: ByteArray, status: Int) {
            if (closed) return
            if (status == BluetoothGatt.GATT_SUCCESS) onValue(characteristic.uuid, value)
            complete(status)
        }

        override fun onCharacteristicChanged(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, value: ByteArray) {
            if (!closed) onValue(characteristic.uuid, value)
        }

        private fun onValue(uuid: UUID, value: ByteArray) {
            when (uuid) {
                AncsUuids.NOTIFICATION_SOURCE -> listener.onNotificationSource(value)
                AncsUuids.DATA_SOURCE -> listener.onDataSource(value)
                AmsUuids.ENTITY_UPDATE -> listener.onMediaUpdate(value)
                AmsUuids.REMOTE_COMMAND -> listener.onMediaCommands(value)
                AmsUuids.ENTITY_ATTRIBUTE -> mediaValue = value
                BATTERY_LEVEL -> value.firstOrNull()?.toInt()?.takeIf { it in 0..100 }?.let(listener::onPhoneBattery)
            }
        }
    }

    private companion object {
        val BATTERY_SERVICE: UUID = UUID.fromString("0000180F-0000-1000-8000-00805F9B34FB")
        val BATTERY_LEVEL: UUID = UUID.fromString("00002A19-0000-1000-8000-00805F9B34FB")
        const val MTU = 517
        const val GATT_TIMEOUT = -1
        /** Not a failure: the player gives no such attribute. */
        const val AMS_EMPTY = 0xA2
        const val OPERATION_TIMEOUT_MS = 12_000L
        const val RETRY_DELAY_MS = 150L
        const val MAX_RETRIES = 20
    }
}
