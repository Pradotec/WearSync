package com.pradotec.wearsync.health

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.SystemClock
import androidx.concurrent.futures.await
import androidx.health.services.client.ExerciseUpdateCallback
import androidx.health.services.client.HealthServices
import androidx.health.services.client.data.Availability
import androidx.health.services.client.data.ComparisonType
import androidx.health.services.client.data.DataType
import androidx.health.services.client.data.DataTypeCondition
import androidx.health.services.client.data.DeltaDataType
import androidx.health.services.client.data.ExerciseConfig
import androidx.health.services.client.data.ExerciseEndReason
import androidx.health.services.client.data.ExerciseGoal
import androidx.health.services.client.data.ExerciseLapSummary
import androidx.health.services.client.data.ExerciseState
import androidx.health.services.client.data.ExerciseTrackedStatus
import androidx.health.services.client.data.ExerciseType
import androidx.health.services.client.data.ExerciseUpdate
import androidx.health.services.client.data.IntervalDataPoint
import androidx.health.services.client.data.LocationAccuracy
import androidx.health.services.client.data.LocationAvailability
import com.pradotec.wearsync.protocol.Guidance
import com.pradotec.wearsync.protocol.Quantity
import com.pradotec.wearsync.protocol.RecordedWorkout
import com.pradotec.wearsync.protocol.Route
import com.pradotec.wearsync.protocol.RouteGuide
import com.pradotec.wearsync.protocol.TrackPoint
import com.pradotec.wearsync.protocol.WireException
import com.pradotec.wearsync.protocol.WorkoutActivity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.time.Instant

/** The workouts on offer. No swimming: the watch would need its water mode, which has no public API. */
enum class WorkoutChoice(val activity: WorkoutActivity, internal val type: ExerciseType, val indoor: Boolean) {
    RUN(WorkoutActivity.RUNNING, ExerciseType.RUNNING, false),
    WALK(WorkoutActivity.WALKING, ExerciseType.WALKING, false),
    HIKE(WorkoutActivity.HIKING, ExerciseType.HIKING, false),
    BIKE(WorkoutActivity.CYCLING, ExerciseType.BIKING, false),
    TREADMILL(WorkoutActivity.RUNNING, ExerciseType.RUNNING_TREADMILL, true),
    INDOOR_BIKE(WorkoutActivity.CYCLING, ExerciseType.BIKING_STATIONARY, true),
    STRENGTH(WorkoutActivity.STRENGTH, ExerciseType.STRENGTH_TRAINING, true),
    HIIT(WorkoutActivity.HIIT, ExerciseType.HIGH_INTENSITY_INTERVAL_TRAINING, true),
    ELLIPTICAL(WorkoutActivity.ELLIPTICAL, ExerciseType.ELLIPTICAL, true),
    ROWING(WorkoutActivity.ROWING, ExerciseType.ROWING_MACHINE, true),
    YOGA(WorkoutActivity.YOGA, ExerciseType.YOGA, true),
    OTHER(WorkoutActivity.OTHER, ExerciseType.WORKOUT, true),
}

/** The workout under way, or the one that just ended, for the screen. */
data class WorkoutState(
    val activity: WorkoutActivity,
    val indoor: Boolean,
    val phase: Phase,
    /** Active time at [asOfMs], on the clock of [SystemClock.elapsedRealtime]. It runs on while [Phase.ACTIVE]. */
    val activeMs: Long = 0,
    val asOfMs: Long = 0,
    val heartRate: Int? = null,
    val distanceMetres: Double = 0.0,
    val kilocalories: Double = 0.0,
    val gps: Gps = Gps.OFF,
    val problem: Problem? = null,
    /** Every kilometre, or every five by bike. */
    val splits: List<Split> = emptyList(),
    /** Once it ended: the time in each of the [HeartZones], or nothing when the wearer set no maximum. */
    val zoneMs: List<Long> = emptyList(),
    /** Metres per second right now, null when the watch does not tell. */
    val speed: Double? = null,
    val ascentMetres: Double = 0.0,
    /** Repetitions the watch counted, for strength training. */
    val repetitions: Long = 0,
    /** Sets the wearer marked as done, and when the rest under way ends, on the clock of [asOfMs]. */
    val sets: Int = 0,
    val restUntilMs: Long? = null,
    val guidance: Guidance? = null,
    /** Millilitres per kilogram and minute, when the watch works it out. */
    val vo2Max: Double? = null,
) {
    enum class Phase { STARTING, ACTIVE, PAUSED, SAVED, TOO_SHORT, FAILED }
    enum class Gps { OFF, SEARCHING, FOUND }
    enum class Problem { UNSUPPORTED, OTHER_APP, PERMISSION, SYSTEM }

    val running get() = phase <= Phase.PAUSED

    fun activeMsAt(elapsedRealtimeMs: Long) = activeMs + if (phase == Phase.ACTIVE) (elapsedRealtimeMs - asOfMs).coerceAtLeast(0) else 0
}

/** Records workouts with Health Services, which does the measuring, the GPS and the power saving. */
class WorkoutRecorder internal constructor(
    private val context: Context,
    private val vault: Vault,
    private val listener: Listener,
    private val log: (String) -> Unit,
) {
    internal interface Listener {
        /** From now on, passive measurements of these [kinds] would count twice. */
        fun onStarted(startMs: Long, heartRate: Boolean, distance: Boolean)
        fun onFinished(workout: RecordedWorkout, splits: List<Split>, zoneMs: List<Long>)
        fun onDiscarded(startMs: Long)
        /** No workout is under way: what an interrupted one left open would silence the passive measurements for ever. */
        fun onNothingToRecover()
        fun onVo2Max(items: List<Quantity>)
    }

    private val dispatcher = Dispatchers.Default.limitedParallelism(1)
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val mutex = Mutex()
    private val client by lazy { HealthServices.getClient(context).exerciseClient }
    private val mutable = MutableStateFlow<WorkoutState?>(null)
    val state: StateFlow<WorkoutState?> = mutable.asStateFlow()

    /** The workout under way survives the app: it is written here every minute. */
    private val checkpoint = File(context.noBackupFilesDir, "workout")
    private var workout: WorkoutLog? = null
    private var lastSaveMs = 0L
    private var registered = false
    private var splits: Splits? = null

    /** 0 when the wearer did not set it. */
    @Volatile var maxHeartRate = 0
    @Volatile var restSeconds = 90

    /** The way to follow outdoors. Changing it starts the guidance again. */
    var route: Route? = null
        set(value) {
            if (field == value) return
            field = value
            run("route") {
                guide = value?.let(::RouteGuide)
                update { it.copy(guidance = null) }
            }
        }
    private var guide: RouteGuide? = null

    /** A workout was under way when the app stopped. */
    val hasUnfinished: Boolean get() = checkpoint.exists()

    fun start(choice: WorkoutChoice) {
        if (mutable.value?.running == true) return
        show(WorkoutState(choice.activity, choice.indoor, WorkoutState.Phase.STARTING))
        run("start") { begin(choice) }
    }

    private suspend fun begin(choice: WorkoutChoice) {
        val capabilities = client.getCapabilitiesAsync().await()
        if (choice.type !in capabilities.supportedExerciseTypes) return fail(WorkoutState.Problem.UNSUPPORTED)
        // Starting would silently end the other app's workout.
        if (client.getCurrentExerciseInfoAsync().await().exerciseTrackedStatus == ExerciseTrackedStatus.OTHER_APP_IN_PROGRESS) {
            return fail(WorkoutState.Problem.OTHER_APP)
        }
        if (!granted(Manifest.permission.ACTIVITY_RECOGNITION)) return fail(WorkoutState.Problem.PERMISSION)

        val gps = !choice.indoor && granted(Manifest.permission.ACCESS_FINE_LOCATION)
        val wanted = buildSet<DataType<*, *>> {
            if (granted(HealthSync.HEART_RATE_PERMISSION)) add(DataType.HEART_RATE_BPM)
            add(DataType.CALORIES)
            if (choice.activity in WITH_DISTANCE) add(DataType.DISTANCE)
            if (gps) add(DataType.LOCATION)
            if (choice.activity in WITH_DISTANCE) add(DataType.SPEED)
            if (!choice.indoor) add(DataType.ELEVATION_GAIN)
            if (choice.activity == WorkoutActivity.STRENGTH) add(DataType.REP_COUNT)
            if (choice.activity in WITH_DISTANCE && granted(HealthSync.VO2_MAX_PERMISSION)) add(DataType.VO2_MAX)
        }
        val able = capabilities.getExerciseTypeCapabilities(choice.type)
        var types = wanted intersect able.supportedDataTypes
        // Wakes the app at each boundary: with the screen off, measurements may otherwise wait for minutes.
        val milestones = if (DataType.DISTANCE in types && able.supportedMilestones[DataType.DISTANCE_TOTAL]?.contains(ComparisonType.GREATER_THAN_OR_EQUAL) == true) {
            val metres = splitMetres(choice.activity).toDouble()
            listOf(ExerciseGoal.createMilestone(DataTypeCondition(DataType.DISTANCE_TOTAL, metres, ComparisonType.GREATER_THAN_OR_EQUAL), metres))
        } else {
            emptyList()
        }
        val now = System.currentTimeMillis()
        val log = WorkoutLog(RecordedWorkout("watch-$now", choice.activity, choice.indoor, now, now))
        workout = log
        splits = Splits(splitMetres(choice.activity), fromStart = true)
        register()
        suspend fun request() = client.startExerciseAsync(
            ExerciseConfig.builder(choice.type)
                .setDataTypes(types)
                .setIsAutoPauseAndResumeEnabled(false)
                .setIsGpsEnabled(DataType.LOCATION in types)
                .setExerciseGoals(milestones)
                .build(),
        ).await()
        try {
            try {
                request()
            } catch (e: SecurityException) {
                // The permission of each measurement depends on the version. The workout itself matters more than the extras.
                this.log("workout: refused with ${types.joinToString { it.name }}")
                types = types intersect ESSENTIAL
                request()
            }
        } catch (e: Exception) {
            workout = null
            throw e
        }
        this.log("workout: started with ${types.joinToString { it.name }}, ${milestones.size} milestones")
        listener.onStarted(now, DataType.HEART_RATE_BPM in types, DataType.DISTANCE in types && choice.activity != WorkoutActivity.CYCLING)
        update { it.copy(gps = if (DataType.LOCATION in types) WorkoutState.Gps.SEARCHING else WorkoutState.Gps.OFF) }
        save()
    }

    /** Few watches do, and only while running or walking outdoors. */
    internal suspend fun measuresVo2Max(): Boolean = try {
        val capabilities = client.getCapabilitiesAsync().await()
        capabilities.supportedExerciseTypes.any { DataType.VO2_MAX in capabilities.getExerciseTypeCapabilities(it).supportedDataTypes }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        false
    }

    fun pause() = run("pause") { client.pauseExerciseAsync().await() }
    fun resume() = run("resume") { client.resumeExerciseAsync().await() }

    fun end() = run("end") {
        try {
            client.endExerciseAsync().await() // the last measurements and the end come through the callback
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            finish(System.currentTimeMillis()) // it had ended already
        }
    }

    /** Ends a set and begins the rest, or skips the rest. */
    fun set() = run("set") {
        update {
            val now = SystemClock.elapsedRealtime()
            if (it.restUntilMs != null && it.restUntilMs > now) it.copy(restUntilMs = null) else it.copy(sets = it.sets + 1, restUntilMs = now + restSeconds * 1_000L)
        }
    }

    /** Leaves the summary, or the error. */
    fun close() = run("close") { if (mutable.value?.running != true) show(null) }

    /** After a restart of the app: goes on with its workout, or keeps what was recorded of it. */
    fun recover() = run("recovery") {
        if (workout != null) return@run
        if (!checkpoint.exists()) return@run listener.onNothingToRecover()
        val saved = try {
            vault.open(checkpoint.readBytes())?.let(RecordedWorkout::decode)
        } catch (_: WireException) {
            null
        }
        if (saved == null) {
            checkpoint.delete()
            return@run listener.onNothingToRecover()
        }
        workout = WorkoutLog(saved)
        splits = Splits(splitMetres(saved.activity), fromStart = false)
        if (client.getCurrentExerciseInfoAsync().await().exerciseTrackedStatus == ExerciseTrackedStatus.OWNED_EXERCISE_IN_PROGRESS) {
            log("workout: resumed after a restart")
            show(WorkoutState(saved.activity, saved.indoor, WorkoutState.Phase.STARTING))
            register()
        } else {
            log("workout: ended while the app was not running")
            show(WorkoutState(saved.activity, saved.indoor, WorkoutState.Phase.ACTIVE, saved.activeMs, SystemClock.elapsedRealtime()))
            finish(saved.endMs)
        }
    }

    private fun register() {
        if (registered) return
        registered = true
        client.setUpdateCallback(dispatcher.asExecutor(), callback)
    }

    private val callback = object : ExerciseUpdateCallback {
        override fun onRegistered() = Unit
        override fun onRegistrationFailed(throwable: Throwable) {
            registered = false
            log("workout: no updates: ${throwable.javaClass.simpleName}")
        }
        override fun onLapSummaryReceived(lapSummary: ExerciseLapSummary) = Unit
        override fun onExerciseUpdateReceived(update: ExerciseUpdate) = run("update") { onUpdate(update) }
        override fun onAvailabilityChanged(dataType: DataType<*, *>, availability: Availability) {
            if (availability !is LocationAvailability) return
            val found = availability == LocationAvailability.ACQUIRED_TETHERED || availability == LocationAvailability.ACQUIRED_UNTETHERED
            run("location") { update { it.copy(gps = if (found) WorkoutState.Gps.FOUND else WorkoutState.Gps.SEARCHING) } }
        }
    }

    private fun onUpdate(update: ExerciseUpdate) {
        val log = workout ?: return
        val boot = Instant.ofEpochMilli(System.currentTimeMillis() - SystemClock.elapsedRealtime())
        val metrics = update.latestMetrics
        fun quantities(type: DeltaDataType<Double, IntervalDataPoint<Double>>) = metrics.getData(type).map {
            Quantity(it.getStartInstant(boot).toEpochMilli(), it.getEndInstant(boot).toEpochMilli(), it.value)
        }
        log.onEnergy(quantities(DataType.CALORIES))
        log.onDistance(quantities(DataType.DISTANCE))
        log.onHeartRate(metrics.getData(DataType.HEART_RATE_BPM).map { point ->
            point.getTimeInstant(boot).toEpochMilli().let { Quantity(it, it, point.value) }
        })
        log.onAscent(metrics.getData(DataType.ELEVATION_GAIN).sumOf { it.value })
        val repetitions = metrics.getData(DataType.REP_COUNT).sumOf { it.value }
        val vo2Max = metrics.getData(DataType.VO2_MAX).filter { it.value > 0 }.map { point ->
            point.getTimeInstant(boot).toEpochMilli().let { Quantity(it, it, point.value) }
        }
        if (vo2Max.isNotEmpty()) listener.onVo2Max(vo2Max)
        val speed = metrics.getData(DataType.SPEED).lastOrNull()?.value
        val track = metrics.getData(DataType.LOCATION).map { point ->
            TrackPoint(
                point.getTimeInstant(boot).toEpochMilli(), point.value.latitude, point.value.longitude, point.value.altitude.toFloat(),
                (point.accuracy as? LocationAccuracy)?.horizontalPositionErrorMeters?.toFloat() ?: 0f,
            )
        }
        log.onRoute(track)
        val guidance = guide?.let { guide -> track.filter { it.accuracy <= VAGUE_METRES }.map { guide.update(Route.Point(it.latitude, it.longitude)) }.lastOrNull() }

        val info = update.exerciseStateInfo
        val at = boot.plus(update.getUpdateDurationFromBoot()).toEpochMilli()
        when {
            info.state.isEnded -> return finish(if (info.endReason == ExerciseEndReason.AUTO_END_MISSING_LISTENER) log.build(at).lastDataMs() else at)
            info.state.isPaused -> log.onPaused(at)
            info.state == ExerciseState.ACTIVE -> log.onResumed(at)
        }
        val duration = update.activeDurationCheckpoint
        update {
            it.copy(
                phase = when {
                    info.state.isPaused -> WorkoutState.Phase.PAUSED
                    info.state == ExerciseState.ACTIVE -> WorkoutState.Phase.ACTIVE
                    else -> it.phase
                },
                activeMs = duration?.activeDuration?.toMillis() ?: it.activeMs,
                asOfMs = duration?.let { point -> point.time.toEpochMilli() - boot.toEpochMilli() } ?: it.asOfMs,
                // An old value would pass for the current one.
                heartRate = log.lastHeartRate?.takeIf { beat -> at - beat.startMs < STALE_MS }?.value?.toInt(),
                distanceMetres = log.distanceMetres,
                kilocalories = log.kilocalories,
                speed = (speed ?: it.speed).takeIf { _ -> info.state == ExerciseState.ACTIVE },
                ascentMetres = log.ascentMetres,
                repetitions = it.repetitions + repetitions,
                guidance = guidance ?: it.guidance,
                vo2Max = vo2Max.lastOrNull()?.value ?: it.vo2Max,
            )
        }
        update { state ->
            val crossed = splits?.onProgress(state.activeMsAt(update.getUpdateDurationFromBoot().toMillis()), log.distanceMetres).orEmpty()
            crossed.forEach { this.log("workout: split ${it.number}") }
            if (crossed.isEmpty()) state else state.copy(splits = state.splits + crossed)
        }
        if (SystemClock.elapsedRealtime() - lastSaveMs > SAVE_MS) save()
    }

    private fun RecordedWorkout.lastDataMs() =
        listOfNotNull(startMs, energy.lastOrNull()?.endMs, distance.lastOrNull()?.endMs, heartRate.lastOrNull()?.endMs).max()

    private fun save() {
        lastSaveMs = SystemClock.elapsedRealtime()
        workout?.let { checkpoint.replaceWith(vault.seal(it.build(System.currentTimeMillis()).encode())) }
    }

    private fun finish(endMs: Long) {
        val done = workout?.build(endMs) ?: return
        workout = null
        val long = done.activeMs >= MIN_MS
        val zoneMs = HeartZones.times(done.heartRate, done.endMs, maxHeartRate)
        if (long) listener.onFinished(done, mutable.value?.splits.orEmpty(), zoneMs) else listener.onDiscarded(done.startMs)
        checkpoint.delete()
        log("workout: ended, ${if (long) "kept" else "too short"}")
        update {
            it.copy(
                phase = if (long) WorkoutState.Phase.SAVED else WorkoutState.Phase.TOO_SHORT, activeMs = done.activeMs,
                distanceMetres = done.distance.sumOf { part -> part.value }, kilocalories = done.energy.sumOf { part -> part.value },
                heartRate = done.heartRate.takeIf { beats -> beats.isNotEmpty() }?.map { beat -> beat.value }?.average()?.toInt(),
                zoneMs = zoneMs, speed = null, restUntilMs = null, guidance = null, ascentMetres = done.ascentMetres,
            )
        }
    }

    private fun fail(problem: WorkoutState.Problem) = update { it.copy(phase = WorkoutState.Phase.FAILED, problem = problem) }
    private fun show(state: WorkoutState?) { mutable.value = state }
    private fun update(change: (WorkoutState) -> WorkoutState) { mutable.value = mutable.value?.let(change) }
    private fun granted(permission: String) = context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    private fun run(what: String, block: suspend () -> Unit) {
        scope.launch {
            mutex.withLock {
                try {
                    block()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    log("workout: $what failed: ${e.javaClass.simpleName}")
                    if (workout == null) fail(WorkoutState.Problem.SYSTEM)
                }
            }
        }
    }

    companion object {
        /** Activities whose distance has a place in Apple Health. */
        private val WITH_DISTANCE = setOf(WorkoutActivity.RUNNING, WorkoutActivity.WALKING, WorkoutActivity.HIKING, WorkoutActivity.CYCLING)
        private val ESSENTIAL = setOf<DataType<*, *>>(DataType.HEART_RATE_BPM, DataType.CALORIES, DataType.DISTANCE, DataType.LOCATION)
        private fun splitMetres(activity: WorkoutActivity) = if (activity == WorkoutActivity.CYCLING) 5_000 else 1_000
        private const val SAVE_MS = 60_000L
        private const val MIN_MS = 60_000L
        private const val STALE_MS = 15_000L
        private const val VAGUE_METRES = 40f

        fun permissions(choice: WorkoutChoice) = buildList {
            add(Manifest.permission.ACTIVITY_RECOGNITION)
            add(HealthSync.HEART_RATE_PERMISSION)
            if (!choice.indoor) {
                add(Manifest.permission.ACCESS_FINE_LOCATION)
                add(Manifest.permission.ACCESS_COARSE_LOCATION)
            }
        }
    }
}
