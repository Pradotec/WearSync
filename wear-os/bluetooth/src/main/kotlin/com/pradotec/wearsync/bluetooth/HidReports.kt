package com.pradotec.wearsync.bluetooth

/** What the buttons of the remote send: the number of the report, and the key in it. */
enum class RemoteKey(internal val report: Int, internal val usage: Int) {
    // Keys at the same place on every keyboard layout.
    RIGHT(HidReports.KEYBOARD, 0x4F),
    LEFT(HidReports.KEYBOARD, 0x50),
    ESCAPE(HidReports.KEYBOARD, 0x29),
    F5(HidReports.KEYBOARD, 0x3E),
    PLAY_PAUSE(HidReports.MEDIA, 0xCD),
    NEXT_TRACK(HidReports.MEDIA, 0xB5),
    PREVIOUS_TRACK(HidReports.MEDIA, 0xB6),
    LOUDER(HidReports.MEDIA, 0xE9),
    QUIETER(HidReports.MEDIA, 0xEA),
    MUTE(HidReports.MEDIA, 0xE2),
}

enum class MouseButton(internal val bit: Int) { LEFT(1), RIGHT(2) }

/** The reports of a keyboard with media keys and a mouse, as the USB HID specification describes them. */
internal object HidReports {
    const val KEYBOARD = 1
    const val MEDIA = 2
    const val MOUSE = 3

    val DESCRIPTOR: ByteArray = bytes(
        0x05, 0x01, 0x09, 0x06, 0xA1, 0x01, 0x85, KEYBOARD, // a keyboard
        0x05, 0x07, 0x19, 0xE0, 0x29, 0xE7, 0x15, 0x00, 0x25, 0x01, 0x75, 0x01, 0x95, 0x08, 0x81, 0x02, // eight modifiers
        0x95, 0x01, 0x75, 0x08, 0x81, 0x01, // a reserved byte
        0x95, 0x06, 0x75, 0x08, 0x15, 0x00, 0x25, 0x65, 0x05, 0x07, 0x19, 0x00, 0x29, 0x65, 0x81, 0x00, // six keys
        0xC0,
        0x05, 0x0C, 0x09, 0x01, 0xA1, 0x01, 0x85, MEDIA, // media keys
        0x15, 0x00, 0x26, 0xFF, 0x03, 0x19, 0x00, 0x2A, 0xFF, 0x03, 0x75, 0x10, 0x95, 0x01, 0x81, 0x00, // one at a time
        0xC0,
        0x05, 0x01, 0x09, 0x02, 0xA1, 0x01, 0x85, MOUSE, 0x09, 0x01, 0xA1, 0x00, // a mouse
        0x05, 0x09, 0x19, 0x01, 0x29, 0x03, 0x15, 0x00, 0x25, 0x01, 0x95, 0x03, 0x75, 0x01, 0x81, 0x02, // three buttons
        0x95, 0x01, 0x75, 0x05, 0x81, 0x01, // the rest of their byte
        0x05, 0x01, 0x09, 0x30, 0x09, 0x31, 0x09, 0x38, 0x15, 0x81, 0x25, 0x7F, 0x75, 0x08, 0x95, 0x03, 0x81, 0x06, // x, y and wheel
        0xC0, 0xC0,
    )

    /** The key down, then every key up. */
    fun press(key: RemoteKey): List<ByteArray> = when (key.report) {
        KEYBOARD -> listOf(bytes(0, 0, key.usage, 0, 0, 0, 0, 0), ByteArray(8))
        else -> listOf(bytes(key.usage and 0xFF, key.usage shr 8), ByteArray(2))
    }

    fun click(button: MouseButton): List<ByteArray> = listOf(bytes(button.bit, 0, 0, 0), ByteArray(4))

    /** Several reports for a move beyond what one can hold. */
    fun move(x: Int, y: Int, wheel: Int): List<ByteArray> = buildList {
        var rest = listOf(x, y, wheel)
        while (rest.any { it != 0 }) {
            val step = rest.map { it.coerceIn(-127, 127) }
            add(bytes(0, step[0], step[1], step[2]))
            rest = rest.zip(step, Int::minus)
        }
    }

    private fun bytes(vararg values: Int) = ByteArray(values.size) { values[it].toByte() }
}
