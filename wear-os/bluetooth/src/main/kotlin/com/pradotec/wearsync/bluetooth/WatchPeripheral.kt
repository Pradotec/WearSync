package com.pradotec.wearsync.bluetooth

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothGattServer
import android.bluetooth.BluetoothGattServerCallback
import android.bluetooth.BluetoothGattService
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.bluetooth.le.AdvertiseCallback
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertiseSettings
import android.content.Context
import android.os.Handler
import android.os.ParcelUuid
import com.pradotec.wearsync.ancs.AncsUuids
import com.pradotec.wearsync.protocol.ProtocolVersion
import com.pradotec.wearsync.protocol.WearSyncUuids

internal val CLIENT_CONFIG = java.util.UUID.fromString("00002902-0000-1000-8000-00805F9B34FB")

/**
 * Advertising and the WearSync GATT server. All [Listener] calls arrive on [handler]'s thread, which is
 * also the only one allowed to call this class. Permissions are checked by [LinkController].
 */
@SuppressLint("MissingPermission")
internal class WatchPeripheral(
    private val context: Context,
    private val handler: Handler,
    private val listener: Listener,
) {
    interface Listener {
        fun onCentral(device: BluetoothDevice, connected: Boolean)
        fun onAdvertisingFailed(unsupported: Boolean)
        /** Only the WearSync iPhone app subscribes, so this also identifies the iPhone. */
        fun onAppSubscribed(device: BluetoothDevice, subscribed: Boolean)
        fun onFragment(device: BluetoothDevice, fragment: ByteArray)
        /** The stack stopped accepting notifications: the packet stream is broken. */
        fun onSendFailed()
    }

    private val manager = context.getSystemService(BluetoothManager::class.java)
    private var server: BluetoothGattServer? = null
    private var current: Callback? = null
    private var serviceReady = false
    private var advertising: AdvertiseCallback? = null
    private var advertiseWhenReady: Pairing? = null

    private val mtus = mutableMapOf<String, Int>()
    private val outgoing = ArrayDeque<Pair<BluetoothDevice, ByteArray>>()
    private var sending = false
    private val sendTimeout = Runnable { failSending() }

    fun open() {
        if (server != null) return
        val callback = Callback()
        val opened = manager.openGattServer(context, callback)
        if (opened == null || !opened.addService(buildService())) {
            LinkLog.add("GATT server refused")
            opened?.close()
            listener.onAdvertisingFailed(unsupported = false)
            return
        }
        server = opened
        current = callback
    }

    fun close() {
        stopAdvertising()
        clearOutgoing()
        server?.close()
        server = null
        current = null
        serviceReady = false
        mtus.clear()
    }

    /**
     * Pairing advertises more often. With the app, the WearSync service comes first, as the app looks for
     * it. Without, the watch's name replaces it, as that is how the user recognises the watch.
     */
    fun startAdvertising(pairing: Pairing) {
        stopAdvertising()
        if (!serviceReady) {
            // iOS caches the services it sees first, so never be connectable with a half-built table.
            advertiseWhenReady = pairing
            return
        }
        val advertiser = manager.adapter?.bluetoothLeAdvertiser
        if (advertiser == null) {
            listener.onAdvertisingFailed(unsupported = !manager.adapter.isMultipleAdvertisementSupported)
            return
        }
        val settings = AdvertiseSettings.Builder()
            .setAdvertiseMode(if (pairing == Pairing.CLOSED) AdvertiseSettings.ADVERTISE_MODE_LOW_POWER else AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY)
            .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_MEDIUM)
            .setConnectable(true)
            .build()
        // A legacy packet holds 31 bytes: one 128-bit UUID fits, two do not. The ANCS solicitation is
        // what makes iOS itself reconnect to a bonded accessory.
        val service = AdvertiseData.Builder().addServiceUuid(ParcelUuid(WearSyncUuids.SERVICE)).build()
        val solicitation = AdvertiseData.Builder().addServiceSolicitationUuid(ParcelUuid(AncsUuids.SERVICE)).build()
        val callback = object : AdvertiseCallback() {
            override fun onStartSuccess(settingsInEffect: AdvertiseSettings) = LinkLog.add("advertising (pairing=$pairing)")
            override fun onStartFailure(errorCode: Int) {
                handler.post {
                    if (advertising !== this) return@post
                    advertising = null
                    LinkLog.add("advertising failed: $errorCode")
                    listener.onAdvertisingFailed(unsupported = errorCode == ADVERTISE_FAILED_FEATURE_UNSUPPORTED)
                }
            }
        }
        advertising = callback
        val nameFits = manager.adapter.name.orEmpty().toByteArray().size in 1..MAX_NAME_BYTES
        when {
            pairing == Pairing.WITH_APP -> advertiser.startAdvertising(settings, service, solicitation, callback)
            pairing == Pairing.WITHOUT_APP && nameFits -> {
                val name = AdvertiseData.Builder().setIncludeDeviceName(true).build()
                advertiser.startAdvertising(settings, solicitation, name, callback)
            }
            else -> advertiser.startAdvertising(settings, solicitation, service, callback)
        }
    }

    fun stopAdvertising() {
        advertiseWhenReady = null
        advertising?.let { manager.adapter?.bluetoothLeAdvertiser?.stopAdvertising(it) }
        advertising = null
    }

    fun disconnect(device: BluetoothDevice) {
        clearOutgoing()
        server?.cancelConnection(device)
    }

    /** The MTU belongs to the link, whichever side negotiated it. */
    fun recordMtu(device: BluetoothDevice, mtu: Int) {
        mtus.merge(device.address, mtu, ::maxOf)
    }

    /** ATT_MTU - 3, capped at 512 bytes, the longest attribute value Bluetooth allows. */
    fun maxFragment(device: BluetoothDevice): Int = minOf((mtus[device.address] ?: DEFAULT_MTU) - 3, 512)

    fun send(device: BluetoothDevice, fragments: List<ByteArray>) {
        fragments.forEach { outgoing.addLast(device to it) }
        sendNext()
    }

    /** Android accepts one outstanding notification: the next waits for `onNotificationSent`. */
    private fun sendNext() {
        if (sending) return
        val (device, value) = outgoing.removeFirstOrNull() ?: return
        val characteristic = server?.getService(WearSyncUuids.SERVICE)?.getCharacteristic(WearSyncUuids.TX)
        val status = characteristic?.let { server?.notifyCharacteristicChanged(device, it, false, value) }
        if (status != BluetoothStatusCodes.SUCCESS) return failSending()
        sending = true
        handler.postDelayed(sendTimeout, SEND_TIMEOUT_MS)
    }

    private fun failSending() {
        LinkLog.add("sending to the iPhone app failed")
        clearOutgoing()
        listener.onSendFailed()
    }

    private fun clearOutgoing() {
        handler.removeCallbacks(sendTimeout)
        outgoing.clear()
        sending = false
    }

    private fun buildService() = BluetoothGattService(WearSyncUuids.SERVICE, BluetoothGattService.SERVICE_TYPE_PRIMARY).apply {
        addCharacteristic(BluetoothGattCharacteristic(
            WearSyncUuids.INFO, BluetoothGattCharacteristic.PROPERTY_READ, BluetoothGattCharacteristic.PERMISSION_READ_ENCRYPTED,
        ))
        addCharacteristic(BluetoothGattCharacteristic(
            WearSyncUuids.RX, BluetoothGattCharacteristic.PROPERTY_WRITE, BluetoothGattCharacteristic.PERMISSION_WRITE_ENCRYPTED,
        ))
        addCharacteristic(BluetoothGattCharacteristic(WearSyncUuids.TX, BluetoothGattCharacteristic.PROPERTY_NOTIFY, 0).apply {
            addDescriptor(BluetoothGattDescriptor(
                CLIENT_CONFIG,
                BluetoothGattDescriptor.PERMISSION_READ_ENCRYPTED or BluetoothGattDescriptor.PERMISSION_WRITE_ENCRYPTED,
            ))
        })
    }

    /** Requests are answered on the binder thread, as they must be prompt; everything else is posted. */
    private inner class Callback : BluetoothGattServerCallback() {
        /** Late callbacks of a closed server are dropped. */
        private fun post(action: () -> Unit) {
            handler.post { if (current === this) action() }
        }

        override fun onServiceAdded(status: Int, service: BluetoothGattService) {
            post {
                serviceReady = status == BluetoothGatt.GATT_SUCCESS
                if (!serviceReady) return@post listener.onAdvertisingFailed(unsupported = false)
                advertiseWhenReady?.let(::startAdvertising)
            }
        }

        override fun onConnectionStateChange(device: BluetoothDevice, status: Int, newState: Int) {
            post {
                val connected = newState == BluetoothProfile.STATE_CONNECTED
                if (!connected) {
                    mtus.remove(device.address)
                    if (outgoing.any { it.first == device } || sending) clearOutgoing()
                }
                listener.onCentral(device, connected)
            }
        }

        override fun onMtuChanged(device: BluetoothDevice, mtu: Int) {
            post { recordMtu(device, mtu) }
        }

        override fun onNotificationSent(device: BluetoothDevice, status: Int) {
            post {
                if (!sending) return@post
                handler.removeCallbacks(sendTimeout)
                sending = false
                if (status == BluetoothGatt.GATT_SUCCESS) sendNext() else failSending()
            }
        }

        override fun onCharacteristicReadRequest(device: BluetoothDevice, requestId: Int, offset: Int, characteristic: BluetoothGattCharacteristic) {
            val value = byteArrayOf(ProtocolVersion.MIN.toByte(), ProtocolVersion.MAX.toByte())
            val valid = characteristic.uuid == WearSyncUuids.INFO && offset <= value.size
            respond(device, requestId, valid, offset, if (valid) value.copyOfRange(offset, value.size) else null)
        }

        override fun onCharacteristicWriteRequest(
            device: BluetoothDevice, requestId: Int, characteristic: BluetoothGattCharacteristic,
            preparedWrite: Boolean, responseNeeded: Boolean, offset: Int, value: ByteArray?,
        ) {
            val valid = characteristic.uuid == WearSyncUuids.RX && !preparedWrite && offset == 0 && value != null
            if (responseNeeded) respond(device, requestId, valid, offset, null)
            if (valid) post { listener.onFragment(device, value) }
        }

        override fun onDescriptorReadRequest(device: BluetoothDevice, requestId: Int, offset: Int, descriptor: BluetoothGattDescriptor) =
            respond(device, requestId, offset <= 2, offset, ByteArray(2 - offset.coerceIn(0, 2)))

        override fun onDescriptorWriteRequest(
            device: BluetoothDevice, requestId: Int, descriptor: BluetoothGattDescriptor,
            preparedWrite: Boolean, responseNeeded: Boolean, offset: Int, value: ByteArray?,
        ) {
            val valid = descriptor.uuid == CLIENT_CONFIG && !preparedWrite && value?.size == 2
            if (responseNeeded) respond(device, requestId, valid, offset, null)
            if (valid) post { listener.onAppSubscribed(device, value[0].toInt() and 1 != 0) }
        }

        private fun respond(device: BluetoothDevice, requestId: Int, valid: Boolean, offset: Int, value: ByteArray?) {
            val status = if (valid) BluetoothGatt.GATT_SUCCESS else BluetoothGatt.GATT_REQUEST_NOT_SUPPORTED
            server?.sendResponse(device, requestId, status, offset, value)
        }
    }

    private companion object {
        const val DEFAULT_MTU = 23
        /** A 31-byte packet minus the length and type of its only field. */
        const val MAX_NAME_BYTES = 29
        const val SEND_TIMEOUT_MS = 10_000L
    }
}
