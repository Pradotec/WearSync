package com.pradotec.wearsync.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Text
import com.pradotec.wearsync.Coach
import com.pradotec.wearsync.R
import com.pradotec.wearsync.WatchCore
import com.pradotec.wearsync.WatchState
import com.pradotec.wearsync.protocol.AnswerState
import com.pradotec.wearsync.protocol.Assistant

/** Those connected on the iPhone, which does the asking: the watch has no Internet access. */
@Composable
internal fun AssistantsScreen(state: WatchState, open: (Int) -> Unit) = ListScreen(R.string.assistant) {
    if (state.assistants.isEmpty()) return@ListScreen note(R.string.assistant_none)
    state.assistants.forEach { assistant -> action({ assistant.name }, primary = true) { open(assistant.code) } }
    if (!state.appConnected) note(R.string.home_needs_app)
}

@Composable
internal fun TalkScreen(code: Int?, state: WatchState, core: WatchCore) {
    val assistant = state.assistants.firstOrNull { it.code == code } ?: return ListScreen(R.string.assistant) { note(R.string.assistant_none) }
    val context = LocalContext.current
    val view = LocalView.current
    val voice = remember { Coach(context) }
    val hasVoice = remember { Coach.hasVoice(context) }
    val talk = state.talk?.takeIf { it.assistant == assistant }
    val examples = stringArrayResource(if (assistant.code == Assistant.HOME) R.array.home_questions else R.array.assistant_questions).toList()
    val ask = rememberTextInput(assistant.name, examples) { core.ask(assistant, it) }
    DisposableEffect(Unit) { onDispose { voice.stop() } }
    // The answer takes some seconds: the screen would be off when it comes.
    DisposableEffect(view, talk?.waiting) {
        view.keepScreenOn = talk?.waiting == true
        onDispose { view.keepScreenOn = false }
    }
    LaunchedEffect(Unit) { if (talk == null) ask() }
    ListScreen(assistant.name) {
        // The latest first: it is what one looks at.
        if (talk?.waiting != true) action(R.string.speak_or_type, primary = true, onClick = ask)
        talk?.turns?.asReversed()?.forEach { turn ->
            note { "« ${turn.question} »" }
            val answer = turn.answer
            when (answer?.state) {
                null -> note(R.string.assistant_waiting)
                AnswerState.ANSWERED -> {
                    item { Text(answer.text, Modifier.fillMaxWidth(), textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium) }
                    if (hasVoice && turn == talk.turns.last()) action(R.string.read_aloud) { voice.say(answer.text) }
                }
                else -> note(problem(answer.state))
            }
        }
        if (talk != null && !talk.waiting) action(R.string.assistant_new) {
            voice.stop()
            core.endTalk()
        }
    }
}

private fun problem(state: AnswerState) = when (state) {
    AnswerState.REFUSED_KEY -> R.string.assistant_key
    AnswerState.NO_CREDIT -> R.string.assistant_credit
    AnswerState.BUSY -> R.string.assistant_busy
    AnswerState.DECLINED -> R.string.assistant_declined
    AnswerState.UNKNOWN_MODEL -> R.string.assistant_model
    AnswerState.UNREACHABLE, AnswerState.ANSWERED -> R.string.assistant_unreachable
}
