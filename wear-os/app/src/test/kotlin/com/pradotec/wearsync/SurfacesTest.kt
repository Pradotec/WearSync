package com.pradotec.wearsync

import com.pradotec.wearsync.protocol.Agenda
import com.pradotec.wearsync.protocol.AgendaItem
import org.junit.Assert.assertEquals
import org.junit.Test

class SurfacesTest {
    private val minute = 60_000L

    private fun event(title: String, start: Long, end: Long) =
        AgendaItem("", title, "", start * minute, end * minute, allDay = false, reminder = false)

    @Test
    fun `items follow each other without a gap or an overlap`() {
        val agenda = Agenda(listOf(event("past", 0, 5), event("a", 60, 120), event("same time", 60, 120), event("b", 70, 80)))
        val slots = Surfaces.schedule(agenda, 10 * minute)
        assertEquals(listOf("a", "b"), slots.map { it.item.title })
        assertEquals(listOf(10 * minute to 75 * minute, 75 * minute to 80 * minute), slots.map { it.fromMs to it.untilMs })
    }
}
