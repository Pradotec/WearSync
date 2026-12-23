package com.pradotec.wearsync.messages

import java.io.IOException
import java.util.UUID

/** Reads the iPhone's contacts and call history as a car does, over the phone book profile (PBAP). Calls block. */
class Phonebook(private val sessions: PhoneSessions) {

    @Throws(IOException::class)
    fun contacts(): List<Contact> = Contacts.parse(read("telecom/pb.vcf", CONTACT_PROPERTIES, 0xFFFF))

    /** Made, received and missed calls together, the latest first. */
    @Throws(IOException::class)
    fun recents(): List<RecentCall> = Contacts.parseRecents(read("telecom/cch.vcf", RECENT_PROPERTIES, RECENTS))

    private fun read(name: String, properties: Int, limit: Int): String = sessions.open(SERVICE, TARGET) { session ->
        val parameters = ObexClient.parameters(
            0x06 to ByteArray(4) + ByteArray(4) { (properties shr (24 - 8 * it)).toByte() },
            0x07 to byteArrayOf(1), // vCard 3.0
            0x04 to byteArrayOf((limit shr 8).toByte(), limit.toByte()),
        )
        session.get(name, "x-bt/phonebook", parameters).toString(Charsets.UTF_8)
    }

    companion object {
        val SERVICE: UUID = UUID.fromString("0000112f-0000-1000-8000-00805f9b34fb")
        private val TARGET = UUID.fromString("796135f0-f0c5-11d8-0966-0800200c9a66")
        private const val RECENTS = 30

        /** Bits of the profile's property selector: version, names, numbers and e-mail addresses. No photo or address. */
        private const val CONTACT_PROPERTIES = 0x187
        /** The same without e-mail, with the date and kind of the call. */
        private const val RECENT_PROPERTIES = 0x10000087
    }
}
