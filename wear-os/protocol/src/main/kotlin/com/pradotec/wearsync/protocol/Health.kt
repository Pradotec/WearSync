package com.pradotec.wearsync.protocol

/** Kinds of health data. The unit is part of the definition; see protocol/specification.md. */
enum class HealthKind(val code: Int) {
    HEART_RATE(1), // beats per minute
    STEPS(2), // count
    DISTANCE(3), // metres
    FLOORS(4), // count
    ACTIVE_ENERGY(5), // kilocalories, without the resting part
    RESTING_HEART_RATE(6), // beats per minute
    OXYGEN_SATURATION(7), // 0 to 1
    SLEEP(8),
    WORKOUT(9),
    RECORDED_WORKOUT(10), // by WearSync itself, with its details
    VO2_MAX(11), // millilitres per kilogram and minute
    RESPIRATORY_RATE(12), // breaths per minute
    MINDFULNESS(13), // minutes
    WATER(14), // millilitres
    ;

    val bit: Long get() = 1L shl (code - 1)

    companion object {
        fun of(code: Int) = entries.firstOrNull { it.code == code }
        fun mask(kinds: Iterable<HealthKind>): Long = kinds.fold(0L) { mask, kind -> mask or kind.bit }
        fun fromMask(mask: Long): Set<HealthKind> = entries.filterTo(mutableSetOf()) { mask and it.bit != 0L }
    }
}

/** A measurement, instantaneous when both times are equal. */
data class Quantity(val startMs: Long, val endMs: Long, val value: Double)

enum class SleepStage { ASLEEP, AWAKE, LIGHT, DEEP, REM }

data class SleepSegment(val stage: SleepStage, val startMs: Long, val endMs: Long)

/**
 * One period of sleep. [detailed] is true for a session recorded by a sleep tracker and false when only
 * the system's asleep/awake state is known: the first replaces the second on the iPhone.
 */
data class SleepSession(val id: String, val version: Long, val detailed: Boolean, val segments: List<SleepSegment>)

enum class WorkoutActivity { OTHER, WALKING, RUNNING, CYCLING, SWIMMING, STRENGTH, YOGA, HIKING, ELLIPTICAL, ROWING, HIIT, STAIRS, DANCING, PILATES, TENNIS, FOOTBALL, BASKETBALL }

data class Workout(val id: String, val version: Long, val activity: WorkoutActivity, val startMs: Long, val endMs: Long)

/** Records of one kind, stored and acknowledged together. */
sealed interface HealthBatch {
    val kind: HealthKind

    data class Quantities(override val kind: HealthKind, val items: List<Quantity>) : HealthBatch
    data class Sleep(val sessions: List<SleepSession>) : HealthBatch { override val kind get() = HealthKind.SLEEP }
    data class Recorded(val workout: RecordedWorkout) : HealthBatch { override val kind get() = HealthKind.RECORDED_WORKOUT }
    data class Workouts(val items: List<Workout>) : HealthBatch { override val kind get() = HealthKind.WORKOUT }

    /** `kind u8 | count u16 | records`. */
    fun encode(): ByteArray = ByteWriter().u8(kind.code).apply {
        when (this@HealthBatch) {
            is Quantities -> {
                u16(items.size)
                items.forEach { u64(it.startMs).u64(it.endMs).f64(it.value) }
            }
            is Sleep -> {
                u16(sessions.size)
                sessions.forEach { session ->
                    string(session.id).u64(session.version).u8(if (session.detailed) 1 else 0).u16(session.segments.size)
                    session.segments.forEach { u8(it.stage.ordinal).u64(it.startMs).u64(it.endMs) }
                }
            }
            is Recorded -> {
                u16(1)
                raw(workout.encode())
            }
            is Workouts -> {
                u16(items.size)
                items.forEach { string(it.id).u64(it.version).u8(it.activity.ordinal).u64(it.startMs).u64(it.endMs) }
            }
        }
    }.toByteArray()

    companion object {
        fun decode(bytes: ByteArray): HealthBatch = ByteReader(bytes).run {
            val kind = HealthKind.of(u8()) ?: throw WireException("unknown health kind")
            val records = 0 until u16()
            when (kind) {
                HealthKind.SLEEP -> Sleep(
                    records.map {
                        SleepSession(string(), u64(), u8() == 1, (0 until u16()).map {
                            SleepSegment(SleepStage.entries.getOrElse(u8()) { SleepStage.ASLEEP }, u64(), u64())
                        })
                    },
                )
                HealthKind.WORKOUT -> Workouts(
                    records.map { Workout(string(), u64(), WorkoutActivity.entries.getOrElse(u8()) { WorkoutActivity.OTHER }, u64(), u64()) },
                )
                HealthKind.RECORDED_WORKOUT -> {
                    if (records.count() != 1) throw WireException("one workout per batch")
                    Recorded(RecordedWorkout.read(this))
                }
                else -> Quantities(kind, records.map { Quantity(u64(), u64(), f64()) })
            }
        }
    }
}

/** Where sleep comes from on this watch, so that the iPhone never promises what cannot arrive. */
enum class SleepSource { NONE, SYSTEM_STATE, SESSIONS }

/** What the watch can and may measure, and how many batches wait for the iPhone. */
data class HealthStatus(val available: Set<HealthKind>, val permitted: Set<HealthKind>, val sleep: SleepSource, val pending: Int) {
    fun encode() = ByteWriter().u32(HealthKind.mask(available)).u32(HealthKind.mask(permitted)).u8(sleep.ordinal).u32(pending.toLong()).toByteArray()

    companion object {
        fun decode(bytes: ByteArray) = ByteReader(bytes).run {
            HealthStatus(HealthKind.fromMask(u32()), HealthKind.fromMask(u32()), SleepSource.entries.getOrElse(u8()) { SleepSource.NONE }, u32().toInt())
        }
    }
}
