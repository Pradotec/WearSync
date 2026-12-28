package com.pradotec.wearsync.bluetooth

import com.pradotec.wearsync.bluetooth.LinkStateMachine.Effect
import com.pradotec.wearsync.bluetooth.LinkStateMachine.Event
import com.pradotec.wearsync.bluetooth.LinkStateMachine.State
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** Years of bad luck: whatever happens, in whatever order, the watch never stays stuck and comes back. */
class LinkEnduranceTest {
    /** What the effects leave behind. */
    private class World {
        val machine = LinkStateMachine()
        var server = false
        var advertising = false
        var client = false
        var timer: Long? = null

        fun handle(event: Event) {
            if (event == Event.TimerFired) timer = null
            machine.handle(event).forEach {
                when (it) {
                    Effect.OpenServer -> server = true
                    Effect.CloseServer -> server = false
                    Effect.StartAdvertising -> advertising = true
                    Effect.StopAdvertising -> advertising = false
                    Effect.OpenClient -> client = true
                    Effect.CloseClient -> client = false
                    is Effect.StartTimer -> timer = it.delayMs
                    Effect.StopTimer -> timer = null
                    else -> Unit
                }
            }
        }

        fun check(after: Event) {
            val state = machine.state
            val what = "$state after $after"
            assertEquals(what, state != State.STOPPED && state != State.UNAVAILABLE, server)
            assertEquals(what, state == State.ADVERTISING, advertising)
            // Every state that waits for something else than the iPhone ends by itself.
            assertEquals(what, state in listOf(State.BONDING, State.OPENING, State.DISCOVERING, State.SUBSCRIBING, State.LIMITED, State.RECOVERING), timer != null)
            assertEquals(what, state in listOf(State.OPENING, State.DISCOVERING, State.SUBSCRIBING, State.READY, State.LIMITED), client)
            assertTrue(what, (timer ?: 0) <= LinkStateMachine.LIMITED_CHECK_MAX_MS)
        }
    }

    private fun event(random: Random): Event = when (random.nextInt(18)) {
        0 -> Event.Start(LinkProblem.entries.random(random).takeIf { random.nextBoolean() })
        1 -> if (random.nextInt(10) == 0) Event.Stop else Event.RadioOn
        2 -> Event.Restart
        3 -> Event.RadioOff
        4 -> Event.AdvertisingFailed(random.nextInt(10) == 0)
        5, 6 -> Event.CentralConnected(random.nextBoolean(), random.nextBoolean())
        7 -> Event.CentralDisconnected
        8 -> Event.Bonded
        9 -> Event.BondFailed
        10 -> Event.ClientOpened
        11 -> Event.ClientLost
        12, 13 -> Event.Discovered(random.nextInt(4) > 0)
        14 -> Event.ServicesChanged
        15 -> Event.Subscribed
        16 -> Event.OperationFailed
        else -> Event.TimerFired
    }

    /** What a healthy iPhone does in each state. */
    private fun helpful(state: State): Event = when (state) {
        State.STOPPED -> Event.Start(null)
        State.UNAVAILABLE -> Event.RadioOn
        State.ADVERTISING -> Event.CentralConnected(bonded = true)
        State.BONDING -> Event.Bonded
        State.OPENING -> Event.ClientOpened
        State.DISCOVERING -> Event.Discovered(hasAncs = true)
        State.SUBSCRIBING -> Event.Subscribed
        State.LIMITED, State.RECOVERING, State.READY -> Event.TimerFired
    }

    @Test
    fun `half a million random events never leave it stuck`() {
        val random = Random(42)
        val world = World()
        repeat(500_000) { step ->
            val event = event(random)
            if (event == Event.TimerFired && world.timer == null) return@repeat
            world.handle(event)
            world.check(event)
            if (step % 50 != 0) return@repeat
            var steps = 0
            while (world.machine.state != State.READY) {
                val next = helpful(world.machine.state)
                world.handle(next)
                world.check(next)
                assertTrue("still ${world.machine.state}", ++steps < 10)
            }
            assertEquals(null, world.machine.problem)
        }
    }

    @Test
    fun `ten thousand losses of the iPhone reconnect at once`() {
        val world = World()
        world.handle(Event.Start(null))
        repeat(10_000) {
            while (world.machine.state != State.READY) world.handle(helpful(world.machine.state))
            world.handle(Event.CentralDisconnected)
            assertEquals(State.ADVERTISING, world.machine.state)
        }
    }
}
