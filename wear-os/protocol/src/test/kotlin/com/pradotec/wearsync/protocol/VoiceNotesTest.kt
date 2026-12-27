package com.pradotec.wearsync.protocol

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VoiceNotesTest {
    @Test fun `parts asked one after the other make the note`() {
        val note = ByteArray(40_000) { (it * 7).toByte() }
        var received = ByteArray(0)
        var parts = 0
        while (true) {
            val (id, offset) = VoiceNotes.request(ByteWriter().u64(5).u32(received.size.toLong()).toByteArray())
            val part = VoiceNotes.part(id, offset, note) ?: break
            ByteReader(part).run {
                assertEquals(5L, u64())
                assertEquals(received.size.toLong(), u32())
                received += rest()
            }
            parts++
        }
        assertEquals(3, parts)
        assertArrayEquals(note, received)
    }

    @Test fun `an offset beyond the note gives nothing`() = assertNull(VoiceNotes.part(1, 0xFFFFFFFFL, ByteArray(10)))
}
