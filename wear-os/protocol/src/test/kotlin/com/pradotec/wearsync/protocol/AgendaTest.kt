package com.pradotec.wearsync.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class AgendaTest {
    private val minute = 60_000L
    private val holiday = AgendaItem("", "Férié", "", 0, 1_440 * minute, allDay = true, reminder = false)
    private val pills = AgendaItem("r1", "Pills", "", 10 * minute, 10 * minute, allDay = false, reminder = true)
    private val meeting = AgendaItem("", "Meeting", "Room 2", 60 * minute, 120 * minute, allDay = false, reminder = false)
    private val short = AgendaItem("", "Call", "", 121 * minute, 126 * minute, allDay = false, reminder = false)
    private val agenda = Agenda(listOf(holiday, pills, meeting, short))

    @Test
    fun `round trips, with the bytes the Swift tests expect`() {
        assertEquals(agenda, Agenda.decode(agenda.encode()))
        val one = Agenda(listOf(AgendaItem("r", "é", "", 1_000, 1_000, allDay = false, reminder = true)))
        assertEquals("00010200000000000003e800000000000003e80001720002c3a90000", one.encode().joinToString("") { "%02x".format(it) })
    }

    @Test
    fun `reminders stay until they are done, events until they end`() {
        assertEquals(listOf(holiday, pills, short), agenda.current(120 * minute))
        assertEquals(listOf(holiday, meeting, short), agenda.without("r1").items)
        assertEquals(agenda, agenda.without(""))
    }

    @Test
    fun `the next item is announced until shortly after it began`() {
        assertEquals(pills, agenda.next(0))
        assertEquals(meeting, agenda.next(10 * minute))
        assertEquals(meeting, agenda.next(74 * minute))
        assertEquals(short, agenda.next(75 * minute))
        assertNull(agenda.next(126 * minute))
    }

    @Test
    fun `malformed agendas are refused`() {
        assertThrows(WireException::class.java) { Agenda.decode(agenda.encode().copyOf(40)) }
        val reversed = agenda.copy(items = listOf(meeting.copy(endMs = 0)))
        assertThrows(WireException::class.java) { Agenda.decode(reversed.encode()) }
    }
}
