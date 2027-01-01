package com.pradotec.wearsync.bluetooth

/** Which unknown iPhone the watch accepts, if any. */
enum class Pairing {
    CLOSED,
    /** Found and verified by the WearSync iPhone app. */
    WITH_APP,
    /** Connected by iOS itself or by any Bluetooth app. Gives notifications only. */
    WITHOUT_APP,
}

/**
 * Whether a device that connects may be the iPhone.
 *
 * Bonding replaces the iPhone's random address with its permanent one, so the address [known] from the
 * first connection can disappear when the watch restarts. Only then is another bonded device tried, unless it is one of
 * [others], such as the tablet that set the watch up: those have shown that they are not an iPhone.
 */
internal fun mayBePhone(address: String, bonded: Boolean, audio: Boolean, known: String?, bondedAddresses: Set<String>, others: Set<String> = emptySet()): Boolean =
    known != null && (address == known || bonded && !audio && known !in bondedAddresses && address !in others)

/**
 * Whether the watch lost the keys of the iPhone. [lossSeen]: Android said so. Without that, another bonded device may be the
 * iPhone under its permanent address.
 */
internal fun keysAreMissing(known: String?, bondedAddresses: Set<String>, others: Set<String>, lossSeen: Boolean): Boolean =
    known != null && known !in bondedAddresses && (lossSeen || bondedAddresses.all { it in others })
