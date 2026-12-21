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
 * first connection can disappear when the watch restarts. Only then is another bonded device tried.
 */
internal fun mayBePhone(address: String, bonded: Boolean, audio: Boolean, known: String?, bondedAddresses: Set<String>): Boolean =
    known != null && (address == known || bonded && !audio && known !in bondedAddresses)
