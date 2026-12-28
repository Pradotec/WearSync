package com.pradotec.wearsync.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.wear.compose.material3.CircularProgressIndicator
import androidx.wear.compose.material3.FilledIconButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.IconButtonDefaults
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.Text
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.DisposableEffect
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.wear.compose.material3.MaterialTheme
import com.pradotec.wearsync.R
import com.pradotec.wearsync.WatchCore
import com.pradotec.wearsync.WatchState
import com.pradotec.wearsync.protocol.CameraAction
import com.pradotec.wearsync.protocol.CameraStatus
import kotlinx.coroutines.delay

/** Shows what the iPhone's camera sees, and takes the photo. The photo itself stays on the iPhone. */
@Composable
internal fun CameraScreen(state: WatchState, core: WatchCore) {
    val frame by core.cameraFrame.collectAsStateWithLifecycle(minActiveState = Lifecycle.State.RESUMED)
    val status = state.camera
    val open = status != null && status.state != CameraStatus.State.UNAVAILABLE
    val view = LocalView.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LifecycleResumeEffect(state.appConnected) {
        if (state.appConnected) core.camera(CameraAction.OPEN)
        onPauseOrDispose { core.camera(CameraAction.CLOSE) }
    }
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
    // The next picture is asked for once this one is here, or again when it does not come.
    LaunchedEffect(open, frame) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (open) {
                core.requestCameraFrame()
                delay(FRAME_TIMEOUT_MS)
            }
        }
    }
    if (!state.appConnected || !open) return ListScreen(R.string.camera) {
        when {
            !state.appConnected -> empty(R.drawable.ic_camera, null, R.string.camera_needs_app)
            status == null -> waiting { stringResource(R.string.camera_waiting) }
            else -> {
                empty(R.drawable.ic_camera, null, R.string.camera_unavailable)
                action(R.string.try_again, primary = true) { core.camera(CameraAction.OPEN) }
            }
        }
    }
    val haptics = LocalHapticFeedback.current
    LaunchedEffect(status.photo) {
        if (status.photo != CameraStatus.Photo.NONE) haptics.performHapticFeedback(if (status.photo == CameraStatus.Photo.SAVED) HapticFeedbackType.Confirm else HapticFeedbackType.Reject)
    }
    // The picture fills the round screen, with the buttons over it.
    ScreenScaffold {
        Box(Modifier.fillMaxSize(), Alignment.Center) {
            frame?.let { Image(it.asImageBitmap(), stringResource(R.string.camera_preview), Modifier.fillMaxSize(), contentScale = ContentScale.Crop) } ?: CircularProgressIndicator(Modifier.size(40.dp))
            val result = when (status.photo) {
                CameraStatus.Photo.SAVED -> R.string.photo_saved
                CameraStatus.Photo.FAILED -> R.string.photo_failed
                CameraStatus.Photo.NONE -> null
            }
            if (result != null) Text(
                stringResource(result), Modifier.align(Alignment.Center).padding(horizontal = 26.dp).background(Color.Black.copy(alpha = 0.7f), RoundedCornerShape(14.dp)).padding(horizontal = 10.dp, vertical = 6.dp),
                textAlign = TextAlign.Center, style = MaterialTheme.typography.bodySmall,
            )
            if (status.state == CameraStatus.State.OPEN) Row(Modifier.align(Alignment.BottomCenter).padding(bottom = 14.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                val dark = IconButtonDefaults.filledIconButtonColors(Color.Black.copy(alpha = 0.6f), Color.White)
                val later = stringResource(R.string.take_photo_later)
                val now = stringResource(R.string.take_photo)
                val other = stringResource(R.string.switch_camera)
                FilledIconButton({ core.camera(CameraAction.TAKE_PHOTO, delaySeconds = 3) }, Modifier.size(46.dp).semantics { contentDescription = later }, colors = dark) { Text("3 s") }
                FilledIconButton({ core.camera(CameraAction.TAKE_PHOTO) }, Modifier.size(60.dp).border(3.dp, Color.Black.copy(alpha = 0.5f), CircleShape).semantics { contentDescription = now }, colors = IconButtonDefaults.filledIconButtonColors(Color.White, Color.Black)) {
                    Icon(painterResource(R.drawable.ic_camera), null, Modifier.size(28.dp))
                }
                FilledIconButton({ core.camera(CameraAction.SWITCH) }, Modifier.size(46.dp).semantics { contentDescription = other }, colors = dark) { Icon(painterResource(R.drawable.ic_flip), null, Modifier.size(22.dp)) }
            }
        }
    }
}

private const val FRAME_TIMEOUT_MS = 4_000L
