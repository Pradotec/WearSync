package com.pradotec.wearsync

import androidx.wear.ongoing.Status
import androidx.wear.ongoing.OngoingActivity
import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.net.Uri
import android.os.SystemClock
import android.provider.Settings
import android.text.format.DateUtils
import androidx.annotation.StringRes
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.RemoteInput
import androidx.core.graphics.createBitmap
import androidx.core.graphics.drawable.IconCompat
import com.pradotec.wearsync.ancs.Category
import com.pradotec.wearsync.ancs.InboxChange
import com.pradotec.wearsync.ancs.InboxItem
import com.pradotec.wearsync.bluetooth.LinkLog
import com.pradotec.wearsync.health.HealthReminder
import com.pradotec.wearsync.messages.Messaging
import com.pradotec.wearsync.messages.ReplyResult
import com.pradotec.wearsync.protocol.NotificationSettings
import com.pradotec.wearsync.protocol.ShownText
import com.pradotec.wearsync.protocol.Vibration
import com.pradotec.wearsync.ui.CallActivity
import com.pradotec.wearsync.ui.MainActivity
import com.pradotec.wearsync.ui.RingActivity

/** Turns inbox changes into Wear OS notifications. */
class Notifier(private val context: Context, private val quickReplies: () -> List<String>, private val icon: (String) -> Bitmap? = { null }, private val mark: (String) -> AppMark? = { null }) {
    private val manager = NotificationManagerCompat.from(context)

    /** What is on screen, to avoid reposting identical content: Android rate-limits updates. */
    private val shown = mutableMapOf<Int, String>()

    /** When each notification other than a call vibrated last. */
    private val alertedAtMs = mutableMapOf<Int, Long>()

    /** What is in the group: all but calls. */
    private val grouped = mutableSetOf<Int>()
    private var summarized = false

    /** Taken away while a call rings. */
    private val withdrawn = mutableSetOf<Int>()

    init {
        val system = context.getSystemService(NotificationManager::class.java)
        system.deleteNotificationChannel("incoming_calls") // until 0.3.0
        system.createNotificationChannels(
            listOf(
                channel(NORMAL, context.getString(R.string.notifications), longArrayOf(0, 60)),
                channel(STRONG, context.getString(R.string.notifications_strong), longArrayOf(0, 250, 120, 250)),
                // CallRinger takes over at once. But without a vibration of its own, Android marks the
                // notification as silent, and Wear OS then neither shows the call nor wakes the watch.
                channel(CALLS, context.getString(R.string.calls), CallRinger.PATTERN),
                channel(HEALTH, context.getString(R.string.reminders), longArrayOf(0, 120, 100, 120)),
                alarm(ALARM, context.getString(R.string.alarms_with_sound), RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)),
                alarm(ALARM_QUIET, context.getString(R.string.alarms_without_sound), null),
                NotificationChannel(LINK, context.getString(R.string.connection), NotificationManager.IMPORTANCE_LOW),
                NotificationChannel(FIND, context.getString(R.string.find_watch), NotificationManager.IMPORTANCE_HIGH).apply {
                    vibrationPattern = longArrayOf(0, 800, 400)
                    enableVibration(true)
                    setBypassDnd(true)
                    setSound(
                        RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM),
                        AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build(),
                    )
                },
            ),
        )
    }

    val allowed: Boolean
        get() = context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED &&
            manager.areNotificationsEnabled()

    fun apply(changes: List<InboxChange>, settings: NotificationSettings) = changes.forEach { change ->
        when (change) {
            is InboxChange.Cancel -> {
                shown.remove(change.id)
                grouped.remove(change.id)
                manager.cancel(change.id)
                summarize()
            }
            // A disconnected item keeps its notification as it is: only its actions stop working.
            is InboxChange.Post -> if (change.item.live) post(change.item, change.alert, settings)
        }
    }

    /** Draws again, in silence, those of an app whose icon has come. */
    fun iconChanged(items: List<InboxItem>, settings: NotificationSettings) = items.filter { it.id in shown }.take(MAX_REDRAWN).forEach {
        shown[it.id] = ""
        post(it, alert = false, settings)
    }

    fun clear() {
        shown.keys.forEach(manager::cancel)
        shown.clear()
        grouped.clear()
        summarize()
    }

    @SuppressLint("MissingPermission") // `allowed` checks it.
    private fun post(item: InboxItem, alert: Boolean, settings: NotificationSettings) {
        val notification = item.notification
        val content = "${item.appName}\u0000${settings.hideContent}\u0000${notification.fingerprint}"
        if (!allowed || (!alert && shown[item.id] == content)) return
        // Android drops an app's notifications beyond 50: keep room for new ones over the old backlog.
        if (!alert && item.id !in shown && shown.size >= MAX_QUIET) return
        if (alert && item.id !in shown && shown.size >= MAX_QUIET) dropOldest()
        shown[item.id] = content
        if (alert && notification.isCall) makeRoom() else if (alert) alertedAtMs[item.id] = SystemClock.elapsedRealtime()
        manager.notify(item.id, build(item, alert, settings, sent = null))
        if (alert && notification.isCall && Settings.canDrawOverlays(context)) openCallScreen()
        if (notification.isCall) grouped.remove(item.id) else grouped.add(item.id)
        summarize()
    }

    /** It stays on the list of the app. Without this, Android would silently refuse the new one, even a call. */
    private fun dropOldest() {
        val oldest = shown.keys.firstOrNull { it in grouped } ?: return
        shown.remove(oldest)
        grouped.remove(oldest)
        manager.cancel(oldest)
    }

    /** Wear OS shows a call over the watch face only. Android lets an app that may cover others open its own screen. */
    private fun openCallScreen() {
        try {
            context.startActivity(callIntent())
        } catch (e: RuntimeException) {
            LinkLog.add("the call screen did not open: ${e.javaClass.simpleName}")
        }
    }

    /**
     * Android 16 makes a summary itself, three seconds later, for notifications that have none.
     * Wear OS then vibrates a second time.
     */
    @SuppressLint("MissingPermission")
    private fun summarize() {
        if (grouped.isNotEmpty() == summarized) return
        summarized = !summarized
        if (!summarized) return manager.cancel(SUMMARY_ID)
        manager.notify(
            SUMMARY_ID,
            NotificationCompat.Builder(context, NORMAL)
                .setSmallIcon(R.drawable.ic_bell)
                .setContentTitle(context.getString(R.string.notifications))
                .setGroup(GROUP)
                .setGroupSummary(true)
                .setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_CHILDREN)
                .setSilent(true)
                .setLocalOnly(true)
                .setContentIntent(open(null))
                .build(),
        )
    }

    /** Ends the "sending" state Android shows, and says what became of the answer. */
    @SuppressLint("MissingPermission")
    fun replied(item: InboxItem?, id: Int, sender: String, text: String, result: ReplyResult, settings: NotificationSettings) {
        if (!allowed) return
        if (item != null) manager.notify(id, build(item, alert = false, settings, sent = text.takeIf { result == ReplyResult.SENT }))
        if (result == ReplyResult.SENT) return
        val reason = context.getString(describe(result))
        val title = when {
            result == ReplyResult.UNCERTAIN -> context.getString(R.string.reply_uncertain_title)
            settings.hideContent -> context.getString(R.string.reply_failed)
            else -> context.getString(R.string.reply_failed_to, sender)
        }
        manager.notify(
            REPLY_ID,
            NotificationCompat.Builder(context, NORMAL)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(title)
                .setContentText(reason)
                .setStyle(NotificationCompat.BigTextStyle().bigText(reason))
                .setCategory(NotificationCompat.CATEGORY_ERROR)
                .setAutoCancel(true)
                .setLocalOnly(true)
                .build(),
        )
    }

    /**
     * Wear OS shows alerts one after the other, so a message that just arrived would hide a call behind it.
     * Takes such notifications away. [restore] brings them back.
     */
    fun makeRoom(): Boolean {
        val now = SystemClock.elapsedRealtime()
        alertedAtMs.values.removeIf { now - it > ON_SCREEN_MS }
        val shownNow = alertedAtMs.keys.filter { it in shown }
        shownNow.forEach {
            manager.cancel(it)
            shown[it] = "" // not its content, so that it is posted again
            withdrawn += it
            grouped.remove(it)
        }
        alertedAtMs.clear()
        summarize() // left alone, the summary would take the screen instead of the call
        return shownNow.isNotEmpty()
    }

    /** Brings back, silently, what gave way to a call. */
    fun restore(find: (Int) -> InboxItem?, settings: NotificationSettings) {
        val items = withdrawn.filter { it in shown }.mapNotNull(find)
        withdrawn.clear()
        items.forEach { post(it, alert = false, settings) }
    }

    private fun build(item: InboxItem, alert: Boolean, settings: NotificationSettings, sent: String?): Notification {
        val notification = item.notification
        val call = notification.isCall
        val hidden = settings.hideContent && !call
        val title = if (hidden) item.appName else notification.title.ifBlank { item.appName.ifBlank { context.getString(R.string.new_notification) } }
        val text = if (hidden) context.getString(R.string.new_notification) else
            listOf(notification.subtitle, notification.message).filter(String::isNotBlank).joinToString("\n")
        val channel = when {
            call -> CALLS
            settings.vibration == Vibration.STRONG -> STRONG
            else -> NORMAL
        }
        // OnePlus's watch shows this small one, where others show the large one.
        val mark = mark(notification.appId) ?: AppMark.letter(item.appName, appColor(notification.appId))
        return NotificationCompat.Builder(context, channel)
            .setSmallIcon(IconCompat.createWithBitmap(mark.drawing))
            .setLargeIcon(icon(notification.appId) ?: monogram(item.appName, notification.appId))
            .setColor(mark.color)
            .setSubText(item.appName)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setWhen(item.receivedAtMs)
            // A call has a group of its own, or Android 16 bundles it with others, which silences it as well.
            .setGroup(if (call) "call-${item.id}" else GROUP)
            .setCategory(if (call) NotificationCompat.CATEGORY_CALL else category(notification.category))
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setSilent(!alert || (settings.vibration == Vibration.OFF && !call))
            .setOngoing(notification.category == Category.INCOMING_CALL)
            .setFullScreenIntent(if (call && alert) callScreen() else null, true)
            .setLocalOnly(true)
            .setContentIntent(open(item.id))
            .setDeleteIntent(broadcast(ActionReceiver.DISMISS, item.id))
            // iOS decides which actions exist and what they are called.
            .apply {
                sent?.let { setRemoteInputHistory(arrayOf(it)) }
                if (Messaging.canReply(notification.appId, notification.title, notification.subtitle)) addAction(replyAction(item))
                notification.positiveLabel?.let { addAction(0, it, broadcast(ActionReceiver.POSITIVE, item.id)) }
                notification.negativeLabel?.let { addAction(0, it, broadcast(ActionReceiver.NEGATIVE, item.id)) }
            }
            .build()
    }

    private fun replyAction(item: InboxItem): NotificationCompat.Action {
        val intent = Intent(context, ActionReceiver::class.java).setAction(ActionReceiver.REPLY)
            .putExtra(ActionReceiver.EXTRA_ID, item.id)
            .putExtra(ActionReceiver.EXTRA_SENDER, item.notification.title)
        // Mutable, because Android adds the text to it. It can only reach this app's own receiver.
        val pending = PendingIntent.getBroadcast(context, item.id, intent, PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        return NotificationCompat.Action.Builder(0, context.getString(R.string.reply), pending)
            .addRemoteInput(
                RemoteInput.Builder(ActionReceiver.KEY_TEXT)
                    .setLabel(context.getString(R.string.reply))
                    .setChoices(quickReplies().toTypedArray())
                    .build(),
            )
            .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_REPLY)
            .setShowsUserInterface(false)
            .build()
    }

    fun linkNotification(text: String): Notification = NotificationCompat.Builder(context, LINK)
        .setSmallIcon(R.drawable.ic_notification)
        .setContentTitle("WearSync")
        .setContentText(text)
        .setOngoing(true)
        .setSilent(true)
        .setLocalOnly(true)
        .setContentIntent(open(null))
        .build()

    /** The way back to the call screen, and to hang up, while a call is on the watch. */
    @SuppressLint("MissingPermission")
    fun ongoingCall(caller: String?) {
        if (caller == null) return manager.cancel(CALL_ID)
        if (!allowed) return
        manager.notify(
            CALL_ID,
            NotificationCompat.Builder(context, LINK)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(caller)
                .setContentText(context.getString(R.string.call_in_progress))
                .setCategory(NotificationCompat.CATEGORY_CALL)
                .setOngoing(true)
                .setLocalOnly(true)
                .setContentIntent(callScreen())
                .addAction(0, context.getString(R.string.end_call), broadcast(ActionReceiver.END_CALL, 0))
                .build(),
        )
    }

    @SuppressLint("MissingPermission")
    fun phoneLeftBehind(active: Boolean) {
        if (!active) return manager.cancel(SEPARATION_ID)
        if (!allowed) return
        manager.notify(
            SEPARATION_ID,
            NotificationCompat.Builder(context, STRONG)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(context.getString(R.string.left_behind))
                .setContentText(context.getString(R.string.left_behind_detail))
                .setCategory(NotificationCompat.CATEGORY_REMINDER)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setLocalOnly(true)
                .setContentIntent(open(null))
                .build(),
        )
    }

    /** Android lets no app switch Bluetooth off and on, so the notification opens its settings. */
    @SuppressLint("MissingPermission")
    fun keysLost(active: Boolean) {
        if (!active) return manager.cancel(KEYS_ID)
        if (!allowed) return
        val text = context.getString(R.string.keys_lost_detail)
        val settings = PendingIntent.getActivity(context, KEYS_ID, Intent(Settings.ACTION_BLUETOOTH_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE)
        manager.notify(
            KEYS_ID,
            NotificationCompat.Builder(context, STRONG)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(context.getString(R.string.keys_lost))
                .setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setCategory(NotificationCompat.CATEGORY_ERROR)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setOnlyAlertOnce(true)
                .setLocalOnly(true)
                .setContentIntent(settings)
                .addAction(0, context.getString(R.string.keys_lost_open), settings)
                .build(),
        )
    }

    @SuppressLint("MissingPermission")
    fun phoneBatteryLow(percent: Int?) {
        if (percent == null) return manager.cancel(BATTERY_ID)
        if (!allowed) return
        manager.notify(
            BATTERY_ID,
            NotificationCompat.Builder(context, NORMAL)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(context.getString(R.string.phone_battery_low))
                .setContentText(context.getString(R.string.phone_battery_left, percent))
                .setCategory(NotificationCompat.CATEGORY_STATUS)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setGroup("battery")
                .setAutoCancel(true)
                .setLocalOnly(true)
                .setContentIntent(open(null))
                .build(),
        )
    }

    @SuppressLint("MissingPermission")
    fun remind(reminder: HealthReminder) {
        if (!allowed) return
        val (title, text) = when (reminder) {
            HealthReminder.Stand -> context.getString(R.string.stand_title) to context.getString(R.string.stand_text)
            HealthReminder.Breathe -> context.getString(R.string.breathe_title) to context.getString(R.string.breathe_text)
            is HealthReminder.HighHeartRate ->
                context.getString(R.string.high_heart_title, reminder.bpm) to context.getString(R.string.high_heart_text)
            is HealthReminder.Exercise ->
                context.getString(if (reminder.running) R.string.running_noticed else R.string.walking_noticed) to context.getString(R.string.exercise_text)
        }
        val (id, screen) = when (reminder) {
            HealthReminder.Stand -> STAND_ID to MainActivity.ACTION_ACTIVITY
            HealthReminder.Breathe -> BREATHE_ID to MainActivity.ACTION_BREATHE
            is HealthReminder.HighHeartRate -> HEART_ID to MainActivity.ACTION_HEALTH
            is HealthReminder.Exercise -> EXERCISE_ID to MainActivity.ACTION_WORKOUT
        }
        val intent = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java).setAction(screen), PendingIntent.FLAG_IMMUTABLE)
        manager.notify(
            id,
            NotificationCompat.Builder(context, HEALTH)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setCategory(NotificationCompat.CATEGORY_REMINDER)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setGroup("reminder-$id")
                .setAutoCancel(true)
                .setLocalOnly(true)
                .setContentIntent(intent)
                .apply { if (reminder !is HealthReminder.HighHeartRate) setTimeoutAfter(REMINDER_MS) }
                .build(),
        )
    }

    /** Sent by a shortcut of the iPhone. */
    @SuppressLint("MissingPermission")
    fun show(shown: ShownText) {
        if (!allowed) return
        manager.notify(
            SHOWN_ID,
            NotificationCompat.Builder(context, STRONG)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(shown.title.ifBlank { context.getString(R.string.new_notification) })
                .setContentText(shown.text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(shown.text))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setGroup("shown")
                .setAutoCancel(true)
                .setLocalOnly(true)
                .setContentIntent(open(null))
                .build(),
        )
    }

    @SuppressLint("MissingPermission")
    fun wrongTime(verdict: ClockCheck.Verdict) {
        if (verdict == ClockCheck.Verdict.RIGHT) return manager.cancel(TIME_ID)
        if (!allowed) return
        val text = context.getString(if (verdict == ClockCheck.Verdict.ZONE) R.string.wrong_zone else R.string.wrong_time)
        val settings = PendingIntent.getActivity(context, 0, Intent(Settings.ACTION_DATE_SETTINGS), PendingIntent.FLAG_IMMUTABLE)
        manager.notify(
            TIME_ID,
            NotificationCompat.Builder(context, NORMAL)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(context.getString(R.string.wrong_time_title))
                .setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setGroup("time")
                .setAutoCancel(true)
                .setLocalOnly(true)
                .setContentIntent(settings)
                .build(),
        )
    }

    @SuppressLint("MissingPermission")
    fun ring(active: Boolean) {
        if (!active) return manager.cancel(FIND_ID)
        if (!allowed) return
        val stop = broadcast(ActionReceiver.STOP_RINGING, 0)
        val notification = NotificationCompat.Builder(context, FIND)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.getString(R.string.looking_for_watch))
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setTimeoutAfter(RING_MS)
            .setDeleteIntent(stop)
            .addAction(0, context.getString(R.string.found), stop)
            .build()
        notification.flags = notification.flags or Notification.FLAG_INSISTENT
        manager.notify(FIND_ID, notification)
    }

    /** Rings until it is stopped, over the watch face. */
    @SuppressLint("MissingPermission")
    fun alarm(ring: Ring?, sound: Boolean) {
        if (ring == null) return manager.cancel(ALARM_ID)
        if (!allowed) return
        val intent = Intent(context, RingActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val screen = PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_IMMUTABLE)
        val stop = broadcast(ActionReceiver.STOP_ALARM, 0)
        val notification = describe(ring, if (sound) ALARM else ALARM_QUIET)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setOngoing(true)
            .setTimeoutAfter(ALARM_MS)
            .setDeleteIntent(stop)
            .setFullScreenIntent(screen, true)
            .setContentIntent(screen)
            .addAction(0, context.getString(R.string.stop), stop)
            .addAction(0, context.getString(if (ring.alarmMinute != null) R.string.snooze_long else R.string.one_more_minute), broadcast(ActionReceiver.SNOOZE, 0))
            .build()
        notification.flags = notification.flags or Notification.FLAG_INSISTENT
        manager.cancel(MISSED_ID)
        manager.notify(ALARM_ID, notification)
        if (Settings.canDrawOverlays(context)) try {
            context.startActivity(intent)
        } catch (e: RuntimeException) {
            LinkLog.add("the alarm screen did not open: ${e.javaClass.simpleName}")
        }
    }

    /** A way back to it from the watch face, with the time left. */
    @SuppressLint("MissingPermission")
    fun runningTimer(timer: Countdown?) {
        val ends = timer?.endsAtMs ?: return manager.cancel(TIMER_ID)
        if (!allowed) return
        val open = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java).setAction(MainActivity.ACTION_TIMER), PendingIntent.FLAG_IMMUTABLE)
        val left = Status.TimerPart(SystemClock.elapsedRealtime() + ends - System.currentTimeMillis())
        val builder = NotificationCompat.Builder(context, LINK)
            .setSmallIcon(R.drawable.ic_timer)
            .setContentTitle(context.getString(R.string.timer))
            .setCategory(NotificationCompat.CATEGORY_STOPWATCH)
            .setOngoing(true)
            .setSilent(true)
            .setGroup("timer")
            .setContentIntent(open)
        OngoingActivity.Builder(context, TIMER_ID, builder)
            .setStaticIcon(R.drawable.ic_timer)
            .setTouchIntent(open)
            .setStatus(Status.Builder().addTemplate("#left#").addPart("left", left).build())
            .build().apply(context)
        manager.notify(TIMER_ID, builder.build())
    }

    /** Nobody stopped it: say so once, in silence. */
    @SuppressLint("MissingPermission")
    fun alarmMissed(ring: Ring) {
        if (allowed) manager.notify(MISSED_ID, describe(ring, LINK).setAutoCancel(true).setSilent(true).setContentIntent(open(null)).build())
    }

    private fun describe(ring: Ring, channel: String) = NotificationCompat.Builder(context, channel)
        .setSmallIcon(R.drawable.ic_notification)
        .setContentTitle(context.getString(if (ring.alarmMinute != null) R.string.alarm else R.string.timer_over))
        .setContentText(ring.alarmMinute?.let { "%02d:%02d".format(it / 60, it % 60) } ?: DateUtils.formatElapsedTime(ring.totalMs / 1_000))
        .setGroup("alarm")
        .setLocalOnly(true)

    private fun alarm(id: String, name: String, sound: Uri?) = NotificationChannel(id, name, NotificationManager.IMPORTANCE_HIGH).apply {
        vibrationPattern = longArrayOf(0, 500, 300, 500, 700)
        enableVibration(true)
        setBypassDnd(true)
        setSound(sound, AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build())
    }

    private fun channel(id: String, name: String, pattern: LongArray) =
        NotificationChannel(id, name, NotificationManager.IMPORTANCE_HIGH).apply {
            vibrationPattern = pattern
            enableVibration(true)
            setSound(null, null)
        }

    private fun open(itemId: Int?): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            action = "open-${itemId ?: "home"}" // distinct PendingIntents per item
            itemId?.let { putExtra(MainActivity.EXTRA_ITEM, it) }
        }
        return PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    private fun callScreen(): PendingIntent = PendingIntent.getActivity(
        context, 0, callIntent(), PendingIntent.FLAG_IMMUTABLE,
    )

    private fun callIntent() = Intent(context, CallActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    private fun broadcast(action: String, id: Int): PendingIntent {
        val intent = Intent(context, ActionReceiver::class.java).setAction(action).putExtra(ActionReceiver.EXTRA_ID, id)
        return PendingIntent.getBroadcast(context, id, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    private fun category(category: Category) = when (category) {
        Category.INCOMING_CALL -> NotificationCompat.CATEGORY_CALL
        Category.MISSED_CALL -> NotificationCompat.CATEGORY_MISSED_CALL
        Category.SOCIAL, Category.VOICEMAIL -> NotificationCompat.CATEGORY_MESSAGE
        Category.EMAIL -> NotificationCompat.CATEGORY_EMAIL
        Category.SCHEDULE -> NotificationCompat.CATEGORY_EVENT
        else -> NotificationCompat.CATEGORY_STATUS
    }

    /** iOS exposes no app icon over ANCS. Until the iPhone app has sent it, if the user wants that, apps are told apart by a letter and a stable colour. */
    private fun monogram(name: String, appId: String): Bitmap {
        val size = 96
        val bitmap = createBitmap(size, size)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = appColor(appId) }
        Canvas(bitmap).apply {
            drawCircle(size / 2f, size / 2f, size / 2f, paint)
            paint.apply { color = Color.WHITE; textSize = 52f; textAlign = Paint.Align.CENTER; isFakeBoldText = true }
            val letter = name.firstOrNull()?.uppercase() ?: "?"
            drawText(letter, size / 2f, size / 2f - (paint.ascent() + paint.descent()) / 2, paint)
        }
        return bitmap
    }

    companion object {
        /** Always the same for an app. */
        fun appColor(appId: String): Int = Color.HSVToColor(floatArrayOf((appId.hashCode() and 0xFFFF) % 360f, 0.6f, 0.75f))

        const val LINK_ID = 1_000_000_001
        private const val FIND_ID = 1_000_000_002
        const val WORKOUT_ID = 1_000_000_007
        private const val SEPARATION_ID = 1_000_000_003
        private const val CALL_ID = 1_000_000_004
        private const val REPLY_ID = 1_000_000_005
        private const val STAND_ID = 1_000_000_008
        private const val BREATHE_ID = 1_000_000_009
        private const val HEART_ID = 1_000_000_010
        private const val BATTERY_ID = 1_000_000_011
        private const val SUMMARY_ID = 1_000_000_012
        const val SPLIT_ID = 1_000_000_013
        private const val EXERCISE_ID = 1_000_000_014
        private const val ALARM_ID = 1_000_000_015
        private const val SHOWN_ID = 1_000_000_017
        private const val TIMER_ID = 1_000_000_019
        private const val KEYS_ID = 1_000_000_020

        /** With what Android itself keeps, such as the channels: nothing else can be read yet. */
        @SuppressLint("MissingPermission") // Without it, Android drops the notification.
        fun alarmWhileLocked(context: Context, stop: PendingIntent) {
            val notification = NotificationCompat.Builder(context, if (LockedClock.hasSound(context)) ALARM else ALARM_QUIET)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(context.getString(R.string.alarm))
                .setContentText(context.getString(R.string.unlock_watch))
                .setCategory(NotificationCompat.CATEGORY_ALARM)
                .setPriority(NotificationCompat.PRIORITY_MAX)
                .setTimeoutAfter(ALARM_MS)
                .setDeleteIntent(stop)
                .setContentIntent(stop)
                .addAction(0, context.getString(R.string.stop), stop)
                .setLocalOnly(true)
                .build()
            notification.flags = notification.flags or Notification.FLAG_INSISTENT
            NotificationManagerCompat.from(context).notify(ALARM_ID, notification)
        }

        fun stopAlarm(context: Context) = NotificationManagerCompat.from(context).cancel(ALARM_ID)
        private const val TIME_ID = 1_000_000_018
        private const val MISSED_ID = 1_000_000_016
        private const val GROUP = "notifications"
        private const val ALARM = "alarm"
        private const val ALARM_QUIET = "alarm_quiet"

        /** Then nobody is there. */
        const val ALARM_MS = 180_000L

        @StringRes
        fun describe(result: ReplyResult): Int = when (result) {
            ReplyResult.SENT -> R.string.reply_sent
            ReplyResult.UNKNOWN_CONTACT -> R.string.reply_unknown
            ReplyResult.SEVERAL_CONTACTS -> R.string.reply_several
            ReplyResult.REFUSED -> R.string.reply_refused
            ReplyResult.UNCERTAIN -> R.string.reply_uncertain
        }
        const val RING_MS = 60_000L
        private const val MAX_QUIET = 40
        /** Android drops what an app posts faster than a few times a second. */
        private const val MAX_REDRAWN = 4
        private const val NORMAL = "notifications"
        private const val STRONG = "notifications_strong"
        /** How long an alert may stay on screen. */
        private const val ON_SCREEN_MS = 30_000L
        private const val CALLS = "calls"
        const val LINK = "link"
        private const val FIND = "find"
        const val HEALTH = "health"

        /** An old reminder to stand up helps nobody. */
        private const val REMINDER_MS = 30 * 60_000L
    }
}
