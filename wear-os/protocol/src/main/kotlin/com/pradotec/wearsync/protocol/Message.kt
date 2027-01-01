package com.pradotec.wearsync.protocol

/**
 * An application message. It only ever travels inside a sealed packet:
 * `version u8 | flags u8 | type u16 | id u32 | length u32 | [timestamp u64] | payload`.
 */
class Message(val type: Int, val id: Long, val payload: ByteArray, val timestampMs: Long? = null) {

    fun encode(): ByteArray = ByteWriter()
        .u8(ProtocolVersion.MAX)
        .u8(if (timestampMs != null) HAS_TIMESTAMP else 0)
        .u16(type)
        .u32(id)
        .u32(payload.size.toLong())
        .apply { timestampMs?.let(::u64) }
        .raw(payload)
        .toByteArray()

    companion object {
        private const val HAS_TIMESTAMP = 1

        fun decode(bytes: ByteArray): Message {
            val reader = ByteReader(bytes)
            val version = reader.u8()
            if (version !in ProtocolVersion.MIN..ProtocolVersion.MAX) throw WireException("unsupported version $version")
            val flags = reader.u8()
            val type = reader.u16()
            val id = reader.u32()
            val length = reader.u32()
            val timestamp = if (flags and HAS_TIMESTAMP != 0) reader.u64() else null
            if (length != reader.remaining.toLong()) throw WireException("payload length mismatch")
            return Message(type, id, reader.rest(), timestamp)
        }
    }
}

/** Message types. See protocol/specification.md; receivers ignore types they do not know. */
object MessageType {
    const val PING = 0x0001
    const val PONG = 0x0002
    const val PAIRING_DECISION = 0x0010
    const val UNPAIR = 0x0011
    const val DEVICE_INFO = 0x0020
    const val BATTERY = 0x0030
    const val FIND_START = 0x0040
    const val FIND_STOP = 0x0041
    const val NOTIFICATION_SETTINGS = 0x0050
    const val NOTIFICATION_APPS = 0x0051
    const val QUICK_REPLIES = 0x0052
    const val QUIET = 0x0053
    const val CLOCK = 0x0054
    const val APP_ICON_REQUEST = 0x0055
    const val APP_ICON = 0x0056
    const val WATCH_FACE = 0x0057
    const val WATCH_FACE_SELECT = 0x0058
    const val LINK_STATUS = 0x0060
    const val WATCH_REPORT = 0x0061
    const val WATCH_REPORT_REQUEST = 0x0062
    const val HEALTH_REQUEST = 0x0070
    const val HEALTH_BATCH = 0x0071
    const val HEALTH_ACK = 0x0072
    const val HEALTH_STATUS = 0x0073
    const val HEALTH_SUMMARY = 0x0074
    const val HEALTH_SUMMARY_REQUEST = 0x0075
    const val AGENDA = 0x0080
    const val REMINDER_DONE = 0x0081
    const val REMINDER_ADD = 0x0082
    const val REMINDER_ADDED = 0x0083
    const val WEATHER = 0x0084
    const val WEATHER_REQUEST = 0x0085
    const val CARDS = 0x0086
    const val LOGIN_CODES = 0x0087
    const val HOME_ITEMS = 0x0088
    const val HOME_COMMAND = 0x0089
    const val HOME_REQUEST = 0x008A
    const val ROUTES = 0x008B
    const val LISTS = 0x008C
    const val CAMERA_STATUS = 0x0090
    const val CAMERA_FRAME = 0x0091
    const val CAMERA_FRAME_REQUEST = 0x0092
    const val CAMERA_COMMAND = 0x0093
    const val VOICE_NOTE = 0x00A0
    const val VOICE_NOTE_REQUEST = 0x00A1
    const val VOICE_NOTE_PART = 0x00A2
    const val VOICE_NOTE_SAVED = 0x00A3
    const val ASSISTANTS = 0x00B0
    const val ASSISTANT_ASK = 0x00B1
    const val ASSISTANT_ANSWER = 0x00B2
    const val MAIL_REQUEST = 0x00C0
    const val MAIL_LIST = 0x00C1
    const val MAIL_OPEN = 0x00C2
    const val MAIL_TEXT = 0x00C3
    const val MAIL_ACTION = 0x00C4
    const val MAIL_REPLY = 0x00C5
    const val MAIL_DONE = 0x00C6
    const val SHOW_TEXT = 0x00D0
    const val TIMER_START = 0x00D1
}

/** Payloads may grow at the end in later versions, so decoders ignore trailing bytes. */
data class DeviceInfo(val model: String, val osVersion: String, val appVersion: String) {
    fun encode() = ByteWriter().string(model).string(osVersion).string(appVersion).toByteArray()

    companion object {
        fun decode(bytes: ByteArray) = ByteReader(bytes).run { DeviceInfo(string(), string(), string()) }
    }
}

/** [percent] is null when the platform does not report it. */
data class BatteryStatus(val percent: Int?, val state: State) {
    enum class State { UNKNOWN, DISCHARGING, CHARGING, FULL }

    fun encode() = ByteWriter().u8(percent ?: UNKNOWN_PERCENT).u8(state.ordinal).toByteArray()

    companion object {
        private const val UNKNOWN_PERCENT = 0xFF

        fun decode(bytes: ByteArray) = ByteReader(bytes).run {
            val percent = u8()
            if (percent > 100 && percent != UNKNOWN_PERCENT) throw WireException("battery out of range")
            BatteryStatus(percent.takeIf { it != UNKNOWN_PERCENT }, State.entries.getOrElse(u8()) { State.UNKNOWN })
        }
    }
}

enum class Vibration { OFF, NORMAL, STRONG }

/** Preferences set on the iPhone and applied on the watch, where the filtering happens. */
data class NotificationSettings(
    val enabled: Boolean = true,
    val vibration: Vibration = Vibration.NORMAL,
    val hideContent: Boolean = false,
    val dismissOnPhone: Boolean = true,
    val blockedApps: Set<String> = emptySet(),
) {
    fun encode(): ByteArray {
        var flags = 0
        if (enabled) flags = flags or 1
        if (hideContent) flags = flags or 2
        if (dismissOnPhone) flags = flags or 4
        return ByteWriter().u8(flags).u8(vibration.ordinal).u16(blockedApps.size)
            .apply { blockedApps.sorted().forEach(::string) }
            .toByteArray()
    }

    companion object {
        fun decode(bytes: ByteArray) = ByteReader(bytes).run {
            val flags = u8()
            val vibration = Vibration.entries.getOrElse(u8()) { Vibration.NORMAL }
            NotificationSettings(
                enabled = flags and 1 != 0,
                vibration = vibration,
                hideContent = flags and 2 != 0,
                dismissOnPhone = flags and 4 != 0,
                blockedApps = (0 until u16()).map { string() }.toSet(),
            )
        }
    }
}

/** An app that has notified the watch. iOS has no API to list installed apps, so the list is learned. */
data class KnownApp(val id: String, val name: String) {
    companion object {
        fun encodeAll(apps: List<KnownApp>): ByteArray =
            ByteWriter().u16(apps.size).apply { apps.forEach { string(it.id); string(it.name) } }.toByteArray()

        fun decodeAll(bytes: ByteArray): List<KnownApp> =
            ByteReader(bytes).run { (0 until u16()).map { KnownApp(string(), string()) } }
    }
}

/** What the iPhone app cannot observe by itself: whether the watch really receives notifications. */
data class LinkStatus(val notifications: Notifications, val received: Long, val mtu: Int) {
    enum class Notifications { UNKNOWN, ACTIVE, UNAVAILABLE, NOT_ALLOWED_ON_WATCH }

    fun encode() = ByteWriter().u8(notifications.ordinal).u32(received).u16(mtu).toByteArray()

    companion object {
        fun decode(bytes: ByteArray) = ByteReader(bytes).run {
            LinkStatus(Notifications.entries.getOrElse(u8()) { Notifications.UNKNOWN }, u32(), u16())
        }
    }
}
