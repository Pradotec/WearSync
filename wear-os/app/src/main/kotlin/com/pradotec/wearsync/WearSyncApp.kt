package com.pradotec.wearsync

import android.os.UserManager
import android.app.PendingIntent
import android.app.AlarmManager
import android.app.Application
import android.app.ForegroundServiceStartNotAllowedException
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.app.RemoteInput
import androidx.health.services.client.PassiveListenerService
import androidx.health.services.client.data.DataPointContainer
import androidx.health.services.client.data.UserActivityInfo
import com.pradotec.wearsync.bluetooth.LinkController
import com.pradotec.wearsync.bluetooth.LinkLog
import com.pradotec.wearsync.bluetooth.LinkStateMachine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class WearSyncApp : Application() {
    val core by lazy { WatchCore(this) }

    override fun onCreate() {
        super.onCreate()
        WatchFace.prepare(this)
    }
}

val Context.core: WatchCore get() = (applicationContext as WearSyncApp).core

/** Keeps the process, and so the Bluetooth link, alive. Android requires the ongoing notification. */
class LinkService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        if (!show(getString(R.string.starting))) return stopSelf()
        core.start()
        scope.launch {
            core.state.map { describe(it.link) }.distinctUntilChanged().collect(::show)
        }
        refreshSurfaces()
    }

    /** Android refuses once Bluetooth is no longer permitted, and some restarts in the background. */
    private fun show(text: String): Boolean = try {
        startForeground(Notifier.LINK_ID, core.linkNotification(text), ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        true
    } catch (e: RuntimeException) {
        LinkLog.add("link service refused: ${e.javaClass.simpleName}")
        false
    }

    private fun refreshSurfaces() = scope.launch {
        var before: Surfaces.Content? = null
        core.state.map(Surfaces::content).distinctUntilChanged().collect {
            Surfaces.refresh(this@LinkService, before, it)
            before = it
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int) = START_STICKY

    override fun onDestroy() {
        scope.cancel()
        core.stop()
        super.onDestroy()
    }

    private fun describe(state: LinkStateMachine.State) = when (state) {
        LinkStateMachine.State.READY -> getString(R.string.connected_iphone)
        LinkStateMachine.State.LIMITED -> getString(R.string.connected_off)
        LinkStateMachine.State.UNAVAILABLE -> getString(R.string.bluetooth_unavailable)
        else -> getString(R.string.waiting_iphone)
    }

    companion object {
        /** Does nothing until Bluetooth is permitted: Android forbids this service type before that. */
        fun start(context: Context) {
            if (LinkController.PERMISSIONS.any { context.checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }) return
            try {
                context.startForegroundService(Intent(context, LinkService::class.java))
            } catch (e: ForegroundServiceStartNotAllowedException) {
                LinkLog.add("service start refused: ${e.javaClass.simpleName}")
            }
        }
    }
}

/** Woken up by Health Services with new measurements, even when nothing else runs. */
class HealthDataService : PassiveListenerService() {
    override fun onNewDataPointsReceived(dataPoints: DataPointContainer) = core.health.onData(dataPoints)
    override fun onUserActivityInfoReceived(info: UserActivityInfo) = core.health.onActivity(info)
    override fun onPermissionLost() = core.health.onPermissionLost()
}

/** Restarts the link after a reboot or an update. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED || intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            LinkService.start(context)
        }
        if (intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) goAsync().let { pending ->
            CoroutineScope(Dispatchers.IO).launch {
                WatchFace(context.applicationContext).refresh()
                pending.finish()
            }
        }
    }
}

/** Buttons and swipes of WearSync's notifications. */
class ActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getIntExtra(EXTRA_ID, 0)
        when (intent.action) {
            POSITIVE -> context.core.act(id, positive = true)
            NEGATIVE -> context.core.act(id, positive = false)
            REPLY -> {
                val sender = intent.getStringExtra(EXTRA_SENDER) ?: return
                val text = RemoteInput.getResultsFromIntent(intent)?.getCharSequence(KEY_TEXT)?.toString()?.trim()
                if (!text.isNullOrEmpty()) context.core.reply(id, sender, text)
            }
            DISMISS -> context.core.dismiss(id)
            END_CALL -> context.core.endCall()
            STOP_RINGING -> context.core.stopRinging()
            STOP_ALARM -> context.core.clock.stopRinging()
            SNOOZE -> context.core.clock.again()
            CLOCK -> goAsync().let { pending -> context.core.clock.tick(pending::finish) }
            CHECK_REMINDERS -> goAsync().let { pending -> context.core.health.checkReminders(pending::finish) }
        }
    }

    companion object {
        const val POSITIVE = "com.pradotec.wearsync.POSITIVE"
        const val NEGATIVE = "com.pradotec.wearsync.NEGATIVE"
        const val DISMISS = "com.pradotec.wearsync.DISMISS"
        const val END_CALL = "com.pradotec.wearsync.END_CALL"
        const val STOP_RINGING = "com.pradotec.wearsync.STOP_RINGING"
        const val STOP_ALARM = "com.pradotec.wearsync.STOP_ALARM"
        const val SNOOZE = "com.pradotec.wearsync.SNOOZE"
        const val CLOCK = "com.pradotec.wearsync.CLOCK_TICK"
        const val CHECK_REMINDERS = "com.pradotec.wearsync.CHECK_REMINDERS"
        const val REPLY = "com.pradotec.wearsync.REPLY"
        const val EXTRA_ID = "id"
        const val EXTRA_SENDER = "sender"
        const val KEY_TEXT = "text"
    }
}

/** The alarms of Android are lost when the watch restarts, and depend on its clock. */
class ClockReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action !in ACTIONS) return
        goAsync().let { pending -> context.core.clock.tick(pending::finish) }
    }

    private companion object {
        val ACTIONS = setOf(Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED, Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED)
    }
}

/** Only between a restart of the watch and its first unlock. It must not touch [WatchCore], whose storage is still closed. */
class LockedClockReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val alarms = context.getSystemService(AlarmManager::class.java)
        val ring = PendingIntent.getBroadcast(context, 1, Intent(context, LockedClockReceiver::class.java).setAction(RING), PendingIntent.FLAG_IMMUTABLE)
        when (intent.action) {
            Intent.ACTION_LOCKED_BOOT_COMPLETED -> {
                val next = LockedClock.nextMs(context)
                if (next > System.currentTimeMillis()) alarms.setAlarmClock(AlarmManager.AlarmClockInfo(next, ring), ring)
            }
            RING -> if (context.getSystemService(UserManager::class.java).isUserUnlocked) goAsync().let { pending -> context.core.clock.tick(pending::finish) } else {
                LockedClock.rung(context)
                Notifier.alarmWhileLocked(context, PendingIntent.getBroadcast(context, 2, Intent(context, LockedClockReceiver::class.java).setAction(STOP), PendingIntent.FLAG_IMMUTABLE))
            }
            STOP -> Notifier.stopAlarm(context)
        }
    }

    private companion object {
        const val RING = "com.pradotec.wearsync.LOCKED_RING"
        const val STOP = "com.pradotec.wearsync.LOCKED_STOP"
    }
}
