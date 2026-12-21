package com.pradotec.wearsync.protocol

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class MessageTest {
    @Test
    fun `messages round trip with and without a timestamp`() {
        val plain = Message.decode(Message(MessageType.PING, 7, byteArrayOf(1, 2)).encode())
        assertEquals(MessageType.PING, plain.type)
        assertEquals(7, plain.id)
        assertArrayEquals(byteArrayOf(1, 2), plain.payload)
        assertNull(plain.timestampMs)
        assertEquals(1_790_000_000_123, Message.decode(Message(1, 0xFFFF_FFFF, ByteArray(0), 1_790_000_000_123).encode()).timestampMs)
    }

    @Test
    fun `length mismatches are rejected`() {
        val encoded = Message(1, 1, byteArrayOf(1, 2, 3)).encode()
        assertThrows(WireException::class.java) { Message.decode(encoded.copyOf(encoded.size - 1)) }
        assertThrows(WireException::class.java) { Message.decode(encoded + 0) }
        assertThrows(WireException::class.java) { Message.decode(ByteArray(3)) }
    }

    @Test
    fun `payloads round trip`() {
        val info = DeviceInfo("OnePlus Watch 4", "Wear OS 6", "0.1.0")
        assertEquals(info, DeviceInfo.decode(info.encode()))
        val battery = BatteryStatus(83, BatteryStatus.State.CHARGING)
        assertEquals(battery, BatteryStatus.decode(battery.encode()))
        val unknown = BatteryStatus(null, BatteryStatus.State.UNKNOWN)
        assertEquals(unknown, BatteryStatus.decode(unknown.encode()))
        val settings = NotificationSettings(false, Vibration.STRONG, true, false, setOf("com.a", "com.é"))
        assertEquals(settings, NotificationSettings.decode(settings.encode()))
        val apps = listOf(KnownApp("net.whatsapp.WhatsApp", "WhatsApp"), KnownApp("com.apple.MobileSMS", "Messages"))
        assertEquals(apps, KnownApp.decodeAll(KnownApp.encodeAll(apps)))
        val status = LinkStatus(LinkStatus.Notifications.ACTIVE, 42, 517)
        assertEquals(status, LinkStatus.decode(status.encode()))
    }

    @Test
    fun `newer peers may append fields and enum values`() {
        assertEquals(BatteryStatus(50, BatteryStatus.State.UNKNOWN), BatteryStatus.decode(byteArrayOf(50, 99, 1, 2, 3)))
    }

    @Test
    fun `invalid payloads are rejected`() {
        assertThrows(WireException::class.java) { BatteryStatus.decode(byteArrayOf(101, 0)) }
        assertThrows(WireException::class.java) { DeviceInfo.decode(byteArrayOf(0, 9, 1)) }
        assertThrows(WireException::class.java) { ByteReader(byteArrayOf(0, 1, 0xFF.toByte())).string() }
    }
}
