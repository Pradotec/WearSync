package com.pradotec.wearsync.ui

import android.os.VibrationEffect
import android.os.VibratorManager
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.wear.compose.foundation.lazy.TransformingLazyColumnScope
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.material3.FilledTonalButton
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Slider
import androidx.wear.compose.material3.SwitchButton
import androidx.wear.compose.material3.Text
import com.pradotec.wearsync.R
import kotlinx.coroutines.withContext
import com.pradotec.wearsync.WatchCore
import com.pradotec.wearsync.WatchState
import com.pradotec.wearsync.health.HeartReading
import com.pradotec.wearsync.health.ReminderSettings
import com.pradotec.wearsync.health.measureHeart

@Composable
internal fun RemindersScreen(state: WatchState, core: WatchCore) {
    val current = state.reminders
    ListScreen(R.string.reminders) {
        toggle(current.stand, R.string.remind_stand, R.string.remind_stand_detail) { core.setReminders(current.copy(stand = it)) }
        toggle(current.breatheAt != null, R.string.remind_breathe, R.string.remind_breathe_detail) {
            core.setReminders(current.copy(breatheAt = if (it) DEFAULT_HOUR else null))
        }
        current.breatheAt?.let { hour ->
            slider(hour, R.string.remind_hour, ReminderSettings.BREATHE_HOURS) { core.setReminders(current.copy(breatheAt = it)) }
        }
        toggle(current.heartRateAbove != null, R.string.remind_heart, R.string.remind_heart_detail) {
            core.setReminders(current.copy(heartRateAbove = if (it) DEFAULT_HEART_RATE else null))
        }
        current.heartRateAbove?.let { rate ->
            slider(rate, R.string.remind_from, ReminderSettings.HEART_RATES) { core.setReminders(current.copy(heartRateAbove = it)) }
        }
        toggle(current.workouts, R.string.remind_workout, R.string.remind_workout_detail) { core.setReminders(current.copy(workouts = it)) }
        note(R.string.reminders_note)
    }
}

private fun TransformingLazyColumnScope.toggle(checked: Boolean, label: Int, detail: Int, change: (Boolean) -> Unit) = item {
    SwitchButton(checked, change, Modifier.fillMaxWidth(), secondaryLabel = { Text(stringResource(detail)) }) { Text(stringResource(label)) }
}

private fun TransformingLazyColumnScope.slider(value: Int, label: Int, range: IntProgression, change: (Int) -> Unit) {
    note { stringResource(label, value) }
    item { Slider(value = value, onValueChange = change, valueProgression = range, modifier = Modifier.fillMaxWidth(), segmented = false) }
}

@Composable
internal fun HeartScreen(allowed: Boolean, openAccess: () -> Unit) {
    if (!allowed) return ListScreen(R.string.heart_rate) {
        note(R.string.heart_needs_access)
        action(R.string.allow_health, primary = true, onClick = openAccess)
    }
    val context = LocalContext.current
    val flow = remember { measureHeart(context) }
    val reading by flow.collectAsStateWithLifecycle(HeartReading.Searching, minActiveState = Lifecycle.State.RESUMED)
    ListScreen(R.string.heart_rate) {
        when (val current = reading) {
            is HeartReading.Beats -> item {
                Text(
                    stringResource(R.string.current_heart_rate, current.bpm), Modifier.fillMaxWidth(), textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.displaySmall, color = MaterialTheme.colorScheme.primary,
                )
            }
            HeartReading.Searching -> note(R.string.heart_searching)
            HeartReading.NotWorn -> note(R.string.heart_not_worn)
            HeartReading.Failed -> note(R.string.heart_failed)
        }
        note(R.string.heart_note)
    }
}

/** Slow breathing, out longer than in, guided by a circle and by vibrations: it works with closed eyes. */
@Composable
internal fun BreatheScreen() {
    var minutes by remember { mutableStateOf<Int?>(null) }
    var done by remember { mutableStateOf(false) }
    val chosen = minutes
    if (chosen != null) return Breathing(chosen) {
        done = true
        minutes = null
    }
    ListScreen(if (done) R.string.breathe_done else R.string.breathe) {
        items(listOf(1, 3, 5)) { choice ->
            FilledTonalButton({ minutes = choice }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.breathe_minutes, choice)) }
        }
    }
}

private object RealTime : MotionDurationScale {
    override val scaleFactor = 1f
}

@Composable
private fun Breathing(minutes: Int, finish: () -> Unit) {
    val vibrator = LocalContext.current.getSystemService(VibratorManager::class.java).defaultVibrator
    val view = LocalView.current
    val size = remember { Animatable(SMALL) }
    var inhaling by remember { mutableStateOf(true) }
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
    LaunchedEffect(minutes) {
        // The circle gives the rhythm, so it lasts as long as it should even when animations are turned off.
        withContext(RealTime) {
            repeat(minutes * 60_000 / (INHALE_MS + EXHALE_MS)) {
                inhaling = true
                vibrator.vibrate(VibrationEffect.createOneShot(80, VibrationEffect.DEFAULT_AMPLITUDE))
                size.animateTo(1f, tween(INHALE_MS, easing = FastOutSlowInEasing))
                inhaling = false
                vibrator.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 40, 80, 40), -1))
                size.animateTo(SMALL, tween(EXHALE_MS, easing = FastOutSlowInEasing))
            }
        }
        vibrator.vibrate(VibrationEffect.createOneShot(300, VibrationEffect.DEFAULT_AMPLITUDE))
        finish()
    }
    Box(Modifier.fillMaxSize(), Alignment.Center) {
        Box(
            Modifier.size(180.dp).graphicsLayer { scaleX = size.value; scaleY = size.value }
                .background(MaterialTheme.colorScheme.primaryContainer, CircleShape),
        )
        Text(stringResource(if (inhaling) R.string.inhale else R.string.exhale), style = MaterialTheme.typography.titleLarge)
    }
}

private const val DEFAULT_HOUR = 15
private const val DEFAULT_HEART_RATE = 120
private const val SMALL = 0.45f
private const val INHALE_MS = 4_000
private const val EXHALE_MS = 6_000
