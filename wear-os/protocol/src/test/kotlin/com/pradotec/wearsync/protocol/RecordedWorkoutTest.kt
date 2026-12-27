package com.pradotec.wearsync.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RecordedWorkoutTest {
    private val sample = RecordedWorkout(
        "w1", WorkoutActivity.RUNNING, indoor = false, startMs = 1_000_000, endMs = 1_600_000,
        pauses = listOf(Pause(1_100_000, 1_160_000)),
        energy = listOf(Quantity(1_000_000, 1_060_000, 12.5)),
        distance = listOf(Quantity(1_000_000, 1_060_000, 180.25)),
        heartRate = listOf(Quantity(1_005_000, 1_005_000, 142.0)),
        route = listOf(TrackPoint(1_005_000, 48.8566, -2.3522, 35.5f, 4f)),
    )

    @Test
    fun `survives the trip`() {
        val decoded = HealthBatch.decode(HealthBatch.Recorded(sample).encode())
        assertEquals(HealthBatch.Recorded(sample), decoded)
        assertEquals(540_000, sample.activeMs)
    }

    /** Also checked by RecordedWorkoutTests.swift. */
    @Test
    fun `has the documented bytes`() = assertEquals(
        "0a000100027731020000000000000f42400000000000186a000001000186a0000271000001000000000000ea604148000000" +
            "01000000000000ea6043344000000100001388430e00000001000013881d1eecf0fe991530420e000040800000" + "42280000",
        HealthBatch.Recorded(sample.copy(ascentMetres = 42.0)).encode().joinToString("") { "%02x".format(it) },
    )

    @Test
    fun `the longest one fits in a packet and keeps its totals`() {
        val hours = 24
        val long = sample.copy(
            endMs = sample.startMs + hours * 3_600_000L,
            pauses = List(500) { Pause(sample.startMs + it, sample.startMs + it + 1) },
            distance = List(hours * 60) { Quantity(sample.startMs + it * 60_000L, sample.startMs + (it + 1) * 60_000L, 2.0) },
            energy = List(hours * 60) { Quantity(sample.startMs + it * 60_000L, sample.startMs + (it + 1) * 60_000L, 1.0) },
            heartRate = List(hours * 720) { Quantity(sample.startMs + it * 5_000L, sample.startMs + it * 5_000L, 100.0) },
            route = List(hours * 720) { TrackPoint(sample.startMs + it * 5_000L, 48.0, 2.0, 0f, 5f) },
        )
        val bytes = HealthBatch.Recorded(long).encode()
        assertTrue("${bytes.size}", bytes.size < Packet.MAX_SIZE - 100)
        val back = (HealthBatch.decode(bytes) as HealthBatch.Recorded).workout
        assertEquals(hours * 120.0, back.distance.sumOf { it.value }, 0.01)
        assertEquals(long.route.last().atMs, back.route.last().atMs)
    }
}
