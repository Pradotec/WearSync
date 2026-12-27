package com.pradotec.wearsync

import com.pradotec.wearsync.health.Vault
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class NoteFolderTest {
    @get:Rule val place = TemporaryFolder()
    private val vault = object : Vault {
        override fun seal(plain: ByteArray) = plain.reversedArray()
        override fun open(sealed: ByteArray) = sealed.reversedArray()
    }
    private val folder by lazy { NoteFolder(place.root.resolve("notes"), vault) }

    @Test fun `a note is kept, marked and deleted`() {
        assertTrue(folder.list().isEmpty())
        folder.add(100, 2_000, byteArrayOf(1, 2, 3))
        folder.add(200, 3_000, byteArrayOf(4))
        assertEquals(listOf(VoiceNote(200, 3_000, false), VoiceNote(100, 2_000, false)), folder.list())
        folder.markCopied(100)
        assertEquals(VoiceNote(100, 2_000, true), folder.list().last())
        assertArrayEquals(byteArrayOf(1, 2, 3), folder.audio(100))
        folder.delete(100)
        assertNull(folder.audio(100))
        folder.clear()
        assertTrue(folder.list().isEmpty())
    }

    @Test fun `only copied notes make room`() {
        repeat(NoteFolder.MAX_NOTES) { folder.add(it.toLong(), 1, byteArrayOf(0)) }
        assertTrue(NotesState(folder.list()).isFull)
        folder.markCopied(1)
        folder.add(50, 1, byteArrayOf(0))
        assertEquals("the oldest was not copied", NoteFolder.MAX_NOTES + 1, folder.list().size)
        folder.markCopied(0)
        folder.add(51, 1, byteArrayOf(0))
        assertEquals(NoteFolder.MAX_NOTES, folder.list().size)
        assertNull(folder.audio(0))
        assertNull(folder.audio(1))
    }
}
