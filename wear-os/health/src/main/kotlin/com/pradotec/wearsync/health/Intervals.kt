package com.pradotec.wearsync.health

/** Efforts and recoveries in turn, from the start of a workout. None when [rounds] is 0. */
data class Intervals(val rounds: Int = 0, val effortSeconds: Int = 60, val recoverySeconds: Int = 60) {
    /** [leftMs] until the next one begins. */
    data class Part(val round: Int, val effort: Boolean, val leftMs: Long)

    /** Null once they are all done, after the last effort. */
    fun at(activeMs: Long): Part? {
        if (rounds == 0) return null
        val (effort, recovery) = effortSeconds * 1_000L to recoverySeconds * 1_000L
        val round = (activeMs / (effort + recovery)).toInt()
        val within = activeMs % (effort + recovery)
        return when {
            round >= rounds || round == rounds - 1 && within >= effort -> null
            within < effort -> Part(round + 1, true, effort - within)
            else -> Part(round + 1, false, effort + recovery - within)
        }
    }
}
