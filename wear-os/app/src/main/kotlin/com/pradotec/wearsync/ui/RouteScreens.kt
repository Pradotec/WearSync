package com.pradotec.wearsync.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.FilledTonalButton
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Text
import com.pradotec.wearsync.R
import com.pradotec.wearsync.WatchCore
import com.pradotec.wearsync.WatchState
import com.pradotec.wearsync.protocol.Guidance
import com.pradotec.wearsync.protocol.Route
import kotlin.math.cos

/** The way to follow during the next outdoor workout. */
@Composable
internal fun RoutesScreen(state: WatchState, core: WatchCore, done: () -> Unit) = ListScreen(R.string.routes) {
    if (state.routes.isEmpty()) return@ListScreen note(R.string.no_routes)
    items(state.routes) { route ->
        val click: () -> Unit = {
            core.followRoute(route.takeIf { it != state.followed })
            done()
        }
        if (route == state.followed) Button(click, Modifier.fillMaxWidth(), secondaryLabel = { Text(stringResource(R.string.route_chosen)) }) { Text(route.name) }
        else FilledTonalButton(click, Modifier.fillMaxWidth()) { Text(route.name) }
    }
    note(R.string.routes_detail)
}

/** On one line: where to go, relative to the way the wearer moves, and how far. */
@Composable
internal fun guidanceText(guidance: Guidance): String {
    val arrow = guidance.turn?.let { "↑↗→↘↓↙←↖"[Math.floorMod(Math.round(it / 45).toInt(), 8)] + " " }.orEmpty()
    return when (guidance.stage) {
        Guidance.Stage.ARRIVED -> stringResource(R.string.route_arrived)
        Guidance.Stage.ON -> arrow + stringResource(R.string.route_remaining, guidance.remaining / 1_000)
        Guidance.Stage.OFF -> arrow + stringResource(R.string.route_off, guidance.away.toInt())
        Guidance.Stage.JOINING -> arrow + stringResource(R.string.route_join, guidance.away.toInt())
    }
}

/** The surroundings, 400 metres wide, with the way the wearer moves at the top; the north until it is known. */
@Composable
internal fun RouteMap(route: Route, guidance: Guidance) {
    val line = MaterialTheme.colorScheme.primary
    Canvas(Modifier.fillMaxWidth().aspectRatio(1f).clipToBounds()) {
        val scale = size.width / WIDTH_METRES
        val shrink = cos(Math.toRadians(guidance.position.latitude))
        fun place(point: Route.Point) = Offset(
            center.x + ((point.longitude - guidance.position.longitude) * METRES * shrink * scale).toFloat(),
            center.y - ((point.latitude - guidance.position.latitude) * METRES * scale).toFloat(),
        )
        rotate(-(guidance.heading ?: 0.0).toFloat()) {
            val path = Path()
            route.points.forEachIndexed { index, point -> place(point).let { if (index == 0) path.moveTo(it.x, it.y) else path.lineTo(it.x, it.y) } }
            drawPath(path, line, style = Stroke(5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            drawCircle(Orange, 5.dp.toPx(), place(route.points.last()))
        }
        val (x, y) = center
        val wearer = Path().apply {
            moveTo(x, y - 10.dp.toPx())
            lineTo(x + 7.dp.toPx(), y + 8.dp.toPx())
            lineTo(x - 7.dp.toPx(), y + 8.dp.toPx())
            close()
        }
        drawPath(wearer, Color.White)
    }
}

private const val WIDTH_METRES = 400f
private const val METRES = 111_320.0
