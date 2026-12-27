package com.pradotec.wearsync

import com.pradotec.wearsync.bluetooth.LinkStateMachine
import com.pradotec.wearsync.protocol.HealthKind
import com.pradotec.wearsync.protocol.SleepSource
import com.pradotec.wearsync.protocol.WatchReport.Grade
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class WatchCheckTest {
    private val all = HealthKind.entries.toSet()
    private val best = WatchCheck.Facts(
        canAdvertise = true, link = LinkStateMachine.State.READY, paired = true, received = 3, notificationsAllowed = true,
        calls = HandsFree.Status.CONNECTED, hasMicrophone = true, hasSpeaker = true, available = all, permitted = all, sleep = SleepSource.SESSIONS,
        hasGps = true, canPay = true, hasWallet = true, hasStore = true, restricted = false,
    )

    private fun grade(facts: WatchCheck.Facts, title: Int) = WatchCheck.verdicts(facts).single { it.title == title }.grade

    @Test
    fun `the best watch, whose payments still need a card`() {
        assertEquals(listOf(R.string.check_pay), WatchCheck.verdicts(best).filter { it.grade != Grade.GOOD }.map { it.title })
    }

    @Test
    fun `nothing passes for good before it was seen`() {
        val new = best.copy(link = LinkStateMachine.State.ADVERTISING, paired = false, received = 0, calls = HandsFree.Status.NOT_CONNECTED, available = null, permitted = emptySet(), sleep = SleepSource.NONE, canAdvertise = null)
        for (title in listOf(R.string.check_bluetooth, R.string.notifications, R.string.check_calls, R.string.sleep, R.string.check_heart, R.string.check_steps)) {
            assertEquals(Grade.UNKNOWN, grade(new, title))
        }
        assertEquals(Grade.UNKNOWN, grade(best.copy(received = 0), R.string.notifications))
    }

    @Test
    fun `sleep is told apart`() {
        assertEquals(Grade.PARTIAL, grade(best.copy(sleep = SleepSource.SYSTEM_STATE), R.string.sleep))
        assertEquals(Grade.UNKNOWN, grade(best.copy(sleep = SleepSource.NONE), R.string.sleep))
        assertEquals(Grade.MISSING, grade(best.copy(sleep = SleepSource.NONE, available = all - HealthKind.SLEEP), R.string.sleep))
    }

    @Test
    fun `every title appears once`() {
        val titles = WatchCheck.verdicts(best).map { it.title }
        assertFalse(titles.size != titles.toSet().size)
    }
}
