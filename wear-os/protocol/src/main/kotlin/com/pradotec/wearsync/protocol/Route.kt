package com.pradotec.wearsync.protocol

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt

/** A way to follow, from a GPX file the user chose on the iPhone. */
data class Route(val name: String, val points: List<Point>) {
    data class Point(val latitude: Double, val longitude: Double)

    companion object {
        /** Those the watch keeps, replaced as a whole. */
        fun encodeAll(routes: List<Route>): ByteArray = ByteWriter().u16(routes.size).apply {
            routes.forEach { route ->
                string(route.name).u16(route.points.size)
                route.points.forEach { u32((it.latitude * SCALE).roundToInt().toLong() and MASK).u32((it.longitude * SCALE).roundToInt().toLong() and MASK) }
            }
        }.toByteArray()

        fun decodeAll(bytes: ByteArray): List<Route> = ByteReader(bytes).run {
            List(u16()) { Route(string(), List(u16()) { Point(u32().toInt() / SCALE, u32().toInt() / SCALE) }) }
        }.filter { route -> route.points.size >= 2 && route.points.all { abs(it.latitude) <= 90 && abs(it.longitude) <= 180 } }

        /** A tenth of a metre. */
        private const val SCALE = 1e6
        private const val MASK = 0xFFFF_FFFFL
    }
}

/** Where the wearer is along a [Route]. Bearings are in degrees from the north, clockwise. */
data class Guidance(
    val name: String,
    val position: Route.Point,
    /** From the route, in metres. */
    val away: Double,
    val remaining: Double,
    /** To the route ahead, or back to it when off it. */
    val bearing: Double,
    /** The way the wearer moves, once known. */
    val heading: Double?,
    val stage: Stage,
) {
    /** JOINING until the wearer first reaches the route. */
    enum class Stage { JOINING, ON, OFF, ARRIVED }

    /** From -180 (left) to 180 (right) of the way the wearer moves. */
    val turn: Double? get() = heading?.let { (bearing - it + 540).mod(360.0) - 180 }
}

/** Follows the wearer along a route, also when it crosses itself, or comes back the way it went. */
class RouteGuide(val route: Route) {
    private class Spot(val away: Double, val along: Double)

    private val origin = route.points.first()
    private val shrink = cos(Math.toRadians(origin.latitude))
    private val xs = route.points.map(::x).toDoubleArray()
    private val ys = route.points.map(::y).toDoubleArray()
    /** Metres from the start to each point. */
    private val reached = DoubleArray(xs.size).also { for (i in 1..<it.size) it[i] = it[i - 1] + hypot(xs[i] - xs[i - 1], ys[i] - ys[i - 1]) }

    val length = reached.last()
    private var progress = 0.0
    private var stage = Guidance.Stage.JOINING
    private var strays = 0
    private var from: Pair<Double, Double>? = null
    private var heading: Double? = null

    fun update(position: Route.Point): Guidance {
        val (x, y) = x(position) to y(position)
        val last = from
        if (last == null || hypot(x - last.first, y - last.second) >= STEP) {
            if (last != null) heading = bearing(x - last.first, y - last.second)
            from = x to y
        }

        val spots = (0..<xs.size - 1).map { nearest(it, x, y) }
        // Staying near the last place, and rather ahead of it, tells apart the two ways of a path walked twice.
        var spot = if (stage == Guidance.Stage.JOINING) null else spots.minBy { it.away + if (it.along >= progress) (it.along - progress) * 0.05 else (progress - it.along) * 0.15 }
        if (spot == null || spot.away > BACK) {
            val best = spots.minOf(Spot::away)
            val close = spots.filter { it.away <= best + 15 }
            // A loop ends where it starts: the first way counts.
            val other = close.firstOrNull { it.along >= progress } ?: close.first()
            if (spot == null || other.away <= BACK) spot = other
        }
        progress = spot.along
        val remaining = length - progress
        strays = if (spot.away > AWAY) strays + 1 else 0
        stage = when {
            stage == Guidance.Stage.ARRIVED -> stage
            stage == Guidance.Stage.JOINING -> if (spot.away <= BACK) Guidance.Stage.ON else stage
            strays >= 2 -> Guidance.Stage.OFF // one bad position is not a wrong turn
            stage == Guidance.Stage.OFF && spot.away > BACK -> stage
            remaining <= BACK -> Guidance.Stage.ARRIVED
            else -> Guidance.Stage.ON
        }
        val (toX, toY) = at(if (stage == Guidance.Stage.ON) progress + AHEAD else progress)
        return Guidance(route.name, position, spot.away, remaining, bearing(toX - x, toY - y), heading, stage)
    }

    private fun nearest(i: Int, x: Double, y: Double): Spot {
        val (dx, dy) = xs[i + 1] - xs[i] to ys[i + 1] - ys[i]
        val square = dx * dx + dy * dy
        val part = if (square == 0.0) 0.0 else (((x - xs[i]) * dx + (y - ys[i]) * dy) / square).coerceIn(0.0, 1.0)
        return Spot(hypot(x - xs[i] - part * dx, y - ys[i] - part * dy), reached[i] + part * (reached[i + 1] - reached[i]))
    }

    private fun at(along: Double): Pair<Double, Double> {
        val i = reached.indexOfLast { it <= along }.coerceIn(0, xs.size - 2)
        val long = reached[i + 1] - reached[i]
        val part = if (long == 0.0) 0.0 else ((along - reached[i]) / long).coerceIn(0.0, 1.0)
        return xs[i] + part * (xs[i + 1] - xs[i]) to ys[i] + part * (ys[i + 1] - ys[i])
    }

    private fun bearing(dx: Double, dy: Double) = Math.toDegrees(atan2(dx, dy)).mod(360.0)
    private fun x(point: Route.Point) = ((point.longitude - origin.longitude + 540).mod(360.0) - 180) * METRES * shrink
    private fun y(point: Route.Point) = (point.latitude - origin.latitude) * METRES

    private companion object {
        const val METRES = 111_320.0
        const val AWAY = 50.0
        const val BACK = 30.0
        const val AHEAD = 40.0
        const val STEP = 10.0
    }
}
