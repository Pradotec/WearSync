package com.pradotec.wearsync.protocol

/** A device, scene or measurement of the user's Home Assistant. The iPhone chooses and controls them. */
data class HomeItem(val id: String, val name: String, val kind: Kind, val state: String, val isOn: Boolean) {
    /** In the order of the protocol. */
    enum class Kind { TOGGLE, ACTION, COVER, CLIMATE, LOCK, SENSOR, LEVEL }
}

/** What the watch asks for, in the order of the protocol. MAIN turns on or off, runs, opens or closes, locks. */
enum class HomeCommand { MAIN, UP, DOWN, STOP }

/** What the iPhone last knew of the home. */
data class Home(val status: Status = Status.OFF, val items: List<HomeItem> = emptyList()) {
    /** In the order of the protocol. OFF when the user did not set Home Assistant up. */
    enum class Status { OFF, CONNECTED, UNREACHABLE, REFUSED }

    fun encode(): ByteArray = ByteWriter().u8(status.ordinal).u16(items.size).apply {
        items.forEach { string(it.id).string(it.name).u8(it.kind.ordinal + 1).string(it.state).u8(if (it.isOn) 1 else 0) }
    }.toByteArray()

    companion object {
        /** Items of a kind from a newer version are left out. */
        fun decode(bytes: ByteArray): Home = ByteReader(bytes).run {
            val status = Status.entries.getOrElse(u8()) { Status.UNREACHABLE }
            val items = List(u16()) {
                val id = string()
                val name = string()
                val kind = HomeItem.Kind.entries.getOrNull(u8() - 1)
                val state = string()
                val on = u8() == 1
                kind?.let { HomeItem(id, name, it, state, on) }
            }
            Home(status, items.filterNotNull())
        }

        fun command(id: String, command: HomeCommand): ByteArray = ByteWriter().u8(command.ordinal + 1).string(id).toByteArray()
    }
}
