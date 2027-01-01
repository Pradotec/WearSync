package com.pradotec.wearsync.ui

import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.material3.Card
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Text
import com.pradotec.wearsync.FaceDesign
import com.pradotec.wearsync.R
import com.pradotec.wearsync.WatchFace
import com.pradotec.wearsync.protocol.FaceStatus
import kotlinx.coroutines.launch

/** WearSync's own watch faces: the time, the next event, the iPhone's battery, the steps and the weather. */
@Composable
internal fun FaceScreen() {
    val context = LocalContext.current
    val face = remember { WatchFace(context) }
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf<FaceStatus?>(null) }
    var busy by remember { mutableStateOf<FaceDesign?>(null) }
    var failed by remember { mutableStateOf(false) }
    var wanted by remember { mutableStateOf(FaceDesign.ESSENTIAL) }
    LaunchedEffect(face) { status = face.status() }
    val install = {
        busy = wanted
        scope.launch {
            val result = face.install(wanted)
            failed = result == null
            status = result ?: face.status()
            busy = null
        }
    }
    // Whatever the answer: without it, the wearer chooses the face by hand.
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { install() }
    val supported = status?.state != FaceStatus.State.UNSUPPORTED
    ListScreen(R.string.watch_faces) {
        if (!supported) note(R.string.watch_face_old)
        if (failed) note(R.string.watch_face_failed)
        if (status?.state == FaceStatus.State.INSTALLED) note(R.string.watch_face_choose)
        items(FaceDesign.entries, key = { it.id }) { design ->
            val here = status?.design == design.id
            val detail = when {
                busy == design -> R.string.watch_face_wait
                here && status?.state == FaceStatus.State.ACTIVE -> R.string.watch_face_active
                here -> R.string.watch_face_installed
                else -> R.string.watch_face_use
            }
            Card(
                {
                    wanted = design
                    if (context.checkSelfPermission(WatchFace.SET_ACTIVE) == PackageManager.PERMISSION_GRANTED) install() else ask.launch(WatchFace.SET_ACTIVE)
                },
                full(), enabled = supported && busy == null && status != null, transformation = edge(),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Image(painterResource(design.preview), null, Modifier.size(64.dp).clip(CircleShape))
                    Column {
                        Text(stringResource(design.title), style = MaterialTheme.typography.titleSmall)
                        Text(stringResource(detail), style = MaterialTheme.typography.bodySmall, color = if (here) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        note(R.string.watch_face_about)
    }
}
