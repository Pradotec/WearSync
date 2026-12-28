package com.pradotec.wearsync.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.TransformingLazyColumnItemScope
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.material3.Card
import androidx.wear.compose.material3.CardDefaults
import androidx.wear.compose.material3.CircularProgressIndicator
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Text
import com.pradotec.wearsync.R
import com.pradotec.wearsync.WatchCore
import com.pradotec.wearsync.WatchState
import com.pradotec.wearsync.protocol.Mail
import com.pradotec.wearsync.protocol.MailList

/** The latest mails; a dot marks those not read yet. */
@Composable
internal fun MailsScreen(state: WatchState, core: WatchCore, open: (String) -> Unit) {
    LaunchedEffect(state.appConnected) { core.refreshMail() }
    ListScreen(R.string.mail) {
        when {
            !state.appConnected -> empty(R.drawable.ic_mail, null, R.string.needs_iphone_app)
            state.mail.state == MailList.State.NOT_SET_UP -> return@ListScreen empty(R.drawable.ic_mail, null, R.string.mail_none)
            state.mail.mails.isEmpty() && state.mailLoading -> waiting()
            state.mail.state == MailList.State.UNREACHABLE -> note(R.string.mail_unreachable)
            state.mail.state == MailList.State.REFUSED -> note(R.string.mail_refused)
            state.mail.mails.isEmpty() -> empty(R.drawable.ic_mail, R.string.mail_empty) { "" }
        }
        items(state.mail.mails, key = { it.id }) { MailCard(it) { open(it.id) } }
    }
}

@Composable
private fun TransformingLazyColumnItemScope.MailCard(mail: Mail, onClick: () -> Unit) {
    val unread = stringResource(R.string.unread)
    Card(onClick, full(), transformation = edge(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (mail.unread) Box(Modifier.size(8.dp).background(MaterialTheme.colorScheme.primary, CircleShape).semantics { contentDescription = unread })
            Text(mail.from, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, fontWeight = if (mail.unread) FontWeight.Bold else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(ago(mail.dateMs), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(mail.subject.ifBlank { stringResource(R.string.mail_no_subject) }, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun MailScreen(id: String?, state: WatchState, core: WatchCore, close: () -> Unit) {
    val mail = state.mail.mails.firstOrNull { it.id == id }
    val done = state.mailDone?.takeIf { it.id == id }
    val haptics = LocalHapticFeedback.current
    var asking by remember { mutableStateOf(false) }
    LaunchedEffect(id) { id?.let(core::openMail) }
    // Archived or deleted, here or elsewhere.
    LaunchedEffect(mail == null) { if (mail == null) close() }
    LaunchedEffect(done) { done?.let { haptics.performHapticFeedback(if (it.worked) HapticFeedbackType.Confirm else HapticFeedbackType.Reject) } }
    if (mail == null) return
    val answer = rememberTextInput(stringResource(R.string.reply), state.quickReplies) { core.actOnMail(mail.id, Mail.Action.REPLY, it) }
    val voice = rememberVoice()
    ListScreen(mail.from) {
        item { Text(mail.subject.ifBlank { stringResource(R.string.mail_no_subject) }, bare().padding(horizontal = 10.dp), style = MaterialTheme.typography.titleSmall) }
        item { Text(mail.account + " · " + ago(mail.dateMs), bare().padding(horizontal = 10.dp), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        val text = state.mailText?.takeIf { it.id == id }
        when {
            text == null -> waiting()
            text.text == null -> note(R.string.mail_unreachable)
            text.text.isNullOrBlank() -> note(R.string.mail_no_text)
            // In pieces, so that a long mail also shrinks towards the edge.
            else -> items(text.text!!.split("\n\n")) { Text(it, bare().padding(horizontal = 10.dp, vertical = 2.dp), style = MaterialTheme.typography.bodyMedium) }
        }
        done?.let { note(if (!it.worked) R.string.mail_failed else if (it.action == Mail.Action.REPLY) R.string.mail_sent else R.string.reminder_done) }
        action(R.string.reply, primary = true, icon = R.drawable.ic_reply, onClick = answer)
        text?.text?.takeIf { it.isNotBlank() && voice != null }?.let { words -> action(R.string.read_aloud, icon = R.drawable.ic_play) { voice?.say(words.take(3_500)) } }
        action(R.string.mail_archive, icon = R.drawable.ic_archive) { core.actOnMail(mail.id, Mail.Action.ARCHIVE) }
        action(R.string.mail_mark_unread, icon = R.drawable.ic_mail) { core.actOnMail(mail.id, Mail.Action.MARK_UNREAD) }
        action(R.string.delete, icon = R.drawable.ic_delete, danger = true) { asking = true }
    }
    Confirm(asking, R.string.delete_mail_question, null, { asking = false }) { core.actOnMail(mail.id, Mail.Action.DELETE) }
}

/** Something is on its way. */
internal fun androidx.wear.compose.foundation.lazy.TransformingLazyColumnScope.waiting(text: (@Composable () -> String)? = null) = item {
    androidx.compose.foundation.layout.Column(bare().padding(vertical = 6.dp), Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally) {
        CircularProgressIndicator(Modifier.size(36.dp), strokeWidth = 4.dp)
        text?.let { Text(it(), Modifier.fillMaxWidth(), textAlign = androidx.compose.ui.text.style.TextAlign.Center, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}
