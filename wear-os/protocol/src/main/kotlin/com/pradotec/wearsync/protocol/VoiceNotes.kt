package com.pradotec.wearsync.protocol

/** The transfer of a voice note, which the iPhone asks for part by part: other messages pass in between, and it resumes where it stopped. */
object VoiceNotes {
    /** About a second on a slow link. */
    const val PART_SIZE = 16_384

    /** [id] is when the recording began, in milliseconds since 1970. */
    fun offer(id: Long, durationMs: Long, size: Int): ByteArray = ByteWriter().u64(id).u32(durationMs).u32(size.toLong()).toByteArray()

    /** The note and where to go on from. */
    fun request(payload: ByteArray): Pair<Long, Long> = ByteReader(payload).run { u64() to u32() }

    /** Null when there is nothing after [offset]. */
    fun part(id: Long, offset: Long, note: ByteArray): ByteArray? {
        if (offset >= note.size) return null
        val start = offset.toInt()
        return ByteWriter().u64(id).u32(offset).raw(note.copyOfRange(start, minOf(start + PART_SIZE, note.size))).toByteArray()
    }

    fun saved(payload: ByteArray): Long = ByteReader(payload).u64()
}
