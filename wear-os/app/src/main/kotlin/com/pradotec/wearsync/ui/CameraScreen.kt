package com.pradotec.wearsync.ui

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
    ListScreen(R.string.camera) {
        when {
            !state.appConnected -> note(R.string.camera_needs_app)
            status == null -> note(R.string.camera_waiting)
            !open -> {
                note(R.string.camera_unavailable)
                action(R.string.try_again, primary = true) { core.camera(CameraAction.OPEN) }
            }
            else -> {
                frame?.let { picture ->
                    item {
                        Image(
                            picture.asImageBitmap(), stringResource(R.string.camera_preview),
                            Modifier.fillMaxWidth().heightIn(max = 130.dp).clip(MaterialTheme.shapes.large), contentScale = ContentScale.Fit,
                        )
                    }
                }
                when (status.photo) {
                    CameraStatus.Photo.SAVED -> note(R.string.photo_saved)
                    CameraStatus.Photo.FAILED -> note(R.string.photo_failed)
                    CameraStatus.Photo.NONE -> Unit
                }
                if (status.state == CameraStatus.State.OPEN) {
                    action(R.string.take_photo, primary = true) { core.camera(CameraAction.TAKE_PHOTO) }
                    action(R.string.take_photo_later) { core.camera(CameraAction.TAKE_PHOTO, delaySeconds = 3) }
                    action(R.string.switch_camera) { core.camera(CameraAction.SWITCH) }
                }
            }
        }
    }
}

private const val FRAME_TIMEOUT_MS = 4_000L
