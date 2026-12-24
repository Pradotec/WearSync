package com.pradotec.wearsync.protocol

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class CameraTest {
    @Test
    fun `camera messages follow the specification`() {
        assertEquals(CameraStatus(CameraStatus.State.OPEN, front = true, CameraStatus.Photo.SAVED), CameraStatus.decode(byteArrayOf(1, 1, 1)))
        assertEquals(CameraStatus(CameraStatus.State.UNAVAILABLE), CameraStatus.decode(byteArrayOf(99, 0, 99, 7)))
        assertThrows(WireException::class.java) { CameraStatus.decode(byteArrayOf(1)) }
        val status = CameraStatus(CameraStatus.State.BUSY, front = false, CameraStatus.Photo.FAILED)
        assertEquals(status, CameraStatus.decode(status.encode()))
        assertArrayEquals(byteArrayOf(2, 3), CameraAction.TAKE_PHOTO.encode(3))
        assertArrayEquals(byteArrayOf(4, 0), CameraAction.CLOSE.encode())
    }

    @Test
    fun `short answers are trimmed, and never empty or repeated`() {
        assertEquals(listOf("J’arrive", "👍"), QuickReplies.decode(QuickReplies.encode(listOf(" J’arrive ", "", "👍", "👍"))))
        assertEquals(emptyList<String>(), QuickReplies.decode(byteArrayOf(0, 0)))
        assertEquals(20, QuickReplies.decode(QuickReplies.encode(List(50) { "$it" })).size)
        assertThrows(WireException::class.java) { QuickReplies.decode(byteArrayOf(0, 2, 0, 1, 65)) }
    }
}
