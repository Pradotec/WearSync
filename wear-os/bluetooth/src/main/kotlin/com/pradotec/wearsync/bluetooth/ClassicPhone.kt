package com.pradotec.wearsync.bluetooth

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothServerSocket
import com.pradotec.wearsync.messages.ObexClient
import com.pradotec.wearsync.messages.PhoneSessions
import java.io.FilterInputStream
import java.io.IOException
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/** Short classic Bluetooth sessions with the bonded iPhone, as a car opens them. Nothing stays connected between two. */
@SuppressLint("MissingPermission") // A missing permission is reported as an I/O error.
class ClassicPhone(private val adapter: BluetoothAdapter?, private val address: () -> String?) : PhoneSessions {

    /** Whether no other device paired with the watch can place calls for it. */
    val isOnlyPhone: Boolean
        get() = try {
            val bonded = adapter?.bondedDevices.orEmpty()
            val phone = address()
            bonded.any { it.address == phone } && bonded.none { it.address != phone && it.placesCalls() }
        } catch (_: SecurityException) {
            false
        }

    private fun BluetoothDevice.placesCalls() =
        bluetoothClass?.majorDeviceClass == BluetoothClass.Device.Major.PHONE || uuids.orEmpty().any { it.uuid == CALL_GATEWAY }

    override fun <T> open(service: UUID, target: UUID, use: (ObexClient) -> T): T {
        val watchdog = Executors.newSingleThreadScheduledExecutor()
        try {
            val phone = address()?.let { adapter?.getRemoteDevice(it) }
            if (phone?.bondState != BluetoothDevice.BOND_BONDED) throw IOException("no bonded iPhone")
            return phone.createRfcommSocketToServiceRecord(service).use { socket ->
                // Reads have no timeout of their own: closing the socket is what ends them. A long phone book may take
                // minutes, as long as it keeps coming.
                val heardAt = AtomicLong(System.nanoTime())
                watchdog.scheduleWithFixedDelay(
                    { if (System.nanoTime() - heardAt.get() > TimeUnit.SECONDS.toNanos(TIMEOUT_S)) runCatching { socket.close() } }, 1, 1, TimeUnit.SECONDS,
                )
                socket.connect()
                val input = object : FilterInputStream(socket.inputStream) {
                    override fun read(b: ByteArray, off: Int, len: Int) = super.read(b, off, len).also { heardAt.set(System.nanoTime()) }
                }
                val client = ObexClient(input, socket.outputStream)
                client.connect(target)
                use(client).also { runCatching { client.disconnect() } }
            }
        } catch (e: SecurityException) {
            throw IOException(e)
        } finally {
            watchdog.shutdownNow()
        }
    }

    private companion object {
        const val TIMEOUT_S = 30L
        val CALL_GATEWAY: UUID = UUID.fromString("0000111f-0000-1000-8000-00805f9b34fb")
    }
}

/**
 * Declares the watch as a client of the phone's contacts and messages. iOS offers "Sync Contacts" and
 * "Show Notifications" only to accessories that declare it. No connection is ever accepted.
 */
@SuppressLint("MissingPermission")
internal class ClassicRecords(private val adapter: BluetoothAdapter?) {
    private var sockets = emptyList<BluetoothServerSocket>()

    fun publish() {
        if (sockets.isNotEmpty() || adapter == null) return
        sockets = RECORDS.mapNotNull { (name, service) ->
            try {
                adapter.listenUsingRfcommWithServiceRecord(name, UUID.fromString(service))
            } catch (e: IOException) {
                LinkLog.add("$name not declared: ${e.javaClass.simpleName}")
                null
            }
        }
    }

    fun withdraw() {
        sockets.forEach { runCatching { it.close() } }
        sockets = emptyList()
    }

    private companion object {
        val RECORDS = listOf(
            "Phonebook Access PCE" to "0000112e-0000-1000-8000-00805f9b34fb",
            "MAP MNS" to "00001133-0000-1000-8000-00805f9b34fb",
        )
    }
}
