package com.pradotec.wearsync.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AmsClientTest {
    private val reads = mutableListOf<Pair<Int, Int>>()
    private var refreshes = 0
    private var changes = 0
    private val client = AmsClient({ 5_000 }, object : AmsClient.Listener {
        override fun onNowPlaying(state: NowPlaying) { changes++ }
        override fun readAttribute(entity: Int, attribute: Int) { reads += entity to attribute }
        override fun onTrackMayHaveChanged() { refreshes++ }
    })

    private fun update(entity: Int, attribute: Int, value: String, flags: Int = 0) =
        client.onEntityUpdate(byteArrayOf(entity.toByte(), attribute.toByte(), flags.toByte()) + value.encodeToByteArray())

    @Test
    fun `a playing track is described`() {
        update(0, 0, "Musique")
        update(0, 1, "1,1.0,12.345")
        update(0, 2, "0.5")
        update(2, 0, "Stromaé")
        update(2, 1, "Racine carrée")
        update(2, 2, "Papaoutai")
        update(2, 3, "232.1")
        assertEquals(
            NowPlaying("Musique", "Papaoutai", "Stromaé", "Racine carrée", 232_100, true, 1f, 12_345, 5_000, 0.5f),
            client.state,
        )
        assertEquals("the track is read again after a change of position", 1, refreshes)
    }

    @Test
    fun `a truncated value is read whole instead of shown cut`() {
        update(2, 2, "A very long ti", flags = 1)
        assertEquals(listOf(2 to 2), reads)
        assertEquals("", client.state.title)
        client.onAttribute(2, 2, "A very long title")
        assertEquals("A very long title", client.state.title)
    }

    @Test
    fun `closing the player clears the track`() {
        update(2, 2, "Papaoutai")
        update(0, 0, "")
        assertTrue(client.state.isEmpty)
    }

    @Test
    fun `only accepted commands are offered, once known`() {
        assertTrue(client.state.accepts(RemoteCommand.NEXT))
        client.onCommands(byteArrayOf(0, 1, 2, 11))
        assertTrue(client.state.accepts(RemoteCommand.PLAY))
        assertFalse(client.state.accepts(RemoteCommand.NEXT))
    }

    @Test
    fun `malformed values are harmless and nothing is announced twice`() {
        client.onEntityUpdate(byteArrayOf(0, 1))
        update(0, 1, "x,NaN,-3")
        update(0, 2, "loud")
        update(2, 3, "")
        update(9, 9, "future")
        assertFalse(client.state.playing)
        assertEquals(0, client.state.positionMs)
        assertEquals(null, client.state.durationMs)
        val before = changes
        update(2, 2, "Same")
        update(2, 2, "Same")
        assertEquals(before + 1, changes)
    }
}
