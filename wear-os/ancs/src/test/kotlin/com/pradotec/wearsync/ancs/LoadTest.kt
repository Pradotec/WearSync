package com.pradotec.wearsync.ancs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.random.Random

/** An iPhone that answers as ANCS describes it, on a link that loses, cuts and mixes. */
class LoadTest {
    private class Shown(val title: String, val message: String)

    private inner class Phone(private val random: Random, private val loss: Int) : AncsSession.Listener {
        val session = AncsSession(this)
        val onPhone = LinkedHashMap<Long, Shown>()
        val onWatch = HashMap<Long, String>()
        private val events = ArrayDeque<() -> Unit>()
        private var deadline: Int? = null

        fun announce(event: Int, uid: Long) {
            val bytes = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).put(event.toByte()).put(0x10).put(4).put(1).putInt(uid.toInt()).array()
            events += { session.onNotificationSource(bytes) }
        }

        fun run() {
            while (true) {
                val next = events.removeFirstOrNull()
                if (next != null) next() else deadline?.let { deadline = null; session.onTimeout(it) } ?: return
            }
        }

        override fun writeControlPoint(command: ByteArray) {
            if (random.nextInt(100) < loss) return // the answer never comes
            val request = ByteBuffer.wrap(command).order(ByteOrder.LITTLE_ENDIAN)
            val answer = java.io.ByteArrayOutputStream()
            if (request.get().toInt() == 1) {
                val app = command.copyOfRange(1, command.indexOfFirst2(0, 1))
                answer.write(1); answer.write(app); answer.write(byteArrayOf(0, 0, 3, 0)); answer.write("App".toByteArray())
            } else {
                val uid = request.int.toLong() and 0xFFFFFFFFL
                val shown = onPhone[uid] ?: return run { events += { session.onControlPointError() } }
                answer.write(command, 0, 5)
                while (request.hasRemaining()) {
                    val id = request.get().toInt()
                    val limit = if (id in 1..3) request.short.toInt() and 0xFFFF else Int.MAX_VALUE
                    val text = when (id) { 0 -> "org.example.app"; 1 -> shown.title; 3 -> shown.message; 5 -> "20261228T120000"; else -> "" }.toByteArray().let { it.copyOf(minOf(it.size, limit)) }
                    answer.write(id); answer.write(text.size and 0xFF); answer.write(text.size shr 8); answer.write(text)
                }
            }
            val bytes = answer.toByteArray()
            var at = 0
            while (at < bytes.size) {
                val part = bytes.copyOfRange(at, minOf(at + random.nextInt(1, 200), bytes.size))
                at += part.size
                events += { session.onDataSource(part) }
            }
        }

        private fun ByteArray.indexOfFirst2(value: Byte, from: Int) = (from until size).first { this[it] == value }
        override fun scheduleTimeout(token: Int) { deadline = token }
        override fun onNotification(notification: AncsNotification, updated: Boolean) { onWatch[notification.uid] = notification.title + notification.message }
        override fun onRemoved(uid: Long) { onWatch.remove(uid) }
        override fun onAppName(appId: String, name: String) = Unit
        override fun onBacklogDrained(complete: Boolean) = Unit
    }

    private fun storm(loss: Int): Phone {
        val random = Random(loss)
        val phone = Phone(random, loss)
        var next = 1L
        repeat(3_000) {
            when (random.nextInt(4)) {
                0 -> phone.onPhone.keys.randomOrNull(random)?.let { phone.onPhone.remove(it); phone.announce(2, it) }
                1 -> phone.onPhone.keys.randomOrNull(random)?.let { phone.onPhone[it] = Shown("Modifié $it", "é".repeat(random.nextInt(300))); phone.announce(1, it) }
                else -> { phone.onPhone[next] = Shown("Message $next", "x".repeat(random.nextInt(900))); phone.announce(0, next++) }
            }
            if (random.nextInt(10) == 0) phone.run()
        }
        phone.run()
        return phone
    }

    @Test fun `three thousand changes on a good link leave both sides equal`() {
        val phone = storm(loss = 0)
        assertTrue(phone.onPhone.size > 500)
        assertEquals(phone.onPhone.keys, phone.onWatch.keys)
        phone.onPhone.forEach { (uid, shown) -> assertTrue(phone.onWatch.getValue(uid).startsWith(shown.title)) }
    }

    @Test fun `lost answers are asked again`() {
        val phone = storm(loss = 10)
        val missing = phone.onPhone.keys - phone.onWatch.keys
        assertTrue("${missing.size} of ${phone.onPhone.size} are missing", missing.size <= phone.onPhone.size / 200)
        assertEquals(emptySet<Long>(), phone.onWatch.keys - phone.onPhone.keys)
    }

    @Test fun `noise never fails in an unexpected way`() {
        val random = Random(5)
        val phone = Phone(random, 0)
        repeat(200_000) {
            val bytes = random.nextBytes(random.nextInt(0, 40))
            if (random.nextBoolean()) phone.session.onNotificationSource(bytes) else phone.session.onDataSource(bytes)
            if (it % 50 == 0) phone.session.reset()
        }
    }

    @Test fun `the inbox forgets what is old`() {
        val inbox = NotificationInbox()
        fun notification(uid: Long) = AncsNotification(uid, Category.OTHER, "app${uid % 400}", "t$uid", "", "m", "d", silent = false, important = false, preExisting = false, positiveLabel = null, negativeLabel = null)
        repeat(50_000) { uid ->
            inbox.post(notification(uid.toLong())) { false }
            inbox.removed(uid.toLong())
        }
        assertEquals(0, inbox.active.size)
        assertTrue("${inbox.history.size}", inbox.history.size <= 50)
    }

    @Test fun `a notification taken away on the watch does not come back, and one that changes all the time stays calm`() {
        var now = 0L
        val inbox = NotificationInbox(clock = { now })
        fun notification(uid: Long, message: String, old: Boolean = false) =
            AncsNotification(uid, Category.OTHER, "app", "Match", "", message, "d", silent = false, important = false, preExisting = old, positiveLabel = null, negativeLabel = null)
        val id = (inbox.post(notification(1, "0-0")) { false }.single() as InboxChange.Post).item.id
        inbox.dismiss(id)
        inbox.linkLost()
        assertEquals(emptyList<InboxChange>(), inbox.post(notification(9, "0-0", old = true)) { false })

        val alerts = (1..600).count { second ->
            now = second * 1_000L
            (inbox.post(notification(2, "score $second")) { false }.single() as InboxChange.Post).alert
        }
        assertTrue("$alerts vibrations in ten minutes", alerts in 5..21)
    }

    @Test fun `what could not be read is not taken for cleared`() {
        val inbox = NotificationInbox()
        inbox.post(AncsNotification(1, Category.OTHER, "app", "t", "", "m", "d", silent = false, important = false, preExisting = false, positiveLabel = null, negativeLabel = null)) { false }
        inbox.linkLost()
        assertEquals(emptyList<InboxChange>(), inbox.backlogDrained(complete = false))
        assertEquals(1, inbox.active.size)
        assertEquals(1, inbox.backlogDrained(complete = true).size)
    }
}
