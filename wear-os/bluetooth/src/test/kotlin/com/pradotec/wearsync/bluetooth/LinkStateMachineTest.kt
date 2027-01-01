package com.pradotec.wearsync.bluetooth

import com.pradotec.wearsync.bluetooth.LinkStateMachine.Effect
import com.pradotec.wearsync.bluetooth.LinkStateMachine.Event
import com.pradotec.wearsync.bluetooth.LinkStateMachine.State
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LinkStateMachineTest {
    private val link = LinkStateMachine()

    private fun play(vararg events: Event): List<Effect> = events.flatMap(link::handle)

    private fun ready() = play(
        Event.Start(null), Event.CentralConnected(bonded = true), Event.ClientOpened, Event.Discovered(true), Event.Subscribed,
    )

    @Test
    fun `a bonded iPhone connects up to ready`() {
        assertEquals(listOf(Effect.StopTimer, Effect.OpenServer, Effect.StartAdvertising), play(Event.Start(null)))
        assertTrue(Effect.OpenClient in play(Event.CentralConnected(bonded = true)))
        assertTrue(Effect.Discover in play(Event.ClientOpened))
        assertTrue(Effect.Subscribe in play(Event.Discovered(true)))
        assertEquals(listOf(Effect.StopTimer), play(Event.Subscribed))
        assertEquals(State.READY, link.state)
    }

    @Test
    fun `ANCS is never opened before bonding, and the iPhone gets the first chance to bond`() {
        val effects = play(Event.Start(null), Event.CentralConnected(bonded = false))
        assertFalse(Effect.OpenClient in effects || Effect.RequestBond in effects)
        assertTrue(Effect.RequestBond in play(Event.TimerFired))
        assertTrue(Effect.OpenClient in play(Event.Bonded))
    }

    @Test
    fun `a bonding that never completes or fails is retried later`() {
        play(Event.Start(null), Event.CentralConnected(bonded = false), Event.TimerFired, Event.TimerFired)
        assertEquals(State.RECOVERING to LinkProblem.BONDING_FAILED, link.state to link.problem)
        assertTrue(Effect.StartAdvertising in play(Event.TimerFired))
    }

    @Test
    fun `keys lost for a known iPhone are told apart from a failed pairing`() {
        play(Event.Start(null), Event.CentralConnected(bonded = false, known = true), Event.BondFailed)
        assertEquals(LinkProblem.BOND_LOST, link.problem)
        ready()
        play(Event.TimerFired, Event.CentralConnected(true), Event.ClientOpened, Event.Discovered(true), Event.Subscribed)
        assertNull(link.problem)
    }

    @Test
    fun `an iPhone that was bonded is never asked to bond again`() {
        val effects = play(Event.Start(null), Event.CentralConnected(bonded = false, known = true), Event.TimerFired)
        assertTrue(effects.none { it == Effect.RequestBond })
        assertEquals(LinkProblem.BOND_LOST, link.problem)
        // iOS may ask for it, when it was told to forget the watch.
        play(Event.TimerFired, Event.CentralConnected(bonded = false, known = true), Event.Bonded)
        assertEquals(State.OPENING, link.state)
    }

    @Test
    fun `missing keys are told while waiting, and until they are back`() {
        play(Event.Start(null), Event.Keys(present = false))
        assertEquals(State.ADVERTISING, link.state)
        assertEquals(LinkProblem.BOND_LOST, link.problem)
        play(Event.Keys(present = true))
        assertNull(link.problem)
        ready()
        play(Event.Keys(present = false))
        assertNull("the session goes on", link.problem)
    }

    @Test
    fun `going out of range advertises again immediately`() {
        ready()
        val effects = play(Event.CentralDisconnected)
        assertEquals(State.ADVERTISING, link.state)
        assertTrue(effects.containsAll(listOf(Effect.ResetAncs, Effect.CloseClient, Effect.StartAdvertising)))
        assertTrue(effects.none { it is Effect.StartTimer })
        assertTrue("the second report of the same loss is ignored", play(Event.ClientLost).isEmpty())
    }

    @Test
    fun `turning Bluetooth off and on recovers`() {
        ready()
        assertTrue(Effect.CloseServer in play(Event.RadioOff))
        assertEquals(LinkProblem.BLUETOOTH_OFF, link.problem)
        assertTrue(play(Event.CentralDisconnected, Event.TimerFired).isEmpty())
        assertTrue(Effect.OpenServer in play(Event.RadioOn))
        assertNull(link.problem)
    }

    @Test
    fun `missing ANCS keeps the link and is checked again, less and less often`() {
        play(Event.Start(null), Event.CentralConnected(true), Event.ClientOpened)
        val delays = List(8) {
            play(Event.Discovered(false)).filterIsInstance<Effect.StartTimer>().single().delayMs.also { play(Event.TimerFired) }
        }
        assertEquals(LinkStateMachine.LIMITED_CHECK_MS, delays.first())
        assertEquals(LinkStateMachine.LIMITED_CHECK_MAX_MS, delays.last())
        play(Event.Discovered(false))
        assertEquals(LinkProblem.NOTIFICATIONS_NOT_SHARED, link.problem)
        assertTrue("iOS announces ANCS when the user allows it", Effect.Discover in play(Event.ServicesChanged))
        play(Event.Discovered(true), Event.Subscribed)
        assertNull(link.problem)
    }

    @Test
    fun `repeated failures back off, and success resets the delay`() {
        play(Event.Start(null))
        fun failOnce(): Long {
            val delay = play(Event.CentralConnected(true), Event.ClientLost).filterIsInstance<Effect.StartTimer>().last().delayMs
            play(Event.TimerFired)
            return delay
        }
        assertEquals(listOf(1_000L, 2_000L, 4_000L), List(3) { failOnce() })
        repeat(10) { failOnce() }
        assertEquals(LinkStateMachine.RETRY_MAX_MS, failOnce())
        play(Event.CentralConnected(true), Event.ClientOpened, Event.Discovered(true), Event.Subscribed, Event.CentralDisconnected)
        assertEquals(1_000L, failOnce())
    }

    @Test
    fun `every setup step has a timeout`() {
        val steps = listOf(Event.CentralConnected(true), Event.ClientOpened, Event.Discovered(true))
        for (count in 1..steps.size) {
            val link = LinkStateMachine()
            link.handle(Event.Start(null))
            val effects = steps.take(count).map(link::handle).last()
            assertTrue(effects.any { it is Effect.StartTimer })
            link.handle(Event.TimerFired)
            assertEquals(State.RECOVERING, link.state)
        }
    }

    @Test
    fun `starting without permission or Bluetooth waits, then starts`() {
        assertTrue(Effect.StartAdvertising !in play(Event.Start(LinkProblem.PERMISSION_MISSING)))
        assertEquals(LinkProblem.PERMISSION_MISSING, link.problem)
        assertTrue(Effect.StartAdvertising in play(Event.Start(null)))
    }

    @Test
    fun `nothing happens after stopping`() {
        ready()
        play(Event.Stop)
        assertTrue(play(Event.CentralDisconnected, Event.TimerFired, Event.RadioOn, Event.RadioOff, Event.Restart, Event.ServicesChanged).isEmpty())
        assertEquals(State.STOPPED, link.state)
    }

    @Test
    fun `no sequence of events crashes or leaves an active timerless setup state`() {
        val events = listOf(
            Event.Start(null), Event.Stop, Event.Restart, Event.RadioOn, Event.RadioOff, Event.AdvertisingFailed(false),
            Event.CentralConnected(true), Event.CentralConnected(false), Event.CentralDisconnected, Event.Bonded, Event.BondFailed,
            Event.ClientOpened, Event.ClientLost, Event.Discovered(true), Event.Discovered(false), Event.ServicesChanged,
            Event.Subscribed, Event.OperationFailed, Event.TimerFired,
        )
        val random = java.util.Random(7)
        val link = LinkStateMachine()
        var timer = false
        repeat(100_000) {
            val event = events[random.nextInt(events.size)]
            if (event == Event.TimerFired) { if (!timer) return@repeat; timer = false }
            link.handle(event).forEach { if (it is Effect.StartTimer) timer = true else if (it == Effect.StopTimer) timer = false }
            val waiting = link.state in setOf(State.BONDING, State.OPENING, State.DISCOVERING, State.SUBSCRIBING, State.LIMITED, State.RECOVERING)
            assertEquals("${link.state} after $event", waiting, timer)
        }
    }
}
