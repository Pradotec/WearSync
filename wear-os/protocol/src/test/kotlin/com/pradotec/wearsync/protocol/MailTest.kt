package com.pradotec.wearsync.protocol

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class MailTest {
    @Test fun `mails and what is done with them`() {
        val bytes = ByteWriter().u8(1).u16(1).string("a:7").string("Gmail").string("Élodie").string("Été").u64(1_000).u8(1).toByteArray()
        assertEquals(MailList(MailList.State.COMPLETE, listOf(Mail("a:7", "Gmail", "Élodie", "Été", 1_000, true))), MailList.decode(bytes))
        assertEquals(MailText("a", null), MailText.decode(byteArrayOf(0, 1, 97, 0, 0, 0)))
        assertEquals(MailDone("a", Mail.Action.DELETE, true), MailDone.decode(byteArrayOf(0, 1, 97, 2, 1)))
        assertArrayEquals(byteArrayOf(0, 1, 97, 0, 2) + "OK".toByteArray(), Mail.reply("a", "OK"))
        assertArrayEquals(byteArrayOf(0, 1, 97, 1), Mail.action("a", Mail.Action.ARCHIVE))
    }
}
