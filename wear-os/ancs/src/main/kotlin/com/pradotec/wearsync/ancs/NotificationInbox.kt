package com.pradotec.wearsync.ancs

/** One notification as the watch shows it. */
data class InboxItem(
    /** Stable for the life of the notification, including across reconnections. */
    val id: Int,
    val notification: AncsNotification,
    val appName: String,
    /** False once removed on the iPhone (history) or while the link is down: no action is possible. */
    val live: Boolean,
    val receivedAtMs: Long,
)

/** What to do with the system notification of an item. */
sealed interface InboxChange {
    /** [alert] is true only for something new the user has not been told about yet. */
    data class Post(val item: InboxItem, val alert: Boolean) : InboxChange
    data class Cancel(val id: Int) : InboxChange
}

/**
 * Notifications currently on the iPhone, plus a short in-memory history.
 *
 * iOS gives every notification a new UID on each connection and replays them all, so items are matched
 * by content. That is what prevents duplicates, and repeated vibrations, after each reconnection.
 */
class NotificationInbox(private val historyLimit: Int = 50, private val clock: () -> Long = System::currentTimeMillis) {

    private val items = LinkedHashMap<Int, InboxItem>()
    private val idByUid = mutableMapOf<Long, Int>()
    private val names = mutableMapOf<String, String>()
    private val past = ArrayDeque<InboxItem>()
    private var nextId = 1

    /** Taken away on the watch alone: iOS announces them again after each connection. */
    private val dismissed = LinkedHashSet<String>()

    /** The last two times each item vibrated. */
    private val alertedAtMs = mutableMapOf<Int, Pair<Long?, Long>>()

    /** A first replay lists what the user already knows; later ones also bring what the watch missed. */
    private var replayed = false
    private var alertedForReplay = false

    /** Newest first. */
    val active: List<InboxItem> get() = items.values.sortedWith(NEWEST_FIRST)
    val history: List<InboxItem> get() = past.toList()
    val knownApps: Map<String, String> get() = names.toMap()

    fun find(id: Int): InboxItem? = items[id]

    fun post(notification: AncsNotification, isBlocked: (String) -> Boolean): List<InboxChange> {
        if (notification.appId.isNotEmpty()) names.putIfAbsent(notification.appId, fallbackName(notification.appId))
        if (isBlocked(notification.appId)) return remove(notification.uid, keepHistory = false)

        if (notification.preExisting && notification.fingerprint in dismissed) return emptyList()
        val sameUid = idByUid[notification.uid]
        val id = sameUid
            ?: items.values.firstOrNull { !it.live && it.notification.fingerprint == notification.fingerprint }?.id
        val previous = id?.let(items::get)
        val item = InboxItem(
            id = id ?: nextId++,
            notification = notification,
            appName = names[notification.appId] ?: notification.appId,
            live = true,
            receivedAtMs = previous?.receivedAtMs ?: clock(),
        )
        items[item.id] = item
        idByUid[notification.uid] = item.id
        val changed = previous == null || previous.notification.fingerprint != notification.fingerprint
        // Missed while out of range: alert once for the whole replay rather than for each notification.
        val missed = notification.preExisting && replayed && previous == null && !alertedForReplay
        // A call may already ring when the watch connects. An old announcement by an app is not one.
        val rings = notification.category == Category.INCOMING_CALL || (notification.isCall && !notification.preExisting)
        // Scores and downloads change all the time: twice a minute is enough.
        val again = previous != null && alertedAtMs[item.id]?.first?.let { clock() - it < CALM_MS } == true
        val alert = changed && (rings || (!notification.silent && !again && (!notification.preExisting || missed)))
        if (alert && missed) alertedForReplay = true
        if (alert) alertedAtMs[item.id] = alertedAtMs[item.id]?.second to clock()
        return listOf(InboxChange.Post(item, alert))
    }

    fun removed(uid: Long): List<InboxChange> = remove(uid, keepHistory = true)

    /** Hides an item on the watch only. */
    fun dismiss(id: Int): List<InboxChange> {
        val item = items.remove(id) ?: return emptyList()
        idByUid.remove(item.notification.uid)
        alertedAtMs.remove(id)
        dismissed += item.notification.fingerprint
        if (dismissed.size > MAX_DISMISSED) dismissed.remove(dismissed.first())
        remember(item)
        return listOf(InboxChange.Cancel(id))
    }

    fun rename(appId: String, name: String): List<InboxChange> {
        names[appId] = name
        return items.values.filter { it.notification.appId == appId && it.appName != name }.map {
            val renamed = it.copy(appName = name)
            items[it.id] = renamed
            InboxChange.Post(renamed, alert = false)
        }
    }

    /** The connection dropped: keep showing items, but without actions. Calls cannot outlive the link. */
    fun linkLost(): List<InboxChange> {
        idByUid.clear()
        alertedForReplay = false
        return items.values.toList().map { item ->
            if (item.notification.category == Category.INCOMING_CALL) {
                items.remove(item.id)
                InboxChange.Cancel(item.id)
            } else {
                InboxChange.Post(item.copy(live = false).also { items[item.id] = it }, alert = false)
            }
        }
    }

    /** After a reconnection's replay: whatever was not replayed was cleared on the iPhone meanwhile. */
    fun backlogDrained(complete: Boolean = true): List<InboxChange> {
        replayed = true
        if (!complete) return emptyList() // some could not be read: they may well be there still
        return items.values.filter { !it.live }.map {
            items.remove(it.id)
            alertedAtMs.remove(it.id)
            remember(it)
            InboxChange.Cancel(it.id)
        }
    }

    /** Applies a changed app filter to what is already shown. */
    fun applyFilter(isBlocked: (String) -> Boolean): List<InboxChange> =
        items.values.filter { isBlocked(it.notification.appId) }.map {
            items.remove(it.id)
            idByUid.remove(it.notification.uid)
            InboxChange.Cancel(it.id)
        }

    fun clearAll(): List<InboxChange> {
        val cancelled = items.keys.map { InboxChange.Cancel(it) }
        items.clear()
        idByUid.clear()
        past.clear()
        names.clear()
        dismissed.clear()
        alertedAtMs.clear()
        replayed = false
        return cancelled
    }

    private fun remove(uid: Long, keepHistory: Boolean): List<InboxChange> {
        val item = idByUid.remove(uid)?.let(items::remove) ?: return emptyList()
        alertedAtMs.remove(item.id)
        if (keepHistory) remember(item)
        return listOf(InboxChange.Cancel(item.id))
    }

    private fun remember(item: InboxItem) {
        if (item.notification.category == Category.INCOMING_CALL) return
        past.addFirst(item.copy(live = false))
        while (past.size > historyLimit) past.removeLast()
    }

    private companion object {
        const val CALM_MS = 60_000L
        const val MAX_DISMISSED = 200
        val NEWEST_FIRST = compareByDescending<InboxItem> { it.receivedAtMs }.thenByDescending { it.id }

        /** Apple's identifiers do not say it, and a call must not show "Mobilephone". */
        val APPLE_NAMES = mapOf("com.apple.mobilephone" to "iPhone", "com.apple.MobileSMS" to "Messages", "com.apple.facetime" to "FaceTime")

        /** Shown until iOS answers with the real name: `net.whatsapp.WhatsApp` becomes `WhatsApp`. */
        fun fallbackName(appId: String) = APPLE_NAMES[appId] ?: appId.substringAfterLast('.').replaceFirstChar(Char::uppercaseChar)
    }
}
