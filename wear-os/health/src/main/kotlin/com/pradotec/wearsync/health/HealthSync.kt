package com.pradotec.wearsync.health

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import androidx.concurrent.futures.await
import androidx.health.services.client.HealthServices
import androidx.health.services.client.PassiveListenerService
import androidx.health.services.client.data.DataPointContainer
import androidx.health.services.client.data.DataType
import androidx.health.services.client.data.DeltaDataType
import androidx.health.services.client.data.IntervalDataPoint
import androidx.health.services.client.data.PassiveListenerConfig
import androidx.health.services.client.data.UserActivityInfo
import androidx.health.services.client.data.UserActivityState
import com.pradotec.wearsync.protocol.ByteWriter
import com.pradotec.wearsync.protocol.HealthBatch
import com.pradotec.wearsync.protocol.HealthKind
import com.pradotec.wearsync.protocol.HealthStatus
import com.pradotec.wearsync.protocol.Quantity
import com.pradotec.wearsync.protocol.SleepSession
import com.pradotec.wearsync.protocol.SleepSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant

/**
 * Collects health data on the watch and hands it to the iPhone, one acknowledged batch at a time.
 *
 * Sources, both public: Health Services measures heart rate, steps, distance and floors and knows whether
 * the wearer sleeps; Health Connect may hold sleep stages, workouts and more, written by other apps.
 */
class HealthSync(
    private val context: Context,
    vault: Vault,
    private val listener: PassiveListenerServiceClass,
    private val onStatus: (HealthStatus) -> Unit,
    private val send: (ByteArray) -> Unit,
    private val log: (String) -> Unit,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()
    private val queue = HealthQueue(context, vault)
    private val importer = HealthConnectImporter(context, queue)
    private val passive by lazy { HealthServices.getClient(context).passiveMonitoringClient }

    private val heartRate = SampleThinner()
    private val sums = SUMMED.keys.associateWith { IncrementSummer() }
    private val sleep = SleepTracker(
        load = { SleepTracker.State(queue.state(ASLEEP_SINCE), queue.state(LAST_SEEN) ?: 0) },
        save = {
            queue.setState(ASLEEP_SINCE, it.asleepSinceMs)
            queue.setState(LAST_SEEN, it.lastSeenMs)
        },
    )

    private var status = HealthStatus(emptySet(), emptySet(), SleepSource.NONE, 0)
    private var wanted: Set<HealthKind>? = null
    private var outstanding: Long? = null
    private var job: Job? = null

    /** Registers for measurements, then imports from Health Connect every half hour. */
    fun start() {
        if (job != null) return
        job = scope.launch {
            guarded("sleep recovery") { if (rebooted()) sleep.onInterrupted()?.let(::storeSleep) }
            guarded("registration") { register() }
            while (isActive) {
                guarded("import") { import() }
                delay(IMPORT_INTERVAL_MS)
            }
        }
    }

    fun stop() {
        job?.cancel()
        job = null
    }

    fun permissionsChanged() = run("registration") {
        if (job == null) return@run
        register()
        import()
    }

    /** The iPhone is ready for [kinds]: those its user allowed WearSync to write to Apple Health. */
    fun onRequest(kinds: Set<HealthKind>) = run("request") {
        wanted = kinds
        outstanding = null
        closeSums(force = false)
        importer.import(importer.permitted())
        report()
        sendNext()
    }

    /** Apple Health has saved the batch. */
    fun onAcknowledged(id: Long) = run("acknowledgement") {
        if (id != outstanding) return@run
        queue.remove(id)
        outstanding = null
        sendNext()
        if (outstanding == null) report()
    }

    fun onDisconnected() = run("disconnection") {
        wanted = null
        outstanding = null
    }

    fun clear() = run("erasure") {
        queue.clear()
        report()
    }

    fun onData(data: DataPointContainer) = run("measurements") {
        val boot = Instant.ofEpochMilli(System.currentTimeMillis() - SystemClock.elapsedRealtime())
        val beats = data.getData(DataType.HEART_RATE_BPM).filter { it.value > 0 }.map {
            val at = it.getTimeInstant(boot).toEpochMilli()
            Quantity(at, at, it.value)
        }
        store(HealthKind.HEART_RATE, heartRate.reduce(beats))
        SUMMED.forEach { (kind, type) ->
            val points = data.getData(type).map {
                Quantity(it.getStartInstant(boot).toEpochMilli(), it.getEndInstant(boot).toEpochMilli(), it.value.toDouble())
            }
            store(kind, sums.getValue(kind).add(points))
        }
        closeSums(force = false)
        sleep.onSignOfLife(System.currentTimeMillis())
        sendNext()
    }

    fun onActivity(info: UserActivityInfo) = run("activity") {
        if (info.userActivityState == UserActivityState.USER_ACTIVITY_UNKNOWN) return@run
        val asleep = info.userActivityState == UserActivityState.USER_ACTIVITY_ASLEEP
        sleep.onState(asleep, info.stateChangeTime.toEpochMilli())?.let(::storeSleep)
        sendNext()
    }

    fun onPermissionLost() = run("permission loss") {
        sleep.onInterrupted()?.let(::storeSleep)
        closeSums(force = true)
        report()
    }

    private suspend fun register() {
        val capabilities = passive.getCapabilitiesAsync().await()
        val supported = MEASURED.filterValues { it in capabilities.supportedDataTypesPassiveMonitoring }
        val allowed = supported.filterKeys { isGranted(if (it == HealthKind.HEART_RATE) HEART_RATE_PERMISSION else Manifest.permission.ACTIVITY_RECOGNITION) }
        val knowsSleep = UserActivityState.USER_ACTIVITY_ASLEEP in capabilities.supportedUserActivityStates
        val maySleep = knowsSleep && isGranted(Manifest.permission.ACTIVITY_RECOGNITION)

        if (allowed.isEmpty() && !maySleep) {
            passive.clearPassiveListenerServiceAsync().await()
        } else {
            val config = PassiveListenerConfig.builder()
                .setDataTypes(allowed.values.toSet())
                .setShouldUserActivityInfoBeRequested(maySleep)
                .build()
            passive.setPassiveListenerServiceAsync(listener.value, config).await()
        }

        val connect = if (importer.available) HealthConnectImporter.TYPES.keys else emptySet()
        val permitted = importer.permitted()
        status = HealthStatus(
            available = supported.keys + connect + listOfNotNull(HealthKind.SLEEP.takeIf { knowsSleep }),
            permitted = allowed.keys + permitted + listOfNotNull(HealthKind.SLEEP.takeIf { maySleep }),
            sleep = if (maySleep) SleepSource.SYSTEM_STATE else SleepSource.NONE,
            pending = 0,
        )
        log("health: measures ${supported.keys.joinToString()}; sleep state $knowsSleep; Health Connect ${importer.available}")
        report()
    }

    private suspend fun import() {
        queue.prune(System.currentTimeMillis() - RETENTION_MS).let { if (it > 0) log("health: $it old batches dropped") }
        closeSums(force = false)
        importer.import(importer.permitted())
        sendNext()
    }

    private fun sendNext() {
        val kinds = wanted ?: return
        if (outstanding != null || kinds.isEmpty()) return
        val entry = queue.next(kinds) ?: return
        outstanding = entry.id
        send(ByteWriter().u64(entry.id).raw(entry.data).toByteArray())
    }

    private fun report() {
        // "Sessions" is only claimed after one was really found: Health Connect alone proves nothing.
        val source = if (queue.state(SESSIONS_FOUND) != null) SleepSource.SESSIONS else status.sleep
        onStatus(status.copy(sleep = source, pending = queue.count()))
    }

    private fun store(kind: HealthKind, items: List<Quantity>) =
        items.chunked(MAX_BATCH).forEach { queue.add(HealthBatch.Quantities(kind, it)) }

    private fun storeSleep(session: SleepSession) = queue.add(HealthBatch.Sleep(listOf(session)))

    private fun closeSums(force: Boolean) = sums.forEach { (kind, sum) ->
        sum.flush(System.currentTimeMillis(), force)?.let { store(kind, listOf(it)) }
    }

    private fun rebooted(): Boolean {
        val boot = System.currentTimeMillis() - SystemClock.elapsedRealtime()
        val lastSeen = queue.state(LAST_SEEN) ?: return false
        return lastSeen < boot
    }

    private fun isGranted(permission: String) = context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    private fun run(what: String, block: suspend () -> Unit) {
        scope.launch { guarded(what, block) }
    }

    /** Health must never take the notification link down with it. */
    private suspend fun guarded(what: String, block: suspend () -> Unit) = mutex.withLock {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log("health: $what failed: ${e.javaClass.simpleName}")
        }
    }

    /** The app's service class, declared in its manifest, that Health Services wakes up. */
    class PassiveListenerServiceClass(val value: Class<out PassiveListenerService>)

    companion object {
        private const val IMPORT_INTERVAL_MS = 30 * 60_000L
        private const val RETENTION_MS = 30L * 24 * 3_600_000
        private const val MAX_BATCH = 300
        private const val ASLEEP_SINCE = "asleepSince"
        private const val LAST_SEEN = "lastSeen"
        internal const val SESSIONS_FOUND = "sessionsFound"

        private val SUMMED: Map<HealthKind, DeltaDataType<out Number, out IntervalDataPoint<out Number>>> = mapOf(
            HealthKind.STEPS to DataType.STEPS,
            HealthKind.DISTANCE to DataType.DISTANCE,
            HealthKind.FLOORS to DataType.FLOORS,
        )
        private val MEASURED: Map<HealthKind, DataType<*, *>> = SUMMED + (HealthKind.HEART_RATE to DataType.HEART_RATE_BPM)

        private val HEART_RATE_PERMISSION =
            if (Build.VERSION.SDK_INT >= 36) "android.permission.health.READ_HEART_RATE" else Manifest.permission.BODY_SENSORS

        /** Asked first. */
        val PERMISSIONS: List<String> = buildList {
            add(Manifest.permission.ACTIVITY_RECOGNITION)
            add(HEART_RATE_PERMISSION)
            if (Build.VERSION.SDK_INT >= 34) {
                listOf("SLEEP", "EXERCISE", "RESTING_HEART_RATE", "OXYGEN_SATURATION", "ACTIVE_CALORIES_BURNED")
                    .forEach { add("android.permission.health.READ_$it") }
            }
        }

        /** Android only grants background access after, and separately from, the others. */
        val BACKGROUND_PERMISSION: String = if (Build.VERSION.SDK_INT >= 36) {
            "android.permission.health.READ_HEALTH_DATA_IN_BACKGROUND"
        } else {
            Manifest.permission.BODY_SENSORS_BACKGROUND
        }
    }
}
