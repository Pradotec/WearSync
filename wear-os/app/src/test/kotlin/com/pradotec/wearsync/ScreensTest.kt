package com.pradotec.wearsync

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.wear.compose.material3.AppScaffold
import com.pradotec.wearsync.ancs.AncsNotification
import com.pradotec.wearsync.ancs.Category
import com.pradotec.wearsync.ancs.InboxItem
import com.pradotec.wearsync.bluetooth.LinkStateMachine
import com.pradotec.wearsync.health.DayActivity
import com.pradotec.wearsync.health.Goals
import com.pradotec.wearsync.media.NowPlaying
import com.pradotec.wearsync.protocol.Agenda
import com.pradotec.wearsync.protocol.AgendaItem
import com.pradotec.wearsync.protocol.Answer
import com.pradotec.wearsync.protocol.AnswerState
import com.pradotec.wearsync.protocol.Assistant
import com.pradotec.wearsync.protocol.CameraStatus
import com.pradotec.wearsync.protocol.Card
import com.pradotec.wearsync.health.WorkoutState
import com.pradotec.wearsync.protocol.HealthSummary
import com.pradotec.wearsync.protocol.Night
import com.pradotec.wearsync.protocol.TaskList
import com.pradotec.wearsync.protocol.Weather
import com.pradotec.wearsync.protocol.WorkoutActivity
import com.pradotec.wearsync.health.DaySummary
import com.pradotec.wearsync.health.History
import com.pradotec.wearsync.health.WorkoutSummary
import com.pradotec.wearsync.protocol.Home
import com.pradotec.wearsync.protocol.HomeItem
import com.pradotec.wearsync.protocol.Mail
import com.pradotec.wearsync.protocol.MailList
import com.pradotec.wearsync.protocol.MailText
import com.pradotec.wearsync.ui.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.time.LocalDate

/** Draws the screens as on the watch: to look at them, and to know that each one can be drawn at all, in French, with much or nothing in it. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "fr-w227dp-h227dp-small-notlong-round-watch-xhdpi-keyshidden-nonav")
class ScreensTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val now = System.currentTimeMillis()
    private fun notification(id: Int, app: String, title: String, text: String, category: Category = Category.OTHER, positive: String? = null, negative: String? = "Effacer") = InboxItem(
        id, AncsNotification(id.toLong(), category, "org.$app", title, "", text, "", silent = false, important = false, preExisting = false, positive, negative), app, live = true, now - id * 240_000L,
    )
    private val claude = Assistant(1, "Claude")
    private val full = WatchState(
        link = LinkStateMachine.State.READY, paired = true, appConnected = true, phoneBattery = 77,
        notifications = listOf(
            notification(1, "WhatsApp", "Élodie Martin", "On se retrouve à 19 h devant le cinéma ?"), notification(2, "Gmail", "La Poste", "Votre colis arrive demain."),
            notification(40, "Claude", "Claude Code", "La tâche est terminée."),
        ),
        media = NowPlaying(app = "Musique", title = "Les Champs-Élysées", artist = "Joe Dassin", durationMs = 160_000, playing = true, rate = 1f, positionMs = 60_000, positionAtMs = 0, volume = 0.6f),
        agenda = Agenda(listOf(AgendaItem("1", "Dentiste", "12 rue de la Paix", now + 1_500_000, now + 5_100_000, false, false), AgendaItem("2", "Appeler le garage", "", now - 90_000_000, now - 90_000_000, false, true))),
        assistants = listOf(claude, Assistant(2, "ChatGPT"), Assistant(3, "Home Assistant")),
        talk = Talk(claude, listOf(Talk.Turn("Quel temps fera-t-il demain ?", Answer(AnswerState.ANSWERED, "Il fera beau à Paris, avec 12 degrés l’après-midi. Prenez une veste le matin.")))),
        home = Home(Home.Status.CONNECTED, listOf(
            HomeItem("light.a", "Salon", HomeItem.Kind.LEVEL, "60 %", true), HomeItem("switch.b", "Machine à café", HomeItem.Kind.TOGGLE, "off", false), HomeItem("switch.c", "Lampe du jardin", HomeItem.Kind.TOGGLE, "on", true),
            HomeItem("cover.d", "Volet", HomeItem.Kind.COVER, "closed", false), HomeItem("climate.e", "Chauffage", HomeItem.Kind.CLIMATE, "19.4° → 20.0°", true), HomeItem("scene.f", "Soirée film", HomeItem.Kind.ACTION, "", false),
            HomeItem("lock.g", "Porte", HomeItem.Kind.LOCK, "locked", true), HomeItem("sensor.h", "Dehors", HomeItem.Kind.SENSOR, "4.2 °C", false),
        )),
        mail = MailList(MailList.State.COMPLETE, listOf(Mail("a:1", "Gmail", "Camille Roux", "Compte rendu de lundi", now - 600_000, true), Mail("b:2", "Yahoo", "La Banque", "Relevé du mois de décembre disponible", now - 9_000_000, false))),
        mailText = MailText("a:1", "Bonjour,\n\nVoici le compte rendu de la réunion de lundi. Dites-moi si tout est exact.\n\nCamille"),
        weather = Weather(now, 84, 61, 61, true, List(8) { Weather.Hour(now + it * 3_600_000L, 80 - it * 5, if (it % 3 == 0) 61 else 2, it * 10) }, List(5) { Weather.Day(now + it * 86_400_000L, 3, 20, 90, 40) }, Weather.Today(now - 9_000_000, now + 9_000_000, 22, 41, 35, listOf(0, 0, 3, 5))),
        lists = listOf(TaskList("Courses", listOf(TaskList.Item("1", "Pain"), TaskList.Item("2", "Œufs"), TaskList.Item("3", "Papier cadeau et ruban"))), TaskList("Bricolage", listOf(TaskList.Item("4", "Vis")))),
        water = Water(LocalDate.now(), 850), place = Place(48.85, 2.35, now),
        cards = listOf(Card("Boulangerie", Card.Format.QR, "CLIENT-42"), Card("Marché", Card.Format.EAN_13, "4006381333931")),
        healthSummary = HealthSummary(now, 9_120, 6_840, 412, 71, now, 58, Night(now - 40_000_000, now - 12_000_000, 432, 81, 98)),
        activityHistory = History(List(7) { DaySummary(LocalDate.now().minusDays(it.toLong()), 9_000L - it * 1_100, 40 - it * 3, 11 - it) }, listOf(WorkoutSummary(now - 90_000_000, WorkoutActivity.RUNNING, 1_845_000, 5_230, 402, 148))),
        day = DayActivity(LocalDate.now(), steps = 5_240),
        notes = NotesState(listOf(VoiceNote(now - 100_000, 42_000, false), VoiceNote(now - 9_000_000, 83_000, true))),
    )

    private var shown by mutableStateOf<Pair<Int, @Composable () -> Unit>>(0 to {})
    private var count = 0

    private fun picture(name: String, scrolls: Int = 0, content: @Composable () -> Unit) {
        compose.runOnUiThread { shown = ++count to content }
        repeat(10) {
            compose.mainClock.advanceTimeBy(200)
            compose.waitForIdle()
        }
        save(name)
        repeat(scrolls) {
            compose.onRoot().performTouchInput { swipeUp(startY = height * 0.75f, endY = height * 0.2f, durationMillis = 600) }
            compose.mainClock.advanceTimeBy(1_500)
            save("$name-${it + 1}")
        }
    }

    private fun save(name: String) {
        val view = compose.activity.window.decorView
        val whole = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(whole))
        val round = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        Canvas(round).apply {
            drawColor(0xFF333333.toInt())
            clipPath(Path().apply { addCircle(view.width / 2f, view.height / 2f, view.width / 2f, Path.Direction.CW) })
            drawBitmap(whole, 0f, 0f, Paint())
        }
        File("build/screens").apply { mkdirs() }.resolve("%02d-%s.png".format(count, name)).outputStream().use { round.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun `every screen can be drawn`() {
        File("build/screens").deleteRecursively()
        val core = WatchCore(compose.activity)
        compose.mainClock.autoAdvance = false
        compose.setContent { WearSyncTheme { AppScaffold { key(shown.first) { shown.second() } } } }
        val call = notification(9, "Téléphone", "Élodie Martin", "Appel entrant", Category.INCOMING_CALL, "Accepter", "Refuser")
        val empty = WatchState(link = LinkStateMachine.State.ADVERTISING)

        picture("home", 4) { HomeScreen(full, null, core, false, {}, {}) }
        picture("home-new", 2) { HomeScreen(empty, null, core, false, {}, {}) }
        picture("fitness") { FitnessScreen {} }
        picture("tools", 1) { ToolsScreen(full, core) {} }
        picture("music") { MusicScreen(full, core) }
        picture("music-empty") { MusicScreen(full.copy(media = NowPlaying()), core) }
        picture("notifications", 1) { NotificationsScreen(full, core) {} }
        picture("notifications-empty") { NotificationsScreen(full.copy(notifications = emptyList()), core) {} }
        picture("notification", 1) { NotificationScreen(full.notifications[0], full, core, {}, {}) }
        picture("call") { CallScreen(call, core) }
        picture("ongoing") { OngoingCallScreen("Élodie Martin", core) }
        picture("mails", 1) { MailsScreen(full, core) {} }
        picture("mail", 2) { MailScreen("a:1", full, core) {} }
        picture("assistants") { AssistantsScreen(full) {} }
        picture("talk", 1) { TalkScreen(1, full, core) }
        picture("home-control", 4) { HomeControlScreen(full, core) }
        picture("notes", 1) { NotesScreen(full, core) {} }
        picture("note", 1) { NoteScreen(full.notes.notes[0], full, core) {} }
        picture("activity", 1) { ActivityScreen(full) {} }
        picture("health", 1) { HealthScreen(full, false, core) {} }
        picture("cards") { CardsScreen(full) {} }
        picture("find") { FindScreen(full.copy(ringingPhone = true), core) }
        picture("face", 1) { FaceScreen() }
        picture("lists") { ListsScreen(full) {} }
        picture("tasks") { TasksScreen(0, full, core) }
        picture("water") { WaterScreen(full, core) }
        picture("compass") { CompassScreen(full, core) }
        picture("weather", 3) { WeatherScreen(full, core) }
        picture("weather-off") { WeatherScreen(empty, core) }
        picture("card") { CardScreen(full.cards[0]) }
        picture("week", 1) { HistoryScreen(full) {} }
        picture("workouts") { WorkoutScreen(full.goals, full, core, {}, {}) {} }
        picture("reminders", 2) { RemindersScreen(full, core) }
        val run = WorkoutState(WorkoutActivity.RUNNING, false, WorkoutState.Phase.ACTIVE, 1_845_000, android.os.SystemClock.elapsedRealtime(), 148, 5_230.0, 402.0, speed = 2.9)
        picture("workout", 1) { LiveWorkout(run, 185, null, core) }
        picture("intervals") { LiveWorkout(run, 185, null, core, com.pradotec.wearsync.health.Intervals(20, 60, 60)) }
        picture("goals", 3) { GoalsScreen(Goals(intervals = com.pradotec.wearsync.health.Intervals(8)), core) }
        picture("workout-paused") { LiveWorkout(run.copy(phase = WorkoutState.Phase.PAUSED), 0, null, core) }
        picture("strength") { LiveWorkout(WorkoutState(WorkoutActivity.STRENGTH, true, WorkoutState.Phase.ACTIVE, 600_000, android.os.SystemClock.elapsedRealtime(), 112, kilocalories = 80.0, sets = 3), 0, null, core) }
        picture("camera") { CameraScreen(full.copy(camera = CameraStatus(CameraStatus.State.OPEN, false, CameraStatus.Photo.SAVED)), core) }
        picture("keypad") { KeypadScreen(null, core) }
        picture("callee", 1) { CalleeScreen(Callee("Élodie Martin", listOf(com.pradotec.wearsync.messages.PhoneNumber("+33 6 12 34 56 78"))), full, core) }
        val clock = ClockState(
            listOf(Alarm(1, 420, java.time.DayOfWeek.entries.take(5).toSet()), Alarm(2, 540, enabled = false)), listOf(Countdown(1, 600_000, now + 431_000, 600_000), Countdown(2, 180_000, null, 65_000)),
            listOf("Asia/Tokyo", "America/New_York", "Asia/Kolkata"), stopwatch = Stopwatch(null, 83_400, listOf(41_200, 83_400)),
        )
        picture("clock", 1) { ClockScreen(clock) {} }
        picture("timers", 1) { TimersScreen(clock, core.clock, false) {} }
        picture("alarms", 1) { AlarmsScreen(clock, core.clock, true, {}) {} }
        picture("alarm", 1) { AlarmScreen(clock.alarms[0], core.clock) {} }
        picture("stopwatch", 1) { StopwatchScreen(clock, core.clock) }
        picture("world") { WorldClockScreen(clock) {} }
        picture("cities") { CitiesScreen(clock, core.clock) }
        picture("ring-timer") { RingScreen(Ring(600_000, null), core.clock) }
        picture("ring-alarm") { RingScreen(Ring(0, 420), core.clock) }
        picture("calculator") { CalculatorScreen() }
        picture("breathe") { BreatheScreen(core) }
    }
}
