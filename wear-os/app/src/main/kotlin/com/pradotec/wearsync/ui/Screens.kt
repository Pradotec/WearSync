package com.pradotec.wearsync.ui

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

private val ElectricBlue = Color(0xFF1E90FF)

@Composable
fun WearSyncTheme(content: @Composable () -> Unit) = MaterialTheme(
    colorScheme = ColorScheme(
        primary = ElectricBlue,
        onPrimary = Color(0xFF00111F),
        primaryContainer = Color(0xFF0B3A66),
        onPrimaryContainer = Color(0xFFD5EAFF),
        surfaceContainer = Color(0xFF141A24),
        background = Color.Black,
    ),
    content = content,
)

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

    LaunchedEffect(openItem) {
        openItem?.let { navigation.navigate("${Route.NOTIFICATION}/$it") }
        onItemOpened()
    }
    LaunchedEffect(openScreen) {
        openScreen?.let { navigation.navigate(it) { launchSingleTop = true } }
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
                HomeScreen(state, core, missingPermissions.isNotEmpty(), onRequestPermissions, navigation::navigate)
            }
            composable(Route.NOTIFICATIONS) {
                NotificationsScreen(state) { navigation.navigate("${Route.NOTIFICATION}/$it") }
            }
            composable("${Route.NOTIFICATION}/{id}") { entry ->
                val id = entry.arguments?.getString("id")?.toIntOrNull()
                NotificationScreen((state.notifications + state.history).firstOrNull { it.id == id }, state, core, { navigation.navigate(Route.RECENTS) }) { navigation.popBackStack() }
            }
            composable(Route.PAIRING) { PairingScreen(state, core) { navigation.popBackStack() } }
            composable(Route.HEALTH) { HealthScreen(state, missingHealth.isNotEmpty(), core, navigation::navigate) }
            composable(Route.BREATHE) { BreatheScreen() }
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
internal fun ListScreen(@StringRes title: Int, content: TransformingLazyColumnScope.() -> Unit) = ListScreen(stringResource(title), content)

@Composable
internal fun ListScreen(title: String, content: TransformingLazyColumnScope.() -> Unit) {
    val list = rememberTransformingLazyColumnState()
    ScreenScaffold(scrollState = list) { padding ->
        TransformingLazyColumn(state = list, contentPadding = padding) {
            item { ListHeader { Text(title) } }
            content()
        }
    }
}

internal fun TransformingLazyColumnScope.note(@StringRes text: Int) = note { stringResource(text) }

internal fun TransformingLazyColumnScope.note(text: @Composable () -> String) = item {
    Text(
        text(),
        modifier = Modifier.fillMaxWidth(),
        textAlign = TextAlign.Center,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

internal fun TransformingLazyColumnScope.action(
    @StringRes label: Int,
    detail: (@Composable () -> String)? = null,
    primary: Boolean = false,
    onClick: () -> Unit,
) = action({ stringResource(label) }, detail, primary, onClick)

internal fun TransformingLazyColumnScope.action(
    label: @Composable () -> String,
    detail: (@Composable () -> String)? = null,
    primary: Boolean = false,
    onClick: () -> Unit,
) = item {
    // Centred: the round edge cuts the beginning of a label at the bottom of the screen.
    val secondary: (@Composable androidx.compose.foundation.layout.RowScope.() -> Unit)? = detail?.let { { CentredText(it()) } }
    if (primary) {
        Button(onClick, Modifier.fillMaxWidth(), secondaryLabel = secondary) { CentredText(label()) }
    } else {
        FilledTonalButton(onClick, Modifier.fillMaxWidth(), secondaryLabel = secondary) { CentredText(label()) }
    }
}

@Composable
private fun CentredText(text: String) = Text(text, Modifier.fillMaxWidth(), textAlign = TextAlign.Center)

@Composable
private fun HomeScreen(state: WatchState, core: WatchCore, permissionsMissing: Boolean, onRequestPermissions: () -> Unit, open: (String) -> Unit) =
    ListScreen("WearSync") {
        item {
            Text(
                stringResource(status(state)),
                Modifier.fillMaxWidth(),
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.titleMedium,
                color = if (state.link == LinkStateMachine.State.READY) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            )
        }
        state.phoneBattery?.let { level ->
            note { stringResource(if (state.phoneCharging) R.string.phone_charging else R.string.phone_battery, level) }
        }
        if (permissionsMissing) {
            note(R.string.needs_access)
            action(R.string.allow, primary = true, onClick = onRequestPermissions)
        } else {
            help(state)?.let { note(it) }
        }
        // Notifications may be refused: the rest works without them.
        if (!state.paired && state.problem != LinkProblem.PERMISSION_MISSING) action(R.string.pair_iphone, primary = !permissionsMissing) {
            core.startPairing(Pairing.WITH_APP)
            open(Route.PAIRING)
        }
        if (state.paired) {
            action(R.string.notifications, detail = { stringResource(R.string.on_iphone, state.notifications.size) }) { open(Route.NOTIFICATIONS) }
            action(R.string.agenda, detail = nextTitle(state)?.let { title -> { title } }) { open(Route.AGENDA) }
            action(R.string.weather, detail = state.weather?.takeIf { it.isFresh(System.currentTimeMillis()) }?.let { { "${degrees(it.temperature)} · ${stringResource(sky(it.code))}" } }) { open(Route.WEATHER) }
            action(R.string.cards) { open(Route.CARDS) }
            if (state.mail.state != MailList.State.NOT_SET_UP) action(R.string.mail, detail = state.mail.mails.count { it.unread }.takeIf { it > 0 }?.let { unread -> { stringResource(R.string.mail_unread, unread) } }) { open(Route.MAILS) }
            if (state.assistants.isNotEmpty()) action(R.string.assistant) { open(state.assistants.singleOrNull()?.let { "${Route.TALK}/${it.code}" } ?: Route.ASSISTANTS) }
            if (state.home.status != Home.Status.OFF) action(R.string.home) { open(Route.HOME_CONTROL) }
            if (state.loginCodes.isNotEmpty()) action(R.string.login_codes) { open(Route.LOGIN_CODES) }
            action(R.string.music, detail = state.media.title.ifBlank { null }?.let { title -> { title } }) { open(Route.MUSIC) }
            action(R.string.calls) { open(Route.CALLS) }
            action(R.string.new_message) { open(Route.CONTACTS) }
            if (state.appConnected) {
                action(R.string.camera) { open(Route.CAMERA) }
                action(if (state.ringingPhone) R.string.stop_ringing else R.string.find_iphone) { core.ringPhone(!state.ringingPhone) }
            }
        }
        action(R.string.activity, detail = { stringResource(R.string.steps_today, state.day.on(LocalDate.now()).steps) }) { open(Route.ACTIVITY) }
        action(R.string.workout) { open(Route.WORKOUT) }
        action(R.string.health) { open(Route.HEALTH) }
        action(R.string.voice_notes) { open(Route.NOTES) }
        action(R.string.computer) { open(Route.REMOTE) }
        action(R.string.settings) { open(Route.SETTINGS) }
    }

@StringRes
private fun status(state: WatchState): Int = when (state.link) {
    LinkStateMachine.State.READY -> R.string.connected
    LinkStateMachine.State.LIMITED -> R.string.connected_limited
    LinkStateMachine.State.STOPPED -> R.string.not_running
    LinkStateMachine.State.UNAVAILABLE -> R.string.bluetooth_unavailable
    LinkStateMachine.State.ADVERTISING -> if (state.paired) R.string.looking else R.string.not_paired
    LinkStateMachine.State.RECOVERING -> R.string.retrying
    else -> R.string.connecting
}

@StringRes
private fun help(state: WatchState): Int? = when (state.problem) {
    LinkProblem.BLUETOOTH_OFF -> R.string.help_bluetooth_off
    LinkProblem.PERMISSION_MISSING -> R.string.help_permission
    LinkProblem.ADVERTISING_UNSUPPORTED -> R.string.help_advertising
    LinkProblem.BONDING_FAILED -> R.string.help_bonding
    LinkProblem.BOND_LOST -> R.string.help_bond_lost
    LinkProblem.NOTIFICATIONS_NOT_SHARED -> R.string.help_not_shared
    LinkProblem.SETUP_FAILED -> R.string.help_setup
    null -> null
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

@Composable
private fun NotificationsScreen(state: WatchState, open: (Int) -> Unit) = ListScreen(R.string.notifications) {
    if (state.notifications.isEmpty()) note(R.string.no_notifications)
    items(state.notifications, key = { it.id }) { NotificationCard(it, state.settings.hideContent) { open(it.id) } }
    if (state.history.isNotEmpty()) {
        item { ListHeader { Text(stringResource(R.string.earlier)) } }
        items(state.history, key = { "past-${it.id}" }) { NotificationCard(it, state.settings.hideContent) { open(it.id) } }
    }
}

@Composable
private fun NotificationCard(item: InboxItem, hidden: Boolean, onClick: () -> Unit) = Card(onClick, Modifier.fillMaxWidth()) {
    Text(item.appName, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary, maxLines = 1)
    if (!hidden) {
        Text(item.notification.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(item.notification.message, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
    Text(time(item.receivedAtMs), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun NotificationScreen(item: InboxItem?, state: WatchState, core: WatchCore, openRecents: () -> Unit, close: () -> Unit) {
    if (item == null) return ListScreen(R.string.notification) { note(R.string.gone) }
    val notification = item.notification
    val context = LocalContext.current
    val reply = state.reply?.takeIf { it.itemId == item.id }
    val answer = rememberTextInput(stringResource(R.string.reply), state.quickReplies) { core.reply(item.id, notification.title, it) }
    ListScreen(item.appName) {
        item { Text(notification.title, Modifier.fillMaxWidth(), style = MaterialTheme.typography.titleMedium) }
        if (notification.subtitle.isNotBlank()) {
            item { Text(notification.subtitle, Modifier.fillMaxWidth(), style = MaterialTheme.typography.titleSmall) }
        }
        item { Text(notification.message, Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodyMedium) }
        note { time(item.receivedAtMs) }
        if (Messaging.canReply(notification.appId, notification.title, notification.subtitle)) {
            if (reply != null) {
                note { reply.text }
                note(reply.result?.let(Notifier::describe) ?: R.string.reply_sending)
            }
            if (reply == null || reply.result != null) action(R.string.reply, primary = true, onClick = answer)
        }
        // The history gives the exact number, where a name could belong to several people.
        if (notification.category == Category.MISSED_CALL && notification.appId == HandsFree.PHONE_APP) action(R.string.call_back, primary = true, onClick = openRecents)
        if (item.live) {
            notification.positiveLabel?.let { action({ it }, primary = true) { core.act(item.id, positive = true); close() } }
            notification.negativeLabel?.let { action({ it }) { core.act(item.id, positive = false); close() } }
        }
        val muted = state.mutedApps[notification.appId]?.takeIf { it > System.currentTimeMillis() }
        if (muted != null) {
            note { stringResource(R.string.muted_until, item.appName, DateUtils.formatDateTime(context, muted, DateUtils.FORMAT_SHOW_TIME)) }
            action(R.string.unmute) { core.mute(notification.appId, null) }
        } else if (!notification.isCall) {
            action(R.string.mute_hour, detail = { item.appName }) { core.mute(notification.appId, System.currentTimeMillis() + 3_600_000) }
            action(R.string.mute_today, detail = { item.appName }) { core.mute(notification.appId, startOfDay(System.currentTimeMillis() + 86_400_000)) }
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
        Text(stringResource(R.string.health_line, stringResource(label(kind)), stringResource(text)), Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodySmall)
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
    HealthKind.SLEEP -> R.string.sleep
    HealthKind.WORKOUT, HealthKind.RECORDED_WORKOUT -> R.string.workouts
}

@Composable
fun CallScreen(item: InboxItem, core: WatchCore) {
    val call = item.notification
    ScreenScaffold {
        // Everything fits without scrolling, away from the round edge, unless the text is very large.
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 26.dp),
            Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
            Alignment.CenterHorizontally,
        ) {
            Text(item.appName, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelMedium)
            Text(
                call.title.ifBlank { stringResource(R.string.incoming_call) },
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.titleLarge,
            )
            if (call.message.isNotBlank()) {
                Text(call.message, textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
            }
            // iOS names the actions it offers, which some apps do not have.
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), Arrangement.spacedBy(6.dp)) {
                call.negativeLabel?.let {
                    val colors = ButtonDefaults.buttonColors(MaterialTheme.colorScheme.errorContainer, MaterialTheme.colorScheme.onErrorContainer)
                    CallButton(it, colors) { core.act(item.id, positive = false) }
                }
                call.positiveLabel?.let { CallButton(it, ButtonDefaults.buttonColors()) { core.act(item.id, positive = true) } }
            }
            CompactButton({ core.silenceCall() }, colors = ButtonDefaults.filledTonalButtonColors()) { Text(stringResource(R.string.silence)) }
        }
    }
}

@Composable
private fun RowScope.CallButton(label: String, colors: ButtonColors, onClick: () -> Unit) =
    Button(onClick, Modifier.weight(1f), colors = colors, contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp)) {
        Text(label, Modifier.fillMaxWidth(), textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelMedium)
    }

@Composable
fun OngoingCallScreen(caller: String, core: WatchCore) = ListScreen(R.string.call) {
    item { Text(caller, Modifier.fillMaxWidth(), textAlign = TextAlign.Center, style = MaterialTheme.typography.titleLarge) }
    note(R.string.call_no_sound)
    action(R.string.end_call, primary = true) { core.endCall() }
}

@Composable
private fun MusicScreen(state: WatchState, core: WatchCore) {
    val media = state.media
    ListScreen(media.app.ifBlank { stringResource(R.string.music) }) {
        if (state.link != LinkStateMachine.State.READY) return@ListScreen note(R.string.not_connected)
        if (media.isEmpty) note(R.string.start_music) else {
            item {
                Text(
                    media.title,
                    Modifier.fillMaxWidth(),
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.titleMedium,
                )
            }
            if (media.artist.isNotBlank()) note { media.artist }
        }
        item {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceEvenly) {
                MediaButton(media, core, RemoteCommand.PREVIOUS, R.drawable.ic_previous, R.string.previous)
                if (media.playing) MediaButton(media, core, RemoteCommand.PAUSE, R.drawable.ic_pause, R.string.pause)
                else MediaButton(media, core, RemoteCommand.PLAY, R.drawable.ic_play, R.string.play)
                MediaButton(media, core, RemoteCommand.NEXT, R.drawable.ic_next, R.string.next)
            }
        }
        if (media.commands != null && media.accepts(RemoteCommand.VOLUME_UP)) {
            action(R.string.volume_up, detail = media.volume?.let { volume -> { "${(volume * 100).toInt()}%" } }) { core.media(RemoteCommand.VOLUME_UP) }
            action(R.string.volume_down) { core.media(RemoteCommand.VOLUME_DOWN) }
        }
    }
}

private fun nextTitle(state: WatchState) = state.agenda.next(System.currentTimeMillis())?.title?.ifBlank { null }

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
        if (days.isEmpty()) note(if (state.phone == null) R.string.agenda_needs_app else R.string.nothing_planned)
        if (state.appConnected) action(R.string.add_reminder, onClick = add)
        days.forEach { (day, items) ->
            item { ListHeader { Text(DateUtils.formatDateTime(context, day, DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_ALL)) } }
            items(items) { AgendaCard(it, now, if (it.reminder && state.appConnected) ({ core.completeReminder(it.id) }) else null) }
        }
    }
}

@Composable
private fun AgendaCard(item: AgendaItem, now: Long, complete: (() -> Unit)?) {
    val context = LocalContext.current
    // Without a time, a reminder is for the whole day.
    val late = if (item.allDay) LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli() else now
    val hours = when {
        item.reminder && item.startMs < late -> stringResource(R.string.overdue)
        item.allDay -> stringResource(R.string.all_day)
        item.reminder -> DateFormat.getTimeFormat(context).format(item.startMs)
        else -> DateUtils.formatDateRange(context, item.startMs, item.endMs, DateUtils.FORMAT_SHOW_TIME)
    }
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer, MaterialTheme.shapes.large).padding(14.dp)) {
        Text(hours, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
        Text(item.title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
        if (item.location.isNotBlank()) Text(item.location, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (complete != null) CompactButton(complete) { Text(stringResource(R.string.done)) }
    }
}

private fun startOfDay(atMs: Long): Long =
    Instant.ofEpochMilli(atMs).atZone(ZoneId.systemDefault()).toLocalDate().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()

@Composable
private fun MediaButton(media: NowPlaying, core: WatchCore, command: RemoteCommand, icon: Int, @StringRes label: Int) =
    FilledTonalIconButton({ core.media(command) }, enabled = media.accepts(command)) { Icon(painterResource(icon), stringResource(label)) }

@Composable
private fun SettingsScreen(state: WatchState, core: WatchCore, open: (String) -> Unit) = ListScreen(R.string.settings) {
    note(R.string.settings_on_iphone)
    action(if (state.paired) R.string.pair_another else R.string.pair_iphone) {
        core.startPairing(Pairing.WITH_APP)
        open(Route.PAIRING)
    }
    if (state.paired) {
        action(R.string.reconnect) { core.reconnect() }
        item {
            Button(
                { core.forgetPhone() },
                Modifier.fillMaxWidth(),
                colors = ButtonDefaults.filledTonalButtonColors(contentColor = MaterialTheme.colorScheme.error),
            ) { Text(stringResource(R.string.forget_iphone)) }
        }
    }
    item {
        SwitchButton(state.separationAlert, core::setSeparationAlert, Modifier.fillMaxWidth(), secondaryLabel = { Text(stringResource(R.string.separation_detail)) }) {
            Text(stringResource(R.string.separation_alert))
        }
    }
    item {
        SwitchButton(state.batteryAlert, core::setBatteryAlert, Modifier.fillMaxWidth(), secondaryLabel = { Text(stringResource(R.string.battery_alert_detail)) }) {
            Text(stringResource(R.string.battery_alert))
        }
    }
    action(R.string.check) { open(Route.CHECK) }
    action(R.string.diagnostics) { open(Route.DIAGNOSTICS) }
    note { "WearSync ${BuildConfig.VERSION_NAME}" }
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
            Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 5.dp).semantics(mergeDescendants = true) {}, horizontalAlignment = Alignment.CenterHorizontally) {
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
        items(facts) { (name, value) -> Text("$name: $value", Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodySmall) }
        item { ListHeader { Text(stringResource(R.string.events)) } }
        items(log.reversed()) { Text("${time(it.atMs)} ${it.text}", Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodyExtraSmall) }
    }
}

private fun time(atMs: Long): String = DateFormat.format("HH:mm:ss", Date(atMs)).toString()
