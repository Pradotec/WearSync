package com.pradotec.wearsync.protocol

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** Damaged or hostile bytes may only ever end in a [WireException]: anything else would stop the app, and the notifications with it. */
class FuzzTest {
    private val decoders: Map<String, (ByteArray) -> Any?> = mapOf(
        "agenda" to Agenda::decode, "assistants" to Assistant::decodeAll, "answer" to Answer::decode, "camera" to CameraStatus::decode,
        "replies" to QuickReplies::decode, "cards" to Cards::decode, "batch" to HealthBatch::decode, "status" to HealthStatus::decode,
        "summary" to HealthSummary::decode, "home" to Home::decode, "codes" to LoginCodes::decode, "mails" to MailList::decode, "mail" to MailText::decode,
        "done" to MailDone::decode, "message" to Message::decode, "info" to DeviceInfo::decode, "battery" to BatteryStatus::decode,
        "settings" to NotificationSettings::decode, "apps" to KnownApp::decodeAll, "link" to LinkStatus::decode, "workout" to RecordedWorkout::decode,
        "routes" to Route::decodeAll, "packet" to Packet::decode, "request" to VoiceNotes::request, "saved" to VoiceNotes::saved,
        "report" to WatchReport::decode, "weather" to Weather::decode, "lists" to TaskList::decodeAll, "shown" to ShownText::decode, "icon" to AppIcon::decode, "face" to FaceStatus::decode, "clock" to PhoneClock::decode,
    )

    /** Bytes that look like messages: small counts and lengths, texts, and extreme numbers. */
    private fun Random.message(): ByteArray {
        val writer = ByteWriter()
        repeat(nextInt(1, 30)) {
            when (nextInt(7)) {
                0 -> writer.u8(nextInt(256))
                1 -> writer.u16(nextInt(4))
                2 -> writer.string("é".repeat(nextInt(5)))
                3 -> writer.u64(nextLong())
                4 -> writer.u64(System.currentTimeMillis() + nextInt())
                5 -> writer.u16(0xFFFF)
                else -> writer.raw(nextBytes(nextInt(12)))
            }
        }
        return writer.toByteArray()
    }

    @Test fun `no decoder fails in an unexpected way`() {
        val random = Random(1)
        decoders.forEach { (name, decode) ->
            repeat(20_000) {
                val bytes = random.message()
                try {
                    decode(bytes)
                } catch (_: WireException) {
                } catch (e: Throwable) {
                    throw AssertionError("$name fails with ${e.javaClass.simpleName} on ${bytes.joinToString("") { "%02x".format(it) }}", e)
                }
            }
        }
    }

    @Test fun `packets survive a bad link or are refused, and the next one passes`() {
        val random = Random(2)
        val fragmenter = Fragmenter()
        val reassembler = Reassembler()
        var damaged = 0
        repeat(3_000) { round ->
            val packet = random.nextBytes(random.nextInt(1, if (round % 100 == 0) Packet.MAX_SIZE else 3_000))
            val fragments = fragmenter.split(packet, random.nextInt(20, 513)).toMutableList()
            when (random.nextInt(4)) {
                0 -> if (fragments.size > 1) fragments.removeAt(random.nextInt(fragments.size))
                1 -> fragments.shuffle(random)
                2 -> fragments.add(random.nextInt(fragments.size), fragments.random(random))
            }
            val received = fragments.mapNotNull { fragment ->
                try {
                    reassembler.feed(fragment)
                } catch (_: WireException) {
                    null
                }
            }
            if (received.none { it.contentEquals(packet) }) damaged++
            assertTrue("something that was never sent", received.all { it.contentEquals(packet) })
            // Whatever happened, the next packet is whole.
            val next = byteArrayOf(1, 2, 3, round.toByte())
            assertArrayEquals(next, fragmenter.split(next, 20).firstNotNullOf { reassembler.feed(it) })
        }
        assertTrue("$damaged of 3000", damaged in 500..2_500)
    }

    @Test fun `thousands of messages both ways, with new keys in between`() {
        val phoneKey = P256KeyPair.generate()
        val watchKey = P256KeyPair.generate()
        val phone = SecureChannel(SecureChannel.Role.INITIATOR, phoneKey, { it.contentEquals(watchKey.publicKey) })
        val watch = SecureChannel(SecureChannel.Role.RESPONDER, watchKey, { it.contentEquals(phoneKey.publicKey) })
        val random = Random(3)
        val toWatch = mutableListOf<Int>()
        val toPhone = mutableListOf<Int>()

        fun carry(first: List<ChannelEvent>, fromPhone: Boolean) {
            val waiting = ArrayDeque(first.map { it to fromPhone })
            while (waiting.isNotEmpty()) {
                val (event, phoneSaid) = waiting.removeFirst()
                when (event) {
                    is ChannelEvent.Transmit -> waiting += (if (phoneSaid) watch else phone).receive(event.packet).map { it to !phoneSaid }
                    is ChannelEvent.Received -> (if (phoneSaid) toPhone else toWatch) += event.message.type
                    is ChannelEvent.Failed -> throw AssertionError("failed: ${event.reason}")
                    else -> Unit
                }
            }
        }
        carry(phone.start(), fromPhone = true)
        repeat(20_000) { number ->
            val payload = random.nextBytes(random.nextInt(200))
            if (number % 2 == 0) carry(phone.send(1_000 + number, payload), true) else carry(watch.send(1_000 + number, payload), false)
            if (number % 2_500 == 0) carry(phone.start(), true)
        }
        assertEquals((1_000 until 21_000 step 2).toList(), toWatch)
        assertEquals((1_001 until 21_000 step 2).toList(), toPhone)
    }
}
