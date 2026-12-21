package com.pradotec.wearsync.health

import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.metadata.Metadata
import com.pradotec.wearsync.protocol.SleepSegment
import com.pradotec.wearsync.protocol.SleepStage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant

class HealthConnectImporterTest {
    private fun at(ms: Long): Instant = Instant.ofEpochMilli(ms)

    private fun night(vararg stages: Pair<Int, LongRange>) = HealthConnectImporter.sleep(
        SleepSessionRecord(
            startTime = at(0), startZoneOffset = null, endTime = at(10_000), endZoneOffset = null, metadata = Metadata.manualEntry(),
            stages = stages.map { (stage, range) -> SleepSessionRecord.Stage(at(range.first), at(range.last), stage) },
        ),
    )

    @Test
    fun `stages are translated and unknown ones skipped`() {
        val sleep = night(
            SleepSessionRecord.STAGE_TYPE_LIGHT to 0L..1_000L,
            SleepSessionRecord.STAGE_TYPE_DEEP to 1_000L..2_000L,
            SleepSessionRecord.STAGE_TYPE_UNKNOWN to 2_000L..3_000L,
            SleepSessionRecord.STAGE_TYPE_REM to 3_000L..4_000L,
            SleepSessionRecord.STAGE_TYPE_AWAKE to 4_000L..5_000L,
        )!!
        assertEquals(listOf(SleepStage.LIGHT, SleepStage.DEEP, SleepStage.REM, SleepStage.AWAKE), sleep.segments.map { it.stage })
        assertEquals(true, sleep.detailed)
    }

    @Test
    fun `a session without stages is plain sleep, one without sleep is dropped`() {
        assertEquals(listOf(SleepSegment(SleepStage.ASLEEP, 0, 10_000)), night()!!.segments)
        assertNull(night(SleepSessionRecord.STAGE_TYPE_AWAKE to 0L..10_000L))
    }
}
