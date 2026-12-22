package com.pradotec.wearsync.messages

import java.io.IOException
import java.util.UUID

enum class ReplyResult {
    SENT,
    /** The sender is not among the iPhone's contacts. */
    UNKNOWN_CONTACT,
    /** Several contacts have the sender's name. */
    SEVERAL_CONTACTS,
    /** Nothing was sent: the iPhone did not open the service, or refused. */
    REFUSED,
    /** The connection broke after the message left the watch: it may have been sent. */
    UNCERTAIN,
}

/** Opens a session with one of the iPhone's classic Bluetooth services, runs [use], and closes it. */
interface PhoneSessions {
    @Throws(IOException::class)
    fun <T> open(service: UUID, target: UUID, use: (ObexClient) -> T): T
}

/**
 * Answers in Messages as a car does: the phone book profile gives the sender's number, and the message
 * profile hands the text to the iPhone, which sends it as an iMessage or SMS. Calls block.
 */
class Messaging(private val sessions: PhoneSessions) {

    fun reply(sender: String, text: String): ReplyResult {
        val address = Contacts.addressIn(sender) ?: run {
            val contacts = try {
                readContacts()
            } catch (_: IOException) {
                return ReplyResult.REFUSED
            }
            when (val found = Contacts.find(sender, contacts)) {
                is Recipient.Found -> found.address
                Recipient.Unknown -> return ReplyResult.UNKNOWN_CONTACT
                Recipient.Ambiguous -> return ReplyResult.SEVERAL_CONTACTS
            }
        }
        return send(address, text)
    }

    /** Read for each reply and never kept: a phone book does not need to live on the watch. */
    private fun readContacts(): List<Contact> = sessions.open(PHONE_BOOK, PHONE_BOOK_TARGET) { session ->
        val parameters = ObexClient.parameters(
            0x06 to byteArrayOf(0, 0, 0, 0, 0, 0, 1, 0x87.toByte()), // only version, names, numbers and e-mail addresses
            0x07 to byteArrayOf(1), // vCard 3.0
            0x04 to byteArrayOf(-1, -1), // all of them
        )
        Contacts.parse(session.get("telecom/pb.vcf", "x-bt/phonebook", parameters).toString(Charsets.UTF_8))
    }

    private fun send(address: String, text: String): ReplyResult {
        var leaving = false
        var sent = false
        try {
            sessions.open(MESSAGES, MESSAGES_TARGET) { session ->
                session.enter("telecom")
                session.enter("msg")
                leaving = true
                session.put("outbox", "x-bt/message", ObexClient.parameters(0x14 to byteArrayOf(1)), envelope(address, text).toByteArray()) // UTF-8
                sent = true
            }
        } catch (_: ObexRefusedException) {
            if (!sent) return ReplyResult.REFUSED
        } catch (_: IOException) {
            if (!sent) return if (leaving) ReplyResult.UNCERTAIN else ReplyResult.REFUSED
        }
        return ReplyResult.SENT
    }

    companion object {
        /** Apple's app. iOS gives no way to answer in any other. */
        const val APP = "com.apple.MobileSMS"

        val PHONE_BOOK: UUID = UUID.fromString("0000112f-0000-1000-8000-00805f9b34fb")
        val MESSAGES: UUID = UUID.fromString("00001132-0000-1000-8000-00805f9b34fb")
        private val PHONE_BOOK_TARGET = UUID.fromString("796135f0-f0c5-11d8-0966-0800200c9a66")
        private val MESSAGES_TARGET = UUID.fromString("bb582b40-420c-11db-b0de-0800200c9a66")

        /** Group conversations carry a subtitle, and cannot be answered: only one person would get the reply. */
        fun canReply(appId: String, title: String, subtitle: String) = appId == APP && title.isNotBlank() && subtitle.isBlank()

        /** The bMessage format of the Message Access Profile. */
        internal fun envelope(address: String, text: String): String {
            val lines = text.lines().joinToString("\r\n") { if (it.startsWith("END:MSG")) "/$it" else it }
            val body = "BEGIN:MSG\r\n$lines\r\nEND:MSG\r\n"
            return listOf(
                "BEGIN:BMSG", "VERSION:1.0", "STATUS:READ", "TYPE:SMS_GSM", "FOLDER:telecom/msg/outbox",
                "BEGIN:BENV",
                "BEGIN:VCARD", "VERSION:2.1", "N:", if ('@' in address) "EMAIL:$address" else "TEL:$address", "END:VCARD",
                "BEGIN:BBODY", "CHARSET:UTF-8", "LENGTH:${body.toByteArray().size}", body + "END:BBODY",
                "END:BENV", "END:BMSG", "",
            ).joinToString("\r\n")
        }
    }
}
