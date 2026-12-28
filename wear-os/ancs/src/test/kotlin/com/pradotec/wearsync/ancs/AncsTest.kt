package com.pradotec.wearsync.ancs

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream

/** Plays iOS's side of ANCS. */
private class FakePhone : AncsSession.Listener {
    val session = AncsSession(this)
    val commands = mutableListOf<ByteArray>()
    val posted = mutableListOf<Pair<AncsNotification, Boolean>>()
    val removed = mutableListOf<Long>()
    val names = mutableMapOf<String, String>()
    var token = 0
    var drained = 0

    override fun writeControlPoint(command: ByteArray) { commands += command }
    override fun scheduleTimeout(token: Int) { this.token = token }
    override fun onNotification(notification: AncsNotification, updated: Boolean) { posted += notification to updated }
    override fun onRemoved(uid: Long) { removed += uid }
    override fun onAppName(appId: String, name: String) { names[appId] = name }
    override fun onBacklogDrained(complete: Boolean) { drained++ }

    fun event(kind: Int, uid: Int, flags: Int = 0, category: Int = 4) =
        session.onNotificationSource(byteArrayOf(kind.toByte(), flags.toByte(), category.toByte(), 1, uid.toByte(), 0, 0, 0))

    val lastUid get() = commands.last()[1].toInt()

    fun answer(title: String = "Alice", message: String = "Hello", app: String = "net.whatsapp.WhatsApp", mtu: Int = 20, labels: List<String> = emptyList()) {
        val out = ByteArrayOutputStream()
        out.write(commands.last().copyOf(5))
        fun attribute(id: Int, value: String) {
            val bytes = value.toByteArray()
            out.write(id); out.write(bytes.size and 0xFF); out.write(bytes.size ushr 8); out.write(bytes)
        }
        attribute(0, app); attribute(1, title); attribute(2, ""); attribute(3, message); attribute(5, "20261221T101500")
        labels.forEachIndexed { i, label -> attribute(if (labels.size == 1) 7 else 6 + i, label) }
        out.toByteArray().toList().chunked(mtu).forEach { session.onDataSource(it.toByteArray()) }
    }

    fun answerName(app: String, name: String) =
        session.onDataSource(byteArrayOf(1) + app.toByteArray() + byteArrayOf(0, 0, name.length.toByte(), 0) + name.toByteArray())
}

class AncsProtocolTest {
    @Test
    fun `parses a notification source value from Apple's layout`() {
        val event = SourceEvent.parse(byteArrayOf(0, 0x1A, 1, 1, 0x78, 0x56, 0x34, 0x92.toByte()))!!
        assertEquals(SourceEvent.Kind.ADDED, event.kind)
        assertEquals(Category.INCOMING_CALL, event.category)
        assertEquals(0x92345678L, event.uid)
        assertTrue(event.important && event.hasPositiveAction && event.hasNegativeAction)
        assertFalse(event.silent || event.preExisting)
    }

    @Test
    fun `reserved events are ignored and new categories tolerated`() {
        assertNull(SourceEvent.parse(byteArrayOf(3, 0, 0, 0, 0, 0, 0, 0)))
        assertNull(SourceEvent.parse(ByteArray(7)))
        assertEquals(Category.OTHER, SourceEvent.parse(byteArrayOf(0, 0, 12, 0, 0, 0, 0, 0))!!.category)
    }

    @Test
    fun `encodes commands as specified`() {
        val event = SourceEvent(SourceEvent.Kind.ADDED, 0x10, Category.EMAIL, 0x01020304)
        assertArrayEquals(
            byteArrayOf(0, 4, 3, 2, 1, 0, 1, 0x80.toByte(), 0, 2, 0x80.toByte(), 0, 3, 0, 4, 5, 7),
            Request.Notification(event).encode(),
        )
        assertArrayEquals(byteArrayOf(1, 'a'.code.toByte(), 0, 0), Request.App("a").encode())
        assertArrayEquals(byteArrayOf(2, 4, 3, 2, 1, 1), encodeAction(0x01020304, positive = false))
    }
}

class AncsSessionTest {
    private val phone = FakePhone()

    @Test
    fun `reads a notification whatever the fragment size, UTF-8 included`() {
        for (mtu in listOf(1, 3, 20, 182, 5_000)) {
            val phone = FakePhone()
            phone.event(kind = 0, uid = 1, flags = 0x10)
            phone.answer(title = "Zoé 👋", message = "é".repeat(400), mtu = mtu, labels = listOf("Effacer"))
            val (notification, updated) = phone.posted.single()
            assertEquals("Zoé 👋", notification.title)
            assertEquals("é".repeat(400), notification.message)
            assertEquals("Effacer", notification.negativeLabel)
            assertNull(notification.positiveLabel)
            assertFalse(updated)
        }
    }

    @Test
    fun `sends one request at a time and puts new notifications before the backlog`() {
        phone.event(kind = 0, uid = 1, flags = 4)
        phone.event(kind = 0, uid = 2, flags = 4)
        phone.event(kind = 0, uid = 3)
        assertEquals(1, phone.commands.size)
        phone.answer()
        assertEquals(3, phone.lastUid)
        phone.event(kind = 0, uid = 4)
        phone.event(kind = 0, uid = 5, category = 1)
        phone.answer()
        assertEquals("a call overtakes messages", 5, phone.lastUid)
    }

    @Test
    fun `a notification removed while being read is never shown`() {
        phone.event(kind = 0, uid = 1)
        phone.event(kind = 2, uid = 1)
        phone.answer()
        assertTrue(phone.posted.isEmpty())
        assertEquals(listOf(1L), phone.removed)
    }

    @Test
    fun `a change during the read triggers a second read, reported as an update`() {
        phone.event(kind = 0, uid = 1)
        phone.event(kind = 1, uid = 1)
        phone.answer(message = "old")
        phone.answer(message = "new")
        // The app name request may come after both.
        assertEquals(listOf("old" to false, "new" to true), phone.posted.map { it.first.message to it.second })
    }

    @Test
    fun `errors, silence and garbage do not block the queue`() {
        phone.event(kind = 0, uid = 1)
        phone.event(kind = 0, uid = 2)
        phone.event(kind = 0, uid = 3)
        phone.event(kind = 0, uid = 4)
        phone.session.onControlPointError()
        assertEquals(2, phone.lastUid)
        phone.session.onTimeout(phone.token)
        assertEquals(3, phone.lastUid)
        phone.session.onDataSource(byteArrayOf(9, 9, 9))
        assertEquals(4, phone.lastUid)
        phone.session.onTimeout(-1) // stale
        phone.answer()
        assertEquals(4L, phone.posted.single().first.uid)
        // Nothing was lost: the failed reads are tried again.
        repeat(3) { phone.answer() }
        assertEquals(listOf(4L, 1L, 2L, 3L), phone.posted.map { it.first.uid })
    }

    @Test
    fun `a notification that cannot be read is still announced, without content`() {
        phone.event(kind = 0, uid = 1)
        repeat(AncsSession.MAX_ATTEMPTS) {
            assertEquals(1, phone.lastUid)
            assertTrue(phone.posted.isEmpty())
            phone.session.onTimeout(phone.token)
        }
        assertEquals("" to 1L, phone.posted.single().first.let { it.title to it.uid })
        assertEquals(0, phone.session.pendingRequests)
    }

    @Test
    fun `long answers that never arrive are read briefly, at once after two of them`() {
        fun limit() = phone.commands.last().let { it[it.size - 3].toInt() and 0xFF or ((it[it.size - 2].toInt() and 0xFF) shl 8) }
        repeat(2) {
            phone.event(kind = 0, uid = it)
            assertEquals(Request.MAX_MESSAGE, limit())
            phone.session.onTimeout(phone.token)
            assertEquals(Request.MAX_BRIEF_MESSAGE, limit())
            phone.answer(message = "x".repeat(Request.MAX_BRIEF_MESSAGE))
            assertTrue(phone.posted.last().first.message.endsWith("x…"))
            if (it == 0) phone.answerName("net.whatsapp.WhatsApp", "WhatsApp")
        }
        phone.event(kind = 0, uid = 3)
        assertEquals(Request.MAX_BRIEF_MESSAGE, limit())
        phone.answer(message = "short")
        assertEquals("short", phone.posted.last().first.message)
    }

    @Test
    fun `asks for each app name once`() {
        phone.event(kind = 0, uid = 1)
        phone.answer()
        phone.answerName("net.whatsapp.WhatsApp", "WhatsApp")
        assertEquals(mapOf("net.whatsapp.WhatsApp" to "WhatsApp"), phone.names)
        phone.event(kind = 0, uid = 2)
        phone.answer()
        assertEquals(3, phone.commands.size)
    }

    @Test
    fun `the backlog is reported drained once, after the replay window`() {
        phone.event(kind = 0, uid = 1, flags = 4)
        phone.session.onReplayWindowElapsed()
        assertEquals(0, phone.drained)
        phone.answer()
        phone.answerName("net.whatsapp.WhatsApp", "WhatsApp")
        assertEquals(1, phone.drained)
        phone.event(kind = 0, uid = 2)
        phone.answer()
        assertEquals(1, phone.drained)
    }

    @Test
    fun `actions are only possible on notifications of this connection`() {
        assertFalse(phone.session.performAction(1, positive = true))
        phone.event(kind = 0, uid = 1)
        phone.answer()
        assertTrue(phone.session.performAction(1, positive = true))
        assertArrayEquals(byteArrayOf(2, 1, 0, 0, 0, 0), phone.commands.last())
        phone.session.reset()
        assertFalse(phone.session.performAction(1, positive = true))
    }
}

class CallDetectorTest {
    private fun rings(message: String, app: String = "com.toyopagroup.picaboo", title: String = "Alice") =
        CallDetector.announcesCall(app, title, "", message)

    @Test
    fun `announcements ring`() {
        for (text in listOf(
            "Appel entrant", "📞 Appel vocal entrant", "Appel vidéo de groupe entrant", "Appel WhatsApp entrant…", "Appel entrant de Zoé",
            "Alice vous appelle", "t’appelle en vidéo !", "Incoming video call", "Incoming call from Bob", "Alice is calling you...", "is calling",
        )) assertTrue(text, rings(text))
        assertTrue(rings("", title = "Alice is calling"))
    }

    @Test
    fun `messages about calls and missed calls do not`() {
        for (text in listOf(
            "Appel manqué", "Missed voice call", "Appel vocal manqué de Zoé", "Tu as vu l'appel entrant ?", "On t'appelle ce soir",
            "Incoming call of duty", "Is calling her a good idea?", "Rappelle-moi", "",
        )) assertFalse(text, rings(text))
        assertFalse("not a calling app", rings("Appel entrant", app = "com.google.Gmail"))
    }
}

class NotificationInboxTest {
    private var now = 0L
    private val inbox = NotificationInbox(historyLimit = 2, clock = { ++now })

    private fun notification(uid: Long, message: String = "m$uid", preExisting: Boolean = false, silent: Boolean = false, app: String = "app.one", category: Category = Category.SOCIAL) =
        AncsNotification(uid, category, app, "t", "", message, "20261221T101500", silent, false, preExisting, null, "Clear")

    private fun post(notification: AncsNotification, blocked: Set<String> = emptySet()) =
        inbox.post(notification, blocked::contains).filterIsInstance<InboxChange.Post>().singleOrNull()

    @Test
    fun `alerts for new and changed content only`() {
        assertTrue(post(notification(1))!!.alert)
        assertFalse("unchanged", post(notification(1))!!.alert)
        assertTrue("edited", post(notification(1, message = "edited"))!!.alert)
        assertFalse(post(notification(2, silent = true))!!.alert)
        assertFalse(post(notification(3, preExisting = true))!!.alert)
        assertEquals(3, inbox.active.size)
    }

    @Test
    fun `reconnecting neither duplicates nor alerts, and drops what the iPhone cleared`() {
        val kept = post(notification(1, "kept"))!!.item.id
        val cleared = post(notification(2, "cleared"))!!.item.id
        inbox.linkLost()
        assertTrue(inbox.active.none { it.live })

        val again = post(notification(77, "kept", preExisting = true))!!
        assertEquals(kept, again.item.id)
        assertFalse(again.alert)
        assertEquals(listOf(InboxChange.Cancel(cleared)), inbox.backlogDrained())
        assertEquals(listOf(kept), inbox.active.map { it.id })
        assertEquals(listOf(InboxChange.Cancel(kept)), inbox.removed(77))
    }

    @Test
    fun `what arrived out of range alerts once on return`() {
        assertFalse("first pairing", post(notification(1, "known", preExisting = true))!!.alert)
        inbox.backlogDrained()
        inbox.linkLost()
        assertFalse(post(notification(5, "known", preExisting = true))!!.alert)
        assertTrue(post(notification(6, "missed", preExisting = true))!!.alert)
        assertFalse(post(notification(7, "missed too", preExisting = true))!!.alert)
    }

    @Test
    fun `a reused UID after a reconnection is another notification`() {
        val first = post(notification(1, "old"))!!.item.id
        inbox.linkLost()
        assertTrue(post(notification(1, "different"))!!.item.id != first)
    }

    @Test
    fun `two identical live notifications stay separate`() {
        post(notification(1, "same"))
        post(notification(2, "same"))
        assertEquals(2, inbox.active.size)
    }

    @Test
    fun `calls ring even when marked silent or already ringing on connection`() {
        assertTrue(post(notification(1, silent = true, preExisting = true, category = Category.INCOMING_CALL))!!.alert)
        val snapchat = "com.toyopagroup.picaboo"
        assertTrue(post(notification(2, "Appel entrant", silent = true, app = snapchat))!!.alert)
        assertFalse("left over", post(notification(3, "Incoming call", preExisting = true, app = snapchat))!!.alert)
    }

    @Test
    fun `calls end with the link and never enter history`() {
        val id = post(notification(1, category = Category.INCOMING_CALL))!!.item.id
        assertEquals(listOf(InboxChange.Cancel(id)), inbox.linkLost())
        assertTrue(inbox.history.isEmpty() && inbox.active.isEmpty())
    }

    @Test
    fun `blocked apps are not shown but stay selectable`() {
        assertNull(post(notification(1, app = "app.two"), blocked = setOf("app.two")))
        assertEquals(setOf("app.two"), inbox.knownApps.keys)
        val id = post(notification(2))!!.item.id
        assertEquals(listOf(InboxChange.Cancel(id)), inbox.applyFilter { it == "app.one" })
        assertTrue(inbox.history.isEmpty())
    }

    @Test
    fun `history is bounded and names are updated in place`() {
        for (uid in 1L..3L) { post(notification(uid)); inbox.removed(uid) }
        assertEquals(listOf("m3", "m2"), inbox.history.map { it.notification.message })
        post(notification(9))
        val renamed = inbox.rename("app.one", "Renamed").single() as InboxChange.Post
        assertEquals("Renamed", renamed.item.appName)
        assertFalse(renamed.alert)
    }
}
