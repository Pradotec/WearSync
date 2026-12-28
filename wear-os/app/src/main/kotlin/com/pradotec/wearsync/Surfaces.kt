package com.pradotec.wearsync

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.text.format.DateFormat
import android.text.format.DateUtils
import androidx.wear.protolayout.ActionBuilders
import androidx.wear.protolayout.LayoutElementBuilders.Layout
import androidx.wear.protolayout.LayoutElementBuilders.LayoutElement
import androidx.wear.protolayout.ModifiersBuilders.Clickable
import androidx.wear.protolayout.TimelineBuilders
import androidx.wear.protolayout.material3.ColorScheme
import androidx.wear.protolayout.material3.MaterialScope
import androidx.wear.protolayout.material3.primaryLayout
import androidx.wear.protolayout.material3.text
import androidx.wear.protolayout.material3.textEdgeButton
import androidx.wear.protolayout.material3.titleCard
import androidx.wear.protolayout.types.argb
import androidx.wear.protolayout.types.layoutString
import androidx.wear.tiles.Material3TileService
import androidx.wear.tiles.RequestBuilders
import androidx.wear.tiles.TileBuilders
import androidx.wear.tiles.TileService
import androidx.wear.watchface.complications.data.ComplicationData
import androidx.wear.watchface.complications.data.ComplicationType
import androidx.wear.watchface.complications.data.LongTextComplicationData
import androidx.wear.watchface.complications.data.MonochromaticImage
import androidx.wear.watchface.complications.data.PlainComplicationText
import androidx.wear.watchface.complications.data.RangedValueComplicationData
import androidx.wear.watchface.complications.data.ShortTextComplicationData
import androidx.wear.watchface.complications.datasource.ComplicationDataSourceService
import androidx.wear.watchface.complications.datasource.ComplicationDataSourceUpdateRequester
import androidx.wear.watchface.complications.datasource.ComplicationDataTimeline
import androidx.wear.watchface.complications.datasource.ComplicationRequest
import androidx.wear.watchface.complications.datasource.TimeInterval
import androidx.wear.watchface.complications.datasource.TimelineEntry
import com.pradotec.wearsync.protocol.Agenda
import com.pradotec.wearsync.protocol.AgendaItem
import com.pradotec.wearsync.protocol.Weather
import com.pradotec.wearsync.ui.MainActivity
import com.pradotec.wearsync.ui.degrees
import com.pradotec.wearsync.ui.sky
import java.time.Instant
import java.time.LocalDate

// What WearSync shows outside its own screens: on watch faces and as a tile. Their system asks for the
// content; Surfaces.refresh tells it that there is something new.

object Surfaces {
    /** The parts of the state that these show. */
    data class Content(val battery: Int?, val charging: Boolean, val agenda: Agenda, val steps: Long, val goal: Int, val weather: Weather?)

    /** Steps by the hundred: each refresh costs energy. */
    fun content(state: WatchState) = Content(state.phoneBattery, state.phoneCharging, state.agenda, state.day.steps / 100, state.goals.steps, state.weather)

    /** Only what shows something that changed: each refresh costs energy. */
    fun refresh(context: Context, before: Content?, now: Content) {
        val battery = before?.battery != now.battery || before?.charging != now.charging
        val agenda = before?.agenda != now.agenda
        if (battery || agenda) TileService.getUpdater(context).requestUpdate(PhoneTile::class.java)
        val sources = listOf(
            PhoneBatteryComplication::class.java to battery, NextEventComplication::class.java to agenda,
            StepsComplication::class.java to (before?.steps != now.steps || before.goal != now.goal), WeatherComplication::class.java to (before?.weather != now.weather),
        )
        sources.filter { it.second }.forEach { (source, _) -> ComplicationDataSourceUpdateRequester.create(context, ComponentName(context, source)).requestUpdateAll() }
    }

    /** What to announce, and when: each item until it began, then the next one, then nothing. */
    fun schedule(agenda: Agenda, nowMs: Long): List<Slot> {
        val items = agenda.announced(nowMs).take(MAX_SLOTS)
        val starts = listOf(nowMs) + items.map { it.announcedUntilMs }
        return items.zip(starts) { item, from -> Slot(from, item.announcedUntilMs, item) }.filter { it.fromMs < it.untilMs }
    }

    class Slot(val fromMs: Long, val untilMs: Long, val item: AgendaItem)

    /** The hour today, otherwise the day as well. */
    fun time(context: Context, item: AgendaItem, nowMs: Long, short: Boolean): String {
        val hour = DateFormat.getTimeFormat(context).format(item.startMs)
        if (DateUtils.isToday(item.startMs) || item.startMs < nowMs) return hour
        val day = DateUtils.formatDateTime(context, item.startMs, DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_ABBREV_WEEKDAY)
        return if (short) day else "$day $hour"
    }

    private const val MAX_SLOTS = 10
}

private fun Context.complicationImage(icon: Int) = MonochromaticImage.Builder(Icon.createWithResource(this, icon)).build()

private fun Context.open(screen: String?): PendingIntent = PendingIntent.getActivity(
    this, 0, Intent(this, MainActivity::class.java).setAction(screen ?: "open-home"),
    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
)

private fun plain(text: String) = PlainComplicationText.Builder(text).build()

/** The iPhone's battery, for any watch face. */
class PhoneBatteryComplication : ComplicationDataSourceService() {
    override fun onComplicationRequest(request: ComplicationRequest, listener: ComplicationRequestListener) =
        listener.onComplicationData(data(request.complicationType, core.state.value.phoneBattery))

    override fun getPreviewData(type: ComplicationType) = data(type, 80)

    private fun data(type: ComplicationType, percent: Int?): ComplicationData? {
        val text = percent?.let { "$it%" } ?: "–"
        val description = plain(percent?.let { getString(R.string.phone_battery, it) } ?: getString(R.string.not_connected))
        return when (type) {
            ComplicationType.SHORT_TEXT -> ShortTextComplicationData.Builder(plain(text), description)
                .setMonochromaticImage(complicationImage(R.drawable.ic_phone))
                .setTapAction(open(null))
                .build()
            ComplicationType.RANGED_VALUE -> RangedValueComplicationData.Builder((percent ?: 0).toFloat(), 0f, 100f, description)
                .setText(plain(text))
                .setMonochromaticImage(complicationImage(R.drawable.ic_phone))
                .setTapAction(open(null))
                .build()
            else -> null
        }
    }
}

/** Today's steps, for any watch face. */
class StepsComplication : ComplicationDataSourceService() {
    override fun onComplicationRequest(request: ComplicationRequest, listener: ComplicationRequestListener) {
        val state = core.state.value
        listener.onComplicationData(data(request.complicationType, state.day.on(LocalDate.now()).steps, state.goals.steps))
    }

    override fun getPreviewData(type: ComplicationType) = data(type, 5_200, 8_000)

    private fun data(type: ComplicationType, steps: Long, goal: Int): ComplicationData? {
        val description = plain(getString(R.string.ring_steps, steps, goal))
        return when (type) {
            ComplicationType.SHORT_TEXT -> ShortTextComplicationData.Builder(plain("$steps"), description)
                .setMonochromaticImage(complicationImage(R.drawable.ic_workout))
                .setTapAction(open(MainActivity.ACTION_ACTIVITY))
                .build()
            ComplicationType.RANGED_VALUE -> RangedValueComplicationData.Builder(steps.coerceAtMost(goal.toLong()).toFloat(), 0f, goal.toFloat(), description)
                .setText(plain("$steps"))
                .setMonochromaticImage(complicationImage(R.drawable.ic_workout))
                .setTapAction(open(MainActivity.ACTION_ACTIVITY))
                .build()
            else -> null
        }
    }
}

/** The temperature outside, if the user turned the weather on. */
class WeatherComplication : ComplicationDataSourceService() {
    override fun onComplicationRequest(request: ComplicationRequest, listener: ComplicationRequestListener) {
        val weather = core.state.value.weather?.takeIf { it.isFresh(System.currentTimeMillis()) }
        listener.onComplicationData(data(request.complicationType, weather?.temperature, weather?.code))
    }

    override fun getPreviewData(type: ComplicationType) = data(type, 185, 2)

    private fun data(type: ComplicationType, temperature: Int?, code: Int?): ComplicationData? {
        if (type != ComplicationType.SHORT_TEXT) return null
        val text = temperature?.let(::degrees) ?: "–"
        val description = getString(R.string.weather) + " " + text + (code?.let { ", " + getString(sky(it)) } ?: "")
        return ShortTextComplicationData.Builder(plain(text), plain(description))
            .setMonochromaticImage(complicationImage(R.drawable.ic_weather))
            .setTapAction(open(MainActivity.ACTION_WEATHER))
            .build()
    }
}

/** The next event or reminder of the iPhone, for any watch face. */
class NextEventComplication : ComplicationDataSourceService() {
    override fun onComplicationRequest(request: ComplicationRequest, listener: ComplicationRequestListener) {
        val now = System.currentTimeMillis()
        val nothing = data(request.complicationType, "–", getString(R.string.nothing_planned)) ?: return listener.onComplicationData(null)
        val entries = Surfaces.schedule(core.state.value.agenda, now).mapNotNull { slot ->
            data(request.complicationType, slot.item, now)
                ?.let { TimelineEntry(TimeInterval(Instant.ofEpochMilli(slot.fromMs), Instant.ofEpochMilli(slot.untilMs)), it) }
        }
        listener.onComplicationDataTimeline(ComplicationDataTimeline(nothing, entries))
    }

    override fun getPreviewData(type: ComplicationType) = data(type, "14:30", getString(R.string.sample_event))

    private fun data(type: ComplicationType, item: AgendaItem, nowMs: Long) =
        data(type, Surfaces.time(this, item, nowMs, short = type == ComplicationType.SHORT_TEXT), item.title)

    private fun data(type: ComplicationType, time: String, title: String): ComplicationData? {
        val description = plain("$time $title")
        return when (type) {
            ComplicationType.SHORT_TEXT -> ShortTextComplicationData.Builder(plain(time), description)
                .setMonochromaticImage(complicationImage(R.drawable.ic_agenda))
                .setTapAction(open(MainActivity.ACTION_AGENDA))
                .build()
            ComplicationType.LONG_TEXT -> LongTextComplicationData.Builder(plain(title), description)
                .setTitle(plain(time))
                .setMonochromaticImage(complicationImage(R.drawable.ic_agenda))
                .setTapAction(open(MainActivity.ACTION_AGENDA))
                .build()
            else -> null
        }
    }
}

/** Unless the watch has its own colours, taken from its face. */
private val COLORS = ColorScheme(
    primary = 0xFF1E90FF.argb,
    onPrimary = 0xFF00111F.argb,
    primaryContainer = 0xFF0B3A66.argb,
    onPrimaryContainer = 0xFFD5EAFF.argb,
)

/** One swipe from the watch face: the iPhone's battery, what comes next, and the music. */
class PhoneTile : Material3TileService(defaultColorScheme = COLORS) {
    override suspend fun MaterialScope.tileResponse(requestParams: RequestBuilders.TileRequest): TileBuilders.Tile {
        val state = core.state.value
        val now = System.currentTimeMillis()
        val slots = Surfaces.schedule(state.agenda, now)
        val timeline = TimelineBuilders.Timeline.Builder()
        // Without validity: shown when no other entry applies.
        timeline.addTimelineEntry(entry(layout(state, null, now)).build())
        slots.forEach { slot ->
            timeline.addTimelineEntry(
                entry(layout(state, slot.item, now))
                    .setValidity(TimelineBuilders.TimeInterval.Builder().setStartMillis(slot.fromMs).setEndMillis(slot.untilMs).build())
                    .build(),
            )
        }
        return TileBuilders.Tile.Builder().setTileTimeline(timeline.build()).setFreshnessIntervalMillis(FRESHNESS_MS).build()
    }

    private fun entry(content: LayoutElement) =
        TimelineBuilders.TimelineEntry.Builder().setLayout(Layout.Builder().setRoot(content).build())

    private fun MaterialScope.layout(state: WatchState, next: AgendaItem?, now: Long): LayoutElement {
        val battery = state.phoneBattery?.let { getString(R.string.phone_battery, it) } ?: getString(R.string.not_connected_short)
        return primaryLayout(
            titleSlot = { text(battery.layoutString) },
            mainSlot = {
                titleCard(
                    onClick = open("agenda", MainActivity.ACTION_AGENDA),
                    title = { text((next?.title ?: getString(R.string.nothing_planned)).layoutString, maxLines = 2) },
                    content = next?.let { { text(Surfaces.time(this@PhoneTile, it, now, short = false).layoutString) } },
                )
            },
            bottomSlot = {
                textEdgeButton(open("music", MainActivity.ACTION_MUSIC)) { text(getString(R.string.music).layoutString) }
            },
        )
    }

    private fun open(id: String, action: String) = Clickable.Builder()
        .setId(id)
        .setOnClick(
            ActionBuilders.LaunchAction.Builder().setAndroidActivity(
                ActionBuilders.AndroidActivity.Builder()
                    .setPackageName(packageName)
                    .setClassName(MainActivity::class.java.name)
                    .addKeyToExtraMapping(MainActivity.EXTRA_SCREEN, ActionBuilders.stringExtra(action))
                    .build(),
            ).build(),
        ).build()

    private companion object {
        /** Only so that days are named again after midnight. */
        const val FRESHNESS_MS = 1_800_000L
    }
}
