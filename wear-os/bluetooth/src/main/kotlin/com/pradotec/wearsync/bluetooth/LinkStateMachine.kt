package com.pradotec.wearsync.bluetooth

/** Why the link is not fully working. Shown to the user, so every value has a remedy. */
enum class LinkProblem {
    BLUETOOTH_OFF,
    PERMISSION_MISSING,
    ADVERTISING_UNSUPPORTED,
    BONDING_FAILED,
    /** The watch no longer has the keys of an iPhone it was bonded with. */
    BOND_LOST,
    /** Connected, but iOS hides ANCS: "Share System Notifications" is off for this watch. */
    NOTIFICATIONS_NOT_SHARED,
    SETUP_FAILED,
}

/**
 * The watch's side of the connection as a pure function of events, so that every recovery path can be
 * tested without a radio.
 *
 * The watch advertises and the iPhone connects. Once bonded, the watch opens a GATT client on that same
 * link to read the iPhone's ANCS.
 */
class LinkStateMachine {

    enum class State {
        STOPPED, UNAVAILABLE, ADVERTISING, BONDING, OPENING, DISCOVERING, SUBSCRIBING, READY,
        /** Linked without ANCS: the WearSync app channel works, notifications do not. */
        LIMITED,
        /** Waiting before another attempt. */
        RECOVERING;

        val isLinked get() = this in BONDING..LIMITED
    }

    sealed interface Event {
        /** [problem] is what already prevents Bluetooth from working, if anything. */
        data class Start(val problem: LinkProblem?) : Event
        data object Stop : Event
        /** Drop everything and advertise again, for example to pair another iPhone. */
        data object Restart : Event
        data object RadioOn : Event
        data object RadioOff : Event
        data class AdvertisingFailed(val unsupported: Boolean) : Event
        /** [known]: the paired iPhone, outside of pairing. Its keys are then missing if it is not [bonded]. */
        data class CentralConnected(val bonded: Boolean, val known: Boolean = false) : Event
        /** The watch has, or no longer has, the keys of the paired iPhone. */
        data class Keys(val present: Boolean) : Event
        data object CentralDisconnected : Event
        data object Bonded : Event
        data object BondFailed : Event
        data object ClientOpened : Event
        data object ClientLost : Event
        data class Discovered(val hasAncs: Boolean) : Event
        data object ServicesChanged : Event
        data object Subscribed : Event
        data object OperationFailed : Event
        data object TimerFired : Event
    }

    sealed interface Effect {
        data object OpenServer : Effect
        data object CloseServer : Effect
        /** Also adopts a link the system kept open, for which no connection event will come. */
        data object StartAdvertising : Effect
        data object StopAdvertising : Effect
        data object RequestBond : Effect
        data object OpenClient : Effect
        data object CloseClient : Effect
        data object Discover : Effect
        data object Subscribe : Effect
        data object ResetAncs : Effect
        data object DropCentral : Effect
        /** Replaces any running timer. */
        data class StartTimer(val delayMs: Long) : Effect
        data object StopTimer : Effect
    }

    var state = State.STOPPED
        private set
    var problem: LinkProblem? = null
        private set

    private var failures = 0
    private var bondRequested = false
    private var knownPhone = false
    private var limitedChecks = 0

    fun handle(event: Event): List<Effect> = when (event) {
        is Event.Start -> when {
            state != State.STOPPED && state != State.UNAVAILABLE -> emptyList()
            event.problem != null -> unavailable(event.problem)
            else -> advertise()
        }
        Event.Stop -> if (state == State.STOPPED) emptyList() else {
            state = State.STOPPED
            problem = null
            failures = 0
            TEAR_DOWN + Effect.CloseServer
        }
        Event.Restart -> if (state == State.STOPPED || state == State.UNAVAILABLE) emptyList() else {
            failures = 0
            TEAR_DOWN + advertise()
        }
        Event.RadioOn -> if (state == State.UNAVAILABLE) advertise() else emptyList()
        Event.RadioOff -> if (state == State.STOPPED) emptyList() else unavailable(LinkProblem.BLUETOOTH_OFF)
        is Event.AdvertisingFailed -> when {
            state != State.ADVERTISING -> emptyList()
            event.unsupported -> unavailable(LinkProblem.ADVERTISING_UNSUPPORTED)
            else -> recover(LinkProblem.SETUP_FAILED)
        }

        is Event.CentralConnected -> when {
            state != State.ADVERTISING -> emptyList()
            event.bonded -> listOf(Effect.StopAdvertising) + open()
            else -> {
                // The iPhone app starts bonding by reading an encrypted characteristic. Doing it from
                // both ends at once makes pairing fail, so the watch only steps in if nothing happens.
                state = State.BONDING
                // Nor does it ask an iPhone it was bonded with: iOS refuses, and the keys that OnePlus and Oppo watches
                // only lost from memory would be lost for good. iOS may still ask, if it was told to forget the watch.
                bondRequested = event.known
                knownPhone = event.known
                listOf(Effect.StopAdvertising, Effect.StartTimer(if (event.known) BOND_TIMEOUT_MS else BOND_GRACE_MS))
            }
        }
        is Event.Keys -> {
            if (event.present && problem == LinkProblem.BOND_LOST) problem = null
            if (!event.present && (state == State.ADVERTISING || state == State.RECOVERING)) problem = LinkProblem.BOND_LOST
            emptyList()
        }
        Event.CentralDisconnected -> if (state.isLinked) linkLost() else emptyList()
        Event.Bonded -> if (state == State.BONDING) open() else emptyList()
        Event.BondFailed -> if (state == State.BONDING) recover(bondProblem()) else emptyList()

        Event.ClientOpened -> if (state == State.OPENING) discover() else emptyList()
        Event.ClientLost -> when {
            state == State.OPENING -> recover(LinkProblem.SETUP_FAILED)
            state.isLinked -> linkLost()
            else -> emptyList()
        }
        is Event.Discovered -> when {
            state != State.DISCOVERING -> emptyList()
            event.hasAncs -> {
                state = State.SUBSCRIBING
                listOf(Effect.Subscribe, Effect.StartTimer(STEP_TIMEOUT_MS))
            }
            else -> {
                state = State.LIMITED
                problem = LinkProblem.NOTIFICATIONS_NOT_SHARED
                listOf(Effect.StartTimer(backoff(limitedChecks++, LIMITED_CHECK_MS, LIMITED_CHECK_MAX_MS)))
            }
        }
        Event.ServicesChanged -> when (state) {
            State.DISCOVERING, State.SUBSCRIBING, State.READY, State.LIMITED -> listOf(Effect.ResetAncs) + discover()
            else -> emptyList()
        }
        Event.Subscribed -> if (state == State.SUBSCRIBING) {
            state = State.READY
            problem = null
            failures = 0
            limitedChecks = 0
            listOf(Effect.StopTimer)
        } else emptyList()
        Event.OperationFailed -> if (state.isLinked) recover(LinkProblem.SETUP_FAILED) else emptyList()

        Event.TimerFired -> when (state) {
            State.BONDING -> if (bondRequested) recover(bondProblem()) else {
                bondRequested = true
                listOf(Effect.RequestBond, Effect.StartTimer(BOND_TIMEOUT_MS))
            }
            State.OPENING, State.DISCOVERING, State.SUBSCRIBING -> recover(LinkProblem.SETUP_FAILED)
            State.LIMITED -> discover()
            State.RECOVERING -> advertise()
            else -> emptyList()
        }
    }

    private fun bondProblem() = if (knownPhone) LinkProblem.BOND_LOST else LinkProblem.BONDING_FAILED

    private fun advertise(): List<Effect> {
        state = State.ADVERTISING
        if (problem == LinkProblem.BLUETOOTH_OFF || problem == LinkProblem.PERMISSION_MISSING) problem = null
        return listOf(Effect.StopTimer, Effect.OpenServer, Effect.StartAdvertising)
    }

    private fun open(): List<Effect> {
        state = State.OPENING
        return listOf(Effect.OpenClient, Effect.StartTimer(STEP_TIMEOUT_MS))
    }

    private fun discover(): List<Effect> {
        state = State.DISCOVERING
        return listOf(Effect.Discover, Effect.StartTimer(STEP_TIMEOUT_MS))
    }

    /** Out of range, most often: be reachable again at once, the iPhone is waiting to reconnect. */
    private fun linkLost(): List<Effect> {
        limitedChecks = 0
        if (problem == LinkProblem.NOTIFICATIONS_NOT_SHARED) problem = null
        return TEAR_DOWN + advertise()
    }

    /** Something refused to work: back off, so a persistent fault cannot drain the battery. */
    private fun recover(cause: LinkProblem): List<Effect> {
        state = State.RECOVERING
        problem = cause
        return TEAR_DOWN + Effect.StartTimer(backoff(failures++, RETRY_MS, RETRY_MAX_MS))
    }

    private fun unavailable(cause: LinkProblem): List<Effect> {
        state = State.UNAVAILABLE
        problem = cause
        return TEAR_DOWN + Effect.CloseServer
    }

    companion object {
        const val BOND_GRACE_MS = 5_000L
        const val BOND_TIMEOUT_MS = 45_000L
        const val STEP_TIMEOUT_MS = 20_000L
        const val RETRY_MS = 1_000L
        const val RETRY_MAX_MS = 60_000L
        const val LIMITED_CHECK_MS = 30_000L
        const val LIMITED_CHECK_MAX_MS = 15 * 60_000L

        private val TEAR_DOWN = listOf(
            Effect.StopTimer, Effect.StopAdvertising, Effect.ResetAncs, Effect.CloseClient, Effect.DropCentral,
        )

        internal fun backoff(attempt: Int, first: Long, max: Long): Long = minOf(first shl minOf(attempt, 20), max)
    }
}
