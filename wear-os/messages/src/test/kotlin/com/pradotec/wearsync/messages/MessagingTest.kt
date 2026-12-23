package com.pradotec.wearsync.messages

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.time.LocalDateTime
import java.util.UUID

class MessagingTest {

    private val book = """
        BEGIN:VCARD
        VERSION:3.0
        FN:Élodie Martin
        N:Martin;Élodie;;;
        TEL;TYPE=WORK:01 44 55 66 77
        item1.TEL;TYPE=CELL;TYPE=pref:+33 6 12 34 56 78
        EMAIL;TYPE=INTERNET:elodie@example.com
        END:VCARD
        BEGIN:VCARD
        VERSION:3.0
        FN:Paul Durand
        TEL;TYPE=CELL:0611111111
        END:VCARD
        BEGIN:VCARD
        VERSION:3.0
        FN:Paul Durand
        TEL;TYPE=CELL:0622222222
        END:VCARD
        BEGIN:VCARD
        VERSION:3.0
        N:O\;Neil;Anne
         -Lise;;;
        EMAIL:anne@example.com
        END:VCARD
        BEGIN:VCARD
        VERSION:2.1
        N;CHARSET=UTF-8;ENCODING=QUOTED-PRINTABLE:Ren=C3=A9e;Zo=C3=
        =A9;;;
        TEL;CELL:0633333333
        END:VCARD
    """.trimIndent().replace("\n", "\r\n")
    private val contacts = Contacts.parse(book)

    @Test
    fun findsAContactByTheNameIosShows() {
        assertEquals(Recipient.Found("+33 6 12 34 56 78"), Contacts.find("Élodie Martin", contacts))
        assertEquals(Recipient.Found("+33 6 12 34 56 78"), Contacts.find("\u2068E\u0301lodie\u00A0Martin\u2069", contacts))
        assertEquals(Recipient.Found("anne@example.com"), Contacts.find("Anne-Lise O;Neil", contacts))
        assertEquals(Recipient.Found("0633333333"), Contacts.find("Zoé Renée", contacts))
    }

    @Test
    fun neverGuessesTheRecipient() {
        assertEquals(Recipient.Ambiguous, Contacts.find("Paul Durand", contacts))
        assertEquals(Recipient.Unknown, Contacts.find("Paul", contacts))
        assertEquals(Recipient.Unknown, Contacts.find("Peut-être : Paul Durand", contacts))
        assertEquals(Recipient.Unknown, Contacts.find("", contacts))
    }

    @Test
    fun oneNumberWrittenTwiceIsNotAmbiguous() {
        val twice = listOf("+33611111111", "06 11 11 11 11").map { Contact(setOf("paul"), listOf(PhoneNumber(it)), emptyList()) }
        assertEquals(Recipient.Found("+33611111111"), Contacts.find("Paul", twice))
    }

    @Test
    fun listsNumbersToCall() {
        val elodie = Phonebook(FakePhone(book)).contacts().first()
        assertEquals("Élodie Martin", elodie.name)
        assertEquals(listOf(PhoneNumber("+33 6 12 34 56 78", NumberKind.MOBILE), PhoneNumber("01 44 55 66 77", NumberKind.WORK)), elodie.numbers)
        assertEquals("Anne-Lise O;Neil", contacts[3].name)
    }

    @Test
    fun dialsWhatPeopleWrite() {
        assertEquals("+33612345678", Contacts.dialable("+33 (0)6 12.34-56 78"))
        assertEquals("0612345678", Contacts.dialable("\u202A06\u00A012 34 56 78\u202C"))
        assertEquals("08001", Contacts.dialable("(0)8001"))
        listOf("", "+", "anonyme").forEach { assertNull(it, Contacts.dialable(it)) }
    }

    @Test
    fun readsTheCallHistory() {
        val history = """
            BEGIN:VCARD
            VERSION:3.0
            FN:Paul Durand
            N:Durand;Paul;;;
            TEL;TYPE=CELL:+33611111111
            X-IRMC-CALL-DATETIME;TYPE=MISSED:20261223T181502
            END:VCARD
            BEGIN:VCARD
            VERSION:3.0
            FN:
            N:
            TEL:0144556677
            X-IRMC-CALL-DATETIME;DIALED:20261222T090000
            END:VCARD
            BEGIN:VCARD
            VERSION:3.0
            FN:
            TEL:
            X-IRMC-CALL-DATETIME;TYPE=RECEIVED:20261221T090000
            END:VCARD
            BEGIN:VCARD
            FN:0155555555
            TEL:0155555555
            X-IRMC-CALL-DATETIME;TYPE=RECEIVED:hier
            END:VCARD
        """.trimIndent().replace("\n", "\r\n")
        assertEquals(
            listOf(
                RecentCall("Paul Durand", "+33611111111", RecentCall.Kind.MISSED, LocalDateTime.of(2026, 12, 23, 18, 15, 2)),
                RecentCall("", "0144556677", RecentCall.Kind.MADE, LocalDateTime.of(2026, 12, 22, 9, 0)),
                RecentCall("", "0155555555", RecentCall.Kind.RECEIVED, null),
            ),
            Phonebook(FakePhone(history)).recents(),
        )
    }

    @Test
    fun recognisesAnAddressShownAsTheSender() {
        assertEquals("+33 6 12 34 56 78", Contacts.addressIn("\u202A+33 6 12 34 56 78\u202C"))
        assertEquals("a.b@example.com", Contacts.addressIn("a.b@example.com"))
        listOf("Paul", "Paul 2", "1", "", "x@y\r\nTEL:0600000000").forEach { assertNull(it, Contacts.addressIn(it)) }
    }

    @Test
    fun onlyMessagesFromOnePersonCanBeAnswered() {
        assertTrue(Messaging.canReply(Messaging.APP, "Paul", ""))
        assertFalse(Messaging.canReply(Messaging.APP, "Paul", "Famille"))
        assertFalse(Messaging.canReply("net.whatsapp.WhatsApp", "Paul", ""))
    }

    @Test
    fun envelopeCountsBytesAndProtectsItsEnd() {
        val envelope = Messaging.envelope("+33612345678", "Ça va 👋\nEND:MSG")
        val body = "BEGIN:MSG\r\nÇa va 👋\r\n/END:MSG\r\nEND:MSG\r\n"
        assertTrue(envelope.contains("TEL:+33612345678\r\n"))
        assertTrue(envelope.contains("LENGTH:${body.toByteArray().size}\r\n${body}END:BBODY\r\n"))
        assertTrue(envelope.endsWith("END:BMSG\r\n"))
    }

    @Test
    fun sendsToTheNumberFoundInTheContacts() {
        val phone = FakePhone(book)
        val text = "Oui, ".repeat(200) + "👍" // several packets
        assertEquals(ReplyResult.SENT, Messaging(phone).reply("Élodie Martin", text))
        assertEquals(listOf(Phonebook.SERVICE, Messaging.MESSAGES), phone.opened)
        assertEquals(listOf("telecom", "msg"), phone.folders)
        assertArrayEquals(Messaging.envelope("+33 6 12 34 56 78", text).toByteArray(), phone.received)
        assertTrue(phone.packets > 3)
    }

    @Test
    fun aKnownNumberNeedsNoContacts() {
        val phone = FakePhone(book)
        assertEquals(ReplyResult.SENT, Messaging(phone).reply("0612345678", "Oui"))
        assertEquals(listOf(Messaging.MESSAGES), phone.opened)
    }

    @Test
    fun sendsNothingWithoutASingleRecipient() {
        val phone = FakePhone(book)
        assertEquals(ReplyResult.UNKNOWN_CONTACT, Messaging(phone).reply("Inconnu", "Oui"))
        assertEquals(ReplyResult.SEVERAL_CONTACTS, Messaging(phone).reply("Paul Durand", "Oui"))
        assertFalse(Messaging.MESSAGES in phone.opened)
    }

    @Test
    fun tellsARefusalFromADoubt() {
        assertEquals(ReplyResult.REFUSED, Messaging(FakePhone(book, connect = 0xC3)).reply("Élodie Martin", "Oui"))
        assertEquals(ReplyResult.REFUSED, Messaging(FakePhone(book, put = 0xC3)).reply("Élodie Martin", "Oui"))
        assertEquals(ReplyResult.UNCERTAIN, Messaging(FakePhone(book, put = null)).reply("Élodie Martin", "Oui"))
        // The message was accepted before the link broke.
        assertEquals(ReplyResult.SENT, Messaging(FakePhone(book, disconnect = null)).reply("Élodie Martin", "Oui"))
    }
}

/** The iPhone's side of OBEX. A null answer closes the connection. */
private class FakePhone(
    private val book: String,
    private val connect: Int? = 0xA0,
    private val put: Int? = 0xA0,
    private val disconnect: Int? = 0xA0,
) : PhoneSessions {
    val opened = mutableListOf<UUID>()
    val folders = mutableListOf<String>()
    var packets = 0
    private val body = ByteArrayOutputStream()
    val received: ByteArray get() = body.toByteArray()

    override fun <T> open(service: UUID, target: UUID, use: (ObexClient) -> T): T {
        opened += service
        val answers = ArrayDeque<Byte>()
        var closed = false
        var pending = book.toByteArray()

        fun answer(code: Int?, content: ByteArray = ByteArray(0)) {
            if (code == null) { closed = true; return }
            val length = 3 + content.size
            answers.addAll((byteArrayOf(code.toByte(), (length shr 8).toByte(), length.toByte()) + content).toList())
        }

        fun handle(packet: ByteArray) {
            packets++
            assertEquals(packet.size, ((packet[1].toInt() and 0xFF) shl 8) or (packet[2].toInt() and 0xFF))
            val opcode = packet[0].toInt() and 0xFF
            if (opcode != 0x80) {
                assertTrue("larger than announced", packet.size <= 300)
                val at = if (opcode == 0x85) 5 else 3
                assertArrayEquals(byteArrayOf(0xCB.toByte(), 0, 0, 0, 7), packet.copyOfRange(at, at + 5))
            }
            when (opcode) {
                0x80 -> answer(connect, byteArrayOf(0x10, 0, 1, 0x2C, 0xCB.toByte(), 0, 0, 0, 7)) // at most 300 bytes
                0x81 -> answer(disconnect)
                0x85 -> { folders += String(packet, 13, packet.size - 15, Charsets.UTF_16BE); answer(0xA0) }
                0x83 -> {
                    val part = pending.take(200).toByteArray()
                    pending = pending.drop(200).toByteArray()
                    val last = pending.isEmpty()
                    answer(if (last) 0xA0 else 0x90, byteArrayOf(if (last) 0x49 else 0x48, 0, (3 + part.size).toByte()) + part)
                }
                0x02, 0x82 -> {
                    body.write(bodyOf(packet))
                    answer(if (opcode == 0x02) 0x90 else put)
                }
            }
        }

        val input = object : InputStream() {
            override fun read(): Int = answers.removeFirstOrNull()?.let { it.toInt() and 0xFF } ?: if (closed) -1 else throw IOException("nothing to read")
        }
        val output = object : OutputStream() {
            private val buffer = ByteArrayOutputStream()
            override fun write(b: Int) = buffer.write(b)
            override fun flush() = buffer.toByteArray().let { buffer.reset(); handle(it) }
        }
        val client = ObexClient(input, output)
        client.connect(target)
        val result = use(client)
        // As the real one: closing never changes the outcome.
        try { client.disconnect() } catch (_: IOException) {}
        return result
    }

    private fun bodyOf(packet: ByteArray): ByteArray {
        var at = 3
        while (true) {
            val id = packet[at].toInt() and 0xFF
            val size = if (id and 0xC0 == 0xC0) 5 else ((packet[at + 1].toInt() and 0xFF) shl 8) or (packet[at + 2].toInt() and 0xFF)
            if (id == 0x48 || id == 0x49) return packet.copyOfRange(at + 3, at + size)
            at += size
        }
    }
}
