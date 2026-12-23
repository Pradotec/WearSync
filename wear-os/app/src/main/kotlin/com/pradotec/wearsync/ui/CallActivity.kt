package com.pradotec.wearsync.ui

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.wear.compose.material3.AppScaffold
import com.pradotec.wearsync.core

/** Shown over the watch face, and only while a call rings or goes on. */
class CallActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContent {
            val state by core.state.collectAsStateWithLifecycle()
            val item = state.notifications.firstOrNull { it.id == state.ringingCall }
            val ongoing = state.ongoingCall
            LaunchedEffect(item == null && ongoing == null) { if (item == null && ongoing == null) finish() }
            WearSyncTheme {
                AppScaffold {
                    if (item != null) CallScreen(item, core) else if (ongoing != null) OngoingCallScreen(ongoing.name, core)
                }
            }
        }
    }
}
