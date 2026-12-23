package com.pradotec.wearsync.protocol

/** An event or a reminder of the iPhone. */
data class AgendaItem(
    /** Given back to the iPhone to complete a reminder. Empty for events. */
    val id: String,
    val title: String,
    val location: String,
    val startMs: Long,
    /** Same as [startMs] for a reminder. */
    val endMs: Long,
    val allDay: Boolean,
    val reminder: Boolean,
) {
    /** How long it is worth announcing as the next one: an event stays for a few minutes after it began. */
    val announcedUntilMs get() = if (reminder) startMs else minOf(endMs, startMs + LATE_MS)

    private companion object {
        const val LATE_MS = 15 * 60_000L
    }
}

/** What the iPhone shares of its calendars and reminders, sorted by start. */
data class Agenda(val items: List<AgendaItem> = emptyList()) {
    /** Reminders remain until they are done; events until they end. */
    fun current(nowMs: Long) = items.filter { it.reminder || it.endMs > nowMs }

    /** Items to announce one after the other, each until its [AgendaItem.announcedUntilMs]. */
    fun announced(nowMs: Long) = items.filter { !it.allDay && it.announcedUntilMs > nowMs }.sortedBy { it.announcedUntilMs }

    fun next(nowMs: Long) = announced(nowMs).firstOrNull()

    fun without(id: String) = Agenda(items.filter { it.id.isEmpty() || it.id != id })

    fun encode(): ByteArray = ByteWriter().u16(items.size).apply {
        items.forEach {
            u8((if (it.allDay) ALL_DAY else 0) or (if (it.reminder) REMINDER else 0))
            u64(it.startMs)
            u64(it.endMs)
            string(it.id)
            string(it.title)
            string(it.location)
        }
    }.toByteArray()

    companion object {
        private const val ALL_DAY = 1
        private const val REMINDER = 2

        fun decode(bytes: ByteArray) = ByteReader(bytes).run {
            Agenda(
                (0 until u16()).map {
                    val flags = u8()
                    val start = u64()
                    val end = u64()
                    if (end < start) throw WireException("agenda item ends before it starts")
                    AgendaItem(string(), string(), string(), start, end, flags and ALL_DAY != 0, flags and REMINDER != 0)
                }.sortedBy { it.startMs },
            )
        }
    }
}
