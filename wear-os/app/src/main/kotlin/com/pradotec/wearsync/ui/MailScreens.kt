package com.pradotec.wearsync.ui

import android.text.format.DateUtils
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.FilledTonalButton
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Text
import com.pradotec.wearsync.R
import com.pradotec.wearsync.WatchCore
import com.pradotec.wearsync.WatchState
import com.pradotec.wearsync.protocol.Mail
import com.pradotec.wearsync.protocol.MailList

/** The latest mails, those not read yet in blue. */
@Composable
internal fun MailsScreen(state: WatchState, core: WatchCore, open: (String) -> Unit) {
    LaunchedEffect(state.appConnected) { core.refreshMail() }
    ListScreen(R.string.mail) {
        when {
            !state.appConnected -> note(R.string.home_needs_app)
            state.mail.state == MailList.State.NOT_SET_UP -> return@ListScreen note(R.string.mail_none)
            state.mailLoading -> note(R.string.mail_loading)
            state.mail.state == MailList.State.UNREACHABLE -> note(R.string.mail_unreachable)
            state.mail.state == MailList.State.REFUSED -> note(R.string.mail_refused)
            state.mail.mails.isEmpty() -> note(R.string.mail_empty)
        }
        items(state.mail.mails) { mail ->
            val label: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit = { Text(mail.from, Modifier.fillMaxWidth(), textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            val detail: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit = { Text(mail.subject.ifBlank { stringResource(R.string.mail_no_subject) }, Modifier.fillMaxWidth(), textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis) }
            if (mail.unread) Button({ open(mail.id) }, Modifier.fillMaxWidth(), secondaryLabel = detail, label = label)
            else FilledTonalButton({ open(mail.id) }, Modifier.fillMaxWidth(), secondaryLabel = detail, label = label)
        }
    }
}

@Composable
internal fun MailScreen(id: String?, state: WatchState, core: WatchCore, close: () -> Unit) {
    val mail = state.mail.mails.firstOrNull { it.id == id }
    val done = state.mailDone?.takeIf { it.id == id }
    LaunchedEffect(id) { id?.let(core::openMail) }
    // Archived or deleted, here or elsewhere.
    LaunchedEffect(mail == null) { if (mail == null) close() }
    if (mail == null) return
    val answer = rememberTextInput(stringResource(R.string.reply), state.quickReplies) { core.actOnMail(mail.id, Mail.Action.REPLY, it) }
    val context = LocalContext.current
    ListScreen(mail.from) {
        item { Text(mail.subject.ifBlank { stringResource(R.string.mail_no_subject) }, Modifier.fillMaxWidth(), textAlign = TextAlign.Center, style = MaterialTheme.typography.titleSmall) }
        note { mail.account + " · " + DateUtils.getRelativeTimeSpanString(context, mail.dateMs) }
        val text = state.mailText?.takeIf { it.id == id }
        when {
            text == null -> note(R.string.mail_loading)
            text.text == null -> note(R.string.mail_unreachable)
            else -> text.text.orEmpty().ifBlank { null }?.let { content -> item { Text(content, Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodyMedium) } } ?: note(R.string.mail_no_text)
        }
        done?.let { note(if (!it.worked) R.string.mail_failed else if (it.action == Mail.Action.REPLY) R.string.mail_sent else R.string.done) }
        action(R.string.reply, primary = true, onClick = answer)
        action(R.string.mail_archive) { core.actOnMail(mail.id, Mail.Action.ARCHIVE) }
        action(R.string.delete) { core.actOnMail(mail.id, Mail.Action.DELETE) }
        action(R.string.mail_mark_unread) { core.actOnMail(mail.id, Mail.Action.MARK_UNREAD) }
    }
}
