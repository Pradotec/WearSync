package com.pradotec.wearsync.protocol

/** Which of WearSync's watch faces is on the watch. [design] is empty without one. */
data class FaceStatus(val state: State, val design: String) {
    enum class State { UNSUPPORTED, ABSENT, INSTALLED, ACTIVE, REFUSED }

    fun encode(): ByteArray = ByteWriter().u8(state.ordinal).string(design).toByteArray()

    companion object {
        fun decode(bytes: ByteArray) = ByteReader(bytes).run { FaceStatus(State.entries.getOrNull(u8()) ?: throw WireException("unknown state"), string()) }

        /** The payload of WATCH_FACE_SELECT. Empty: the iPhone only asks. */
        fun selected(bytes: ByteArray): String = ByteReader(bytes).string()
    }
}
