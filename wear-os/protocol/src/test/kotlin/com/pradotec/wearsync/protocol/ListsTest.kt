package com.pradotec.wearsync.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The same bytes as in EverydayTests.swift. */
class ListsTest {
    private fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it) }

    @Test
    fun `lists, texts and clocks are read back`() {
        val lists = listOf(TaskList("Courses", listOf(TaskList.Item("a1", "Pain"), TaskList.Item("b", "Œufs"))), TaskList("", emptyList()))
        assertEquals("020007436f757273657300020002613100045061696e0001620005c592756673" + "00000000", hex(TaskList.encodeAll(lists)))
        assertEquals(lists, TaskList.decodeAll(TaskList.encodeAll(lists)))
        assertEquals("0002416200024364", hex(ShownText("Ab", "Cd").encode()))
        val clock = PhoneClock(1_800_000_000_000, -3_600)
        assertEquals("000001a3185c5000fffff1f0", hex(clock.encode()))
        assertEquals(clock, PhoneClock.decode(clock.encode()))
    }

    @Test
    fun `the weather of today is optional`() {
        val plain = Weather(1_800_000_000_000, 84, 61, 61, true)
        assertNull(Weather.decode(plain.encode())!!.today)
        val today = Weather.Today(1_800_000_000_000, 1_800_030_000_000, 22, null, 35, listOf(0, 0, 4, 255))
        val decoded = Weather.decode(plain.copy(today = today).encode())!!.today!!
        assertEquals(today, decoded)
        assertEquals(30, decoded.rainIn)
        assertNull(decoded.copy(soon = listOf(0, 0)).rainIn)
    }

    @Test
    fun `an icon is read back`() {
        val icon = AppIcon.decode(AppIcon("a.b", byteArrayOf(1, 2)).encode())
        assertEquals("a.b", icon.appId)
        assertEquals(listOf<Byte>(1, 2), icon.image.toList())
        assertEquals("0003612e62", hex(AppIcon.request("a.b")))
        assertEquals(0, AppIcon.decode(byteArrayOf(0, 0)).image.size)
    }

    @Test
    fun `the watch face is read back`() {
        val face = FaceStatus(FaceStatus.State.ACTIVE, "bold")
        assertEquals("030004626f6c64", hex(face.encode()))
        assertEquals(face, FaceStatus.decode(face.encode()))
        assertEquals("bold", FaceStatus.selected(byteArrayOf(0, 4) + "bold".toByteArray()))
    }
}
