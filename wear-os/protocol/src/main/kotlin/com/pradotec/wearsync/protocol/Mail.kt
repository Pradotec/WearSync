package com.pradotec.wearsync.protocol

/** A mail in one of the user's inboxes, which the iPhone reads. */
data class Mail(val id: String, val account: String, val from: String, val subject: String, val dateMs: Long, val unread: Boolean) {
    /** In the order of the protocol, from 1. */
    enum class Action { ARCHIVE, DELETE, MARK_UNREAD, REPLY }

    companion object {
        fun open(id: String): ByteArray = ByteWriter().string(id).toByteArray()
        fun action(id: String, action: Action): ByteArray = ByteWriter().string(id).u8(action.ordinal + 1).toByteArray()
        fun reply(id: String, text: String): ByteArray = ByteWriter().string(id).string(text).toByteArray()
    }
}

data class MailList(val state: State = State.NOT_SET_UP, val mails: List<Mail> = emptyList()) {
    /** In the order of the protocol. Some mails may be there although an account failed. */
    enum class State { NOT_SET_UP, COMPLETE, UNREACHABLE, REFUSED }

    companion object {
        fun decode(bytes: ByteArray): MailList = ByteReader(bytes).run {
            MailList(State.entries.getOrElse(u8()) { State.UNREACHABLE }, List(u16()) { Mail(string(), string(), string(), string(), u64(), u8() and 1 == 1) })
        }
    }
}

/** [text] is null when the iPhone could not read it. */
data class MailText(val id: String, val text: String?) {
    companion object {
        fun decode(bytes: ByteArray): MailText = ByteReader(bytes).run {
            val id = string()
            val read = u8() == 1
            MailText(id, string().takeIf { read })
        }
    }
}

data class MailDone(val id: String, val action: Mail.Action?, val worked: Boolean) {
    companion object {
        fun decode(bytes: ByteArray): MailDone = ByteReader(bytes).run { MailDone(string(), Mail.Action.entries.getOrNull(u8() - 1), u8() == 1) }
    }
}
