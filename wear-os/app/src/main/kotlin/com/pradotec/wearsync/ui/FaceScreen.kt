package com.pradotec.wearsync.ui

import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.pradotec.wearsync.R
import com.pradotec.wearsync.WatchFace
import kotlinx.coroutines.launch

/** WearSync's own watch face: the time, the next event, the iPhone's battery, the steps and the weather. */
@Composable
internal fun FaceScreen() {
    val context = LocalContext.current
    val face = remember { WatchFace(context) }
    val scope = rememberCoroutineScope()
    var state by remember { mutableStateOf<WatchFace.State?>(null) }
    var busy by remember { mutableStateOf(true) }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(face) {
        state = face.state()
        busy = false
    }
    val install = {
        busy = true
        scope.launch {
            val result = face.install()
            failed = result == null
            state = result ?: state
            busy = false
        }
    }
    // Whatever the answer: without it, the wearer chooses the face by hand.
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { install() }
    ListScreen(R.string.watch_face) {
        item { Box(bare(), Alignment.Center) { Image(painterResource(R.drawable.face_preview), stringResource(R.string.watch_face_about), Modifier.size(128.dp).clip(CircleShape)) } }
        when {
            busy -> waiting()
            state == WatchFace.State.UNSUPPORTED -> note(R.string.watch_face_old)
            state == WatchFace.State.ACTIVE -> note(R.string.watch_face_active)
            else -> {
                if (failed) note(R.string.watch_face_failed)
                if (state == WatchFace.State.INSTALLED) note(R.string.watch_face_choose)
                action(if (state == WatchFace.State.INSTALLED) R.string.watch_face_again else R.string.watch_face_use, primary = state != WatchFace.State.INSTALLED) {
                    if (context.checkSelfPermission(WatchFace.SET_ACTIVE) == PackageManager.PERMISSION_GRANTED) install() else ask.launch(WatchFace.SET_ACTIVE)
                }
            }
        }
        note(R.string.watch_face_about)
    }
}
