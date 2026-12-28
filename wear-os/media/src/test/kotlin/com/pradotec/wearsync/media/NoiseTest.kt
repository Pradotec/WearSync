package com.pradotec.wearsync.media

import org.junit.Test
import kotlin.random.Random

class NoiseTest {
    @Test fun `noise never fails`() {
        val random = Random(4)
        val client = AmsClient({ 0L }, object : AmsClient.Listener {
            override fun onNowPlaying(state: NowPlaying) = Unit
            override fun readAttribute(entity: Int, attribute: Int) = Unit
            override fun onTrackMayHaveChanged() = Unit
        })
        val texts = listOf("", "1,1.0,12.5", "9,,", "NaN", "-1,-1,-1", "1e999", "é,,,,")
        repeat(100_000) {
            when (random.nextInt(3)) {
                0 -> client.onEntityUpdate(random.nextBytes(random.nextInt(0, 12)))
                1 -> client.onCommands(random.nextBytes(random.nextInt(0, 20)))
                else -> client.onEntityUpdate(byteArrayOf(random.nextInt(4).toByte(), random.nextInt(5).toByte(), random.nextInt(3).toByte()) + texts.random(random).toByteArray())
            }
        }
    }
}
