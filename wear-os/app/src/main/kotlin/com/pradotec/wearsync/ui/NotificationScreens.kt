package com.pradotec.wearsync.ui

import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.TransformingLazyColumnItemScope
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.Card
import androidx.wear.compose.material3.CardDefaults
import androidx.wear.compose.material3.CompactButton
import androidx.wear.compose.material3.FilledIconButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.IconButtonDefaults
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.Text
import com.pradotec.wearsync.HandsFree
import com.pradotec.wearsync.Notifier
import com.pradotec.wearsync.R
import com.pradotec.wearsync.WatchCore
import com.pradotec.wearsync.WatchState
import com.pradotec.wearsync.ancs.Category
import com.pradotec.wearsync.ancs.InboxItem
import com.pradotec.wearsync.messages.Messaging
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.delay

@Composable
internal fun NotificationsScreen(state: WatchState, core: WatchCore, open: (Int) -> Unit) {
    var asking by remember { mutableStateOf(false) }
    val clearable = state.notifications.filter { it.live && it.notification.negativeLabel != null && !it.notification.isCall }
    ListScreen(R.string.notifications) {
        if (state.notifications.isEmpty()) empty(R.drawable.ic_bell, R.string.all_read, R.string.no_notifications)
        items(state.notifications, key = { it.id }) { NotificationCard(it, state.settings.hideContent) { open(it.id) } }
        if (clearable.size > 1) action(R.string.clear_all, icon = R.drawable.ic_delete) { asking = true }
        if (state.history.isNotEmpty()) {
            header(R.string.earlier)
            items(state.history, key = { "past-${it.id}" }) { NotificationCard(it, state.settings.hideContent) { open(it.id) } }
        }
        toggle(state.quiet.here, R.string.quiet, R.string.quiet_detail, change = core::setQuiet)
    }
    Confirm(asking, R.string.clear_all_question, R.string.clear_all_detail, { asking = false }) { core.clearNotifications() }
}

@Composable
private fun TransformingLazyColumnItemScope.NotificationCard(item: InboxItem, hidden: Boolean, onClick: () -> Unit) =
    Card(onClick, full(), transformation = edge(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Monogram(item.appName, item.notification.appId)
            Text(item.appName, Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primaryDim, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(ago(item.receivedAtMs), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (!hidden) {
            Text(item.notification.title, Modifier.padding(top = 3.dp), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val text = item.notification.message.ifBlank { item.notification.subtitle }
            if (text.isNotBlank()) Text(text, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }

/** iOS gives no app icon: a letter and a colour of its own tell apps apart, as on the notifications of the watch. */
@Composable
private fun Monogram(name: String, appId: String) = Box(Modifier.size(20.dp).background(Color(Notifier.appColor(appId)), CircleShape), Alignment.Center) {
    Text(name.firstOrNull()?.uppercase() ?: "?", color = Color.White, style = MaterialTheme.typography.labelSmall)
}

@Composable
internal fun NotificationScreen(item: InboxItem?, state: WatchState, core: WatchCore, openRecents: () -> Unit, close: () -> Unit) {
    if (item == null) return ListScreen(R.string.notification) { empty(R.drawable.ic_bell, null, R.string.gone) }
    val notification = item.notification
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val reply = state.reply?.takeIf { it.itemId == item.id }
    val answer = rememberTextInput(stringResource(R.string.reply), state.quickReplies) { core.reply(item.id, notification.title, it) }
    val voice = rememberVoice()
    val act = { positive: Boolean ->
        haptics.performHapticFeedback(HapticFeedbackType.Confirm)
        core.act(item.id, positive)
        close()
    }
    ListScreen(item.appName) {
        item { Text(notification.title, bare().padding(horizontal = 10.dp), style = MaterialTheme.typography.titleMedium) }
        if (notification.subtitle.isNotBlank()) item { Text(notification.subtitle, bare().padding(horizontal = 10.dp), style = MaterialTheme.typography.titleSmall) }
        if (notification.message.isNotBlank()) item { Text(notification.message, bare().padding(horizontal = 10.dp), style = MaterialTheme.typography.bodyMedium) }
        note { ago(item.receivedAtMs) }
        if (Messaging.canReply(notification.appId, notification.title, notification.subtitle)) {
            if (reply != null) {
                note { "« ${reply.text} »" }
                note(reply.result?.let(Notifier::describe) ?: R.string.reply_sending)
            }
            if (reply == null || reply.result != null) action(R.string.reply, primary = true, icon = R.drawable.ic_reply, onClick = answer)
        }
        // The history gives the exact number, where a name could belong to several people.
        if (notification.category == Category.MISSED_CALL && notification.appId == HandsFree.PHONE_APP) action(R.string.call_back, primary = true, icon = R.drawable.ic_call_line, onClick = openRecents)
        if (item.live) {
            notification.positiveLabel?.let { action({ it }) { act(true) } }
            notification.negativeLabel?.let { action({ it }) { act(false) } }
        }
        if (voice != null && !notification.isCall) action(R.string.read_aloud, icon = R.drawable.ic_play) { voice.say(listOf(notification.title, notification.subtitle, notification.message).filter(String::isNotBlank).joinToString(". ")) }
        if (!notification.isCall) {
            val until = state.mutedApps[notification.appId]?.takeIf { it > System.currentTimeMillis() }
            if (until != null) {
                note { if (until == Long.MAX_VALUE) stringResource(R.string.muted_always, item.appName) else stringResource(R.string.muted_until, item.appName, DateUtils.formatDateTime(context, until, DateUtils.FORMAT_SHOW_TIME)) }
                action(R.string.unmute, icon = R.drawable.ic_bell) { core.mute(notification.appId, null) }
            } else {
                action(R.string.mute_hour, icon = R.drawable.ic_bell_off) { core.mute(notification.appId, System.currentTimeMillis() + DateUtils.HOUR_IN_MILLIS) }
                action(R.string.mute_today, icon = R.drawable.ic_bell_off) {
                    core.mute(notification.appId, LocalDate.now().plusDays(1).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli())
                }
                action(R.string.mute_always, icon = R.drawable.ic_bell_off) { core.mute(notification.appId, Long.MAX_VALUE) }
            }
        }
    }
}

/** Without seconds: "3 min", then the hour, then the day. */
@Composable
internal fun ago(atMs: Long): String {
    val context = LocalContext.current
    val now by produceState(System.currentTimeMillis(), atMs) {
        while (true) {
            value = System.currentTimeMillis()
            delay(30_000)
        }
    }
    val minutes = (now - atMs) / DateUtils.MINUTE_IN_MILLIS
    return when {
        minutes < 1 -> stringResource(R.string.just_now)
        minutes < 60 -> stringResource(R.string.minutes_short, minutes)
        DateUtils.isToday(atMs) -> DateUtils.formatDateTime(context, atMs, DateUtils.FORMAT_SHOW_TIME)
        else -> DateUtils.formatDateTime(context, atMs, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_ALL or DateUtils.FORMAT_NO_YEAR)
    }
}

@Composable
fun CallScreen(item: InboxItem, core: WatchCore) {
    val call = item.notification
    ScreenScaffold {
        // Everything fits without scrolling, away from the round edge, unless the text is very large.
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 24.dp),
            Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
            Alignment.CenterHorizontally,
        ) {
            Text(item.appName, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primaryDim)
            Text(
                call.title.ifBlank { stringResource(R.string.incoming_call) }, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.titleLarge,
            )
            if (call.message.isNotBlank()) {
                Text(call.message, textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            // iOS names the actions it offers, which some apps do not have.
            Row(Modifier.padding(top = 6.dp), Arrangement.spacedBy(22.dp)) {
                call.negativeLabel?.let { CallButton(it, R.drawable.ic_hang_up, Color(0xFFC62828), Color.White) { core.act(item.id, positive = false) } }
                call.positiveLabel?.let { CallButton(it, R.drawable.ic_call_line, Green, Color(0xFF00210F)) { core.act(item.id, positive = true) } }
            }
            CompactButton({ core.silenceCall() }, colors = ButtonDefaults.filledTonalButtonColors()) { Text(stringResource(R.string.silence)) }
        }
    }
}

@Composable
private fun CallButton(label: String, icon: Int, container: Color, content: Color, onClick: () -> Unit) = Column(horizontalAlignment = Alignment.CenterHorizontally) {
    FilledIconButton(onClick, Modifier.size(58.dp).semantics { contentDescription = label }, colors = IconButtonDefaults.filledIconButtonColors(container, content)) {
        Icon(painterResource(icon), null, Modifier.size(28.dp))
    }
    Text(label, Modifier.padding(top = 1.dp), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall)
}

@Composable
fun OngoingCallScreen(caller: String, core: WatchCore) = ListScreen(R.string.call) {
    line(style = { MaterialTheme.typography.titleLarge }) { caller }
    item {
        Row(bare(), Arrangement.Center) { CallButton(stringResource(R.string.end_call), R.drawable.ic_hang_up, Color(0xFFC62828), Color.White) { core.endCall() } }
    }
    note(R.string.call_no_sound)
}
