package com.pradotec.wearsync.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class WeatherTest {
    private val weather = Weather(
        1_000, -5, -42, 71, false,
        listOf(Weather.Hour(3_600_000, -10, 3, 40), Weather.Hour(7_200_000, 12, 0, null, isDay = false)),
        listOf(Weather.Day(43_200_000, 61, -20, 85, 90)),
    )

    /** The same bytes as in WeatherTests.swift. */
    @Test
    fun `reads what the iPhone sends`() {
        val hex = "0100000000000003e8fffbffd64700" + "02" + "000000000036ee80fff60328" + "00000000006ddd00000c80ff" + "01" + "0000000002932e003dffec00555a"
        assertEquals(hex, weather.encode().joinToString("") { "%02x".format(it) })
        assertEquals(weather, Weather.decode(weather.encode()))
    }

    @Test
    fun `turned off, cut short, or old`() {
        assertNull(Weather.decode(byteArrayOf(0)))
        assertThrows(WireException::class.java) { Weather.decode(weather.encode().copyOf(30)) }
        val hour = 3_600_000L
        assertEquals(listOf(true, true, false), listOf(1_000L, 5 * hour, 7 * hour).map(weather::isFresh))
    }
}
