package com.pradotec.wearsync.ui

import android.Manifest
import android.app.RemoteInput
import android.bluetooth.BluetoothManager
import android.content.ActivityNotFoundException
import android.os.Build
import android.text.format.DateFormat
import android.text.format.DateUtils
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.TransformingLazyColumnScope
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.ButtonColors
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.Card
import androidx.wear.compose.material3.ColorScheme
import androidx.wear.compose.material3.CompactButton
import androidx.wear.compose.material3.FilledTonalButton
import androidx.wear.compose.material3.FilledTonalIconButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.SwitchButton
import androidx.wear.compose.material3.Text
import androidx.wear.compose.navigation.SwipeDismissableNavHost
import androidx.wear.compose.navigation.composable
import androidx.wear.compose.navigation.rememberSwipeDismissableNavController
import androidx.wear.input.RemoteInputIntentHelper
import com.pradotec.wearsync.ActionReceiver
import com.pradotec.wearsync.BuildConfig
import com.pradotec.wearsync.HandsFree
import com.pradotec.wearsync.Notifier
import com.pradotec.wearsync.R
import com.pradotec.wearsync.ReminderTime
import com.pradotec.wearsync.WatchCheck
import com.pradotec.wearsync.WatchCore
import com.pradotec.wearsync.WatchState
import com.pradotec.wearsync.ancs.Category
import com.pradotec.wearsync.ancs.InboxItem
import com.pradotec.wearsync.bluetooth.LinkLog
import com.pradotec.wearsync.bluetooth.LinkProblem
import com.pradotec.wearsync.bluetooth.LinkStateMachine
import com.pradotec.wearsync.bluetooth.Pairing
import com.pradotec.wearsync.health.HealthSync
import com.pradotec.wearsync.health.WorkoutChoice
import com.pradotec.wearsync.media.NowPlaying
import com.pradotec.wearsync.media.RemoteCommand
import com.pradotec.wearsync.messages.Messaging
import com.pradotec.wearsync.protocol.AgendaItem
import com.pradotec.wearsync.protocol.HealthKind
import com.pradotec.wearsync.protocol.SleepSource
import com.pradotec.wearsync.protocol.Home
import com.pradotec.wearsync.protocol.MailList
import com.pradotec.wearsync.protocol.WatchReport
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Date
import kotlinx.coroutines.delay

internal object Route {
    const val HOME = "home"
    const val NOTIFICATIONS = "notifications"
    const val NOTIFICATION = "notification"
    const val PAIRING = "pairing"
    const val HEALTH = "health"
    const val HEALTH_SYNC = "healthSync"
    const val MUSIC = "music"
    const val CALLS = "calls"
    const val CONTACTS = "contacts"
    const val RECENTS = "recents"
    const val KEYPAD = "keypad"
    const val CALLEE = "callee"
    const val AGENDA = "agenda"
    const val ACTIVITY = "activity"
    const val GOALS = "goals"
    const val WORKOUT = "workout"
    const val BREATHE = "breathe"
    const val REMINDERS = "reminders"
    const val CAMERA = "camera"
    const val HEART = "heart"
    const val HISTORY = "history"
    const val WEATHER = "weather"
    const val CHECK = "check"
    const val CARDS = "cards"
    const val CARD = "card"
    const val LOGIN_CODES = "loginCodes"
    const val ROUTES = "routes"
    const val HOME_CONTROL = "homeControl"
    const val PAST_WORKOUT = "pastWorkout"
    const val NEW_REMINDER = "newReminder"
    const val SETTINGS = "settings"
    const val DIAGNOSTICS = "diagnostics"
    const val NOTES = "notes"
    const val NOTE = "note"
    const val FITNESS = "fitness"
    const val TOOLS = "tools"
    const val CLOCK = "clock"
    const val LISTS = "lists"
    const val TASKS = "tasks"
    const val WATER = "water"
    const val COMPASS = "compass"
    const val FACE = "face"
    const val FIND = "find"
    const val TIMERS = "timers"
    const val ALARMS = "alarms"
    const val ALARM = "alarm"
    const val STOPWATCH = "stopwatch"
    const val WORLD = "world"
    const val CITIES = "cities"
    const val FLASHLIGHT = "flashlight"
    const val CALCULATOR = "calculator"
    const val REMOTE = "remote"
    const val ASSISTANTS = "assistants"
    const val TALK = "talk"
    const val MAILS = "mails"
    const val MAIL = "mail"
    const val REMOTE_PAD = "remotePad"
}

@Composable
fun WatchApp(
    core: WatchCore,
    missingPermissions: List<String>,
    onRequestPermissions: () -> Unit,
    missingHealth: List<String>,
    onRequestHealth: () -> Unit,
    onStartWorkout: (WorkoutChoice) -> Unit,
    openScreen: String?,
    onScreenOpened: () -> Unit,
    heartAllowed: Boolean,
    callsAllowed: Boolean,
    onRequestCalls: () -> Unit,
    openItem: Int?,
    onItemOpened: () -> Unit,
) {
    val state by core.state.collectAsStateWithLifecycle()
    val navigation = rememberSwipeDismissableNavController()
    val mayRing = Manifest.permission.POST_NOTIFICATIONS !in missingPermissions

    LaunchedEffect(openItem) {
        openItem?.let { navigation.navigate("${Route.NOTIFICATION}/$it") { popUpTo(Route.HOME) } }
        onItemOpened()
    }
    LaunchedEffect(openScreen) {
        openScreen?.let { navigation.navigate(it) { popUpTo(Route.HOME); launchSingleTop = true } }
        onScreenOpened()
    }
    LaunchedEffect(state.pairingCode) {
        if (state.pairingCode != null) navigation.navigate(Route.PAIRING) { launchSingleTop = true }
    }

    // Not in the route: names and numbers do not belong in saved navigation.
    var callee by remember { mutableStateOf<Callee?>(null) }
    val openCallee = { chosen: Callee ->
        callee = chosen
        core.clearCallProblem()
        navigation.navigate(Route.CALLEE)
    }

    AppScaffold {
        SwipeDismissableNavHost(navigation, startDestination = Route.HOME) {
            composable(Route.HOME) {
                val workout by core.health.workouts.state.collectAsStateWithLifecycle()
                HomeScreen(state, workout, core, missingPermissions.isNotEmpty(), onRequestPermissions, navigation::navigate)
            }
            composable(Route.NOTIFICATIONS) {
                NotificationsScreen(state, core) { navigation.navigate("${Route.NOTIFICATION}/$it") }
            }
            composable("${Route.NOTIFICATION}/{id}") { entry ->
                val id = entry.arguments?.getString("id")?.toIntOrNull()
                NotificationScreen((state.notifications + state.history).firstOrNull { it.id == id }, state, core, { navigation.navigate(Route.RECENTS) }) { navigation.popBackStack() }
            }
            composable(Route.PAIRING) { PairingScreen(state, core) { navigation.popBackStack() } }
            composable(Route.HEALTH) { HealthScreen(state, missingHealth.isNotEmpty(), core, navigation::navigate) }
            composable(Route.BREATHE) { BreatheScreen(core) }
            composable(Route.REMINDERS) { RemindersScreen(state, core) }
            composable(Route.HEART) { HeartScreen(heartAllowed) { navigation.navigate(Route.HEALTH_SYNC) } }
            composable(Route.NEW_REMINDER) { NewReminderScreen(state, core) }
            composable(Route.CAMERA) { CameraScreen(state, core) }
            composable(Route.HEALTH_SYNC) { HealthSyncScreen(state, missingHealth, onRequestHealth) }
            composable(Route.MUSIC) { MusicScreen(state, core) }
            composable(Route.AGENDA) { AgendaScreen(state, core) { navigation.navigate(Route.NEW_REMINDER) } }
            composable(Route.CARDS) { CardsScreen(state) { navigation.navigate("${Route.CARD}/$it") } }
            composable("${Route.CARD}/{index}") { entry -> CardScreen(entry.arguments?.getString("index")?.toIntOrNull()?.let(state.cards::getOrNull)) }
            composable(Route.HOME_CONTROL) { HomeControlScreen(state, core) }
            composable(Route.LOGIN_CODES) { LoginCodesScreen(state) }
            composable(Route.CHECK) { CheckScreen(state, core) }
            composable(Route.WEATHER) { WeatherScreen(state, core) }
            composable(Route.ACTIVITY) { ActivityScreen(state, navigation::navigate) }
            composable(Route.HISTORY) { HistoryScreen(state) { navigation.navigate("${Route.PAST_WORKOUT}/$it") } }
            composable("${Route.PAST_WORKOUT}/{start}") { entry ->
                PastWorkoutScreen(state.activityHistory.workouts.firstOrNull { it.startMs == entry.arguments?.getString("start")?.toLongOrNull() })
            }
            composable(Route.ROUTES) { RoutesScreen(state, core) { navigation.popBackStack() } }
            composable(Route.GOALS) { GoalsScreen(state.goals, core) }
            composable(Route.WORKOUT) { WorkoutScreen(state.goals, state, core, { navigation.navigate(Route.ROUTES) }, onStartWorkout) { navigation.popBackStack() } }
            composable(Route.CALLS) { CallsScreen(state, callsAllowed, core, onRequestCalls, navigation::navigate, openCallee) }
            composable(Route.CONTACTS) { ContactsScreen(state.contacts, core, openCallee) }
            composable(Route.RECENTS) { RecentsScreen(state.recents, core, openCallee) }
            composable(Route.KEYPAD) { KeypadScreen(state.callProblem, core) }
            composable(Route.CALLEE) { CalleeScreen(callee, state, core) }
            composable(Route.SETTINGS) { SettingsScreen(state, core, navigation::navigate) }
            composable(Route.DIAGNOSTICS) { DiagnosticsScreen(state) }
            composable(Route.MAILS) { MailsScreen(state, core) { navigation.navigate("${Route.MAIL}/$it") } }
            composable("${Route.MAIL}/{id}") { entry -> MailScreen(entry.arguments?.getString("id"), state, core) { navigation.popBackStack() } }
            composable(Route.ASSISTANTS) { AssistantsScreen(state) { navigation.navigate("${Route.TALK}/$it") } }
            composable("${Route.TALK}/{code}") { entry -> TalkScreen(entry.arguments?.getString("code")?.toIntOrNull(), state, core) }
            composable(Route.FITNESS) { FitnessScreen(navigation::navigate) }
            composable(Route.LISTS) { ListsScreen(state) { navigation.navigate("${Route.TASKS}/$it") } }
            composable("${Route.TASKS}/{index}") { TasksScreen(it.arguments?.getString("index")?.toIntOrNull(), state, core) }
            composable(Route.WATER) { WaterScreen(state, core) }
            composable(Route.FIND) { FindScreen(state, core) }
            composable(Route.FACE) { FaceScreen() }
            composable(Route.COMPASS) { CompassScreen(state, core) }
            composable(Route.CLOCK) { ClockScreen(state.clock, navigation::navigate) }
            composable(Route.TIMERS) { TimersScreen(state.clock, core.clock, mayRing, onRequestPermissions) }
            composable(Route.ALARMS) { AlarmsScreen(state.clock, core.clock, mayRing, onRequestPermissions) { navigation.navigate("${Route.ALARM}/$it") } }
            composable("${Route.ALARM}/{id}") { entry ->
                val id = entry.arguments?.getString("id")?.toIntOrNull()
                AlarmScreen(state.clock.alarms.firstOrNull { it.id == id }, core.clock) { navigation.popBackStack() }
            }
            composable(Route.STOPWATCH) { StopwatchScreen(state.clock, core.clock) }
            composable(Route.WORLD) { WorldClockScreen(state.clock) { navigation.navigate(Route.CITIES) } }
            composable(Route.CITIES) { CitiesScreen(state.clock, core.clock) }
            composable(Route.FLASHLIGHT) { FlashlightScreen() }
            composable(Route.CALCULATOR) { CalculatorScreen() }
            composable(Route.TOOLS) { ToolsScreen(state, core, navigation::navigate) }
            composable(Route.REMOTE) { RemoteScreen(core) { navigation.navigate(Route.REMOTE_PAD) } }
            composable(Route.REMOTE_PAD) { RemotePadScreen(core) { navigation.popBackStack() } }
            composable(Route.NOTES) { NotesScreen(state, core) { navigation.navigate("${Route.NOTE}/$it") } }
            composable("${Route.NOTE}/{id}") { entry ->
                val id = entry.arguments?.getString("id")?.toLongOrNull()
                NoteScreen(state.notes.notes.firstOrNull { it.id == id }, state, core) { navigation.popBackStack() }
            }
        }
    }
}

@Composable
private fun PairingScreen(state: WatchState, core: WatchCore, close: () -> Unit) {
    // Remember that pairing was under way, to leave the screen when it ends.
    LaunchedEffect(state.pairing, state.pairingCode, state.appConnected) {
        if (state.pairing == Pairing.CLOSED && state.pairingCode == null && state.appConnected) close()
    }
    ListScreen(R.string.pair_iphone) {
        val code = state.pairingCode
        if (code != null) {
            note(R.string.same_code)
            item {
                Text(
                    "${code.take(3)} ${code.drop(3)}",
                    Modifier.fillMaxWidth().semantics { contentDescription = code.toList().joinToString(" ") },
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.displayMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            action(R.string.yes_pair, primary = true) { core.answerPairing(true) }
            action(R.string.no) { core.answerPairing(false) }
        } else if (state.pairing != Pairing.CLOSED) {
            if (state.pairing == Pairing.WITH_APP) {
                note(R.string.pair_with_app)
            } else {
                note(R.string.pair_without_app)
            }
            if (state.link != LinkStateMachine.State.ADVERTISING) note(status(state))
            help(state)?.let { note(it) }
            if (state.pairing == Pairing.WITH_APP) {
                action(R.string.no_iphone_app) { core.startPairing(Pairing.WITHOUT_APP) }
                note(R.string.without_app_limits)
            }
            action(R.string.cancel) {
                core.cancelPairing()
                close()
            }
        } else if (state.link == LinkStateMachine.State.READY) {
            note(R.string.pairing_works)
            action(R.string.done, primary = true, onClick = close)
        } else {
            note(R.string.pairing_closed)
            action(R.string.start_again, primary = true) { core.startPairing(Pairing.WITH_APP) }
        }
    }
}

/** Opens the watch's own screen to speak, type or choose a text. Blank answers are ignored. */
@Composable
internal fun rememberTextInput(label: String, choices: List<String> = emptyList(), onText: (String) -> Unit): () -> Unit {
    val writer = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { answer ->
        val text = answer.data?.let(RemoteInput::getResultsFromIntent)?.getCharSequence(ActionReceiver.KEY_TEXT)?.toString()?.trim()
        if (!text.isNullOrEmpty()) onText(text)
    }
    return {
        val intent = RemoteInputIntentHelper.createActionRemoteInputIntent()
        val input = RemoteInput.Builder(ActionReceiver.KEY_TEXT).setLabel(label).setChoices(choices.ifEmpty { null }?.toTypedArray()).build()
        RemoteInputIntentHelper.putRemoteInputsExtra(intent, listOf(input))
        try {
            writer.launch(intent)
        } catch (_: ActivityNotFoundException) {
            LinkLog.add("this watch has no text input screen")
        }
    }
}

@Composable
private fun NewReminderScreen(state: WatchState, core: WatchCore) {
    var title by rememberSaveable { mutableStateOf("") }
    var sent by rememberSaveable { mutableStateOf(false) }
    val ask = rememberTextInput(stringResource(R.string.add_reminder)) { title = it; sent = false }
    ListScreen(R.string.add_reminder) {
        if (title.isEmpty()) return@ListScreen action(R.string.speak_or_type, primary = true, onClick = ask)
        item { Text(title, Modifier.fillMaxWidth(), textAlign = TextAlign.Center, style = MaterialTheme.typography.titleMedium) }
        if (!sent) {
            val now = System.currentTimeMillis()
            ReminderTime.entries.forEach { time ->
                time.at(now, ZoneId.systemDefault())?.let { due -> action(label(time)) { core.addReminder(title, due); sent = true } }
            }
            return@ListScreen
        }
        note(when (state.reminderAdded) {
            null -> R.string.reminder_sending
            true -> R.string.reminder_added
            false -> R.string.reminder_failed
        })
        action(R.string.add_another, onClick = ask)
    }
}

@StringRes
private fun label(time: ReminderTime): Int = when (time) {
    ReminderTime.IN_AN_HOUR -> R.string.in_an_hour
    ReminderTime.TONIGHT -> R.string.tonight
    ReminderTime.TOMORROW -> R.string.tomorrow_morning
    ReminderTime.NO_DATE -> R.string.no_date
}

@Composable
private fun HealthSyncScreen(state: WatchState, missing: List<String>, onRequest: () -> Unit) = ListScreen(R.string.health_sync) {
    note(R.string.health_intro)
    if (missing.isNotEmpty()) {
        val background = missing == listOf(HealthSync.BACKGROUND_PERMISSION)
        action(if (background) R.string.allow_always else R.string.allow_health, primary = true, onClick = onRequest)
        if (background) note(R.string.always_reason)
    }
    val health = state.health ?: return@ListScreen note(R.string.health_checking)
    items(HealthKind.entries - HealthKind.RECORDED_WORKOUT) { kind ->
        val text = when (kind) {
            in health.permitted -> if (kind == HealthKind.SLEEP) sleepSource(health.sleep) else R.string.health_on
            in health.available -> R.string.health_denied
            else -> R.string.health_absent
        }
        Text(stringResource(R.string.health_line, stringResource(label(kind)), stringResource(text)), bare().padding(horizontal = 10.dp), style = MaterialTheme.typography.bodySmall)
    }
    if (health.pending == 0) note(R.string.nothing_pending) else note { stringResource(R.string.health_pending, health.pending) }
}

@StringRes
private fun sleepSource(source: SleepSource): Int = when (source) {
    SleepSource.SESSIONS -> R.string.sleep_sessions
    SleepSource.SYSTEM_STATE -> R.string.sleep_state
    SleepSource.NONE -> R.string.sleep_none
}

@StringRes
private fun label(kind: HealthKind): Int = when (kind) {
    HealthKind.HEART_RATE -> R.string.heart_rate
    HealthKind.STEPS -> R.string.steps
    HealthKind.DISTANCE -> R.string.distance
    HealthKind.FLOORS -> R.string.floors
    HealthKind.ACTIVE_ENERGY -> R.string.active_energy
    HealthKind.RESTING_HEART_RATE -> R.string.resting_heart_rate
    HealthKind.OXYGEN_SATURATION -> R.string.blood_oxygen
    HealthKind.VO2_MAX -> R.string.vo2_max
    HealthKind.RESPIRATORY_RATE -> R.string.respiratory_rate
    HealthKind.MINDFULNESS -> R.string.breathe
    HealthKind.WATER -> R.string.water
    HealthKind.SLEEP -> R.string.sleep
    HealthKind.WORKOUT, HealthKind.RECORDED_WORKOUT -> R.string.workouts
}

@Composable
private fun AgendaScreen(state: WatchState, core: WatchCore, add: () -> Unit) {
    val context = LocalContext.current
    val now by produceState(System.currentTimeMillis()) {
        while (true) {
            delay(30_000)
            value = System.currentTimeMillis()
        }
    }
    // What began before today is still going on, or still to do.
    val days = state.agenda.current(now).groupBy { startOfDay(maxOf(it.startMs, now)) }.toSortedMap()
    ListScreen(R.string.agenda) {
        if (days.isEmpty()) empty(R.drawable.ic_calendar, R.string.nothing_planned) { if (state.phone == null) stringResource(R.string.agenda_needs_app) else stringResource(R.string.agenda_week) }
        if (state.appConnected) action(R.string.add_reminder, icon = R.drawable.ic_plus, onClick = add)
        days.forEach { (day, items) ->
            header(DateUtils.formatDateTime(context, day, DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_ALL))
            items(items) { AgendaCard(bare(), it, now, if (it.reminder && state.appConnected) ({ core.completeReminder(it.id) }) else null) }
        }
    }
}

@Composable
private fun AgendaCard(modifier: Modifier, item: AgendaItem, now: Long, complete: (() -> Unit)?) {
    val context = LocalContext.current
    // Without a time, a reminder is for the whole day.
    val late = if (item.allDay) LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli() else now
    val hours = when {
        item.reminder && item.startMs < late -> stringResource(R.string.overdue)
        item.allDay -> stringResource(R.string.all_day)
        item.reminder -> DateFormat.getTimeFormat(context).format(item.startMs)
        else -> DateUtils.formatDateRange(context, item.startMs, item.endMs, DateUtils.FORMAT_SHOW_TIME)
    }
    Column(modifier.background(MaterialTheme.colorScheme.surfaceContainer, MaterialTheme.shapes.large).padding(14.dp)) {
        Text(hours, style = MaterialTheme.typography.labelSmall, color = if (item.reminder && item.startMs < late) Orange else MaterialTheme.colorScheme.primaryDim)
        Text(item.title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
        if (item.location.isNotBlank()) Text(item.location, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (complete != null) CompactButton(complete, colors = ButtonDefaults.filledTonalButtonColors()) { Text(stringResource(R.string.reminder_done)) }
    }
}

private fun startOfDay(atMs: Long): Long =
    Instant.ofEpochMilli(atMs).atZone(ZoneId.systemDefault()).toLocalDate().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()

@Composable
private fun SettingsScreen(state: WatchState, core: WatchCore, open: (String) -> Unit) {
    var asking by remember { mutableStateOf(false) }
    ListScreen(R.string.settings) {
        quiet(state, core)
        toggle(state.separationAlert, R.string.separation_alert, R.string.separation_detail, change = core::setSeparationAlert)
        toggle(state.batteryAlert, R.string.battery_alert, R.string.battery_alert_detail, change = core::setBatteryAlert)
        action(R.string.watch_face, icon = R.drawable.ic_clock) { open(Route.FACE) }
        action(R.string.check) { open(Route.CHECK) }
        header("iPhone")
        if (state.paired) action(R.string.reconnect) { core.reconnect() }
        action(if (state.paired) R.string.pair_another else R.string.pair_iphone) {
            core.startPairing(Pairing.WITH_APP)
            open(Route.PAIRING)
        }
        if (state.paired) action(R.string.forget_iphone, danger = true) { asking = true }
        note(R.string.settings_on_iphone)
        action(R.string.diagnostics) { open(Route.DIAGNOSTICS) }
        note { "WearSync ${BuildConfig.VERSION_NAME}" }
    }
    Confirm(asking, R.string.forget_question, R.string.forget_detail, { asking = false }) { core.forgetPhone() }
}

/** Again each time something changes. */
@Composable
private fun CheckScreen(state: WatchState, core: WatchCore) {
    val verdicts = remember(state) { WatchCheck.verdicts(core.check()) }
    LaunchedEffect(verdicts) { core.shareReport() }
    ListScreen(R.string.check) {
        note(R.string.check_intro)
        items(verdicts) { verdict ->
            val (symbol, color) = when (verdict.grade) {
                WatchReport.Grade.GOOD -> "✓" to Color(0xFF3DDC97)
                WatchReport.Grade.PARTIAL -> "!" to Color(0xFFFF9F43)
                WatchReport.Grade.MISSING -> "✕" to MaterialTheme.colorScheme.error
                WatchReport.Grade.UNKNOWN -> "?" to MaterialTheme.colorScheme.onSurfaceVariant
            }
            Column(bare().padding(horizontal = 12.dp, vertical = 5.dp).semantics(mergeDescendants = true) {}, horizontalAlignment = Alignment.CenterHorizontally) {
                Text("$symbol ${stringResource(verdict.title)}", color = color, textAlign = TextAlign.Center, style = MaterialTheme.typography.titleSmall)
                Text(stringResource(verdict.text), textAlign = TextAlign.Center, style = MaterialTheme.typography.bodySmall)
            }
        }
        if (state.appConnected) note(R.string.check_shared)
    }
}

@Composable
private fun DiagnosticsScreen(state: WatchState) {
    val context = LocalContext.current
    val log by LinkLog.entries.collectAsStateWithLifecycle()
    val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
    val facts = listOf(
        "State" to state.link.name,
        "Problem" to (state.problem?.name ?: "none"),
        "iPhone app" to if (state.appConnected) "secure channel open" else "not connected",
        "MTU" to if (state.mtu > 0) "${state.mtu}" else "-",
        "Received" to "${state.received}",
        "Last packet" to (state.lastPacketAtMs?.let(::time) ?: "-"),
        "Model" to "${Build.MANUFACTURER} ${Build.MODEL} (${Build.DEVICE})",
        "Android" to "${Build.VERSION.RELEASE}, API ${Build.VERSION.SDK_INT}",
        "Can advertise" to "${adapter?.isMultipleAdvertisementSupported}",
        "LE 2M PHY" to "${adapter?.isLe2MPhySupported}",
        "Extended advertising" to "${adapter?.isLeExtendedAdvertisingSupported}",
    )
    ListScreen(R.string.diagnostics) {
        items(facts) { (name, value) -> Text("$name: $value", bare().padding(horizontal = 10.dp), style = MaterialTheme.typography.bodySmall) }
        header(R.string.events)
        items(log.reversed()) { Text("${time(it.atMs)} ${it.text}", bare().padding(horizontal = 10.dp), style = MaterialTheme.typography.bodyExtraSmall) }
    }
}

private fun time(atMs: Long): String = DateFormat.format("HH:mm:ss", Date(atMs)).toString()
