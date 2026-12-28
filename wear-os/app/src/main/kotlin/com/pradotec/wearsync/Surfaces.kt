package com.pradotec.wearsync

import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.Futures
import androidx.wear.protolayout.material3.materialScope
import androidx.wear.protolayout.ResourceBuilders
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
import androidx.wear.protolayout.DimensionBuilders.expand
import androidx.wear.protolayout.layout.androidImageResource
import androidx.wear.protolayout.layout.imageResource
import androidx.wear.protolayout.material3.buttonGroup
import androidx.wear.protolayout.material3.icon
import androidx.wear.protolayout.material3.iconButton
import androidx.wear.protolayout.material3.primaryLayout
import androidx.wear.protolayout.material3.text
import androidx.wear.protolayout.material3.textEdgeButton
import androidx.wear.protolayout.material3.titleCard
import androidx.wear.protolayout.modifiers.LayoutModifier
import androidx.wear.protolayout.modifiers.contentDescription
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
import androidx.wear.watchface.complications.data.MonochromaticImageComplicationData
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
import java.text.NumberFormat
import java.time.Instant
import java.time.LocalDate
import java.util.Locale

// What WearSync shows outside its own screens: on watch faces and as a tile. Their system asks for the
// content; Surfaces.refresh tells it that there is something new.

object Surfaces {
    /** The parts of the state that these show. */
    data class Content(val battery: Int?, val charging: Boolean, val agenda: Agenda, val steps: Long, val goal: Int, val weather: Weather?, val waiting: Int)

    /** Steps by the hundred: each refresh costs energy. */
    fun content(state: WatchState) = Content(state.phoneBattery, state.phoneCharging, state.agenda, state.day.steps / 100, state.goals.steps, state.weather, state.notifications.size)

    /** Only what shows something that changed: each refresh costs energy. */
    fun refresh(context: Context, before: Content?, now: Content) {
        val battery = before?.battery != now.battery || before?.charging != now.charging
        val agenda = before?.agenda != now.agenda
        if (battery || agenda) TileService.getUpdater(context).requestUpdate(PhoneTile::class.java)
        if (before?.steps != now.steps || before.goal != now.goal) TileService.getUpdater(context).requestUpdate(FitnessTile::class.java)
        val sources = listOf(
            NotificationsComplication::class.java to (before?.waiting != now.waiting),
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

    fun number(value: Long): String = NumberFormat.getIntegerInstance().format(value)

    /** In the room of a watch face: 12,3k. */
    fun brief(value: Long): String = if (value < 10_000) "$value" else String.format(Locale.getDefault(), "%.1fk", value / 1_000.0)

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
            ComplicationType.SHORT_TEXT -> ShortTextComplicationData.Builder(plain(Surfaces.brief(steps)), description)
                .setMonochromaticImage(complicationImage(R.drawable.ic_workout))
                .setTapAction(open(MainActivity.ACTION_ACTIVITY))
                .build()
            ComplicationType.RANGED_VALUE -> RangedValueComplicationData.Builder(steps.coerceAtMost(goal.toLong()).toFloat(), 0f, goal.toFloat(), description)
                .setText(plain(Surfaces.brief(steps)))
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

private const val NO_TIME = "–"

/** The next event or reminder of the iPhone, for any watch face. */
class NextEventComplication : ComplicationDataSourceService() {
    override fun onComplicationRequest(request: ComplicationRequest, listener: ComplicationRequestListener) {
        val now = System.currentTimeMillis()
        val nothing = data(request.complicationType, NO_TIME, getString(R.string.nothing_planned)) ?: return listener.onComplicationData(null)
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
                .apply { if (time != NO_TIME) setTitle(plain(time)) }
                .setMonochromaticImage(complicationImage(R.drawable.ic_agenda))
                .setTapAction(open(MainActivity.ACTION_AGENDA))
                .build()
            else -> null
        }
    }
}

private val COLORS = ColorScheme(
    primary = 0xFF1E90FF.argb,
    onPrimary = 0xFF00111F.argb,
    primaryContainer = 0xFF0B3A66.argb,
    onPrimaryContainer = 0xFFD5EAFF.argb,
)

/** One swipe from the watch face: the iPhone's battery, what comes next, and the music. */
class PhoneTile : Material3TileService(allowDynamicTheme = false, defaultColorScheme = COLORS) {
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
                    onClick = this@PhoneTile.open("agenda", MainActivity.ACTION_AGENDA),
                    title = { text((next?.title ?: getString(R.string.nothing_planned)).layoutString, maxLines = 2) },
                    content = next?.let { { text(Surfaces.time(this@PhoneTile, it, now, short = false).layoutString) } },
                )
            },
            bottomSlot = {
                textEdgeButton(this@PhoneTile.open("music", MainActivity.ACTION_MUSIC)) { text(getString(R.string.music).layoutString) }
            },
        )
    }

    private companion object {
        /** Only so that days are named again after midnight. */
        const val FRESHNESS_MS = 1_800_000L
    }
}

private fun Context.open(id: String, action: String) = Clickable.Builder()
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

/** The day's movement, and one touch to start a workout. */
class FitnessTile : Material3TileService(allowDynamicTheme = false, defaultColorScheme = COLORS) {
    override suspend fun MaterialScope.tileResponse(requestParams: RequestBuilders.TileRequest): TileBuilders.Tile {
        val state = core.state.value
        val day = state.day.on(LocalDate.now())
        val root = primaryLayout(
            titleSlot = { text(getString(R.string.activity).layoutString) },
            mainSlot = {
                titleCard(
                    onClick = this@FitnessTile.open("activity", MainActivity.ACTION_ACTIVITY),
                    title = { text(getString(R.string.steps_short, Surfaces.number(day.steps)).layoutString, maxLines = 1) },
                    content = { text((getString(R.string.active_short, day.activeMinutes) + " · " + getString(R.string.hours_short, day.hours, state.goals.hours)).layoutString, maxLines = 2) },
                )
            },
            bottomSlot = { textEdgeButton(this@FitnessTile.open("workout", MainActivity.ACTION_WORKOUT)) { text(getString(R.string.workout_short).layoutString) } },
        )
        return single(root)
    }
}

/**
 * What is wanted at once, without looking for it in the app. Its icons are given when the watch asks for them: the tiles of
 * Wear OS 6 do not know those that come with the layout itself.
 */
@Suppress("DEPRECATION") // Its replacement shows nothing on Wear OS 6.
class ShortcutsTile : TileService() {
    override fun onTileRequest(requestParams: RequestBuilders.TileRequest): ListenableFuture<TileBuilders.Tile> {
        val root = materialScope(this, requestParams.deviceConfiguration, allowDynamicTheme = false, defaultColorScheme = COLORS) {
            primaryLayout(
                titleSlot = { text("WearSync".layoutString) },
                mainSlot = {
                    buttonGroup {
                        SHORTCUTS.forEach { (icon, name, action) ->
                            buttonGroupItem {
                                iconButton(
                                    onClick = open(action, action), modifier = LayoutModifier.contentDescription(getString(name)), width = expand(), height = expand(),
                                    iconContent = { icon("$icon") },
                                )
                            }
                        }
                    }
                },
                bottomSlot = { textEdgeButton(open("find", MainActivity.ACTION_FIND)) { text(getString(R.string.find_short).layoutString) } },
            )
        }
        return Futures.immediateFuture(
            TileBuilders.Tile.Builder().setResourcesVersion(BuildConfig.VERSION_NAME).setTileTimeline(TimelineBuilders.Timeline.fromLayoutElement(root)).build(),
        )
    }

    override fun onTileResourcesRequest(requestParams: RequestBuilders.ResourcesRequest): ListenableFuture<ResourceBuilders.Resources> {
        val icons = ResourceBuilders.Resources.Builder().setVersion(BuildConfig.VERSION_NAME)
        SHORTCUTS.forEach { (icon, _, _) -> icons.addIdToImageMapping("$icon", imageResource(androidImageResource(icon))) }
        return Futures.immediateFuture(icons.build())
    }

    private companion object {
        val SHORTCUTS = listOf(
            Triple(R.drawable.ic_timer, R.string.timer, MainActivity.ACTION_TIMER), Triple(R.drawable.ic_mic, R.string.voice_notes, MainActivity.ACTION_NOTES),
            Triple(R.drawable.ic_flashlight, R.string.flashlight, MainActivity.ACTION_FLASHLIGHT),
        )
    }
}

private fun single(root: LayoutElement) = TileBuilders.Tile.Builder().setTileTimeline(TimelineBuilders.Timeline.fromLayoutElement(root)).setFreshnessIntervalMillis(1_800_000).build()

/** How many notifications wait, which opens their list. */
class NotificationsComplication : ComplicationDataSourceService() {
    override fun onComplicationRequest(request: ComplicationRequest, listener: ComplicationRequestListener) =
        listener.onComplicationData(data(request.complicationType, core.state.value.notifications.size))

    override fun getPreviewData(type: ComplicationType) = data(type, 3)

    private fun data(type: ComplicationType, count: Int) = if (type != ComplicationType.SHORT_TEXT) null else
        ShortTextComplicationData.Builder(plain("$count"), plain(getString(R.string.notifications) + ", " + getString(R.string.on_iphone, count)))
            .setMonochromaticImage(complicationImage(R.drawable.ic_bell)).setTapAction(open(MainActivity.ACTION_NOTIFICATIONS)).build()
}

/** An icon of the watch face that opens one screen. */
abstract class ShortcutComplication(private val icon: Int, private val name: Int, private val action: String) : ComplicationDataSourceService() {
    override fun onComplicationRequest(request: ComplicationRequest, listener: ComplicationRequestListener) = listener.onComplicationData(getPreviewData(request.complicationType))

    override fun getPreviewData(type: ComplicationType): ComplicationData? = if (type != ComplicationType.MONOCHROMATIC_IMAGE) null else
        MonochromaticImageComplicationData.Builder(complicationImage(icon), plain(getString(name))).setTapAction(open(action)).build()
}

class TimerComplication : ShortcutComplication(R.drawable.ic_timer, R.string.timer, MainActivity.ACTION_TIMER)
class AssistantComplication : ShortcutComplication(R.drawable.ic_assistant, R.string.assistant, MainActivity.ACTION_ASSISTANTS)
class HomeComplication : ShortcutComplication(R.drawable.ic_home, R.string.home, MainActivity.ACTION_HOME)
