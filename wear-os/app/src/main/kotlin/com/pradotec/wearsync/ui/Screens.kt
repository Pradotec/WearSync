package com.pradotec.wearsync.ui

import android.bluetooth.BluetoothManager
import android.os.Build
import android.text.format.DateFormat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.TransformingLazyColumnScope
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.Card
import androidx.wear.compose.material3.ColorScheme
import androidx.wear.compose.material3.FilledTonalButton
import androidx.wear.compose.material3.FilledTonalIconButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.Text
import androidx.wear.compose.navigation.SwipeDismissableNavHost
import androidx.wear.compose.navigation.composable
import androidx.wear.compose.navigation.rememberSwipeDismissableNavController
import com.pradotec.wearsync.BuildConfig
import com.pradotec.wearsync.HandsFree
import com.pradotec.wearsync.R
import com.pradotec.wearsync.WatchCore
import com.pradotec.wearsync.WatchState
import com.pradotec.wearsync.ancs.InboxItem
import com.pradotec.wearsync.bluetooth.LinkLog
import com.pradotec.wearsync.bluetooth.LinkProblem
import com.pradotec.wearsync.bluetooth.LinkStateMachine
import com.pradotec.wearsync.bluetooth.Pairing
import com.pradotec.wearsync.health.HealthSync
import com.pradotec.wearsync.media.NowPlaying
import com.pradotec.wearsync.media.RemoteCommand
import com.pradotec.wearsync.protocol.HealthKind
import com.pradotec.wearsync.protocol.SleepSource
import java.util.Date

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

private object Route {
    const val HOME = "home"
    const val NOTIFICATIONS = "notifications"
    const val NOTIFICATION = "notification"
    const val PAIRING = "pairing"
    const val HEALTH = "health"
    const val MUSIC = "music"
    const val CALLS = "calls"
    const val SETTINGS = "settings"
    const val DIAGNOSTICS = "diagnostics"
}

@Composable
fun WatchApp(
    core: WatchCore,
    missingPermissions: List<String>,
    onRequestPermissions: () -> Unit,
    missingHealth: List<String>,
    onRequestHealth: () -> Unit,
    showHealth: Boolean,
    showMusic: Boolean,
    onMusicShown: () -> Unit,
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
    LaunchedEffect(showMusic) {
        if (showMusic) navigation.navigate(Route.MUSIC) { launchSingleTop = true }
        onMusicShown()
    }
    LaunchedEffect(showHealth) { if (showHealth) navigation.navigate(Route.HEALTH) }
    LaunchedEffect(state.pairingCode) {
        if (state.pairingCode != null) navigation.navigate(Route.PAIRING) { launchSingleTop = true }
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
                NotificationScreen((state.notifications + state.history).firstOrNull { it.id == id }, core) { navigation.popBackStack() }
            }
            composable(Route.PAIRING) { PairingScreen(state, core) { navigation.popBackStack() } }
            composable(Route.HEALTH) { HealthScreen(state, missingHealth, onRequestHealth) }
            composable(Route.MUSIC) { MusicScreen(state, core) }
            composable(Route.CALLS) { CallsScreen(callsAllowed, core, onRequestCalls) }
            composable(Route.SETTINGS) { SettingsScreen(state, core, navigation::navigate) }
            composable(Route.DIAGNOSTICS) { DiagnosticsScreen(state) }
        }
    }
}

@Composable
private fun ListScreen(title: String, content: TransformingLazyColumnScope.() -> Unit) {
    val list = rememberTransformingLazyColumnState()
    ScreenScaffold(scrollState = list) { padding ->
        TransformingLazyColumn(state = list, contentPadding = padding) {
            item { ListHeader { Text(title) } }
            content()
        }
    }
}

private fun TransformingLazyColumnScope.note(text: String, color: Color? = null) = item {
    Text(
        text,
        modifier = Modifier.fillMaxWidth(),
        textAlign = TextAlign.Center,
        style = MaterialTheme.typography.bodySmall,
        color = color ?: MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

private fun TransformingLazyColumnScope.action(label: String, detail: String? = null, primary: Boolean = false, onClick: () -> Unit) = item {
    val secondary: (@Composable androidx.compose.foundation.layout.RowScope.() -> Unit)? = detail?.let { { Text(it) } }
    if (primary) {
        Button(onClick, Modifier.fillMaxWidth(), secondaryLabel = secondary) { Text(label) }
    } else {
        FilledTonalButton(onClick, Modifier.fillMaxWidth(), secondaryLabel = secondary) { Text(label) }
    }
}

@Composable
private fun HomeScreen(state: WatchState, core: WatchCore, permissionsMissing: Boolean, onRequestPermissions: () -> Unit, open: (String) -> Unit) =
    ListScreen("WearSync") {
        item {
            Text(
                status(state),
                Modifier.fillMaxWidth(),
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.titleMedium,
                color = if (state.link == LinkStateMachine.State.READY) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            )
        }
        state.phoneBattery?.let { level ->
            note("iPhone $level%" + if (state.phoneCharging) ", charging" else "")
        }
        if (permissionsMissing) {
            note("WearSync needs Bluetooth and notification access.")
            action("Allow", primary = true, onClick = onRequestPermissions)
        } else {
            help(state)?.let { note(it) }
            if (!state.paired) action("Pair iPhone", primary = true) {
                core.startPairing(Pairing.WITH_APP)
                open(Route.PAIRING)
            }
        }
        if (state.paired) {
            action("Notifications", detail = "${state.notifications.size} on iPhone") { open(Route.NOTIFICATIONS) }
            action("Music", detail = state.media.title.ifBlank { null }) { open(Route.MUSIC) }
            action("Calls") { open(Route.CALLS) }
            if (state.appConnected) {
                action(if (state.ringingPhone) "Stop ringing" else "Find iPhone") { core.ringPhone(!state.ringingPhone) }
            }
        }
        action("Health") { open(Route.HEALTH) }
        action("Settings") { open(Route.SETTINGS) }
    }

private fun status(state: WatchState) = when (state.link) {
    LinkStateMachine.State.READY -> "Connected"
    LinkStateMachine.State.LIMITED -> "Connected, no notifications"
    LinkStateMachine.State.STOPPED -> "Not running"
    LinkStateMachine.State.UNAVAILABLE -> "Bluetooth unavailable"
    LinkStateMachine.State.ADVERTISING -> if (state.paired) "Looking for iPhone" else "Not paired"
    LinkStateMachine.State.RECOVERING -> "Trying again soon"
    else -> "Connecting"
}

private fun help(state: WatchState): String? = when (state.problem) {
    LinkProblem.BLUETOOTH_OFF -> "Turn on Bluetooth."
    LinkProblem.PERMISSION_MISSING -> "Allow access to nearby devices."
    LinkProblem.ADVERTISING_UNSUPPORTED -> "This watch cannot advertise over Bluetooth LE, which WearSync needs."
    LinkProblem.BONDING_FAILED -> "Bluetooth pairing failed. On the iPhone, forget this watch in Settings > Bluetooth, then pair again."
    LinkProblem.BOND_LOST -> "This watch lost its Bluetooth pairing. Turn Bluetooth off and on again on the watch. If that is not enough, forget this watch in the iPhone's Bluetooth settings and pair again."
    LinkProblem.NOTIFICATIONS_NOT_SHARED -> "On the iPhone, open Settings > Bluetooth, tap the info button next to this watch and turn on Share System Notifications."
    LinkProblem.SETUP_FAILED -> "The connection could not be completed."
    null -> null
}

@Composable
private fun PairingScreen(state: WatchState, core: WatchCore, close: () -> Unit) {
    // Remember that pairing was under way, to leave the screen when it ends.
    LaunchedEffect(state.pairing, state.pairingCode, state.appConnected) {
        if (state.pairing == Pairing.CLOSED && state.pairingCode == null && state.appConnected) close()
    }
    ListScreen("Pair iPhone") {
        val code = state.pairingCode
        if (code != null) {
            note("Does the iPhone show this code?")
            item {
                Text(
                    "${code.take(3)} ${code.drop(3)}",
                    Modifier.fillMaxWidth().semantics { contentDescription = code.toList().joinToString(" ") },
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.displayMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            action("Yes, pair", primary = true) { core.answerPairing(true) }
            action("No") { core.answerPairing(false) }
        } else if (state.pairing != Pairing.CLOSED) {
            if (state.pairing == Pairing.WITH_APP) {
                note("On the iPhone, open WearSync, then Devices, and choose this watch.")
            } else {
                note("On the iPhone, open Settings > Bluetooth and tap this watch. If it is not listed, connect to it once with a Bluetooth app such as nRF Connect. Then accept the pairing.")
            }
            if (state.link != LinkStateMachine.State.ADVERTISING) note(status(state))
            help(state)?.let { note(it) }
            if (state.pairing == Pairing.WITH_APP) {
                action("No iPhone app") { core.startPairing(Pairing.WITHOUT_APP) }
                note("Notifications and calls only, without Health.")
            }
            action("Cancel") {
                core.cancelPairing()
                close()
            }
        } else if (state.link == LinkStateMachine.State.READY) {
            note("Connected. The iPhone's notifications arrive on this watch.")
            action("Done", primary = true, onClick = close)
        } else {
            note("Pairing is closed.")
            action("Start again", primary = true) { core.startPairing(Pairing.WITH_APP) }
        }
    }
}

@Composable
private fun NotificationsScreen(state: WatchState, open: (Int) -> Unit) = ListScreen("Notifications") {
    if (state.notifications.isEmpty()) note("Nothing on the iPhone right now.")
    items(state.notifications, key = { it.id }) { NotificationCard(it, state.settings.hideContent) { open(it.id) } }
    if (state.history.isNotEmpty()) {
        item { ListHeader { Text("Earlier") } }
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
private fun NotificationScreen(item: InboxItem?, core: WatchCore, close: () -> Unit) {
    if (item == null) return ListScreen("Notification") { note("It is no longer on the iPhone.") }
    val notification = item.notification
    ListScreen(item.appName) {
        item { Text(notification.title, Modifier.fillMaxWidth(), style = MaterialTheme.typography.titleMedium) }
        if (notification.subtitle.isNotBlank()) {
            item { Text(notification.subtitle, Modifier.fillMaxWidth(), style = MaterialTheme.typography.titleSmall) }
        }
        item { Text(notification.message, Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodyMedium) }
        note(time(item.receivedAtMs))
        if (item.live) {
            notification.positiveLabel?.let { action(it, primary = true) { core.act(item.id, positive = true); close() } }
            notification.negativeLabel?.let { action(it) { core.act(item.id, positive = false); close() } }
        }
    }
}

@Composable
private fun HealthScreen(state: WatchState, missing: List<String>, onRequest: () -> Unit) = ListScreen("Health") {
    note("With your permission, WearSync reads health data on this watch and sends it, encrypted, to Apple Health on your iPhone. It goes nowhere else.")
    if (missing.isNotEmpty()) {
        val background = missing == listOf(HealthSync.BACKGROUND_PERMISSION)
        action(if (background) "Allow all the time" else "Allow health access", primary = true, onClick = onRequest)
        if (background) note("Needed to measure when this screen is closed, for example at night.")
    }
    val health = state.health ?: return@ListScreen note("Checking what this watch can measure.")
    items(HealthKind.entries) { kind ->
        val text = when (kind) {
            in health.permitted -> if (kind == HealthKind.SLEEP) sleepSource(health.sleep) else "on"
            in health.available -> "not allowed"
            else -> "not offered by this watch"
        }
        Text("${label(kind)}: $text", Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodySmall)
    }
    note(if (health.pending == 0) "Nothing waiting to be sent." else "${health.pending} batches waiting for the iPhone.")
}

private fun sleepSource(source: SleepSource) = when (source) {
    SleepSource.SESSIONS -> "on, with sessions from a sleep app"
    SleepSource.SYSTEM_STATE -> "on, asleep or awake only"
    SleepSource.NONE -> "waiting for a sleep app to share data"
}

private fun label(kind: HealthKind) = when (kind) {
    HealthKind.HEART_RATE -> "Heart rate"
    HealthKind.STEPS -> "Steps"
    HealthKind.DISTANCE -> "Distance"
    HealthKind.FLOORS -> "Floors"
    HealthKind.ACTIVE_ENERGY -> "Active energy"
    HealthKind.RESTING_HEART_RATE -> "Resting heart rate"
    HealthKind.OXYGEN_SATURATION -> "Blood oxygen"
    HealthKind.SLEEP -> "Sleep"
    HealthKind.WORKOUT -> "Workouts"
}

@Composable
fun CallScreen(item: InboxItem, core: WatchCore) = ListScreen(item.appName) {
    val call = item.notification
    item {
        Text(
            call.title.ifBlank { "Incoming call" },
            Modifier.fillMaxWidth(),
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.titleLarge,
        )
    }
    if (call.message.isNotBlank()) note(call.message)
    // iOS names the actions it offers, which some apps do not have.
    call.positiveLabel?.let { action(it, primary = true) { core.act(item.id, positive = true) } }
    call.negativeLabel?.let { action(it) { core.act(item.id, positive = false) } }
    action("Silence") { core.silenceCall() }
}

@Composable
fun OngoingCallScreen(caller: String, core: WatchCore) = ListScreen("Call") {
    item { Text(caller, Modifier.fillMaxWidth(), textAlign = TextAlign.Center, style = MaterialTheme.typography.titleLarge) }
    note("If you hear nothing here, choose this watch as the audio output on the iPhone.")
    action("End call", primary = true) { core.endCall() }
}

@Composable
private fun CallsScreen(allowed: Boolean, core: WatchCore, onRequest: () -> Unit) {
    val status = if (allowed) core.handsFree.status else HandsFree.Status.NOT_ALLOWED
    ListScreen("Calls") {
        when (status) {
            HandsFree.Status.NOT_ALLOWED -> {
                note("To talk on the watch during phone calls, WearSync must be allowed to answer them.")
                action("Allow", primary = true, onClick = onRequest)
            }
            HandsFree.Status.NOT_CONNECTED -> {
                note("The iPhone does not use this watch for call sound yet.")
                note("On the iPhone, open Settings > Bluetooth and tap this watch if it says Not Connected. On the watch, keep the Bluetooth settings open meanwhile.")
            }
            HandsFree.Status.CONNECTED -> note("Ready: phone calls answered here can be heard on the watch.")
        }
        note("WhatsApp, Snapchat and other Internet calls ring here, but iOS keeps their sound on the iPhone.")
    }
}

@Composable
private fun MusicScreen(state: WatchState, core: WatchCore) {
    val media = state.media
    ListScreen(media.app.ifBlank { "Music" }) {
        if (state.link != LinkStateMachine.State.READY) return@ListScreen note("The iPhone is not connected.")
        if (media.isEmpty) note("Start something on the iPhone.") else {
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
            if (media.artist.isNotBlank()) note(media.artist)
        }
        item {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceEvenly) {
                MediaButton(media, core, RemoteCommand.PREVIOUS, R.drawable.ic_previous, "Previous")
                if (media.playing) MediaButton(media, core, RemoteCommand.PAUSE, R.drawable.ic_pause, "Pause")
                else MediaButton(media, core, RemoteCommand.PLAY, R.drawable.ic_play, "Play")
                MediaButton(media, core, RemoteCommand.NEXT, R.drawable.ic_next, "Next")
            }
        }
        if (media.commands != null && media.accepts(RemoteCommand.VOLUME_UP)) {
            action("Volume up", detail = media.volume?.let { "${(it * 100).toInt()}%" }) { core.media(RemoteCommand.VOLUME_UP) }
            action("Volume down") { core.media(RemoteCommand.VOLUME_DOWN) }
        }
    }
}

@Composable
private fun MediaButton(media: NowPlaying, core: WatchCore, command: RemoteCommand, icon: Int, label: String) =
    FilledTonalIconButton({ core.media(command) }, enabled = media.accepts(command)) { Icon(painterResource(icon), label) }

@Composable
private fun SettingsScreen(state: WatchState, core: WatchCore, open: (String) -> Unit) = ListScreen("Settings") {
    note("Notification preferences are set in the iPhone app.")
    action(if (state.paired) "Pair another iPhone" else "Pair iPhone") {
        core.startPairing(Pairing.WITH_APP)
        open(Route.PAIRING)
    }
    if (state.paired) {
        action("Reconnect") { core.reconnect() }
        item {
            Button(
                { core.forgetPhone() },
                Modifier.fillMaxWidth(),
                colors = ButtonDefaults.filledTonalButtonColors(contentColor = MaterialTheme.colorScheme.error),
            ) { Text("Forget iPhone") }
        }
    }
    action("Diagnostics") { open(Route.DIAGNOSTICS) }
    note("WearSync ${BuildConfig.VERSION_NAME}")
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
    ListScreen("Diagnostics") {
        items(facts) { (name, value) -> Text("$name: $value", Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodySmall) }
        item { ListHeader { Text("Events") } }
        items(log.reversed()) { Text("${time(it.atMs)} ${it.text}", Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodyExtraSmall) }
    }
}

private fun time(atMs: Long): String = DateFormat.format("HH:mm:ss", Date(atMs)).toString()
