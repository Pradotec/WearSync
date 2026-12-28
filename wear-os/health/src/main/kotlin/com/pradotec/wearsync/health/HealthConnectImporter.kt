package com.pradotec.wearsync.health

import android.content.Context
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.ActiveCaloriesBurnedRecord
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.OxygenSaturationRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.RespiratoryRateRecord
import androidx.health.connect.client.records.RestingHeartRateRecord
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.Vo2MaxRecord
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import com.pradotec.wearsync.protocol.HealthBatch
import com.pradotec.wearsync.protocol.HealthKind
import com.pradotec.wearsync.protocol.Quantity
import com.pradotec.wearsync.protocol.SleepSegment
import com.pradotec.wearsync.protocol.SleepSession
import com.pradotec.wearsync.protocol.SleepStage
import com.pradotec.wearsync.protocol.Workout
import com.pradotec.wearsync.protocol.WorkoutActivity
import java.time.Duration
import java.time.Instant
import kotlin.reflect.KClass

/**
 * Imports what other apps on the watch wrote to the watch's own Health Connect: sleep stages, workouts and
 * the values Health Services does not have. Whether any app writes there depends on the manufacturer.
 */
internal class HealthConnectImporter(private val context: Context, private val queue: HealthQueue) {
    val available: Boolean get() = HealthConnectClient.getSdkStatus(context) == HealthConnectClient.SDK_AVAILABLE

    suspend fun permitted(): Set<HealthKind> {
        if (!available) return emptySet()
        val granted = client().permissionController.getGrantedPermissions()
        return TYPES.filterValues { HealthPermission.getReadPermission(it) in granted }.keys
    }

    suspend fun import(kinds: Set<HealthKind>) {
        for (kind in kinds) when (kind) {
            HealthKind.SLEEP -> {
                val records = new(SleepSessionRecord::class)
                store(records, SLEEP_BATCH) { chunk -> HealthBatch.Sleep(chunk.mapNotNull(::sleep)) }
                if (records.isNotEmpty()) queue.setState(HealthSync.SESSIONS_FOUND, 1)
            }
            HealthKind.WORKOUT -> store(new(ExerciseSessionRecord::class)) { records -> HealthBatch.Workouts(records.map(::workout)) }
            HealthKind.RESTING_HEART_RATE -> store(new(RestingHeartRateRecord::class)) { records ->
                quantities(kind, records) { at(it.time, it.beatsPerMinute.toDouble()) }
            }
            HealthKind.OXYGEN_SATURATION -> store(new(OxygenSaturationRecord::class)) { records ->
                quantities(kind, records) { at(it.time, it.percentage.value / 100) }
            }
            HealthKind.VO2_MAX -> store(new(Vo2MaxRecord::class)) { records ->
                quantities(kind, records) { at(it.time, it.vo2MillilitersPerMinuteKilogram) }
            }
            HealthKind.RESPIRATORY_RATE -> store(new(RespiratoryRateRecord::class)) { records ->
                quantities(kind, records) { at(it.time, it.rate) }
            }
            HealthKind.ACTIVE_ENERGY -> store(new(ActiveCaloriesBurnedRecord::class)) { records ->
                quantities(kind, records) { Quantity(it.startTime.toEpochMilli(), it.endTime.toEpochMilli(), it.energy.inKilocalories) }
            }
            else -> Unit // measured by Health Services
        }
    }

    private suspend fun <T : Record> new(type: KClass<T>): List<T> {
        val range = TimeRangeFilter.after(Instant.now().minus(WINDOW))
        val found = mutableListOf<T>()
        var page: String? = null
        do {
            val response = client().readRecords(ReadRecordsRequest(type, range, pageToken = page))
            found += response.records.filter { !queue.isImported(it.metadata.id, it.version) }
            page = response.pageToken
        } while (page != null)
        return found
    }

    private fun <T : Record> store(records: List<T>, size: Int = BATCH, convert: (List<T>) -> HealthBatch) =
        records.chunked(size).forEach { chunk -> queue.add(convert(chunk), chunk.associate { it.metadata.id to it.version }) }

    private fun client() = HealthConnectClient.getOrCreate(context)

    companion object {
        private val WINDOW = Duration.ofDays(14)
        private const val BATCH = 50
        /** A night may have a stage every thirty seconds, and a batch must fit in one packet. */
        private const val SLEEP_BATCH = 2

        val TYPES = mapOf(
            HealthKind.SLEEP to SleepSessionRecord::class,
            HealthKind.WORKOUT to ExerciseSessionRecord::class,
            HealthKind.RESTING_HEART_RATE to RestingHeartRateRecord::class,
            HealthKind.OXYGEN_SATURATION to OxygenSaturationRecord::class,
            HealthKind.ACTIVE_ENERGY to ActiveCaloriesBurnedRecord::class,
            HealthKind.VO2_MAX to Vo2MaxRecord::class,
            HealthKind.RESPIRATORY_RATE to RespiratoryRateRecord::class,
        )

        private val Record.version get() = metadata.lastModifiedTime.toEpochMilli()

        private fun at(time: Instant, value: Double) = Quantity(time.toEpochMilli(), time.toEpochMilli(), value)

        private fun <T> quantities(kind: HealthKind, records: List<T>, convert: (T) -> Quantity) =
            HealthBatch.Quantities(kind, records.map(convert).filter { it.value > 0 })

        /** Null when nothing in the session says that the user slept. */
        internal fun sleep(record: SleepSessionRecord): SleepSession? {
            val segments = if (record.stages.isEmpty()) {
                listOf(SleepSegment(SleepStage.ASLEEP, record.startTime.toEpochMilli(), record.endTime.toEpochMilli()))
            } else {
                record.stages.mapNotNull { stage ->
                    stage(stage.stage)?.let { SleepSegment(it, stage.startTime.toEpochMilli(), stage.endTime.toEpochMilli()) }
                }
            }
            if (segments.none { it.stage != SleepStage.AWAKE }) return null
            return SleepSession(record.metadata.id, record.version, detailed = true, segments)
        }

        private fun stage(code: Int) = when (code) {
            SleepSessionRecord.STAGE_TYPE_AWAKE, SleepSessionRecord.STAGE_TYPE_AWAKE_IN_BED, SleepSessionRecord.STAGE_TYPE_OUT_OF_BED -> SleepStage.AWAKE
            SleepSessionRecord.STAGE_TYPE_SLEEPING -> SleepStage.ASLEEP
            SleepSessionRecord.STAGE_TYPE_LIGHT -> SleepStage.LIGHT
            SleepSessionRecord.STAGE_TYPE_DEEP -> SleepStage.DEEP
            SleepSessionRecord.STAGE_TYPE_REM -> SleepStage.REM
            else -> null
        }

        private fun workout(record: ExerciseSessionRecord) = Workout(
            record.metadata.id, record.version, activity(record.exerciseType), record.startTime.toEpochMilli(), record.endTime.toEpochMilli(),
        )

        private fun activity(type: Int) = when (type) {
            ExerciseSessionRecord.EXERCISE_TYPE_WALKING -> WorkoutActivity.WALKING
            ExerciseSessionRecord.EXERCISE_TYPE_RUNNING, ExerciseSessionRecord.EXERCISE_TYPE_RUNNING_TREADMILL -> WorkoutActivity.RUNNING
            ExerciseSessionRecord.EXERCISE_TYPE_BIKING, ExerciseSessionRecord.EXERCISE_TYPE_BIKING_STATIONARY -> WorkoutActivity.CYCLING
            ExerciseSessionRecord.EXERCISE_TYPE_SWIMMING_POOL, ExerciseSessionRecord.EXERCISE_TYPE_SWIMMING_OPEN_WATER -> WorkoutActivity.SWIMMING
            ExerciseSessionRecord.EXERCISE_TYPE_STRENGTH_TRAINING, ExerciseSessionRecord.EXERCISE_TYPE_WEIGHTLIFTING -> WorkoutActivity.STRENGTH
            ExerciseSessionRecord.EXERCISE_TYPE_YOGA -> WorkoutActivity.YOGA
            ExerciseSessionRecord.EXERCISE_TYPE_HIKING -> WorkoutActivity.HIKING
            ExerciseSessionRecord.EXERCISE_TYPE_ELLIPTICAL -> WorkoutActivity.ELLIPTICAL
            ExerciseSessionRecord.EXERCISE_TYPE_ROWING, ExerciseSessionRecord.EXERCISE_TYPE_ROWING_MACHINE -> WorkoutActivity.ROWING
            ExerciseSessionRecord.EXERCISE_TYPE_HIGH_INTENSITY_INTERVAL_TRAINING -> WorkoutActivity.HIIT
            ExerciseSessionRecord.EXERCISE_TYPE_STAIR_CLIMBING, ExerciseSessionRecord.EXERCISE_TYPE_STAIR_CLIMBING_MACHINE -> WorkoutActivity.STAIRS
            ExerciseSessionRecord.EXERCISE_TYPE_DANCING -> WorkoutActivity.DANCING
            ExerciseSessionRecord.EXERCISE_TYPE_PILATES -> WorkoutActivity.PILATES
            ExerciseSessionRecord.EXERCISE_TYPE_TENNIS -> WorkoutActivity.TENNIS
            ExerciseSessionRecord.EXERCISE_TYPE_SOCCER -> WorkoutActivity.FOOTBALL
            ExerciseSessionRecord.EXERCISE_TYPE_BASKETBALL -> WorkoutActivity.BASKETBALL
            else -> WorkoutActivity.OTHER
        }
    }
}
