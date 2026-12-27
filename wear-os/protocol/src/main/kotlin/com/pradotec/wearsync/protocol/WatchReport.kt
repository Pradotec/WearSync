package com.pradotec.wearsync.protocol

/** What the watch found out about itself, in its own language. Holds no personal data, so that it can be shared. */
data class WatchReport(val lines: List<Line>) {
    /** In the order of the protocol. */
    enum class Grade { UNKNOWN, GOOD, PARTIAL, MISSING }
    data class Line(val grade: Grade, val title: String, val text: String)

    fun encode(): ByteArray = ByteWriter().u8(lines.size).apply { lines.forEach { u8(it.grade.ordinal).string(it.title).string(it.text) } }.toByteArray()

    companion object {
        fun decode(bytes: ByteArray) = ByteReader(bytes).run {
            WatchReport(List(u8()) { Line(u8().let { Grade.entries.getOrElse(it) { Grade.UNKNOWN } }, string(), string()) })
        }
    }
}
