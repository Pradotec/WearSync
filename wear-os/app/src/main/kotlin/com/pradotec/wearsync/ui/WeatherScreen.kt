package com.pradotec.wearsync.ui

import android.content.Context
import android.text.format.DateUtils
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.text.util.LocalePreferences
import androidx.compose.ui.semantics.semantics
import androidx.wear.compose.foundation.lazy.TransformingLazyColumnScope
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Text
import com.pradotec.wearsync.R
import com.pradotec.wearsync.WatchCore
import com.pradotec.wearsync.WatchState
import com.pradotec.wearsync.protocol.Weather
import kotlin.math.roundToInt

@Composable
internal fun WeatherScreen(state: WatchState, core: WatchCore) {
    LaunchedEffect(state.appConnected) { core.requestWeather() }
    val context = LocalContext.current
    val now = System.currentTimeMillis()
    val weather = state.weather?.takeIf { it.isFresh(now) }
    ListScreen(R.string.weather) {
        if (weather == null) return@ListScreen empty(R.drawable.ic_cloud, null, if (state.appConnected) R.string.weather_off else R.string.weather_needs_app)
        item {
            Text(
                "${symbol(weather.code, weather.isDay)} ${degrees(weather.temperature)}", Modifier.fillMaxWidth(),
                textAlign = TextAlign.Center, style = MaterialTheme.typography.displayMedium,
            )
        }
        item { Text(stringResource(sky(weather.code)), Modifier.fillMaxWidth(), textAlign = TextAlign.Center, style = MaterialTheme.typography.titleMedium) }
        note { stringResource(R.string.feels_like, degrees(weather.apparent)) }
        val today = weather.today
        today?.rainIn?.let { minutes -> line(style = { MaterialTheme.typography.titleSmall }) { if (minutes == 0) stringResource(R.string.rain_now) else stringResource(R.string.rain_soon, minutes) } }
        val hours = weather.hours.filter { it.startMs > now - DateUtils.HOUR_IN_MILLIS }.take(HOURS)
        if (hours.isNotEmpty()) header(R.string.next_hours)
        items(hours) { Line(bare(), clock(context, it.startMs), symbol(it.code, it.isDay), it.code, degrees(it.temperature), it.rain) }
        val days = weather.days.filter { it.noonMs > now - DateUtils.DAY_IN_MILLIS / 2 }
        if (days.isNotEmpty()) header(R.string.next_days)
        items(days) { Line(bare(), weekday(context, it.noonMs), symbol(it.code), it.code, "${degrees(it.low)} / ${degrees(it.high)}", it.rain) }
        if (today != null) {
            header(R.string.weather_today)
            if (today.sunriseMs > 0 && today.sunsetMs > 0) fact(R.string.sun) { "${clock(context, today.sunriseMs)} – ${clock(context, today.sunsetMs)}" }
            today.wind?.let { wind -> fact(R.string.wind) { today.gusts?.takeIf { it > wind }?.let { stringResource(R.string.wind_gusts, wind, it) } ?: stringResource(R.string.wind_speed, wind) } }
            today.uv?.let { uv -> fact(R.string.uv) { "${(uv / 10.0).roundToInt()}" } }
        }
        note { stringResource(R.string.weather_from, clock(context, weather.atMs)) }
    }
}

@Composable
private fun Line(modifier: Modifier, time: String, symbol: String, code: Int, temperature: String, rain: Int?) {
    val chance = rain?.takeIf { it >= 10 }?.let { stringResource(R.string.rain_chance, it) }
    val description = listOfNotNull(time, stringResource(sky(code)), temperature, chance).joinToString()
    Row(modifier.padding(horizontal = 16.dp, vertical = 3.dp).clearAndSetSemantics { contentDescription = description }, Arrangement.SpaceBetween) {
        Text(time, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Text(symbol + (rain?.takeIf { it >= 10 }?.let { " $it%" }.orEmpty()), Modifier.weight(1.2f), textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium)
        Text(temperature, Modifier.weight(1.2f), textAlign = TextAlign.End, style = MaterialTheme.typography.bodyMedium)
    }
}

private fun TransformingLazyColumnScope.fact(@StringRes name: Int, value: @Composable () -> String) = item {
    Row(bare().padding(horizontal = 16.dp, vertical = 4.dp).semantics(mergeDescendants = true) {}, Arrangement.SpaceBetween) {
        Text(stringResource(name), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value(), style = MaterialTheme.typography.bodyMedium)
    }
}

private const val HOURS = 12

private fun clock(context: Context, atMs: Long): String = DateUtils.formatDateTime(context, atMs, DateUtils.FORMAT_SHOW_TIME)
private fun weekday(context: Context, atMs: Long): String =
    DateUtils.formatDateTime(context, atMs, DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_ABBREV_WEEKDAY)

/** In the unit of the watch's language and region. */
internal fun degrees(tenths: Int): String {
    val celsius = tenths / 10.0
    val value = if (LocalePreferences.getTemperatureUnit() == LocalePreferences.TemperatureUnit.FAHRENHEIT) celsius * 9 / 5 + 32 else celsius
    return "${value.roundToInt()}°"
}

/** One line for the home screen and the watch face. */
@StringRes
internal fun sky(code: Int): Int = when (code) {
    0, 1 -> R.string.sky_clear
    2 -> R.string.sky_partly
    3 -> R.string.sky_cloudy
    in 45..48 -> R.string.sky_fog
    in 51..57 -> R.string.sky_drizzle
    in 61..67, in 80..82 -> R.string.sky_rain
    in 71..77, in 85..86 -> R.string.sky_snow
    in 95..99 -> R.string.sky_storm
    else -> R.string.sky_unknown
}

private fun symbol(code: Int, isDay: Boolean = true) = when (sky(code)) {
    R.string.sky_clear -> if (isDay) "☀️" else "🌙"
    R.string.sky_partly -> if (isDay) "⛅" else "☁️"
    R.string.sky_cloudy -> "☁️"
    R.string.sky_fog -> "🌫️"
    R.string.sky_drizzle -> "🌦️"
    R.string.sky_rain -> "🌧️"
    R.string.sky_snow -> "🌨️"
    R.string.sky_storm -> "⛈️"
    else -> ""
}
