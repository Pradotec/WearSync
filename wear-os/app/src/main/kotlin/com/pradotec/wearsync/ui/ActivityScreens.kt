package com.pradotec.wearsync.ui

import android.content.Context
import android.os.SystemClock
import android.text.format.DateUtils
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.wear.compose.foundation.lazy.TransformingLazyColumnScope
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.material3.CircularProgressIndicator
import androidx.wear.compose.material3.FilledTonalButton
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ProgressIndicatorDefaults
import androidx.wear.compose.material3.Slider
import androidx.wear.compose.material3.SwitchButton
import androidx.wear.compose.material3.Text
import com.pradotec.wearsync.Coach
import com.pradotec.wearsync.R
import com.pradotec.wearsync.WatchCore
import com.pradotec.wearsync.WatchState
import com.pradotec.wearsync.health.DayActivity
import com.pradotec.wearsync.health.Goals
import com.pradotec.wearsync.health.History
import com.pradotec.wearsync.health.HeartZones
import com.pradotec.wearsync.health.Split
import com.pradotec.wearsync.health.WorkoutChoice
import com.pradotec.wearsync.health.WorkoutState
import com.pradotec.wearsync.health.WorkoutSummary
import com.pradotec.wearsync.protocol.Guidance
import com.pradotec.wearsync.protocol.Route as Way
import com.pradotec.wearsync.protocol.HealthKind
import com.pradotec.wearsync.protocol.WorkoutActivity
import kotlinx.coroutines.delay
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

internal val Orange = Color(0xFFFF9F43)
private val Green = Color(0xFF3DDC97)

// Rings

@Composable
internal fun ActivityScreen(state: WatchState, open: (String) -> Unit) = ListScreen(R.string.activity) {
    val day = state.day.on(LocalDate.now())
    val goals = state.goals
    val measured = state.health?.permitted?.contains(HealthKind.STEPS) == true
    if (!measured) {
        note(R.string.activity_needs_access)
        action(R.string.allow_health, primary = true) { open(Route.HEALTH_SYNC) }
    }
    item { Rings(day, goals) }
    val lines = listOf(
        Triple(R.string.ring_steps, listOf<Number>(day.steps, goals.steps), null),
        Triple(R.string.ring_active, listOf<Number>(day.activeMinutes, goals.activeMinutes), Orange),
        Triple(R.string.ring_hours, listOf<Number>(day.hours, goals.hours), Green),
    )
    items(lines) { (label, values, color) ->
        Text(
            stringResource(label, *values.toTypedArray()), Modifier.fillMaxWidth(), textAlign = TextAlign.Center,
            style = MaterialTheme.typography.titleSmall, color = color ?: MaterialTheme.colorScheme.primary,
        )
    }
    action(R.string.workout) { open(Route.WORKOUT) }
    action(R.string.my_week) { open(Route.HISTORY) }
    action(R.string.goals) { open(Route.GOALS) }
    note(R.string.rings_meaning)
}

@Composable
private fun Rings(day: DayActivity, goals: Goals) {
    val description = listOf(
        stringResource(R.string.ring_steps, day.steps, goals.steps),
        stringResource(R.string.ring_active, day.activeMinutes, goals.activeMinutes),
        stringResource(R.string.ring_hours, day.hours, goals.hours),
    ).joinToString()
    Box(Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = description }, contentAlignment = Alignment.Center) {
        Ring(day.steps.toFloat() / goals.steps, MaterialTheme.colorScheme.primary, 132)
        Ring(day.activeMinutes.toFloat() / goals.activeMinutes, Orange, 104)
        Ring(day.hours.toFloat() / goals.hours, Green, 76)
    }
}

@Composable
private fun Ring(progress: Float, color: Color, size: Int) = CircularProgressIndicator(
    progress = { progress.coerceIn(0f, 1f) },
    modifier = Modifier.size(size.dp),
    colors = ProgressIndicatorDefaults.colors(indicatorColor = color, trackColor = color.copy(alpha = 0.2f)),
    strokeWidth = 11.dp,
)

@Composable
internal fun HistoryScreen(state: WatchState, open: (Long) -> Unit) {
    val today = LocalDate.now()
    // The day under way, or the last one when nothing was measured since, is not in the history yet.
    val days = state.activityHistory.with(state.day).days.associateBy { it.date }
    val formatter = remember { DateTimeFormatter.ofPattern("EEE d") }
    ListScreen(R.string.my_week) {
        items((0L until History.DAYS).map(today::minusDays)) { date ->
            val day = days[date]
            Column(Modifier.fillMaxWidth().padding(vertical = 4.dp).semantics(mergeDescendants = true) {}, horizontalAlignment = Alignment.CenterHorizontally) {
                Text(date.format(formatter), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(day?.let { stringResource(R.string.day_figures, it.steps, it.activeMinutes) } ?: stringResource(R.string.not_measured))
                if (day != null) {
                    val part = (day.steps.toFloat() / state.goals.steps).coerceIn(0.01f, 1f)
                    Box(Modifier.fillMaxWidth(part).height(4.dp).background(MaterialTheme.colorScheme.primary, CircleShape))
                }
            }
        }
        if (state.activityHistory.workouts.isNotEmpty()) item { ListHeader { Text(stringResource(R.string.last_workouts)) } }
        items(state.activityHistory.workouts) { workout ->
            val context = LocalContext.current
            FilledTonalButton({ open(workout.startMs) }, Modifier.fillMaxWidth(), secondaryLabel = { Text(whenStarted(context, workout.startMs)) }) {
                Text(stringResource(title(workout.activity)))
            }
        }
    }
}

private fun whenStarted(context: Context, atMs: Long): String =
    DateUtils.formatDateTime(context, atMs, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_ALL)

@Composable
internal fun PastWorkoutScreen(workout: WorkoutSummary?) {
    if (workout == null) return ListScreen(R.string.workout) { note(R.string.not_measured) } // pushed out by newer ones
    val context = LocalContext.current
    val figures = WorkoutState(
        workout.activity, indoor = false, WorkoutState.Phase.SAVED, distanceMetres = workout.metres.toDouble(),
        kilocalories = workout.kilocalories.toDouble(), heartRate = workout.heartRate.takeIf { it > 0 },
    )
    ListScreen(title(workout.activity)) {
        note { whenStarted(context, workout.startMs) }
        figures(figures, workout.activeMs)
        details(workout.splits, workout.zoneMs)
    }
}

@Composable
internal fun GoalsScreen(goals: Goals, core: WatchCore) {
    val context = LocalContext.current
    val hasVoice = remember { Coach.hasVoice(context) }
    ListScreen(R.string.goals) { goals(goals, core, hasVoice) }
}

private fun TransformingLazyColumnScope.goals(goals: Goals, core: WatchCore, hasVoice: Boolean) {
    goal(R.string.goal_steps, goals.steps, 2_000..20_000 step 1_000) { core.setGoals(goals.copy(steps = it)) }
    goal(R.string.goal_active, goals.activeMinutes, 10..120 step 5) { core.setGoals(goals.copy(activeMinutes = it)) }
    goal(R.string.goal_hours, goals.hours, 4..16 step 1) { core.setGoals(goals.copy(hours = it)) }
    item { ListHeader { Text(stringResource(R.string.workouts)) } }
    item {
        SwitchButton(goals.spoken, { core.setGoals(goals.copy(spoken = it)) }, Modifier.fillMaxWidth(), enabled = hasVoice, secondaryLabel = { Text(stringResource(if (hasVoice) R.string.spoken_detail else R.string.no_voice)) }) {
            Text(stringResource(R.string.spoken))
        }
    }
    goal(R.string.rest_time, goals.restSeconds, 30..300 step 15) { core.setGoals(goals.copy(restSeconds = it)) }
    item { ListHeader { Text(stringResource(R.string.heart_zones)) } }
    if (goals.maxHeartRate == 0) {
        action(R.string.set_max_heart_rate) { core.setGoals(goals.copy(maxHeartRate = 185)) }
    } else {
        goal(R.string.max_heart_rate, goals.maxHeartRate, HeartZones.MAXIMUM step 5) { core.setGoals(goals.copy(maxHeartRate = it)) }
        action(R.string.no_zones) { core.setGoals(goals.copy(maxHeartRate = 0)) }
    }
    note(R.string.zones_meaning)
}

private fun TransformingLazyColumnScope.goal(@StringRes label: Int, value: Int, range: IntProgression, change: (Int) -> Unit) {
    note { stringResource(label, value) }
    item { Slider(value = value, onValueChange = change, valueProgression = range, modifier = Modifier.fillMaxWidth(), segmented = false) }
}

// Workouts

@Composable
internal fun WorkoutScreen(goals: Goals, watch: WatchState, core: WatchCore, routes: () -> Unit, start: (WorkoutChoice) -> Unit, close: () -> Unit) {
    val state by core.health.workouts.state.collectAsStateWithLifecycle()
    val workout = state
    when {
        workout == null -> ListScreen(R.string.workout) {
            if (watch.routes.isNotEmpty()) action(R.string.route, detail = { watch.followed?.name ?: stringResource(R.string.no_route) }) { routes() }
            items(WorkoutChoice.entries) { FilledTonalButton({ start(it) }, Modifier.fillMaxWidth()) { Text(stringResource(label(it))) } }
        }
        workout.running -> LiveWorkout(workout, goals.maxHeartRate, watch.followed, core)
        else -> ListScreen(title(workout.activity)) {
            when (workout.phase) {
                WorkoutState.Phase.SAVED -> {
                    figures(workout, workout.activeMs)
                    details(workout.splits, workout.zoneMs)
                    note(R.string.workout_saved)
                }
                WorkoutState.Phase.TOO_SHORT -> note(R.string.workout_too_short)
                else -> note(problem(workout.problem))
            }
            action(R.string.done, primary = true) {
                core.health.workouts.close()
                close()
            }
        }
    }
}

@Composable
private fun LiveWorkout(workout: WorkoutState, maxHeartRate: Int, route: Way?, core: WatchCore) {
    val now by produceState(SystemClock.elapsedRealtime(), workout) {
        while (true) {
            value = SystemClock.elapsedRealtime()
            delay(1_000)
        }
    }
    ListScreen(title(workout.activity)) {
        when (workout.phase) {
            WorkoutState.Phase.STARTING -> note(R.string.workout_starting)
            WorkoutState.Phase.PAUSED -> note(R.string.workout_paused)
            else -> if (workout.gps == WorkoutState.Gps.SEARCHING) note(R.string.gps_searching)
        }
        val activeMs = workout.activeMsAt(now)
        timer(activeMs)
        workout.guidance?.let { figure(if (it.stage == Guidance.Stage.OFF) Orange else Color.Unspecified) { guidanceText(it) } }
        // What is looked at on the move, on two lines, so that the button stays on the first screen.
        workout.heartRate?.let { beats ->
            val zone = HeartZones.of(beats, maxHeartRate)?.takeIf { it > 0 }
            figure(zone?.let(::zoneColor) ?: Color.Unspecified) {
                listOfNotNull(stringResource(R.string.current_heart_rate, beats), zone?.let { stringResource(R.string.zone, it) }).joinToString(" · ")
            }
        }
        if (workout.distanceMetres > 0) {
            val pace = workout.speed?.let { speed(workout.activity, it) }
            figure { listOfNotNull(stringResource(R.string.kilometres, workout.distanceMetres / 1_000), pace?.invoke()).joinToString(" · ") }
        }
        if (workout.activity == WorkoutActivity.STRENGTH && workout.phase == WorkoutState.Phase.ACTIVE) {
            val rest = workout.restUntilMs?.minus(now)?.takeIf { it > 0 }
            if (rest != null) figure(Orange) { stringResource(R.string.resting, DateUtils.formatElapsedTime((rest + 999) / 1_000)) }
            action(if (rest != null) R.string.skip_rest else R.string.set_done, detail = { stringResource(R.string.sets_done, workout.sets) }) { core.health.workouts.set() }
        }
        // Ending takes two steps: a sleeve must not do it.
        when (workout.phase) {
            WorkoutState.Phase.ACTIVE -> action(R.string.pause, primary = true) { core.health.workouts.pause() }
            WorkoutState.Phase.PAUSED -> {
                action(R.string.resume, primary = true) { core.health.workouts.resume() }
                action(R.string.end_workout) { core.health.workouts.end() }
            }
            else -> Unit
        }
        if (route != null && workout.guidance != null) item { RouteMap(route, workout.guidance!!) }
        workout.splits.lastOrNull()?.let { split(it) }
        totals(workout, activeMs)
    }
}

private fun TransformingLazyColumnScope.timer(activeMs: Long) = item {
    Text(
        DateUtils.formatElapsedTime(activeMs / 1_000), Modifier.fillMaxWidth(), textAlign = TextAlign.Center,
        style = MaterialTheme.typography.displayMedium, color = MaterialTheme.colorScheme.primary,
    )
}

/** Once it is over. Nothing is shown for what this watch does not measure. */
private fun TransformingLazyColumnScope.figures(workout: WorkoutState, activeMs: Long) {
    timer(activeMs)
    workout.heartRate?.let { beats -> figure { stringResource(R.string.average_heart_rate, beats) } }
    if (workout.distanceMetres > 0) figure { stringResource(R.string.kilometres, workout.distanceMetres / 1_000) }
    totals(workout, activeMs)
}

private fun TransformingLazyColumnScope.totals(workout: WorkoutState, activeMs: Long) {
    if (activeMs >= 10_000 && workout.distanceMetres >= 50) speed(workout.activity, workout.distanceMetres * 1_000 / activeMs)?.let { average ->
        figure { stringResource(R.string.on_average, average()) }
    }
    if (workout.ascentMetres >= 1) figure { stringResource(R.string.ascent, workout.ascentMetres.toInt()) }
    if (workout.repetitions > 0) figure { stringResource(R.string.repetitions, workout.repetitions) }
    if (workout.sets > 0 && !workout.running) figure { stringResource(R.string.sets_done, workout.sets) }
    workout.vo2Max?.let { value -> figure { stringResource(R.string.vo2_max_value, value) } }
    if (workout.kilocalories >= 1) figure { stringResource(R.string.total_kilocalories, workout.kilocalories.toInt()) }
}

private fun TransformingLazyColumnScope.figure(color: Color = Color.Unspecified, text: @Composable () -> String) = item {
    Text(text(), Modifier.fillMaxWidth().padding(vertical = 2.dp), color = color, textAlign = TextAlign.Center, style = MaterialTheme.typography.titleMedium)
}

private fun TransformingLazyColumnScope.details(splits: List<Split>, zoneMs: List<Long>) {
    if (zoneMs.any { it > 0 }) {
        item { ListHeader { Text(stringResource(R.string.heart_zones)) } }
        items(zoneMs.withIndex().toList()) { (index, ms) ->
            Text(
                stringResource(R.string.zone_time, index + 1, DateUtils.formatElapsedTime(ms / 1_000)), Modifier.fillMaxWidth(),
                textAlign = TextAlign.Center, color = zoneColor(index + 1),
            )
        }
    }
    if (splits.isNotEmpty()) item { ListHeader { Text(stringResource(R.string.splits)) } }
    splits.forEach { split(it) }
}

private fun TransformingLazyColumnScope.split(split: Split) =
    figure { stringResource(R.string.split, split.number * split.metres / 1_000, DateUtils.formatElapsedTime(split.activeMs / 1_000)) }

private fun zoneColor(zone: Int) = when (zone) {
    1 -> Color(0xFF8AB4F8)
    2 -> Green
    3 -> Color(0xFFFFD54F)
    4 -> Orange
    else -> Color(0xFFFF6B6B)
}

/** As speed when cycling and as pace otherwise. Null when nearly still, where a pace means nothing. */
private fun speed(activity: WorkoutActivity, metresPerSecond: Double): (@Composable () -> String)? {
    if (metresPerSecond < 0.3) return null
    if (activity == WorkoutActivity.CYCLING) return { stringResource(R.string.speed, metresPerSecond * 3.6) }
    val seconds = (1_000 / metresPerSecond).toInt() // per kilometre
    return { stringResource(R.string.pace, String.format(Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60)) }
}

@StringRes
private fun problem(problem: WorkoutState.Problem?): Int = when (problem) {
    WorkoutState.Problem.UNSUPPORTED -> R.string.workout_unsupported
    WorkoutState.Problem.OTHER_APP -> R.string.workout_other_app
    WorkoutState.Problem.PERMISSION -> R.string.workout_permission
    WorkoutState.Problem.SYSTEM, null -> R.string.workout_failed
}

@StringRes
private fun label(choice: WorkoutChoice): Int = when (choice) {
    WorkoutChoice.TREADMILL -> R.string.treadmill
    WorkoutChoice.INDOOR_BIKE -> R.string.indoor_bike
    else -> title(choice.activity)
}

@StringRes
private fun title(activity: WorkoutActivity): Int = when (activity) {
    WorkoutActivity.RUNNING -> R.string.running
    WorkoutActivity.WALKING -> R.string.walking
    WorkoutActivity.HIKING -> R.string.hiking
    WorkoutActivity.CYCLING -> R.string.cycling
    WorkoutActivity.STRENGTH -> R.string.strength
    WorkoutActivity.HIIT -> R.string.hiit
    WorkoutActivity.ELLIPTICAL -> R.string.elliptical
    WorkoutActivity.ROWING -> R.string.rowing
    WorkoutActivity.YOGA -> R.string.yoga
    else -> R.string.other_workout
}
