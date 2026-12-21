package com.pradotec.wearsync.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.pradotec.wearsync.HandsFree
import com.pradotec.wearsync.LinkService
import com.pradotec.wearsync.bluetooth.LinkController
import com.pradotec.wearsync.core
import com.pradotec.wearsync.health.HealthSync

class MainActivity : ComponentActivity() {
    private var openItem by mutableStateOf<Int?>(null)
    private var missingPermissions by mutableStateOf(emptyList<String>())

    private var showHealth by mutableStateOf(false)
    private var showMusic by mutableStateOf(false)
    private var callsAllowed by mutableStateOf(false)
    private var missingHealth by mutableStateOf(emptyList<String>())

    private val permissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { onPermissions() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) readIntent(intent)
        setContent {
            WearSyncTheme {
                WatchApp(
                    core = core,
                    missingPermissions = missingPermissions,
                    onRequestPermissions = { permissions.launch(missingPermissions.toTypedArray()) },
                    missingHealth = missingHealth,
                    onRequestHealth = { permissions.launch(missingHealth.toTypedArray()) },
                    showHealth = showHealth,
                    showMusic = showMusic,
                    onMusicShown = { showMusic = false },
                    callsAllowed = callsAllowed,
                    onRequestCalls = { permissions.launch(HandsFree.PERMISSIONS.toTypedArray()) },
                    openItem = openItem,
                    onItemOpened = { openItem = null },
                )
            }
        }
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
        val foreground = HealthSync.PERMISSIONS.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        val background = checkSelfPermission(HealthSync.BACKGROUND_PERMISSION) != PackageManager.PERMISSION_GRANTED
        missingHealth = when {
            HealthSync.PERMISSIONS.size == foreground.size -> foreground
            background -> listOf(HealthSync.BACKGROUND_PERMISSION)
            else -> foreground
        }
        callsAllowed = core.handsFree.allowed
        LinkService.start(this)
        core.permissionsChanged()
    }

    private fun readIntent(intent: Intent) {
        if (intent.action == Intent.ACTION_VIEW_PERMISSION_USAGE) showHealth = true
        if (intent.action == ACTION_MUSIC) showMusic = true
        if (intent.hasExtra(EXTRA_ITEM)) openItem = intent.getIntExtra(EXTRA_ITEM, 0)
    }

    companion object {
        const val EXTRA_ITEM = "item"
        const val ACTION_MUSIC = "com.pradotec.wearsync.MUSIC"
        private val REQUIRED = LinkController.PERMISSIONS + Manifest.permission.POST_NOTIFICATIONS
    }
}
