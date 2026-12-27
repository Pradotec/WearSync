package com.pradotec.wearsync.health

import com.pradotec.wearsync.protocol.Pause
import com.pradotec.wearsync.protocol.Quantity
import com.pradotec.wearsync.protocol.RecordedWorkout
import com.pradotec.wearsync.protocol.TrackPoint

/** Gathers one workout. Like [SampleThinner] and [IncrementSummer], it only selects and adds up. */
internal class WorkoutLog(private val begun: RecordedWorkout) {
    private val pauses = begun.pauses.toMutableList()
    private val energy = Sum(begun.energy)
    private val distance = Sum(begun.distance)
    private val heartRate = begun.heartRate.toMutableList()
    private val route = begun.route.toMutableList()
    var ascentMetres = begun.ascentMetres
        private set
    private val beats = SampleThinner(SAMPLE_MS)
    private var pausedAtMs: Long? = null

    val id get() = begun.id
    val activity get() = begun.activity
    val indoor get() = begun.indoor
    val startMs get() = begun.startMs
    val distanceMetres get() = distance.total
    val kilocalories get() = energy.total
    val lastHeartRate get() = heartRate.lastOrNull()

    fun onEnergy(items: List<Quantity>) = energy.add(items)
    fun onDistance(items: List<Quantity>) = distance.add(items)
    fun onHeartRate(items: List<Quantity>) { heartRate += beats.reduce(items.filter { it.value > 0 }) }

    fun onAscent(metres: Double) { if (metres > 0) ascentMetres += metres }

    /** Places too vague to draw a path are left out. */
    fun onRoute(points: List<TrackPoint>) = points.sortedBy { it.atMs }.forEach {
        if (it.accuracy <= MAX_ERROR_M && it.atMs - (route.lastOrNull()?.atMs ?: 0) >= ROUTE_MS) route += it
    }

    fun onPaused(atMs: Long) {
        if (pausedAtMs == null) pausedAtMs = atMs
    }

    fun onResumed(atMs: Long) {
        pausedAtMs?.let { if (atMs > it) pauses += Pause(it, atMs) }
        pausedAtMs = null
    }

    /** As it stands at [endMs], whether it goes on or not. */
    fun build(endMs: Long): RecordedWorkout {
        val open = pausedAtMs?.takeIf { it < endMs }?.let { Pause(it, endMs) }
        return begun.copy(
            endMs = endMs, pauses = pauses + listOfNotNull(open), energy = energy.items(), distance = distance.items(),
            heartRate = heartRate.toList(), route = route.toList(), ascentMetres = ascentMetres,
        )
    }

    private class Sum(before: List<Quantity>) {
        private val closed = before.toMutableList()
        private val open = IncrementSummer(SUM_MS)
        var total = before.sumOf { it.value }
            private set

        fun add(items: List<Quantity>) {
            closed += open.add(items)
            total = items().sumOf { it.value }
        }

        fun items() = closed + listOfNotNull(open.current)
    }

    private companion object {
        const val SAMPLE_MS = 5_000L
        const val ROUTE_MS = 3_000L
        const val SUM_MS = 60_000L
        const val MAX_ERROR_M = 50f
    }
}
