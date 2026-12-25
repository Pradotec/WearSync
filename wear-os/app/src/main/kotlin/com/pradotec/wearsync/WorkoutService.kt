package com.pradotec.wearsync

import android.Manifest
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.VibratorManager
import androidx.core.app.NotificationCompat
import androidx.wear.ongoing.OngoingActivity
import androidx.wear.ongoing.Status
import com.pradotec.wearsync.bluetooth.LinkLog
import com.pradotec.wearsync.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** Runs for as long as a workout: Android gives the heart rate and the GPS to visible work only. */
class WorkoutService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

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
            core.health.workouts.state.collect {
                if (it?.running == true) wasRunning = true
                val reached = it?.splits.orEmpty().size
                if (reached > splits) vibrate()
                splits = reached
                if (wasRunning && it?.running != true) stopSelf()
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
        super.onDestroy()
    }

    private fun vibrate() = getSystemService(VibratorManager::class.java).defaultVibrator.vibrate(
        VibrationEffect.createWaveform(longArrayOf(0, 250, 150, 250), -1),
        VibrationAttributes.createForUsage(VibrationAttributes.USAGE_NOTIFICATION),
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
