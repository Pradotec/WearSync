package com.pradotec.wearsync.ui

import kotlinx.coroutines.delay
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.runtime.LaunchedEffect
import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.GeomagneticField
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.location.LocationManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.CompactButton
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.Text
import com.pradotec.wearsync.Place
import com.pradotec.wearsync.R
import com.pradotec.wearsync.WatchCore
import com.pradotec.wearsync.WatchState
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** Points north, and to the place kept, such as a parked car. Neither needs the iPhone nor a network. */
@Composable
internal fun CompassScreen(state: WatchState, core: WatchCore) {
    val context = LocalContext.current
    var allowed by remember { mutableStateOf(context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) }
    var here by remember { mutableStateOf<Location?>(null) }
    var keep by remember { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        allowed = it[Manifest.permission.ACCESS_FINE_LOCATION] == true
        if (!allowed) keep = false
    }
    var unsure by remember { mutableStateOf(false) }
    var asking by remember { mutableStateOf(false) }
    val north = heading(context, here) { unsure = it }
    // The position is looked for only while it serves: to keep a place, or to go back to it.
    if (allowed && (keep || state.place != null)) Positions(context) {
        here = it
        if (keep && it.accuracy <= GOOD_METRES) {
            core.keepPlace(Place(it.latitude, it.longitude, System.currentTimeMillis()))
            keep = false
        }
    }
    // Indoors, the best that came is better than an endless search.
    LaunchedEffect(keep) {
        if (!keep) return@LaunchedEffect
        delay(PATIENCE_MS)
        here?.let { core.keepPlace(Place(it.latitude, it.longitude, System.currentTimeMillis())) }
        keep = false
    }
    val place = state.place
    val target = place?.let { Location("kept").apply { latitude = it.latitude; longitude = it.longitude } }
    val haptics = LocalHapticFeedback.current
    val arrived = target != null && here?.let { it.distanceTo(target) < ARRIVED_METRES } == true
    LaunchedEffect(arrived) { if (arrived) haptics.performHapticFeedback(HapticFeedbackType.Confirm) }
    val view = LocalView.current
    val following = place != null && allowed && !arrived
    DisposableEffect(view, following) {
        view.keepScreenOn = following
        onDispose { view.keepScreenOn = false }
    }
    Confirm(asking, R.string.forget_place_question, null, { asking = false }) { core.keepPlace(null) }
    val primary = MaterialTheme.colorScheme.primary
    val outline = MaterialTheme.colorScheme.outline
    ScreenScaffold(timeText = {}) {
        Box(Modifier.fillMaxSize(), Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                val radius = size.minDimension / 2
                for (degrees in 0 until 360 step 15) {
                    val angle = Math.toRadians((degrees - (north ?: 0f) - 90).toDouble())
                    val direction = Offset(cos(angle).toFloat(), sin(angle).toFloat())
                    val long = degrees % 90 == 0
                    drawLine(if (degrees == 0) Color(0xFFFF6B60) else outline, center + direction * (radius - if (long) 26f else 16f), center + direction * (radius - 4f), if (long) 6f else 3f)
                }
                val from = here
                if (from != null && target != null && north != null) rotate(from.bearingTo(target) - north) {
                    val tip = Offset(center.x, 34f)
                    drawPath(Path().apply { moveTo(tip.x, tip.y); lineTo(tip.x - 24f, tip.y + 44f); lineTo(tip.x, tip.y + 32f); lineTo(tip.x + 24f, tip.y + 44f); close() }, primary)
                }
            }
            Column(Modifier.padding(horizontal = 34.dp), Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally) {
                if (north == null) Text(stringResource(R.string.no_compass), textAlign = TextAlign.Center, style = MaterialTheme.typography.bodySmall)
                else {
                    val points = stringArrayResource(R.array.compass_points)
                    Text("${north.roundToInt().mod(360)}° ${points[((north + 22.5f) / 45).toInt().mod(8)]}", style = MaterialTheme.typography.titleLarge)
                }
                if (unsure && north != null) Text(stringResource(R.string.compass_unsure), textAlign = TextAlign.Center, style = MaterialTheme.typography.labelSmall, color = Orange)
                if (target != null) {
                    val metres = here?.distanceTo(target)
                    Text(
                        when {
                            !allowed -> stringResource(R.string.place_kept)
                            metres == null -> stringResource(R.string.gps_searching)
                            metres < 1_000 -> stringResource(R.string.place_metres, metres.roundToInt())
                            else -> stringResource(R.string.place_kilometres, metres / 1_000)
                        },
                        textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primaryDim,
                    )
                    CompactButton({ if (!allowed) ask.launch(LOCATION) else asking = true }, colors = ButtonDefaults.filledTonalButtonColors()) { Text(stringResource(if (allowed) R.string.forget_place else R.string.allow)) }
                } else if (keep) {
                    Text(stringResource(R.string.gps_searching), textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium)
                    CompactButton({ keep = false }, colors = ButtonDefaults.filledTonalButtonColors()) { Text(stringResource(R.string.cancel)) }
                } else {
                    CompactButton({
                        keep = true
                        if (!allowed) ask.launch(LOCATION)
                    }) { Text(stringResource(R.string.keep_place)) }
                }
            }
        }
    }
}

@SuppressLint("MissingPermission") // Its caller checks it.
@Composable
private fun Positions(context: Context, onPosition: (Location) -> Unit) = LifecycleResumeEffect(Unit) {
    val manager = context.getSystemService(LocationManager::class.java)
    val listener = android.location.LocationListener { onPosition(it) }
    if (LocationManager.GPS_PROVIDER in manager.allProviders) manager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 2_000, 2f, listener)
    onPauseOrDispose { manager.removeUpdates(listener) }
}

/** To the true north once the position is known, to the magnetic one until then. Null without a compass. */
@Composable
private fun heading(context: Context, here: Location?, onUnsure: (Boolean) -> Unit): Float? {
    val sensors = remember { context.getSystemService(SensorManager::class.java) }
    val sensor = remember { sensors.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR) } ?: return null
    var degrees by remember { mutableFloatStateOf(0f) }
    LifecycleResumeEffect(sensor) {
        val listener = object : SensorEventListener {
            private val matrix = FloatArray(9)
            private val angles = FloatArray(3)

            override fun onSensorChanged(event: SensorEvent) {
                SensorManager.getRotationMatrixFromVector(matrix, event.values)
                SensorManager.getOrientation(matrix, angles)
                val now = Math.toDegrees(angles[0].toDouble()).toFloat()
                // Smoothed, the short way round.
                degrees += ((now - degrees + 540).mod(360f) - 180) * 0.2f
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = onUnsure(accuracy <= SensorManager.SENSOR_STATUS_ACCURACY_LOW)
        }
        sensors.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_UI)
        onPauseOrDispose { sensors.unregisterListener(listener) }
    }
    val declination = remember(here == null) { here?.let { GeomagneticField(it.latitude.toFloat(), it.longitude.toFloat(), it.altitude.toFloat(), it.time).declination } ?: 0f }
    return (degrees + declination).mod(360f)
}

private val LOCATION = arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
private const val GOOD_METRES = 30f
private const val ARRIVED_METRES = 15f
private const val PATIENCE_MS = 60_000L
