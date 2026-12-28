package com.pradotec.wearsync.ui

import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.wear.compose.material3.FilledIconButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.IconButtonDefaults
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.semantics.Role
import com.pradotec.wearsync.health.DaySummary
import java.text.NumberFormat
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
import com.pradotec.wearsync.health.Intervals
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

// Rings

@Composable
internal fun ActivityScreen(state: WatchState, open: (String) -> Unit) = ListScreen(null) {
    val day = state.day.on(LocalDate.now())
    val goals = state.goals
    val measured = state.health?.permitted?.contains(HealthKind.STEPS) == true
    item { Rings(bare(), day, goals) }
    if (!measured) {
        note(R.string.activity_needs_access)
        action(R.string.allow_health, primary = true) { open(Route.HEALTH_SYNC) }
    }
    ring({ MaterialTheme.colorScheme.primaryDim }) { stringResource(R.string.ring_steps, day.steps, goals.steps) }
    ring({ Orange }) { stringResource(R.string.ring_active, day.activeMinutes, goals.activeMinutes) }
    ring({ Green }) { stringResource(R.string.ring_hours, day.hours, goals.hours) }
    action(R.string.workout, icon = R.drawable.ic_dumbbell) { open(Route.WORKOUT) }
    action(R.string.my_week, icon = R.drawable.ic_calendar) { open(Route.HISTORY) }
    action(R.string.goals, icon = R.drawable.ic_settings) { open(Route.GOALS) }
    note(R.string.rings_meaning)
}

private fun TransformingLazyColumnScope.ring(color: @Composable () -> Color, text: @Composable () -> String) = item {
    Row(bare().padding(horizontal = 14.dp, vertical = 2.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).background(color(), CircleShape))
        Text(text(), style = MaterialTheme.typography.titleSmall)
    }
}

@Composable
private fun Rings(modifier: Modifier, day: DayActivity, goals: Goals) {
    val description = listOf(
        stringResource(R.string.ring_steps, day.steps, goals.steps),
        stringResource(R.string.ring_active, day.activeMinutes, goals.activeMinutes),
        stringResource(R.string.ring_hours, day.hours, goals.hours),
    ).joinToString()
    Box(modifier.clearAndSetSemantics { contentDescription = description }, contentAlignment = Alignment.Center) {
        Ring(day.steps.toFloat() / goals.steps, MaterialTheme.colorScheme.primary, 176)
        Ring(day.activeMinutes.toFloat() / goals.activeMinutes, Orange, 146)
        Ring(day.hours.toFloat() / goals.hours, Green, 116)
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(NumberFormat.getIntegerInstance().format(day.steps), style = MaterialTheme.typography.titleLarge)
            Text(stringResource(R.string.steps).lowercase(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun Ring(progress: Float, color: Color, size: Int) = CircularProgressIndicator(
    progress = { progress.coerceIn(0f, 1f) },
    modifier = Modifier.size(size.dp),
    colors = ProgressIndicatorDefaults.colors(indicatorColor = color, trackColor = color.copy(alpha = 0.2f)),
    strokeWidth = 12.dp,
)

@Composable
internal fun HistoryScreen(state: WatchState, open: (Long) -> Unit) {
    val today = LocalDate.now()
    // The day under way, or the last one when nothing was measured since, is not in the history yet.
    val days = state.activityHistory.with(state.day).days.associateBy { it.date }
    var chosen by remember { mutableStateOf(today) }
    val formatter = remember { DateTimeFormatter.ofPattern("EEEE d MMMM") }
    ListScreen(R.string.my_week) {
        item { Week(bare(), days, today, state.goals.steps, chosen) { chosen = it } }
        line(style = { MaterialTheme.typography.labelMedium }) { chosen.format(formatter) }
        val day = days[chosen]
        note { if (day == null) stringResource(R.string.not_measured) else stringResource(R.string.day_figures, day.steps, day.activeMinutes) }
        // The longer one says more only once there is more than a month.
        val longer = state.activityHistory.days.any { it.date < today.minusDays(30) }
        listOfNotNull(30 to R.string.average_month, (90 to R.string.average_quarter).takeIf { longer }).forEach { (count, name) ->
            state.activityHistory.averageSteps(today, count)?.let { steps -> note { stringResource(name, NumberFormat.getIntegerInstance().format(steps)) } }
        }
        if (state.activityHistory.workouts.isNotEmpty()) header(R.string.last_workouts)
        items(state.activityHistory.workouts) { workout ->
            val context = LocalContext.current
            Entry(stringResource(title(workout.activity)), whenStarted(context, workout.startMs), icon = R.drawable.ic_dumbbell) { open(workout.startMs) }
        }
    }
}

/** A bar for each day, and the goal across. Touch one to read it. */
@Composable
private fun Week(modifier: Modifier, days: Map<LocalDate, DaySummary>, today: LocalDate, goal: Int, chosen: LocalDate, choose: (LocalDate) -> Unit) {
    val highest = maxOf(goal.toLong(), days.values.maxOfOrNull { it.steps } ?: 0L)
    val initial = remember { DateTimeFormatter.ofPattern("EEEEE") }
    val outline = MaterialTheme.colorScheme.outline
    Row(
        modifier.height(104.dp).padding(horizontal = 14.dp).drawBehind {
            val bars = size.height - 20.dp.toPx()
            val y = bars * (1 - goal.toFloat() / highest)
            drawLine(outline, Offset(0f, y), Offset(size.width, y), 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f)))
        },
        Arrangement.SpaceBetween,
    ) {
        (History.DAYS - 1L downTo 0L).map(today::minusDays).forEach { date ->
            val steps = days[date]?.steps ?: 0
            val description = date.format(DateTimeFormatter.ofPattern("EEEE")) + ", " + if (steps > 0) stringResource(R.string.steps_short, "$steps") else stringResource(R.string.not_measured)
            Column(
                Modifier.weight(1f).fillMaxHeight().clickable(role = Role.Button) { choose(date) }.clearAndSetSemantics { contentDescription = description },
                Arrangement.Bottom, Alignment.CenterHorizontally,
            ) {
                Box(Modifier.weight(1f), contentAlignment = Alignment.BottomCenter) {
                    val color = if (date == chosen) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.primaryContainer
                    if (steps > 0) Box(Modifier.width(16.dp).fillMaxHeight((steps.toFloat() / highest).coerceAtLeast(0.06f)).background(color, RoundedCornerShape(6.dp)))
                }
                Text(date.format(initial), Modifier.height(20.dp), style = MaterialTheme.typography.labelSmall, color = if (date == today) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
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
    header(R.string.workouts)
    toggle(goals.spoken, R.string.spoken, if (hasVoice) R.string.spoken_detail else R.string.no_voice, hasVoice) { core.setGoals(goals.copy(spoken = it)) }
    goal(R.string.rest_time, goals.restSeconds, 30..300 step 15) { core.setGoals(goals.copy(restSeconds = it)) }
    header(R.string.intervals)
    val plan = goals.intervals
    goal(R.string.interval_rounds, plan.rounds, 0..20 step 1) { core.setGoals(goals.copy(intervals = plan.copy(rounds = it))) }
    if (plan.rounds > 0) {
        goal(R.string.interval_effort, plan.effortSeconds, 15..600 step 15) { core.setGoals(goals.copy(intervals = plan.copy(effortSeconds = it))) }
        goal(R.string.interval_recovery, plan.recoverySeconds, 15..600 step 15) { core.setGoals(goals.copy(intervals = plan.copy(recoverySeconds = it))) }
    }
    header(R.string.heart_zones)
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
            items(WorkoutChoice.entries) { Entry(stringResource(label(it)), icon = R.drawable.ic_dumbbell) { start(it) } }
        }
        workout.running -> LiveWorkout(workout, goals.maxHeartRate, watch.followed, core, goals.intervals)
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
internal fun LiveWorkout(workout: WorkoutState, maxHeartRate: Int, route: Way?, core: WatchCore, intervals: Intervals = Intervals()) {
    val now by produceState(SystemClock.elapsedRealtime(), workout) {
        while (true) {
            value = SystemClock.elapsedRealtime()
            delay(1_000)
        }
    }
    val haptics = LocalHapticFeedback.current
    ListScreen(null) {
        val activeMs = workout.activeMsAt(now)
        timer(activeMs)
        note {
            stringResource(title(workout.activity)) + when {
                workout.phase == WorkoutState.Phase.STARTING -> " · " + stringResource(R.string.workout_starting)
                workout.phase == WorkoutState.Phase.PAUSED -> " · " + stringResource(R.string.workout_paused)
                workout.gps == WorkoutState.Gps.SEARCHING -> " · " + stringResource(R.string.gps_searching)
                else -> ""
            }
        }
        workout.guidance?.let { figure(if (it.stage == Guidance.Stage.OFF) Orange else Color.Unspecified) { guidanceText(it) } }
        if (workout.activity != WorkoutActivity.STRENGTH) intervals.at(activeMs)?.let { part ->
            figure(if (part.effort) Orange else Green) { (if (part.effort) stringResource(R.string.effort, part.round, intervals.rounds) else stringResource(R.string.recovery)) + " · " + duration(part.leftMs) }
        }
        item { Live(bare(), workout, maxHeartRate) }
        if (workout.activity == WorkoutActivity.STRENGTH && workout.phase == WorkoutState.Phase.ACTIVE) {
            val rest = workout.restUntilMs?.minus(now)?.takeIf { it > 0 }
            if (rest != null) figure(Orange) { stringResource(R.string.resting, DateUtils.formatElapsedTime((rest + 999) / 1_000)) }
            action(if (rest != null) R.string.skip_rest else R.string.set_done, detail = { stringResource(R.string.sets_done, workout.sets) }) {
                haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                core.health.workouts.set()
            }
        }
        // Ending takes two steps: a sleeve must not do it.
        if (workout.phase != WorkoutState.Phase.STARTING) item {
            Row(bare().padding(vertical = 4.dp), Arrangement.spacedBy(18.dp, Alignment.CenterHorizontally)) {
                if (workout.phase == WorkoutState.Phase.ACTIVE) Round(R.drawable.ic_pause, stringResource(R.string.pause), filled = true, size = 60) {
                    haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                    core.health.workouts.pause()
                } else {
                    val end = stringResource(R.string.end_workout)
                    FilledIconButton(
                        { core.health.workouts.end() }, Modifier.size(60.dp).semantics { contentDescription = end },
                        colors = IconButtonDefaults.filledIconButtonColors(MaterialTheme.colorScheme.errorContainer, MaterialTheme.colorScheme.onErrorContainer),
                    ) { Icon(painterResource(R.drawable.ic_stop), null, Modifier.size(28.dp)) }
                    Round(R.drawable.ic_play, stringResource(R.string.resume), filled = true, size = 60) {
                        haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                        core.health.workouts.resume()
                    }
                }
            }
        }
        if (route != null && workout.guidance != null) item { RouteMap(route, workout.guidance!!) }
        workout.splits.lastOrNull()?.let { split(it) }
        totals(workout, activeMs)
    }
}

/** What is looked at on the move: large figures, two by two. */
@Composable
private fun Live(modifier: Modifier, workout: WorkoutState, maxHeartRate: Int) {
    val zone = workout.heartRate?.let { HeartZones.of(it, maxHeartRate) }?.takeIf { it > 0 }
    val pace = workout.speed?.let { speed(workout.activity, it) }?.invoke()
    val figures = buildList {
        workout.heartRate?.let { add(Triple("$it", zone?.let { stringResource(R.string.zone, it) } ?: stringResource(R.string.bpm), zone?.let(::zoneColor))) }
        if (workout.distanceMetres > 0) add(Triple(String.format(Locale.getDefault(), "%.2f", workout.distanceMetres / 1_000), "km", null))
        pace?.let { add(Triple(it.substringBefore(' '), it.substringAfter(' '), null)) }
        if (workout.kilocalories >= 1) add(Triple("${workout.kilocalories.toInt()}", "kcal", null))
    }
    Column(modifier) {
        figures.chunked(2).forEach { pair ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
                pair.forEach { (value, unit, color) ->
                    Column(Modifier.weight(1f).padding(vertical = 1.dp).semantics(mergeDescendants = true) {}, horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(value, color = color ?: Color.Unspecified, style = MaterialTheme.typography.titleLarge, maxLines = 1)
                        Text(unit, color = color ?: MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                    }
                }
            }
        }
    }
}

private fun TransformingLazyColumnScope.timer(activeMs: Long) = item {
    Text(
        DateUtils.formatElapsedTime(activeMs / 1_000), bare(), textAlign = TextAlign.Center,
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
    Text(text(), bare().padding(vertical = 2.dp), color = color, textAlign = TextAlign.Center, style = MaterialTheme.typography.titleMedium)
}

private fun TransformingLazyColumnScope.details(splits: List<Split>, zoneMs: List<Long>) {
    if (zoneMs.any { it > 0 }) {
        header(R.string.heart_zones)
        items(zoneMs.withIndex().toList()) { (index, ms) ->
            Text(
                stringResource(R.string.zone_time, index + 1, DateUtils.formatElapsedTime(ms / 1_000)), Modifier.fillMaxWidth(),
                textAlign = TextAlign.Center, color = zoneColor(index + 1),
            )
        }
    }
    if (splits.isNotEmpty()) header(R.string.splits)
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
internal fun title(activity: WorkoutActivity): Int = when (activity) {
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
