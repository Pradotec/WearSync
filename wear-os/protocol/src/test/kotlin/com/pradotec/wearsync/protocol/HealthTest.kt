package com.pradotec.wearsync.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class HealthTest {
    private val night = SleepSession(
        "n1", 7, true,
        listOf(SleepSegment(SleepStage.LIGHT, 1_000, 2_000), SleepSegment(SleepStage.REM, 2_000, 3_000)),
    )

    @Test
    fun `batches survive a round trip`() {
        val batches = listOf(
            HealthBatch.Quantities(HealthKind.HEART_RATE, listOf(Quantity(5, 5, 61.5), Quantity(6, 6, 62.0))),
            HealthBatch.Sleep(listOf(night, SleepSession("s", 0, false, emptyList()))),
            HealthBatch.Workouts(listOf(Workout("w", 1, WorkoutActivity.CYCLING, 10, 20))),
        )
        batches.forEach { assertEquals(it, HealthBatch.decode(it.encode())) }
        val status = HealthStatus(setOf(HealthKind.STEPS, HealthKind.WORKOUT), setOf(HealthKind.STEPS), SleepSource.SESSIONS, 12)
        assertEquals(status, HealthStatus.decode(status.encode()))
    }

    /** The same bytes are checked by the Swift tests. */
    @Test
    fun `layout matches the specification`() {
        fun hex(batch: HealthBatch) = batch.encode().joinToString("") { "%02x".format(it) }
        assertEquals("01000100000000000003e800000000000003e8404ec00000000000", hex(HealthBatch.Quantities(HealthKind.HEART_RATE, listOf(Quantity(1_000, 1_000, 61.5)))))
        assertEquals(
            "08000100026e31000000000000000701000202" + "00000000000003e8" + "00000000000007d0" + "04" + "00000000000007d0" + "0000000000000bb8",
            hex(HealthBatch.Sleep(listOf(night))),
        )
    }

    @Test
    fun `malformed batches are refused`() {
        assertThrows(WireException::class.java) { HealthBatch.decode(byteArrayOf(99, 0, 0)) }
        val valid = HealthBatch.Sleep(listOf(night)).encode()
        assertThrows(WireException::class.java) { HealthBatch.decode(valid.copyOf(valid.size - 1)) }
    }
}
