package com.pradotec.wearsync.protocol

/** One that the user connected on the iPhone. */
data class Assistant(val code: Int, val name: String) {
    fun question(text: String, isNew: Boolean): ByteArray = ByteWriter().u8(code).u8(if (isNew) 1 else 0).string(text).toByteArray()

    companion object {
        /** Home Assistant's own, which controls the home. */
        const val HOME = 3

        fun decodeAll(bytes: ByteArray): List<Assistant> = ByteReader(bytes).run { List(u16()) { Assistant(u8(), string()) } }
    }
}

/** In the order of the protocol, from 1. */
enum class AnswerState { ANSWERED, REFUSED_KEY, NO_CREDIT, BUSY, UNREACHABLE, DECLINED, UNKNOWN_MODEL }

data class Answer(val state: AnswerState, val text: String) {
    companion object {
        fun decode(bytes: ByteArray): Answer = ByteReader(bytes).run { Answer(AnswerState.entries.getOrElse(u8() - 1) { AnswerState.UNREACHABLE }, string()) }
    }
}
