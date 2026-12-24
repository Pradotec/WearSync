package com.pradotec.wearsync

/** Warns once when a battery gets low, not at every percent. */
class LowBattery(private val threshold: Int = 20) {
    enum class Change { NONE, WARN, CLEAR }

    private var warned = false

    fun update(percent: Int?, charging: Boolean): Change = when {
        percent == null -> Change.NONE
        !warned && !charging && percent <= threshold -> Change.WARN.also { warned = true }
        // A level that hesitates around the threshold must not warn again.
        warned && (charging || percent >= threshold + MARGIN) -> Change.CLEAR.also { warned = false }
        else -> Change.NONE
    }

    private companion object {
        const val MARGIN = 5
    }
}
