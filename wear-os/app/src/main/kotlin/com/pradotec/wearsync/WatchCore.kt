package com.pradotec.wearsync

import android.app.AlarmManager
import android.app.PendingIntent
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import com.pradotec.wearsync.ancs.AncsNotification
import com.pradotec.wearsync.ancs.AncsSession
import com.pradotec.wearsync.ancs.Category
import com.pradotec.wearsync.ancs.InboxChange
import com.pradotec.wearsync.ancs.InboxItem
import com.pradotec.wearsync.ancs.NotificationInbox
import com.pradotec.wearsync.bluetooth.ClassicPhone
import com.pradotec.wearsync.bluetooth.ComputerRemote
import com.pradotec.wearsync.bluetooth.LinkController
import com.pradotec.wearsync.bluetooth.LinkLog
import com.pradotec.wearsync.bluetooth.LinkProblem
import com.pradotec.wearsync.bluetooth.LinkStateMachine
import com.pradotec.wearsync.bluetooth.MouseButton
import com.pradotec.wearsync.bluetooth.Pairing
import com.pradotec.wearsync.bluetooth.RemoteKey
import com.pradotec.wearsync.health.DayActivity
import com.pradotec.wearsync.health.Goals
import com.pradotec.wearsync.health.HealthSync
import com.pradotec.wearsync.health.History
import com.pradotec.wearsync.health.ReminderSettings
import com.pradotec.wearsync.media.AmsClient
import com.pradotec.wearsync.media.NowPlaying
import com.pradotec.wearsync.media.RemoteCommand
import com.pradotec.wearsync.messages.Contact
import com.pradotec.wearsync.messages.Messaging
import com.pradotec.wearsync.messages.Phonebook
import com.pradotec.wearsync.messages.RecentCall
import com.pradotec.wearsync.messages.ReplyResult
import com.pradotec.wearsync.protocol.Agenda
import com.pradotec.wearsync.protocol.Answer
import com.pradotec.wearsync.protocol.AnswerState
import com.pradotec.wearsync.protocol.AppIcon
import com.pradotec.wearsync.protocol.Assistant
import com.pradotec.wearsync.protocol.BatteryStatus
import com.pradotec.wearsync.protocol.ByteReader
import com.pradotec.wearsync.protocol.ByteWriter
import com.pradotec.wearsync.protocol.CameraAction
import com.pradotec.wearsync.protocol.CameraStatus
import com.pradotec.wearsync.protocol.Card
import com.pradotec.wearsync.protocol.Cards
import com.pradotec.wearsync.protocol.ChannelEvent
import com.pradotec.wearsync.protocol.DeviceInfo
import com.pradotec.wearsync.protocol.FaceStatus
import com.pradotec.wearsync.protocol.Fragmenter
import com.pradotec.wearsync.protocol.HealthKind
import com.pradotec.wearsync.protocol.HealthStatus
import com.pradotec.wearsync.protocol.HealthSummary
import com.pradotec.wearsync.protocol.Home
import com.pradotec.wearsync.protocol.HomeCommand
import com.pradotec.wearsync.protocol.KnownApp
import com.pradotec.wearsync.protocol.LinkStatus
import com.pradotec.wearsync.protocol.LoginCode
import com.pradotec.wearsync.protocol.LoginCodes
import com.pradotec.wearsync.protocol.Mail
import com.pradotec.wearsync.protocol.MailDone
import com.pradotec.wearsync.protocol.MailList
import com.pradotec.wearsync.protocol.MailText
import com.pradotec.wearsync.protocol.Message
import com.pradotec.wearsync.protocol.MessageType
import com.pradotec.wearsync.protocol.NotificationSettings
import com.pradotec.wearsync.protocol.Packet
import com.pradotec.wearsync.protocol.PhoneClock
import com.pradotec.wearsync.protocol.Quantity
import com.pradotec.wearsync.protocol.QuickReplies
import com.pradotec.wearsync.protocol.Reassembler
import com.pradotec.wearsync.protocol.Route
import com.pradotec.wearsync.protocol.SecureChannel
import com.pradotec.wearsync.protocol.ShownText
import com.pradotec.wearsync.protocol.TaskList
import com.pradotec.wearsync.protocol.VoiceNotes as NoteTransfer
import com.pradotec.wearsync.protocol.Weather
import com.pradotec.wearsync.protocol.WireException
import java.io.IOException
import java.text.Collator
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.Executors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/** The last answer given to a message. */
data class Reply(val itemId: Int, val text: String, /** Null while it is being sent. */ val result: ReplyResult?)

/** A conversation with an assistant, in memory only. */
data class Talk(val assistant: Assistant, val turns: List<Turn>) {
    /** [answer] is null while it is awaited. */
    data class Turn(val question: String, val answer: Answer?)

    val waiting get() = turns.lastOrNull()?.answer == null && turns.isNotEmpty()

    fun answered(answer: Answer) = if (waiting) copy(turns = turns.dropLast(1) + turns.last().copy(answer = answer)) else this
}

/** A message written on the watch to a number of a contact. */
data class Written(val address: String, val text: String, /** Null while it is being sent. */ val result: ReplyResult?)

/** Everything the watch UI shows. */
data class WatchState(
    val link: LinkStateMachine.State = LinkStateMachine.State.STOPPED,
    val problem: LinkProblem? = null,
    /** An iPhone app is trusted, or an iPhone has given access to its notifications. */
    val paired: Boolean = false,
    val pairing: Pairing = Pairing.CLOSED,
    val pairingCode: String? = null,
    val appConnected: Boolean = false,
    val phone: DeviceInfo? = null,
    val phoneBattery: Int? = null,
    val phoneCharging: Boolean = false,
    val notifications: List<InboxItem> = emptyList(),
    val history: List<InboxItem> = emptyList(),
    val received: Long = 0,
    val ringingPhone: Boolean = false,
    /** Item of the call ringing now. */
    val ringingCall: Int? = null,
    /** Phone call answered or placed on the watch. */
    val ongoingCall: OngoingCall? = null,
    val callProblem: CallProblem? = null,
    val favourites: List<Favourite> = emptyList(),
    val contacts: Reading<Contact> = Reading.None,
    val recents: Reading<RecentCall> = Reading.None,
    val media: NowPlaying = NowPlaying(),
    val reply: Reply? = null,
    val settings: NotificationSettings = NotificationSettings(),
    val health: HealthStatus? = null,
    val healthSummary: HealthSummary? = null,
    val weather: Weather? = null,
    val cards: List<Card> = emptyList(),
    val loginCodes: List<LoginCode> = emptyList(),
    /** In memory only: an old state would be a guess. */
    val home: Home = Home(),
    val routes: List<Route> = emptyList(),
    val followed: Route? = null,
    val mtu: Int = 0,
    val lastPacketAtMs: Long? = null,
    val agenda: Agenda = Agenda(),
    val separationAlert: Boolean = false,
    val day: DayActivity = DayActivity(LocalDate.now()),
    val activityHistory: History = History(),
    val goals: Goals = Goals(),
    val reminders: ReminderSettings = ReminderSettings(),
    /** Offered when answering a message. */
    val quickReplies: List<String> = emptyList(),
    val written: Written? = null,
    val batteryAlert: Boolean = true,
    val notes: NotesState = NotesState(),
    val assistants: List<Assistant> = emptyList(),
    val talk: Talk? = null,
    /** Mail stays in memory only. */
    val mail: MailList = MailList(),
    val mailText: MailText? = null,
    val mailDone: MailDone? = null,
    val mailLoading: Boolean = false,
    /** Apps that do not vibrate for now, and until when. */
    val mutedApps: Map<String, Long> = emptyMap(),
    /** Whether the iPhone added the last reminder made here. Null until it answers. */
    val reminderAdded: Boolean? = null,
    /** Null until the iPhone app says something about its camera. */
    val camera: CameraStatus? = null,
    val clock: ClockState = ClockState(),
    val lists: List<TaskList> = emptyList(),
    val quiet: Quiet = Quiet(),
    val water: Water = Water(),
    val place: Place? = null,
    /** Compared to that of the iPhone. */
    val time: ClockCheck.Verdict = ClockCheck.Verdict.RIGHT,
    /** Of the apps in the lists of notifications, by identifier. */
    val icons: Map<String, Bitmap> = emptyMap(),
)

/** Something read from the iPhone on demand. */
sealed interface Reading<out T> {
    data object None : Reading<Nothing>
    data object Busy : Reading<Nothing>
    data object Failed : Reading<Nothing>
    data class Done<T>(val items: List<T>) : Reading<T>
}

private fun <T> Reading<T>.forgotten(): Reading<T> = if (this == Reading.Busy) this else Reading.None

/**
 * Connects Bluetooth, ANCS, the secure channel and Android notifications. One serialized thread owns all
 * of the mutable state; public functions may be called from anywhere.
 */
class WatchCore(private val context: Context) : LinkController.Host, AncsSession.Listener, AmsClient.Listener {
    private val thread = HandlerThread("wearsync").apply { start() }
    private val handler = Handler(thread.looper)
    private val storage = Storage(context)
    private val icons = AppIcons(context, storage)
    private val notifier = Notifier(context, ::quickReplies, icons::get, icons::mark)
    private val ringer = CallRinger(context, handler) { id ->
        update { it.copy(ringingCall = id) }
        if (id == null) notifier.restore(inbox::find, storage.settings)
    }
    val handsFree = HandsFree(
        context, handler, { storage.phoneAddress }, { classicPhone.isOnlyPhone },
        onCall = { call ->
            update { it.copy(ongoingCall = call) }
            notifier.ongoingCall(call?.name)
        },
        onProblem = { problem -> update { it.copy(callProblem = problem) } },
    )
    val remote = ComputerRemote(context, handler) { storage.phoneAddress }
    /** Alarms go on without an iPhone, and when the user forgets it. */
    val clock = Clock(
        context, storage, handler, onChange = ::clockChanged, ring = ::ring, missed = { notifier.alarmMissed(it) },
    )
    private val separation = Separation(context, handler, notifier::phoneLeftBehind)
    private val phoneBattery = LowBattery()

    /** The ambient mode of Wear OS is a "dream" for Android. */
    private var dreaming = false
    private var dreamingSinceMs = 0L
    private var alarm: Pair<Ring, Boolean>? = null
    private var alarmHeld = false
    private var shownTimer: Countdown? = null
    private val alarmTimer = Runnable { showAlarm() }
    private var held: List<InboxChange>? = null
    private val release = Runnable { releaseUnlessDreaming() }
    private val giveUp = Runnable { releaseHeld() }
    private val awake = Runnable { releaseHeld() }
    private val dreamReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            dreaming = intent.action == Intent.ACTION_DREAMING_STARTED
            dreamingSinceMs = SystemClock.elapsedRealtime()
            handler.removeCallbacks(awake)
            if (!dreaming) handler.postDelayed(awake, AWAKE_MS)
            if (ringer.ringing != null) LinkLog.add("ambient mode: $dreaming, during a call")
        }
    }
    private val link = LinkController(context, handler, this)

    private val classicPhone = ClassicPhone(context.getSystemService(BluetoothManager::class.java)?.adapter) { storage.phoneAddress }
    private val messaging = Messaging(classicPhone)
    private val phonebook = Phonebook(classicPhone)
    /** Sessions wait for each other here: each may take seconds. */
    private val messagingThread = Executors.newSingleThreadExecutor()

    private val ams = AmsClient(SystemClock::elapsedRealtime, this)
    private val mediaControls = MediaControls(context, handler, ::media)
    private val mediaRegistration = Runnable { link.registerMedia() }
    private val trackRefresh = Runnable { AmsClient.TRACK_ATTRIBUTES.forEach { (entity, attribute) -> link.readMedia(entity, attribute) } }

    /** Works on its own threads; everything it reports comes back to this one. */
    val health: HealthSync = HealthSync(
        context, storage, HealthSync.PassiveListenerServiceClass(HealthDataService::class.java),
        onStatus = { status ->
            handler.post {
                update { it.copy(health = status) }
                sendHealthStatus()
            }
        },
        onDay = { day -> handler.post { update { it.copy(day = day) } } },
        onHistory = { history -> handler.post { update { it.copy(activityHistory = history) } } },
        onReminder = { reminder ->
            LinkLog.add("reminder: ${reminder.javaClass.simpleName}")
            handler.post { notifier.remind(reminder) }
        },
        onNextReminder = ::scheduleReminders,
        send = { batch -> handler.post { if (channel.isEstablished) perform(channel.send(MessageType.HEALTH_BATCH, batch)) } },
        log = LinkLog::add,
    )

    private val notes = VoiceNotes(
        context, storage, handler,
        onChange = { notes -> update { it.copy(notes = notes) } },
        send = { type, payload -> if (channel.isEstablished) perform(channel.send(type, payload)) },
    )

    private val ancs = AncsSession(this)
    private val inbox = NotificationInbox()
    private var ancsTimeout = 0
    private val ancsTimer = Runnable { ancs.onTimeout(ancsTimeout) }
    private val replayTimer = Runnable { ancs.onReplayWindowElapsed() }

    private val channel by lazy {
        SecureChannel(SecureChannel.Role.RESPONDER, storage.identity, { storage.trustedPeer?.contentEquals(it) == true })
    }
    private val fragmenter = Fragmenter()
    private val reassembler = Reassembler()

    private var running = false
    private var battery: BatteryStatus? = null
    private var pluggedIn = false
    private val appsTimer = Runnable { sendKnownApps() }
    private var sentApps: List<KnownApp>? = null
    private val pairingTimer = Runnable { endPairing() }
    private val forgetReadings = Runnable { update { it.copy(contacts = it.contacts.forgotten(), recents = it.recents.forgotten()) } }
    private val ringTimer = Runnable { stopRingingPhone() }
    private val noMail = Runnable { update { it.copy(mailLoading = false) } }
    private val noAnswer = Runnable { answered(Answer(AnswerState.UNREACHABLE, "")) }

    private val mutable = MutableStateFlow(WatchState())
    val state: StateFlow<WatchState> = mutable

    private val mutableFrame = MutableStateFlow<Bitmap?>(null)

    /** What the iPhone's camera sees, only while the camera screen asks for it. */
    val cameraFrame: StateFlow<Bitmap?> = mutableFrame

    init {
        handler.post { update { it.copy(settings = storage.settings, paired = isPaired, agenda = storage.agenda, separationAlert = storage.separationAlert, goals = storage.goals, favourites = storage.favourites, healthSummary = storage.healthSummary, weather = storage.weather, cards = storage.cards, loginCodes = storage.loginCodes, routes = storage.routes, followed = storage.followedRoute, reminders = storage.reminders, mutedApps = storage.mutedApps, batteryAlert = storage.batteryAlert, quickReplies = quickReplies(), lists = storage.lists, quiet = storage.quiet, water = storage.water, place = storage.place) } }
        clock.load()
    }

    val notificationsAllowed get() = notifier.allowed
    fun linkNotification(text: String) = notifier.linkNotification(text)

    // Commands from the service, the notifications and the UI.

    fun start() = handler.post {
        if (!running) {
            running = true
            context.registerReceiver(batteryReceiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED), null, handler)
            val dreams = IntentFilter(Intent.ACTION_DREAMING_STARTED).apply { addAction(Intent.ACTION_DREAMING_STOPPED) }
            context.registerReceiver(dreamReceiver, dreams, null, handler)
        }
        link.start()
        health.workouts.maxHeartRate = storage.goals.maxHeartRate
        health.workouts.restSeconds = storage.goals.restSeconds
        health.workouts.route = storage.followedRoute
        health.start()
        health.setReminders(storage.reminders)
    }

    fun stop() = handler.post {
        if (!running) return@post
        running = false
        context.unregisterReceiver(batteryReceiver)
        context.unregisterReceiver(dreamReceiver)
        dreaming = false
        releaseHeld()
        health.stop()
        link.stop()
        ringer.stop()
        separation.cancel()
        handsFree.stop()
    }

    fun startPairing(mode: Pairing) = handler.post {
        channel.pairingOpen = mode == Pairing.WITH_APP
        update { it.copy(pairing = mode) }
        link.setPairing(mode)
        handler.removeCallbacks(pairingTimer)
        handler.postDelayed(pairingTimer, PAIRING_WINDOW_MS)
    }

    fun cancelPairing() = handler.post { endPairing() }

    fun answerPairing(accept: Boolean) = handler.post {
        update { it.copy(pairingCode = null) }
        perform(channel.decide(accept))
    }

    fun forgetPhone() = handler.post {
        perform(channel.send(MessageType.UNPAIR))
        // Leave the message a chance to go out before the link closes.
        handler.postDelayed({ erasePhone() }, 500)
    }

    fun reconnect() = handler.post { link.restart() }

    fun ringPhone(ring: Boolean) = handler.post {
        if (!ring) return@post stopRingingPhone()
        if (!channel.isEstablished) return@post
        perform(channel.send(MessageType.FIND_START))
        update { it.copy(ringingPhone = true) }
        handler.postDelayed(ringTimer, Notifier.RING_MS)
    }

    /** An iPhone app that does not share it, or a locked iPhone, does not answer. */
    fun requestHealthSummary() = handler.post { if (channel.isEstablished) perform(channel.send(MessageType.HEALTH_SUMMARY_REQUEST)) }

    /** For the next outdoor workout, or the one under way; null for none. */
    fun followRoute(route: Route?) = handler.post {
        storage.followedRoute = route
        health.workouts.route = route
        update { it.copy(followed = route) }
    }

    fun requestHome() = handler.post { if (channel.isEstablished) perform(channel.send(MessageType.HOME_REQUEST)) }

    /** The iPhone answers with the new state, once the home has it. */
    fun controlHome(id: String, command: HomeCommand) = handler.post {
        if (channel.isEstablished) perform(channel.send(MessageType.HOME_COMMAND, Home.command(id, command)))
    }

    /** Only an iPhone app whose user turned the weather on answers. */
    fun requestWeather() = handler.post { if (channel.isEstablished) perform(channel.send(MessageType.WEATHER_REQUEST)) }

    /** The iPhone completes it, now or when it is back; the next agenda it sends tells whether it could. */
    fun completeReminder(id: String) = handler.post {
        if (channel.isEstablished) perform(channel.send(MessageType.REMINDER_DONE, ByteWriter().string(id).toByteArray())) else storage.ticked += id
        setAgenda(mutable.value.agenda.without(id))
        setLists(mutable.value.lists.map { list -> list.copy(items = list.items.filter { it.id != id }) })
    }

    fun setGoals(goals: Goals) = handler.post {
        storage.goals = goals
        health.workouts.maxHeartRate = goals.maxHeartRate
        health.workouts.restSeconds = goals.restSeconds
        update { it.copy(goals = goals) }
    }

    fun setSeparationAlert(enabled: Boolean) = handler.post {
        storage.separationAlert = enabled
        update { it.copy(separationAlert = enabled) }
        if (!enabled) separation.cancel()
    }

    fun setReminders(reminders: ReminderSettings) = handler.post {
        storage.reminders = reminders
        update { it.copy(reminders = reminders) }
        health.setReminders(reminders)
    }

    fun setBatteryAlert(enabled: Boolean) = handler.post {
        storage.batteryAlert = enabled
        update { it.copy(batteryAlert = enabled) }
        if (!enabled) notifier.phoneBatteryLow(null)
    }

    private fun checkPhoneBattery() {
        val current = mutable.value
        when (phoneBattery.update(current.phoneBattery, current.phoneCharging)) {
            LowBattery.Change.WARN -> if (storage.batteryAlert) notifier.phoneBatteryLow(current.phoneBattery)
            LowBattery.Change.CLEAR -> notifier.phoneBatteryLow(null)
            LowBattery.Change.NONE -> Unit
        }
    }

    /** Its notifications still arrive, without vibrating. Calls always ring. Null brings the vibrations back. */
    fun mute(appId: String, untilMs: Long?) = handler.post {
        update { it.copy(mutedApps = if (untilMs == null) it.mutedApps - appId else it.mutedApps + (appId to untilMs)) }
        storage.mutedApps = mutable.value.mutedApps
    }

    private fun quietened(change: InboxChange): InboxChange {
        if (change !is InboxChange.Post || !change.alert || change.item.notification.isCall) return change
        if (mutable.value.quiet.active) return change.copy(alert = false)
        val until = mutable.value.mutedApps[change.item.notification.appId] ?: return change
        return change.copy(alert = System.currentTimeMillis() >= until)
    }

    /** [dueMs] is 0 for no date. */
    fun addReminder(title: String, dueMs: Long) = handler.post {
        update { it.copy(reminderAdded = if (channel.isEstablished) null else false) }
        if (channel.isEstablished) perform(channel.send(MessageType.REMINDER_ADD, ByteWriter().u64(dueMs).string(title).toByteArray()))
    }

    fun write(address: String, text: String) = handler.post {
        update { it.copy(written = Written(address, text, result = null)) }
        messagingThread.execute {
            val result = messaging.send(address, text)
            handler.post {
                LinkLog.add("message: $result")
                update { it.copy(written = Written(address, text, result)) }
            }
        }
    }

    fun clearWritten() = handler.post { update { if (it.written?.result == null) it else it.copy(written = null) } }

    fun setQuiet(quiet: Boolean) = handler.post { setQuiet(storage.quiet.copy(here = quiet)) }

    /** Until the iPhone says something new about its Focus. */
    fun ignorePhoneQuiet() = handler.post { setQuiet(storage.quiet.copy(phone = false)) }

    private fun setQuiet(quiet: Quiet) {
        storage.quiet = quiet
        update { it.copy(quiet = quiet) }
    }

    fun drink(millilitres: Int) = handler.post {
        storage.water = mutable.value.water.plus(millilitres)
        update { it.copy(water = storage.water) }
        val now = System.currentTimeMillis()
        health.record(HealthKind.WATER, Quantity(now, now, millilitres.toDouble()))
    }

    fun breathed(startMs: Long, endMs: Long) = health.record(HealthKind.MINDFULNESS, Quantity(startMs, endMs, (endMs - startMs) / 60_000.0))

    fun keepPlace(place: Place?) = handler.post {
        storage.place = place
        update { it.copy(place = place) }
    }

    private fun setLists(lists: List<TaskList>) {
        if (lists == mutable.value.lists) return
        storage.lists = lists
        update { it.copy(lists = lists) }
    }

    /** As for a call, Wear OS loses the screen of an alarm that comes before the watch is really awake. */
    private fun ring(ring: Ring?, sound: Boolean) {
        handler.removeCallbacks(alarmTimer)
        alarm = ring?.to(sound)
        alarmHeld = false
        if (ring == null) {
            ringer.buzz(false)
            return notifier.alarm(null, sound)
        }
        if (!dreaming && ringer.isScreenOn) return showAlarm()
        val wakeIn = (FALL_ASLEEP_MS - if (dreaming) SystemClock.elapsedRealtime() - dreamingSinceMs else 0).coerceAtLeast(0)
        ringer.wake(wakeIn)
        handler.postDelayed(alarmTimer, wakeIn + WAKE_UP_MS)
    }

    private fun showAlarm() {
        val (ring, sound) = alarm ?: return
        // Once more, if the watch is slow to leave its ambient mode.
        if (dreaming && !alarmHeld) {
            alarmHeld = true
            handler.postDelayed(alarmTimer, STILL_DREAMING_MS)
            return
        }
        if (notifier.allowed) notifier.alarm(ring, sound) else ringer.buzz(true)
    }

    private fun clockChanged(clock: ClockState) {
        update { it.copy(clock = clock) }
        val timer = clock.timers.filter { it.endsAtMs != null }.minByOrNull { it.endsAtMs!! }
        if (timer != shownTimer) notifier.runningTimer(timer)
        shownTimer = timer
    }

    /** Inexact, which needs no permission and lets the watch group its work. */
    private fun scheduleReminders(atMs: Long?) {
        val alarms = context.getSystemService(AlarmManager::class.java)
        val intent = Intent(context, ActionReceiver::class.java).setAction(ActionReceiver.CHECK_REMINDERS)
        val pending = PendingIntent.getBroadcast(context, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        if (atMs == null) alarms.cancel(pending) else alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMs, pending)
    }

    private fun quickReplies() = storage.quickReplies.ifEmpty { context.resources.getStringArray(R.array.quick_replies).toList() }

    fun camera(action: CameraAction, delaySeconds: Int = 0) = handler.post {
        if (action == CameraAction.CLOSE) mutableFrame.value = null
        if (action == CameraAction.OPEN) update { it.copy(camera = null) }
        if (channel.isEstablished) perform(channel.send(MessageType.CAMERA_COMMAND, action.encode(delaySeconds)))
    }

    /** Each picture is asked for, so that the link never fills up with old ones. */
    fun requestCameraFrame() = handler.post { if (channel.isEstablished) perform(channel.send(MessageType.CAMERA_FRAME_REQUEST)) }

    fun openRemote() = handler.post { remote.open() }
    fun closeRemote() = handler.post { remote.close() }
    fun connectComputer(address: String) = handler.post { remote.connect(address) }
    fun disconnectComputer() = handler.post { remote.disconnect() }
    fun remoteKey(key: RemoteKey) = handler.post { remote.press(key) }
    fun click(button: MouseButton) = handler.post { remote.click(button) }
    fun movePointer(x: Int, y: Int, wheel: Int = 0) = handler.post { remote.move(x, y, wheel) }

    fun refreshMail() = handler.post {
        if (!channel.isEstablished) return@post
        update { it.copy(mailLoading = true, mailDone = null) }
        handler.removeCallbacks(noMail)
        handler.postDelayed(noMail, ANSWER_MS)
        perform(channel.send(MessageType.MAIL_REQUEST))
    }

    fun openMail(id: String) = handler.post {
        update { it.copy(mailText = it.mailText?.takeIf { text -> text.id == id && text.text != null }, mailDone = null) }
        when {
            mutable.value.mailText != null -> Unit
            channel.isEstablished -> perform(channel.send(MessageType.MAIL_OPEN, Mail.open(id)))
            else -> update { it.copy(mailText = MailText(id, null)) }
        }
    }

    /** What it became comes with [WatchState.mailDone]. */
    fun actOnMail(id: String, action: Mail.Action, text: String = "") = handler.post {
        update { it.copy(mailDone = if (channel.isEstablished) null else MailDone(id, action, false)) }
        if (!channel.isEstablished) return@post
        if (action == Mail.Action.REPLY) perform(channel.send(MessageType.MAIL_REPLY, Mail.reply(id, text)))
        else perform(channel.send(MessageType.MAIL_ACTION, Mail.action(id, action)))
    }

    private fun onMailDone(done: MailDone) = update { state ->
        val mails = state.mail.mails.filter { !done.worked || it.id != done.id || (done.action != Mail.Action.ARCHIVE && done.action != Mail.Action.DELETE) }
            .map { if (done.worked && it.id == done.id && done.action == Mail.Action.MARK_UNREAD) it.copy(unread = true) else it }
        state.copy(mailDone = done, mail = state.mail.copy(mails = mails))
    }

    fun ask(assistant: Assistant, question: String) = handler.post {
        val before = mutable.value.talk?.takeIf { it.assistant == assistant }
        if (before?.waiting == true) return@post
        update { it.copy(talk = Talk(assistant, before?.turns.orEmpty().takeLast(MAX_TURNS - 1) + Talk.Turn(question, null))) }
        handler.removeCallbacks(noAnswer)
        handler.postDelayed(noAnswer, if (channel.isEstablished) ANSWER_MS else 0)
        if (channel.isEstablished) perform(channel.send(MessageType.ASSISTANT_ASK, assistant.question(question, isNew = before == null)))
    }

    fun endTalk() = handler.post {
        handler.removeCallbacks(noAnswer)
        update { it.copy(talk = null) }
    }

    private fun answered(answer: Answer) {
        handler.removeCallbacks(noAnswer)
        update { it.copy(talk = it.talk?.answered(answer)) }
    }

    fun recordNote() = handler.post { notes.record() }
    fun stopRecordingNote() = handler.post { notes.stopRecording() }
    fun playNote(id: Long) = handler.post { notes.play(id) }
    fun stopPlayingNote() = handler.post { notes.stopPlaying() }
    fun deleteNote(id: Long) = handler.post { notes.delete(id) }

    fun media(command: RemoteCommand) {
        handler.post { link.sendMediaCommand(command) }
    }

    fun endCall() = handler.post { if (!handsFree.end()) LinkLog.add("the call could not be ended from the watch") }

    fun dial(name: String, number: String) = handler.post {
        update { it.copy(callProblem = null) }
        handsFree.dial(name.ifBlank { number }, number)
    }

    fun clearCallProblem() = handler.post { update { it.copy(callProblem = null) } }

    fun toggleFavourite(favourite: Favourite) = handler.post {
        val current = storage.favourites
        storage.favourites = if (favourite in current) current - favourite else (current + favourite).takeLast(MAX_FAVOURITES)
        update { it.copy(favourites = storage.favourites) }
    }

    fun readContacts() = read("contacts", { it.contacts }, { copy(contacts = it) }) {
        phonebook.contacts().filter { it.numbers.isNotEmpty() && it.name.isNotEmpty() }.sortedWith(compareBy(Collator.getInstance()) { it.name })
    }

    fun readRecents() = read("recent calls", { it.recents }, { copy(recents = it) }, phonebook::recents)

    /** What is read stays in memory for a few minutes only. */
    private fun <T> read(what: String, current: (WatchState) -> Reading<T>, set: WatchState.(Reading<T>) -> WatchState, action: () -> List<T>) = handler.post {
        if (current(mutable.value) == Reading.Busy) return@post
        update { it.set(Reading.Busy) }
        messagingThread.execute {
            val result = try {
                Reading.Done(action())
            } catch (e: IOException) {
                LinkLog.add("$what not read: ${e.javaClass.simpleName}")
                Reading.Failed
            }
            handler.post {
                update { it.set(result) }
                handler.removeCallbacks(forgetReadings)
                handler.postDelayed(forgetReadings, READINGS_MS)
            }
        }
    }

    fun silenceCall() = handler.post { ringer.stop() }

    fun stopRinging() = handler.post {
        notifier.ring(false)
        perform(channel.send(MessageType.FIND_STOP))
    }

    /** [sender] comes from what the user answered, not from [id], which another message may have taken since. */
    fun reply(id: Int, sender: String, text: String) = handler.post {
        update { it.copy(reply = Reply(id, text, result = null)) }
        messagingThread.execute {
            val result = messaging.reply(sender, text)
            handler.post {
                LinkLog.add("reply: $result")
                update { it.copy(reply = Reply(id, text, result)) }
                notifier.replied(inbox.find(id)?.takeIf { it.notification.title == sender }, id, sender, text, result, storage.settings)
            }
        }
    }

    /** Runs the iOS action whose label the user tapped. */
    fun act(id: Int, positive: Boolean) = handler.post {
        val item = inbox.find(id)
        val onWatch = item != null && item.live && actOnWatch(item, positive)
        // After the call screen knows about an answered call, or it would close itself.
        ringer.stop(id)
        if (item == null || onWatch) return@post
        val sent = item.live && ancs.performAction(item.notification.uid, positive)
        LinkLog.add(if (sent) "action sent" else "action impossible: not connected")
    }

    /** Answering through the watch's phone system brings the sound to the watch; the iOS action does not. */
    private fun actOnWatch(item: InboxItem, positive: Boolean): Boolean {
        val call = item.notification
        if (call.category != Category.INCOMING_CALL || call.appId != HandsFree.PHONE_APP || !handsFree.isRinging) return false
        val done = if (positive) handsFree.answer(call.title.ifBlank { context.getString(R.string.phone_call) }) else handsFree.end()
        // Still ringing: the watch's phone system did nothing, so let the iPhone do it.
        if (done) handler.postDelayed({
            if (handsFree.isRinging && inbox.find(item.id)?.live == true) ancs.performAction(call.uid, positive)
        }, ANSWER_CHECK_MS)
        return done
    }

    /** The user swiped a notification away on the watch. */
    fun dismiss(id: Int) = handler.post {
        val item = inbox.find(id) ?: return@post
        val notification = item.notification
        // The negative action clears a notification, but declines a call: never do that implicitly.
        val clearable = notification.negativeLabel != null && !notification.isCall
        if (item.live && clearable && storage.settings.dismissOnPhone) ancs.performAction(notification.uid, positive = false)
        show(inbox.dismiss(id))
    }

    /** Never a call: its negative action would decline it. */
    fun clearNotifications() = handler.post {
        inbox.active.filter { it.live && it.notification.negativeLabel != null && !it.notification.isCall }.forEach { ancs.performAction(it.notification.uid, positive = false) }
    }

    fun permissionsChanged() = handler.post {
        link.start()
        health.permissionsChanged()
        sendStatus()
    }

    // LinkController.Host

    override var phoneAddress: String?
        get() = storage.phoneAddress
        set(value) {
            storage.phoneAddress = value
            update { it.copy(paired = isPaired) }
        }

    override var keysLost: Boolean
        get() = storage.keysLost
        set(value) { storage.keysLost = value }

    /** The link often comes back by itself: only what lasts is worth a notification. */
    private val keysLostAlert = Runnable { notifier.keysLost(true) }

    override fun onLinkChanged(state: LinkStateMachine.State, problem: LinkProblem?) {
        val changed = mutable.value.link != state || mutable.value.problem != problem
        update { it.copy(link = state, problem = problem, mtu = link.mtu) }
        if (changed) sendStatus()
        if (changed) {
            val lost = problem == LinkProblem.BOND_LOST && isPaired
            handler.removeCallbacks(keysLostAlert)
            if (lost && !state.isLinked) handler.postDelayed(keysLostAlert, KEYS_LOST_MS)
            if (!lost) notifier.keysLost(false)
        }
        val connected = state == LinkStateMachine.State.READY || state == LinkStateMachine.State.LIMITED
        // On its charger, the watch is not on a wrist.
        separation.update(connected, expected = !storage.separationAlert || problem == LinkProblem.BLUETOOTH_OFF || pluggedIn || !isPaired)
    }

    override fun onAncsReady() {
        handler.postDelayed(replayTimer, AncsSession.REPLAY_WINDOW_MS)
        // iOS may ignore a registration made right after connecting.
        handler.postDelayed(mediaRegistration, MEDIA_REGISTRATION_MS)
        handler.postDelayed(trackRefresh, MEDIA_REGISTRATION_MS)
        // Receiving notifications is success, except for a first pairing with the app, still to be approved.
        val current = mutable.value
        val awaitsApp = current.pairing == Pairing.WITH_APP && storage.trustedPeer == null
        if (current.pairing != Pairing.CLOSED && !awaitsApp && !channel.isEstablished && current.pairingCode == null) endPairing()
    }

    override fun onAncsReset() {
        handler.removeCallbacks(ancsTimer)
        handler.removeCallbacks(replayTimer)
        handler.removeCallbacks(mediaRegistration)
        handler.removeCallbacks(trackRefresh)
        ancs.reset()
        ams.reset()
        show(inbox.linkLost())
        update { it.copy(phoneBattery = null, phoneCharging = false) }
    }

    override fun onNotificationSource(value: ByteArray) {
        packetSeen()
        ancs.onNotificationSource(value)
    }

    override fun onDataSource(value: ByteArray) = ancs.onDataSource(value)

    override fun onControlPointRefused(command: ByteArray) {
        // A refused user action says nothing about the attribute request in progress.
        if (command.first().toInt() != ACTION_COMMAND) ancs.onControlPointError()
    }

    override fun onPhoneBattery(percent: Int) {
        update { it.copy(phoneBattery = percent) }
        // The app also knows whether it charges, and sends that by itself.
        if (!channel.isEstablished) checkPhoneBattery()
    }

    override fun onMediaUpdate(value: ByteArray) = ams.onEntityUpdate(value)
    override fun onMediaCommands(value: ByteArray) = ams.onCommands(value)
    override fun onMediaAttribute(entity: Int, attribute: Int, value: String) = ams.onAttribute(entity, attribute, value)

    // AmsClient.Listener

    override fun onNowPlaying(state: NowPlaying) {
        update { it.copy(media = state) }
        mediaControls.update(state)
    }

    override fun readAttribute(entity: Int, attribute: Int) {
        link.readMedia(entity, attribute)
    }

    override fun onTrackMayHaveChanged() {
        handler.removeCallbacks(trackRefresh)
        handler.postDelayed(trackRefresh, TRACK_REFRESH_MS)
    }

    override fun onAppChannel(open: Boolean) {
        channel.reset()
        reassembler.reset()
        health.onDisconnected()
        handler.removeCallbacks(ringTimer)
        update { it.copy(appConnected = false, pairingCode = null, ringingPhone = false, camera = null) }
        mutableFrame.value = null
    }

    override fun onFragment(fragment: ByteArray) {
        packetSeen()
        try {
            reassembler.feed(fragment)?.let { perform(channel.receive(it)) }
        } catch (e: WireException) {
            LinkLog.add("fragment dropped: ${e.message}")
        }
    }

    // AncsSession.Listener

    override fun writeControlPoint(command: ByteArray) = link.writeControlPoint(command)

    override fun scheduleTimeout(token: Int) {
        ancsTimeout = token
        handler.removeCallbacks(ancsTimer)
        handler.postDelayed(ancsTimer, AncsSession.REQUEST_TIMEOUT_MS)
    }

    override fun onNotification(notification: AncsNotification, updated: Boolean) {
        update { it.copy(received = it.received + 1) }
        show(inbox.post(notification, ::isBlocked).map(::quietened))
    }

    override fun onRemoved(uid: Long) = show(inbox.removed(uid))

    override fun onAppName(appId: String, name: String) {
        val renamed = inbox.rename(appId, name).filterIsInstance<InboxChange.Post>().map { it.item.id }
        update { it.copy(notifications = inbox.active) }
        // The name comes right after an app's first notification. Reposting at once would silence the
        // first one before Android has vibrated, and a call before its screen has opened.
        if (renamed.isNotEmpty()) handler.postDelayed({
            // Android drops what an app posts faster than a few times a second.
            renamed.forEachIndexed { index, id ->
                handler.postDelayed({
                    inbox.find(id)?.takeIf { !it.notification.isCall }?.let { notifier.apply(listOf(InboxChange.Post(it, alert = false)), storage.settings) }
                }, index * REPOST_MS)
            }
        }, RENAME_MS)
        // Names come one by one after each connection: once they have all come is enough.
        handler.removeCallbacks(appsTimer)
        handler.postDelayed(appsTimer, RENAME_MS)
    }

    override fun onBacklogDrained(complete: Boolean) {
        show(inbox.backlogDrained(complete))
        sendStatus()
    }

    // Secure channel

    private fun perform(events: List<ChannelEvent>): Unit = events.forEach { event ->
        when (event) {
            is ChannelEvent.Transmit -> if (event.packet.size <= Packet.MAX_SIZE) link.send { max -> fragmenter.split(event.packet, max) } else {
                LinkLog.add("a message was too long to be sent")
            }
            is ChannelEvent.ApprovalNeeded -> update { it.copy(pairingCode = event.code) }
            is ChannelEvent.Received -> onMessage(event.message)
            is ChannelEvent.Failed -> {
                LinkLog.add("secure channel failed: ${event.reason}")
                update { it.copy(appConnected = false, pairingCode = null) }
            }
            is ChannelEvent.Established -> {
                LinkLog.add("secure channel established (new=${event.newlyPaired})")
                if (event.newlyPaired) {
                    storage.trustedPeer = event.peerKey
                    sentApps = null
                    endPairing()
                }
                update { it.copy(appConnected = true, paired = true, pairingCode = null) }
                perform(channel.send(MessageType.DEVICE_INFO, watchInfo().encode()))
                battery?.let { perform(channel.send(MessageType.BATTERY, it.encode())) }
                sendKnownApps()
                sendStatus()
                sendHealthStatus()
                notes.onConnected()
                askedIcons.clear()
                awaitedIcon = null
                askForIcon()
                storage.ticked.forEach { perform(channel.send(MessageType.REMINDER_DONE, ByteWriter().string(it).toByteArray())) }
                storage.ticked = emptyList()
            }
        }
    }

    private fun onMessage(message: Message): Unit = try {
        when (message.type) {
            MessageType.PING -> perform(channel.send(MessageType.PONG, message.payload))
            MessageType.DEVICE_INFO -> DeviceInfo.decode(message.payload).let { info -> update { it.copy(phone = info) } }
            MessageType.BATTERY -> BatteryStatus.decode(message.payload).let { status ->
                val charging = status.state == BatteryStatus.State.CHARGING || status.state == BatteryStatus.State.FULL
                update { it.copy(phoneBattery = status.percent ?: it.phoneBattery, phoneCharging = charging) }
                checkPhoneBattery()
            }
            MessageType.NOTIFICATION_SETTINGS -> applySettings(NotificationSettings.decode(message.payload))
            MessageType.FIND_START -> notifier.ring(true)
            MessageType.FIND_STOP -> {
                notifier.ring(false)
                handler.removeCallbacks(ringTimer)
                update { it.copy(ringingPhone = false) }
            }
            MessageType.HEALTH_REQUEST -> health.onRequest(HealthKind.fromMask(ByteReader(message.payload).u32()))
            MessageType.HEALTH_ACK -> health.onAcknowledged(ByteReader(message.payload).u64())
            MessageType.AGENDA -> setAgenda(Agenda.decode(message.payload))
            MessageType.REMINDER_ADDED -> ByteReader(message.payload).u8().let { added -> update { it.copy(reminderAdded = added == 1) } }
            MessageType.HEALTH_SUMMARY -> {
                val summary = HealthSummary.decode(message.payload)
                if (summary != mutable.value.healthSummary) storage.healthSummary = summary
                update { it.copy(healthSummary = summary) }
            }
            MessageType.WATCH_FACE_SELECT -> changeFace(FaceStatus.selected(message.payload))
            MessageType.APP_ICON -> onIcon(AppIcon.decode(message.payload))
            MessageType.LISTS -> setLists(TaskList.decodeAll(message.payload))
            MessageType.QUIET -> setQuiet(storage.quiet.copy(phone = ByteReader(message.payload).u8() == 1))
            MessageType.SHOW_TEXT -> notifier.show(ShownText.decode(message.payload))
            MessageType.TIMER_START -> clock.startTimer(ByteReader(message.payload).u32().coerceIn(1, MAX_TIMER_SECONDS) * 1_000)
            MessageType.CLOCK -> {
                val verdict = ClockCheck.verdict(PhoneClock.decode(message.payload), System.currentTimeMillis(), ZoneId.systemDefault())
                if (verdict != mutable.value.time) notifier.wrongTime(verdict)
                update { it.copy(time = verdict) }
            }
            MessageType.HOME_ITEMS -> Home.decode(message.payload).let { home -> update { it.copy(home = home) } }
            MessageType.ROUTES -> {
                val routes = Route.decodeAll(message.payload)
                if (routes != mutable.value.routes) storage.routes = routes
                update { it.copy(routes = routes) }
            }
            MessageType.LOGIN_CODES -> {
                val codes = LoginCodes.decode(message.payload)
                if (codes != mutable.value.loginCodes) storage.loginCodes = codes
                update { it.copy(loginCodes = codes) }
            }
            MessageType.WATCH_REPORT_REQUEST -> sendReport()
            MessageType.CARDS -> {
                val cards = Cards.decode(message.payload)
                if (cards != mutable.value.cards) storage.cards = cards
                update { it.copy(cards = cards) }
            }
            MessageType.WEATHER -> {
                val weather = Weather.decode(message.payload)
                if (weather != mutable.value.weather) storage.weather = weather
                update { it.copy(weather = weather) }
            }
            MessageType.QUICK_REPLIES -> {
                storage.quickReplies = QuickReplies.decode(message.payload)
                update { it.copy(quickReplies = quickReplies()) }
            }
            MessageType.CAMERA_STATUS -> CameraStatus.decode(message.payload).let { status ->
                if (status.state == CameraStatus.State.UNAVAILABLE) mutableFrame.value = null
                update { it.copy(camera = status) }
            }
            MessageType.CAMERA_FRAME ->
                mutableFrame.value = BitmapFactory.decodeByteArray(message.payload, 0, message.payload.size) ?: throw WireException("not a picture")
            MessageType.MAIL_LIST -> MailList.decode(message.payload).let { mail ->
                handler.removeCallbacks(noMail)
                update { it.copy(mail = mail, mailLoading = false) }
            }
            MessageType.MAIL_TEXT -> MailText.decode(message.payload).let { text ->
                update { state -> state.copy(mailText = text, mail = state.mail.copy(mails = state.mail.mails.map { if (it.id == text.id && text.text != null) it.copy(unread = false) else it })) }
            }
            MessageType.MAIL_DONE -> onMailDone(MailDone.decode(message.payload))
            MessageType.ASSISTANTS -> Assistant.decodeAll(message.payload).let { assistants -> update { it.copy(assistants = assistants) } }
            MessageType.ASSISTANT_ANSWER -> answered(Answer.decode(message.payload))
            MessageType.VOICE_NOTE_REQUEST -> NoteTransfer.request(message.payload).let { (id, offset) -> notes.onRequest(id, offset) }
            MessageType.VOICE_NOTE_SAVED -> notes.onSaved(NoteTransfer.saved(message.payload))
            MessageType.UNPAIR -> erasePhone()
            else -> Unit // from a newer version
        }
    } catch (_: WireException) {
        LinkLog.add("message ${message.type} malformed")
    } catch (e: RuntimeException) { // notifications must go on whatever a message does
        LinkLog.add("message ${message.type} failed: ${e.javaClass.simpleName}")
    }

    private fun setAgenda(agenda: Agenda) {
        if (agenda == mutable.value.agenda) return
        storage.agenda = agenda
        update { it.copy(agenda = agenda) }
    }

    private fun applySettings(settings: NotificationSettings) {
        if (settings == mutable.value.settings) return
        storage.settings = settings
        update { it.copy(settings = settings) }
        show(inbox.applyFilter(::isBlocked))
        // Content may have to be hidden, or shown again, on what is already displayed.
        show(inbox.active.map { InboxChange.Post(it, alert = false) })
    }

    private fun erasePhone() {
        channel.reset()
        storage.forgetPhone()
        storage.keysLost = false
        health.clear()
        notes.clear()
        icons.clear()
        notifier.clear()
        separation.cancel()
        notifier.phoneBatteryLow(null)
        inbox.clearAll()
        ringer.stop()
        update {
            it.copy(
                paired = false, appConnected = false, phone = null, phoneBattery = null, received = 0, reply = null,
                notifications = emptyList(), history = emptyList(), settings = NotificationSettings(), agenda = Agenda(),
                favourites = emptyList(), contacts = Reading.None, recents = Reading.None, callProblem = null, healthSummary = null, weather = null, cards = emptyList(), loginCodes = emptyList(), home = Home(), routes = emptyList(), followed = null,
                quickReplies = quickReplies(), camera = null, assistants = emptyList(), talk = null, mail = MailList(), mailText = null, mailDone = null, mailLoading = false, written = null, mutedApps = emptyMap(), reminderAdded = null, lists = emptyList(), quiet = storage.quiet, time = ClockCheck.Verdict.RIGHT, icons = emptyMap(),
            )
        }
        link.restart()
    }

    private fun endPairing() {
        handler.removeCallbacks(pairingTimer)
        channel.pairingOpen = false
        update { it.copy(pairing = Pairing.CLOSED, pairingCode = null) }
        link.setPairing(Pairing.CLOSED)
    }

    private fun stopRingingPhone() {
        handler.removeCallbacks(ringTimer)
        if (!mutable.value.ringingPhone) return
        perform(channel.send(MessageType.FIND_STOP))
        update { it.copy(ringingPhone = false) }
    }

    private fun sendKnownApps() {
        if (!channel.isEstablished) return
        val apps = inbox.knownApps.map { (id, name) -> KnownApp(id, name) }.sortedBy { it.id }.take(MAX_KNOWN_APPS)
        if (apps == sentApps) return
        sentApps = apps
        perform(channel.send(MessageType.NOTIFICATION_APPS, KnownApp.encodeAll(apps)))
    }

    /** From the iPhone, which an empty [design] only asks. Wear OS takes a few seconds. */
    private fun changeFace(design: String) {
        val face = WatchFace(context)
        val wanted = FaceDesign.entries.firstOrNull { it.id == design }
        CoroutineScope(Dispatchers.IO).launch {
            val status = (if (wanted == null) face.status() else face.install(wanted)) ?: FaceStatus(FaceStatus.State.REFUSED, face.status()?.design.orEmpty())
            handler.post { if (channel.isEstablished) perform(channel.send(MessageType.WATCH_FACE, status.encode())) }
        }
    }

    private val askedIcons = mutableSetOf<String>()
    private var awaitedIcon: String? = null

    /** One after the other, so that other messages pass in between. An iPhone whose user does not want icons does not answer. */
    private fun askForIcon() {
        if (!channel.isEstablished || awaitedIcon != null) return
        val next = (inbox.active + inbox.history).map { it.notification.appId }.plus(inbox.knownApps.keys).firstOrNull { it !in askedIcons && icons[it] == null } ?: return
        askedIcons += next
        awaitedIcon = next
        perform(channel.send(MessageType.APP_ICON_REQUEST, AppIcon.request(next)))
    }

    private fun onIcon(icon: AppIcon) {
        if (icon.appId.isEmpty()) {
            icons.clear()
            askedIcons.clear()
            awaitedIcon = null
            return showIcons()
        }
        if (icon.image.isNotEmpty() && icons.add(icon.appId, icon.image)) {
            showIcons()
            notifier.iconChanged(inbox.active.filter { it.live && it.notification.appId == icon.appId && !it.notification.isCall }, storage.settings)
        }
        if (icon.appId == awaitedIcon) awaitedIcon = null
        askForIcon()
    }

    private fun showIcons() = update { state -> state.copy(icons = (inbox.active + inbox.history).map { it.notification.appId }.distinct().mapNotNull { id -> icons[id]?.let { id to it } }.toMap()) }

    private fun sendStatus() {
        if (!channel.isEstablished) return
        val current = mutable.value
        val notifications = when {
            !notifier.allowed -> LinkStatus.Notifications.NOT_ALLOWED_ON_WATCH
            current.link == LinkStateMachine.State.READY -> LinkStatus.Notifications.ACTIVE
            current.link == LinkStateMachine.State.LIMITED -> LinkStatus.Notifications.UNAVAILABLE
            else -> LinkStatus.Notifications.UNKNOWN
        }
        perform(channel.send(MessageType.LINK_STATUS, LinkStatus(notifications, current.received, link.mtu).encode()))
    }

    fun check() = WatchCheck.facts(context, mutable.value, handsFree.status, notifier.allowed)

    /** For the owner to read, or share, on the iPhone. */
    fun shareReport() = handler.post { sendReport() }

    private fun sendReport() {
        if (channel.isEstablished) perform(channel.send(MessageType.WATCH_REPORT, WatchCheck.report(context, check()).encode()))
    }

    private fun sendHealthStatus() {
        val status = mutable.value.health ?: return
        if (channel.isEstablished) perform(channel.send(MessageType.HEALTH_STATUS, status.encode()))
    }

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
            val status = BatteryStatus(
                percent = if (level >= 0 && scale > 0) (level * 100 / scale).coerceIn(0, 100) else null,
                state = when (intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)) {
                    BatteryManager.BATTERY_STATUS_CHARGING -> BatteryStatus.State.CHARGING
                    BatteryManager.BATTERY_STATUS_FULL -> BatteryStatus.State.FULL
                    BatteryManager.BATTERY_STATUS_DISCHARGING, BatteryManager.BATTERY_STATUS_NOT_CHARGING -> BatteryStatus.State.DISCHARGING
                    else -> BatteryStatus.State.UNKNOWN
                },
            )
            pluggedIn = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
            // The broadcast also fires for voltage and temperature.
            if (status == battery) return
            battery = status
            if (channel.isEstablished) perform(channel.send(MessageType.BATTERY, status.encode()))
        }
    }

    private val isPaired get() = storage.trustedPeer != null || storage.phoneAddress != null

    private fun isBlocked(appId: String) = storage.settings.let { !it.enabled || appId in it.blockedApps }

    private fun watchInfo() =
        DeviceInfo("${Build.MANUFACTURER} ${Build.MODEL}", "Android ${Build.VERSION.RELEASE}", BuildConfig.VERSION_NAME)

    private fun show(changes: List<InboxChange>) {
        // Known before the call screen opens, which closes itself when nothing rings.
        update { it.copy(notifications = inbox.active, history = inbox.history) }
        if (changes.any { it is InboxChange.Post && it.item.notification.appId !in mutable.value.icons }) {
            showIcons()
            askForIcon()
        }
        val call = changes.firstOrNull { it is InboxChange.Post && it.alert && it.item.notification.isCall } as InboxChange.Post?
        val asleep = call != null && notifier.allowed && (dreaming || !ringer.isScreenOn)
        val wakeIn = if (asleep) (FALL_ASLEEP_MS - if (dreaming) SystemClock.elapsedRealtime() - dreamingSinceMs else 0).coerceAtLeast(0) else 0
        changes.forEach { change ->
            when (change) {
                is InboxChange.Cancel -> ringer.stop(change.id)
                is InboxChange.Post -> when {
                    !change.item.live || !change.item.notification.isCall -> ringer.stop(change.item.id)
                    change.alert && notifier.allowed -> ringer.start(change.item.id, wakeIn)
                }
            }
        }
        if (!asleep) {
            // Wear OS also loses a call shown while the screen of a message closes.
            if (call == null || !notifier.allowed || !notifier.makeRoom()) return notifier.apply(changes, storage.settings)
            releaseHeld()
            held = changes
            handler.postDelayed(giveUp, CLOSING_MS)
            return
        }
        releaseHeld()
        held = changes
        handler.postDelayed(release, wakeIn + WAKE_UP_MS)
    }

    /**
     * Wear OS loses a call shown before it has left its ambient mode, which may take several seconds. So the call is
     * held back until then. Showing it early and again afterwards does not work: that takes the first one away.
     */
    private fun releaseUnlessDreaming() {
        if (dreaming) handler.postDelayed(giveUp, STILL_DREAMING_MS) else releaseHeld()
    }

    /** Shows what is still true of the changes held back. */
    private fun releaseHeld() {
        handler.removeCallbacks(release)
        handler.removeCallbacks(giveUp)
        val changes = held ?: return
        held = null
        notifier.apply(
            changes.mapNotNull { change ->
                if (change is InboxChange.Post) inbox.find(change.item.id)?.let { InboxChange.Post(it, change.alert) } else change
            },
            storage.settings,
        )
    }

    /** Only for Diagnostics: the screens must not be drawn again for each packet. */
    private fun packetSeen() {
        val now = System.currentTimeMillis()
        if (now - (mutable.value.lastPacketAtMs ?: 0) !in 0..PACKET_MS) update { it.copy(lastPacketAtMs = now) }
    }

    private fun update(change: (WatchState) -> WatchState) {
        mutable.value = change(mutable.value)
    }

    private companion object {
        const val PAIRING_WINDOW_MS = 180_000L
        const val READINGS_MS = 300_000L
        const val MAX_FAVOURITES = 20
        const val ACTION_COMMAND = 2
        const val ANSWER_CHECK_MS = 3_000L
        const val MEDIA_REGISTRATION_MS = 4_000L
        const val KEYS_LOST_MS = 20_000L
        const val RENAME_MS = 3_000L
        const val REPOST_MS = 250L
        const val PACKET_MS = 5_000L
        const val WAKE_UP_MS = 1_000L
        const val CLOSING_MS = 800L
        const val STILL_DREAMING_MS = 5_000L

        /** Woken while it goes to its ambient mode, Wear OS stays stuck for five seconds and loses the call. */
        const val FALL_ASLEEP_MS = 2_000L
        const val AWAKE_MS = 200L
        const val TRACK_REFRESH_MS = 700L
        const val MAX_KNOWN_APPS = 300
        const val MAX_TURNS = 8
        const val MAX_TIMER_SECONDS = 86_400L
        /** A little more than the iPhone waits for the service. */
        const val ANSWER_MS = 75_000L
    }
}
