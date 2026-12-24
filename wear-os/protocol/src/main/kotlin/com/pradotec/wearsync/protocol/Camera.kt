package com.pradotec.wearsync.protocol

/** The camera screen of the iPhone app, as the watch sees it. */
data class CameraStatus(val state: State, val front: Boolean = false, val photo: Photo = Photo.NONE) {
    /** [UNAVAILABLE]: the iPhone app is not on screen, or has no access to the camera. */
    enum class State { UNAVAILABLE, OPEN, BUSY }

    /** What became of the last photo asked for. */
    enum class Photo { NONE, SAVED, FAILED }

    fun encode() = ByteWriter().u8(state.ordinal).u8(if (front) 1 else 0).u8(photo.ordinal).toByteArray()

    companion object {
        fun decode(bytes: ByteArray) = ByteReader(bytes).run {
            CameraStatus(State.entries.getOrElse(u8()) { State.UNAVAILABLE }, u8() and 1 != 0, Photo.entries.getOrElse(u8()) { Photo.NONE })
        }
    }
}

/** What the watch asks of the camera. */
enum class CameraAction(private val code: Int) {
    OPEN(1), TAKE_PHOTO(2), SWITCH(3), CLOSE(4);

    /** [delaySeconds] only matters for a photo. */
    fun encode(delaySeconds: Int = 0): ByteArray = ByteWriter().u8(code).u8(delaySeconds).toByteArray()
}

/** The user's own short answers. Empty means those of the watch app. */
object QuickReplies {
    private const val MAX = 20

    fun encode(replies: List<String>): ByteArray = ByteWriter().u16(replies.size).apply { replies.forEach(::string) }.toByteArray()

    fun decode(bytes: ByteArray): List<String> =
        ByteReader(bytes).run { List(u16()) { string().trim() } }.filter { it.isNotEmpty() }.distinct().take(MAX)
}
