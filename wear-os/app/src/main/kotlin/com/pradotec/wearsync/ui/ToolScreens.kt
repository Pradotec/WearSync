package com.pradotec.wearsync.ui

import com.pradotec.wearsync.WatchState
import com.pradotec.wearsync.WatchCore
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.combinedClickable
import android.view.WindowManager
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.Text
import com.pradotec.wearsync.Calculator
import com.pradotec.wearsync.R

/** The whole screen, as bright as it goes. A touch turns it red, which keeps the eyes used to the dark. */
@Composable
internal fun FlashlightScreen() {
    val window = LocalActivity.current?.window
    var red by rememberSaveable { mutableStateOf(false) }
    val description = stringResource(R.string.flashlight)
    DisposableEffect(window) {
        val before = window?.attributes?.screenBrightness ?: WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        window?.attributes = window.attributes.apply { screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_FULL }
        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose {
            window?.attributes = window.attributes.apply { screenBrightness = before }
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }
    ScreenScaffold(timeText = {}) {
        Box(Modifier.fillMaxSize().background(if (red) Color.Red else Color.White).clickable(role = Role.Button) { red = !red }.semantics { contentDescription = description })
    }
}

@Composable
internal fun CalculatorScreen() {
    var typed by rememberSaveable { mutableStateOf("") }
    // A result: a digit begins anew, a sign goes on from it.
    var solved by rememberSaveable { mutableStateOf(false) }
    val erase = stringResource(R.string.erase_last)
    val haptics = LocalHapticFeedback.current
    val failed = stringResource(R.string.no_result)
    ScreenScaffold(timeText = {}) {
        Column(Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                typed.ifEmpty { "0" },
                Modifier.fillMaxWidth(0.66f).weight(0.9f).combinedClickable(onClickLabel = erase, role = Role.Button, onLongClick = { typed = "" }) {
                    typed = if (solved) "" else typed.dropLast(1)
                    solved = false
                }.wrapContentHeight(),
                textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.StartEllipsis,
                style = MaterialTheme.typography.titleLarge,
            )
            KEYS.forEach { row ->
                Row(Modifier.weight(1f).fillMaxWidth(if (row === KEYS.last()) 0.8f else 1f), Arrangement.spacedBy(2.dp)) {
                    row.forEach { key ->
                        Box(
                            Modifier.weight(1f).fillMaxHeight().padding(1.dp).clip(CircleShape)
                                .background(if (key == '=') MaterialTheme.colorScheme.primary else if (key in "+−×÷") MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer)
                                .clickable(role = Role.Button) {
                                    haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                    if (key == '=') {
                                        typed = Calculator.solve(typed) ?: failed
                                        solved = true
                                    } else {
                                        val anew = typed == failed || solved && (key.isDigit() || key == ',')
                                        typed = Calculator.type(if (anew) "" else typed, key)
                                        solved = false
                                    }
                                },
                            Alignment.Center,
                        ) { Text("$key", color = if (key == '=') MaterialTheme.colorScheme.onPrimary else Color.White, style = MaterialTheme.typography.titleMedium) }
                    }
                }
            }
        }
    }
}

private val KEYS = listOf("789÷", "456×", "123−", "0,=+").map(String::toList)

/** Rings at once: whoever opens this is looking for the iPhone. */
@Composable
internal fun FindScreen(state: WatchState, core: WatchCore) {
    LaunchedEffect(state.appConnected) { if (state.appConnected) core.ringPhone(true) }
    DisposableEffect(Unit) { onDispose { core.ringPhone(false) } }
    ListScreen(R.string.find_iphone) {
        when {
            !state.appConnected -> empty(R.drawable.ic_find_phone, R.string.not_connected_short) { stringResource(R.string.find_away) }
            state.ringingPhone -> {
                empty(R.drawable.ic_find_phone, R.string.iphone_rings) { "" }
                action(R.string.stop_ringing, primary = true) { core.ringPhone(false) }
            }
            else -> action(R.string.find_iphone, primary = true, icon = R.drawable.ic_find_phone) { core.ringPhone(true) }
        }
    }
}
