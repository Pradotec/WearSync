package com.pradotec.wearsync.ui

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.pradotec.wearsync.HandsFree
import com.pradotec.wearsync.LinkService
import com.pradotec.wearsync.OngoingCall
import com.pradotec.wearsync.Ring
import com.pradotec.wearsync.WorkoutService
import com.pradotec.wearsync.bluetooth.LinkController
import com.pradotec.wearsync.bluetooth.LinkLog
import com.pradotec.wearsync.core
import com.pradotec.wearsync.health.HealthSync
import com.pradotec.wearsync.health.WorkoutChoice
import com.pradotec.wearsync.health.WorkoutRecorder
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private var openedCall: Int? = null
    private var openedDialled: OngoingCall? = null
    private var openedRing: Ring? = null
    private var openItem by mutableStateOf<Int?>(null)
    private var missingPermissions by mutableStateOf(emptyList<String>())

    private var openScreen by mutableStateOf<String?>(null)
    private var callsAllowed by mutableStateOf(false)
    private var requestedWorkout: WorkoutChoice? = null
    private var missingHealth by mutableStateOf(emptyList<String>())

    private var heartAllowed by mutableStateOf(false)

    /** Background access is asked for after these, and must not wait for those refused. */
    private var healthAnswered = false

    /** Asked for by a button that has no other purpose, and not refused before as far as Android tells. */
    private var insisting = emptyList<String>()

    private val permissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        // After a second refusal, Android does not ask any more: only its settings can change that.
        val silent = insisting.isNotEmpty() && insisting.none { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED || shouldShowRequestPermissionRationale(it) }
        insisting = emptyList()
        if (HealthSync.HEART_RATE_PERMISSION in it) healthAnswered = true
        onPermissions()
        if (silent) openSettings()
        // Whatever the answers: a workout does without what was refused, if it can.
        requestedWorkout?.let(::startWorkout)
        requestedWorkout = null
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) readIntent(intent)
        lifecycleScope.launch { repeatOnLifecycle(Lifecycle.State.RESUMED) { core.state.collect { openCall(it.ringingCall); openDialled(it.ongoingCall); openRing(it.clock.ringing) } } }
        setContent {
            WearSyncTheme {
                WatchApp(
                    core = core,
                    missingPermissions = missingPermissions,
                    onRequestPermissions = { request(missingPermissions) },
                    missingHealth = missingHealth,
                    onRequestHealth = { request(missingHealth) },
                    onStartWorkout = ::requestWorkout,
                    openScreen = openScreen,
                    onScreenOpened = { openScreen = null },
                    heartAllowed = heartAllowed,
                    callsAllowed = callsAllowed,
                    onRequestCalls = { request(HandsFree.PERMISSIONS) },
                    openItem = openItem,
                    onItemOpened = { openItem = null },
                )
            }
        }
    }

    private fun request(missing: List<String>) {
        insisting = if (missing.any(::shouldShowRequestPermissionRationale)) emptyList() else missing
        permissions.launch(missing.toTypedArray())
    }

    private fun openSettings() {
        try {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
        } catch (e: ActivityNotFoundException) {
            LinkLog.add("no settings page: ${e.javaClass.simpleName}")
        }
    }

    private fun requestWorkout(choice: WorkoutChoice) {
        val missing = WorkoutRecorder.permissions(choice).filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isEmpty()) return startWorkout(choice)
        requestedWorkout = choice
        permissions.launch(missing.toTypedArray())
    }

    private fun startWorkout(choice: WorkoutChoice) {
        core.health.workouts.start(choice)
        WorkoutService.start(this)
    }

    /** While an app is in use, Android announces a call without opening its screen. Once: the user may leave it. */
    private fun openCall(id: Int?) {
        if (id == null || id == openedCall) return
        openedCall = id
        startActivity(Intent(this, CallActivity::class.java))
    }

    private fun openRing(ring: Ring?) {
        if (ring == openedRing) return
        openedRing = ring
        if (ring != null) startActivity(Intent(this, RingActivity::class.java))
    }

    private fun openDialled(call: OngoingCall?) {
        if (call == openedDialled) return
        openedDialled = call
        if (call?.dialled == true) startActivity(Intent(this, CallActivity::class.java))
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        readIntent(intent)
    }

    /** Also covers a permission changed in the system settings meanwhile. */
    override fun onResume() {
        super.onResume()
        onPermissions()
    }

    private fun onPermissions() {
        missingPermissions = REQUIRED.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        // Background access can only be asked once the rest has been answered.
        val known = HealthSync.PERMISSIONS.filter(::exists)
        val foreground = known.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        val background = checkSelfPermission(HealthSync.BACKGROUND_PERMISSION) != PackageManager.PERMISSION_GRANTED
        missingHealth = when {
            foreground.size == known.size || foreground.isNotEmpty() && !healthAnswered -> foreground
            background -> listOf(HealthSync.BACKGROUND_PERMISSION)
            else -> foreground
        }
        heartAllowed = checkSelfPermission(HealthSync.HEART_RATE_PERMISSION) == PackageManager.PERMISSION_GRANTED
        callsAllowed = core.handsFree.allowed
        LinkService.start(this)
        core.permissionsChanged()
    }

    /** Those of Health Connect depend on the version of the watch. */
    private fun exists(permission: String) = try {
        packageManager.getPermissionInfo(permission, 0)
        true
    } catch (_: PackageManager.NameNotFoundException) {
        false
    }

    private fun readIntent(intent: Intent) {
        when (intent.getStringExtra(EXTRA_SCREEN) ?: intent.action) {
            Intent.ACTION_VIEW_PERMISSION_USAGE -> openScreen = Route.HEALTH_SYNC
            ACTION_HEALTH -> openScreen = Route.HEALTH
            ACTION_MUSIC -> openScreen = Route.MUSIC
            ACTION_ACTIVITY -> openScreen = Route.ACTIVITY
            ACTION_WORKOUT -> openScreen = Route.WORKOUT
            ACTION_AGENDA -> openScreen = Route.AGENDA
            ACTION_WEATHER -> openScreen = Route.WEATHER
            ACTION_CARDS -> openScreen = Route.CARDS
            ACTION_HOME -> openScreen = Route.HOME_CONTROL
            ACTION_NOTES -> openScreen = Route.NOTES
            ACTION_ASSISTANTS -> openScreen = Route.ASSISTANTS
            ACTION_MAIL -> openScreen = Route.MAILS
            ACTION_REMOTE -> openScreen = Route.REMOTE
            ACTION_LOGIN_CODES -> openScreen = Route.LOGIN_CODES
            ACTION_CHECK -> openScreen = Route.CHECK
            ACTION_CALLS -> openScreen = Route.CALLS
            ACTION_BREATHE -> openScreen = Route.BREATHE
            ACTION_CAMERA -> openScreen = Route.CAMERA
            ACTION_HEART -> openScreen = Route.HEART
            ACTION_CLOCK -> openScreen = Route.CLOCK
            ACTION_FLASHLIGHT -> openScreen = Route.FLASHLIGHT
            ACTION_FIND -> openScreen = Route.TOOLS
            ACTION_NOTIFICATIONS -> openScreen = Route.NOTIFICATIONS
            ACTION_FACE -> openScreen = Route.FACE
            ACTION_LISTS -> openScreen = Route.LISTS
            ACTION_WATER -> openScreen = Route.WATER
            ACTION_TIMER -> openScreen = Route.TIMERS
            ACTION_ALARMS -> openScreen = Route.ALARMS
        }
        if (intent.hasExtra(EXTRA_ITEM)) openItem = intent.getIntExtra(EXTRA_ITEM, 0)
    }

    companion object {
        const val EXTRA_ITEM = "item"
        const val ACTION_MUSIC = "com.pradotec.wearsync.MUSIC"
        const val ACTION_ACTIVITY = "com.pradotec.wearsync.ACTIVITY"
        const val ACTION_WORKOUT = "com.pradotec.wearsync.WORKOUT"
        const val ACTION_CALLS = "com.pradotec.wearsync.CALLS"
        const val ACTION_BREATHE = "com.pradotec.wearsync.BREATHE"
        const val ACTION_HEART = "com.pradotec.wearsync.HEART"
        const val ACTION_CAMERA = "com.pradotec.wearsync.CAMERA"
        const val ACTION_HEALTH = "com.pradotec.wearsync.HEALTH"
        const val ACTION_AGENDA = "com.pradotec.wearsync.AGENDA"
        const val ACTION_WEATHER = "com.pradotec.wearsync.WEATHER"
        const val ACTION_CARDS = "com.pradotec.wearsync.CARDS"
        const val ACTION_HOME = "com.pradotec.wearsync.HOME"
        const val ACTION_MAIL = "com.pradotec.wearsync.MAIL"
        const val ACTION_ASSISTANTS = "com.pradotec.wearsync.ASSISTANTS"
        const val ACTION_REMOTE = "com.pradotec.wearsync.REMOTE"
        const val ACTION_NOTES = "com.pradotec.wearsync.NOTES"
        const val ACTION_LOGIN_CODES = "com.pradotec.wearsync.LOGIN_CODES"
        const val ACTION_FLASHLIGHT = "com.pradotec.wearsync.FLASHLIGHT"
        const val ACTION_FIND = "com.pradotec.wearsync.FIND"
        const val ACTION_NOTIFICATIONS = "com.pradotec.wearsync.NOTIFICATIONS"
        const val ACTION_FACE = "com.pradotec.wearsync.FACE"
        const val ACTION_LISTS = "com.pradotec.wearsync.LISTS"
        const val ACTION_WATER = "com.pradotec.wearsync.WATER"
        const val ACTION_CLOCK = "com.pradotec.wearsync.CLOCK"
        const val ACTION_TIMER = "com.pradotec.wearsync.TIMER"
        const val ACTION_ALARMS = "com.pradotec.wearsync.ALARMS"
        const val ACTION_CHECK = "com.pradotec.wearsync.CHECK"

        /** One of the actions above, for tiles, which cannot set an action. */
        const val EXTRA_SCREEN = "screen"
        private val REQUIRED = LinkController.PERMISSIONS + Manifest.permission.POST_NOTIFICATIONS
    }
}
