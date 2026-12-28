package com.pradotec.wearsync

import android.Manifest
import android.annotation.SuppressLint
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.text.format.DateUtils
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.wear.ongoing.OngoingActivity
import androidx.wear.ongoing.Status
import com.pradotec.wearsync.bluetooth.LinkLog
import com.pradotec.wearsync.health.Split
import com.pradotec.wearsync.health.WorkoutState
import com.pradotec.wearsync.protocol.Guidance
import com.pradotec.wearsync.protocol.WorkoutActivity
import com.pradotec.wearsync.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Runs for as long as a workout: Android gives the heart rate and the GPS to visible work only. */
class WorkoutService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val coach by lazy { Coach(this) }
    private val wakeLock by lazy { getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "wearsync:rest") }
    private var restEnd: Job? = null
    private var intervals: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        try {
            startForeground(Notifier.WORKOUT_ID, notification(), types(this))
        } catch (e: RuntimeException) { // a permission was taken back, or a restart in the background was refused
            LinkLog.add("workout service refused: ${e.javaClass.simpleName}")
            return stopSelf()
        }
        core.health.workouts.recover()
        scope.launch {
            var wasRunning = false
            var splits = 0
            var resting: Long? = null
            var stage: Guidance.Stage? = null
            var active: Boolean? = null
            core.health.workouts.state.collect {
                if (it?.running == true) wasRunning = true
                val reached = it?.splits.orEmpty()
                if (reached.size > splits) announce(reached.last())
                if (it?.restUntilMs != resting) {
                    resting = it?.restUntilMs
                    rest(resting)
                }
                splits = reached.size
                if (it?.activity != WorkoutActivity.STRENGTH && (it?.phase == WorkoutState.Phase.ACTIVE) != active) {
                    active = it?.phase == WorkoutState.Phase.ACTIVE
                    followIntervals(active == true)
                }
                it?.guidance?.let { guidance ->
                    if (guidance.stage != stage) guide(guidance, stage)
                    stage = guidance.stage
                }
                // It may have failed, or been recovered and saved, before anything was seen here.
                if (it?.running != true && (wasRunning || it != null)) {
                    if (wasRunning) core.followRoute(null) // it was for this workout
                    stopSelf()
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Restarted by Android although the workout is over.
        if (intent == null && core.health.workouts.state.value == null && !core.health.workouts.hasUnfinished) stopSelf()
        return START_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        coach.stop()
        if (wakeLock.isHeld) wakeLock.release()
        super.onDestroy()
    }

    /** Tells when the rest is over, even with the screen off. */
    private fun rest(untilMs: Long?) {
        restEnd?.cancel()
        if (wakeLock.isHeld) wakeLock.release()
        val left = (untilMs ?: return) - SystemClock.elapsedRealtime()
        if (left <= 0) return
        wakeLock.acquire(left + 5_000)
        restEnd = scope.launch {
            delay(left)
            show(getString(R.string.rest_over))
            if (core.state.value.goals.spoken) coach.say(getString(R.string.rest_over))
        }
    }

    /** Tells when each effort and each recovery begins. The time of the workout decides, so a pause holds them too. */
    private fun followIntervals(active: Boolean) {
        intervals?.cancel()
        val plan = core.state.value.goals.intervals
        if (!active || plan.rounds == 0) return
        intervals = scope.launch {
            val lock = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "wearsync:intervals").apply { setReferenceCounted(false) }
            try {
                var last: Pair<Int, Boolean>? = null
                while (true) {
                    val workout = core.health.workouts.state.value ?: return@launch
                    val part = plan.at(workout.activeMsAt(SystemClock.elapsedRealtime()))
                    val now = part?.let { it.round to it.effort }
                    if (now != last) {
                        val text = when {
                            part == null -> getString(R.string.intervals_done)
                            part.effort -> getString(R.string.effort, part.round, plan.rounds)
                            else -> getString(R.string.recovery)
                        }
                        LinkLog.add("workout: interval ${part?.round ?: "done"} ${part?.effort ?: ""}")
                        show(text)
                        if (core.state.value.goals.spoken) coach.say(text)
                    }
                    last = now
                    if (part == null) return@launch
                    lock.acquire(part.leftMs + 5_000)
                    delay(part.leftMs + 20)
                }
            } finally {
                if (lock.isHeld) lock.release()
            }
        }
    }

    private fun guide(guidance: Guidance, before: Guidance.Stage?) {
        val text = when (guidance.stage) {
            Guidance.Stage.OFF -> getString(R.string.route_off, guidance.away.toInt())
            Guidance.Stage.ARRIVED -> getString(R.string.route_arrived)
            Guidance.Stage.ON -> if (before == null) return else getString(R.string.route_on)
            Guidance.Stage.JOINING -> return
        }
        LinkLog.add("workout: route ${guidance.stage}")
        show(text)
        if (core.state.value.goals.spoken) coach.say(text)
    }

    private fun announce(split: Split) {
        show(getString(R.string.split, split.number * split.metres / 1_000, DateUtils.formatElapsedTime(split.activeMs / 1_000)))
        if (core.state.value.goals.spoken) coach.say(split)
    }

    /** As a notification, because Wear OS mutes such vibrations when apps make them directly. */
    @SuppressLint("MissingPermission") // Without the permission, Android drops it.
    private fun show(title: String) = NotificationManagerCompat.from(this).notify(
        Notifier.SPLIT_ID,
        NotificationCompat.Builder(this, Notifier.HEALTH)
            .setSmallIcon(R.drawable.ic_workout)
            .setContentTitle(title)
            .setCategory(NotificationCompat.CATEGORY_WORKOUT)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setGroup("split")
            .setTimeoutAfter(SPLIT_SHOWN_MS)
            .setAutoCancel(true)
            .setLocalOnly(true)
            .setContentIntent(open())
            .build(),
    )

    private fun notification() = NotificationCompat.Builder(this, Notifier.LINK)
        .setSmallIcon(R.drawable.ic_workout)
        .setContentTitle(getString(R.string.workout_running))
        .setCategory(NotificationCompat.CATEGORY_WORKOUT)
        .setOngoing(true)
        .setContentIntent(open())
        .also {
            // Keeps a way back to the workout on the watch face.
            OngoingActivity.Builder(this, Notifier.WORKOUT_ID, it)
                .setStaticIcon(R.drawable.ic_workout)
                .setTouchIntent(open())
                .setStatus(Status.forPart(Status.TextPart(getString(R.string.workout_running))))
                .build().apply(this)
        }
        .build()

    private fun open(): PendingIntent = PendingIntent.getActivity(
        this, 0, Intent(this, MainActivity::class.java).setAction(MainActivity.ACTION_WORKOUT),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    companion object {
        private const val SPLIT_SHOWN_MS = 15_000L

        fun start(context: Context) {
            // Without it, Android would stop the app for starting such a service.
            if (context.checkSelfPermission(Manifest.permission.ACTIVITY_RECOGNITION) != PackageManager.PERMISSION_GRANTED) return
            context.startForegroundService(Intent(context, WorkoutService::class.java))
        }

        private fun types(context: Context): Int {
            val gps = context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
            val health = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_HEALTH else 0 // did not exist
            return health or if (gps) ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION else 0
        }
    }
}
