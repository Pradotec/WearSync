package com.pradotec.wearsync.protocol

/** A list of the Reminders app: what is left to do in it. Each LISTS message replaces them all. */
data class TaskList(val name: String, val items: List<Item>) {
    data class Item(val id: String, val title: String)

    companion object {
        fun encodeAll(lists: List<TaskList>): ByteArray = ByteWriter().u8(lists.size).apply {
            lists.forEach { list ->
                string(list.name).u16(list.items.size)
                list.items.forEach { string(it.id).string(it.title) }
            }
        }.toByteArray()

        fun decodeAll(bytes: ByteArray): List<TaskList> = ByteReader(bytes).run { List(u8()) { TaskList(string(), List(u16()) { Item(string(), string()) }) } }
    }
}

/** A text that a shortcut of the iPhone puts on the watch. */
data class ShownText(val title: String, val text: String) {
    fun encode(): ByteArray = ByteWriter().string(title).string(text).toByteArray()

    companion object {
        fun decode(bytes: ByteArray) = ByteReader(bytes).run { ShownText(string(), string()) }
    }
}

/** The time of the iPhone, which knows it from the network. */
data class PhoneClock(val atMs: Long, val offsetSeconds: Int) {
    fun encode(): ByteArray = ByteWriter().u64(atMs).u32(offsetSeconds.toLong()).toByteArray()

    companion object {
        fun decode(bytes: ByteArray) = ByteReader(bytes).run { PhoneClock(u64(), u32().toInt()) }
    }
}
