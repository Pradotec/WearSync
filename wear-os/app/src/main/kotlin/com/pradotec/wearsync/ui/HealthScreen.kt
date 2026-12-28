package com.pradotec.wearsync.ui

import android.text.format.DateUtils
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.wear.compose.foundation.lazy.TransformingLazyColumnScope
import androidx.wear.compose.material3.Card
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Text
import com.pradotec.wearsync.R
import com.pradotec.wearsync.WatchCore
import com.pradotec.wearsync.WatchState
import java.text.NumberFormat

/** The user's day in Apple Health, from every source: the watch's own counts are on the activity screen. */
@Composable
internal fun HealthScreen(state: WatchState, permissionMissing: Boolean, core: WatchCore, open: (String) -> Unit) {
    val openSync = { open(Route.HEALTH_SYNC) }
    val context = LocalContext.current
    LaunchedEffect(state.appConnected) { core.requestHealthSummary() }
    // Yesterday's totals are not today's, so an old summary is not shown at all.
    val summary = state.healthSummary?.takeIf { DateUtils.isToday(it.atMs) }
    fun clock(atMs: Long) = DateUtils.formatDateTime(context, atMs, DateUtils.FORMAT_SHOW_TIME)
    ListScreen(R.string.health) {
        if (permissionMissing) action(R.string.health_sync, primary = true, detail = { stringResource(R.string.health_access_missing) }, onClick = openSync)
        when {
            summary == null -> note(if (state.appConnected) R.string.summary_off else R.string.summary_needs_app)
            summary.isEmpty -> note(R.string.summary_empty)
            else -> {
                summary.steps?.let { figure(R.string.steps, { number(it) }, summary.distanceMetres?.let { metres -> { stringResource(R.string.kilometres, metres / 1000.0) } }) }
                summary.heartRate?.let { figure(R.string.heart_rate, { stringResource(R.string.current_heart_rate, it) }, { clock(summary.heartRateAtMs) }) }
                summary.restingHeartRate?.let { figure(R.string.resting_heart_rate, { stringResource(R.string.current_heart_rate, it) }) }
                summary.sleep?.let { night ->
                    figure(R.string.sleep, { duration(night.asleepMinutes) }, {
                        val stages = if (night.deepMinutes + night.remMinutes == 0) "" else "\n" + stringResource(R.string.sleep_stages, duration(night.deepMinutes), duration(night.remMinutes))
                        "${clock(night.startMs)} – ${clock(night.endMs)}$stages"
                    })
                }
                summary.activeKilocalories?.let { figure(R.string.active_energy, { stringResource(R.string.kilocalories, number(it)) }) }
                note { stringResource(R.string.summary_from, clock(summary.atMs)) }
            }
        }
        action(R.string.measure_heart, icon = R.drawable.ic_pulse) { open(Route.HEART) }
        action(R.string.breathe, icon = R.drawable.ic_breathe) { open(Route.BREATHE) }
        action(R.string.reminders, icon = R.drawable.ic_bell) { open(Route.REMINDERS) }
        if (!permissionMissing) action(R.string.health_sync, onClick = openSync)
    }
}

private fun TransformingLazyColumnScope.figure(@StringRes label: Int, value: @Composable () -> String, detail: (@Composable () -> String)? = null) = item {
    Card(onClick = {}, enabled = false, modifier = full(), transformation = edge()) {
        Text(stringResource(label), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primaryDim)
        Text(value(), style = MaterialTheme.typography.titleLarge)
        detail?.let { Text(it(), style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Start, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

@Composable
private fun duration(minutes: Int) = stringResource(R.string.hours_minutes, minutes / 60, minutes % 60)

private fun number(value: Long) = NumberFormat.getIntegerInstance().format(value)
