package com.pradotec.wearsync.protocol

import com.pradotec.wearsync.protocol.Guidance.Stage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RouteTest {
    private fun point(east: Int, north: Int) = Route.Point(north / 111_320.0, east / 111_320.0) // metres, at the equator

    /** The same bytes as in RouteTests.swift. */
    @Test
    fun `reads what the iPhone sends`() {
        val routes = listOf(Route("Été", listOf(Route.Point(48.5, -2.25), Route.Point(-33.000001, 151.0))))
        val bytes = Route.encodeAll(routes)
        assertEquals("00010005c38974c3a9000202e40d20ffddaaf0fe0875bf090013c0", bytes.joinToString("") { "%02x".format(it) })
        assertEquals(routes, Route.decodeAll(bytes))
    }

    @Test
    fun `guides to the turn, off the route and back, and to the end`() {
        val guide = RouteGuide(Route("L", listOf(point(0, 0), point(0, 500), point(500, 500))))
        assertEquals(1_000.0, guide.length, 1.0)
        assertEquals(Stage.JOINING, guide.update(point(-200, 0)).stage)
        val start = guide.update(point(0, 0))
        assertEquals(Stage.ON, start.stage)
        assertEquals(0.0, start.bearing, 1.0)
        assertEquals(90.0, start.heading!!, 1.0)
        assertEquals(-90.0, start.turn!!, 1.0)
        guide.update(point(0, 480))
        val corner = guide.update(point(2, 499))
        assertTrue("${corner.bearing}", corner.bearing in 85.0..100.0)
        assertEquals(500.0, corner.remaining, 5.0)

        assertEquals(Stage.ON, guide.update(point(0, 700)).stage) // one stray position
        val lost = guide.update(point(0, 710))
        assertEquals(Stage.OFF, lost.stage)
        assertEquals(210.0, lost.away, 1.0)
        assertEquals(180.0, lost.bearing, 1.0)
        assertEquals(Stage.OFF, guide.update(point(100, 540)).stage)
        assertEquals(Stage.ON, guide.update(point(120, 510)).stage)
        assertEquals(Stage.ARRIVED, guide.update(point(490, 500)).stage)
    }

    @Test
    fun `does not end a loop at its start, nor skip the end of a way back`() {
        val loop = RouteGuide(Route("O", listOf(point(0, 0), point(0, 300), point(300, 300), point(300, 0), point(0, 0))))
        assertEquals(1_200.0, loop.update(point(0, 1)).remaining, 5.0)

        val back = RouteGuide(Route("I", listOf(point(0, 0), point(0, 1_000), point(0, 0))))
        for (north in 0..900 step 20) assertEquals(2_000.0 - north, back.update(point(north % 3, north)).remaining, 5.0)
        for (north in 920..1_000 step 20) back.update(point(0, north))
        for (north in 980 downTo 100 step 20) assertEquals(north.toDouble(), back.update(point(1, north)).remaining, 5.0)
        assertEquals(Stage.ARRIVED, back.update(point(0, 10)).stage)
    }
}
