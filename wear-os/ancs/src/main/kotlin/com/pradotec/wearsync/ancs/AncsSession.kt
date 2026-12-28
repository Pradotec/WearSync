package com.pradotec.wearsync.ancs

/** A notification as iOS describes it. [toString] is redacted because it may reach logs. */
class AncsNotification(
    val uid: Long,
    val category: Category,
    val appId: String,
    val title: String,
    val subtitle: String,
    val message: String,
    /** Raw `yyyyMMdd'T'HHmmss`, in the iPhone's local time: ANCS gives no time zone. */
    val date: String,
    val silent: Boolean,
    val important: Boolean,
    val preExisting: Boolean,
    /** iOS-provided, localized. Null when iOS offers no such action. */
    val positiveLabel: String?,
    val negativeLabel: String?,
) {
    /** Identifies the same notification across connections, where UIDs change. */
    val fingerprint: String = listOf(appId, date, title, subtitle, message).joinToString("\u0000")

    /** A call, whether iOS says so or the app's text does. */
    val isCall: Boolean = category == Category.INCOMING_CALL || CallDetector.announcesCall(appId, title, subtitle, message)

    override fun toString() = "AncsNotification(uid=$uid, category=$category)"
}

/**
 * The ANCS consumer logic for one connection, without any Bluetooth dependency.
 *
 * ANCS has no request identifiers, so only one request is outstanding at a time. New notifications go
 * ahead of the backlog iOS replays after each subscription. Not thread-safe.
 */
class AncsSession(private val listener: Listener) {

    interface Listener {
        /** Write [command] to the Control Point, with response. */
        fun writeControlPoint(command: ByteArray)
        /** Call [onTimeout] with [token] after [REQUEST_TIMEOUT_MS] unless a newer deadline replaces it. */
        fun scheduleTimeout(token: Int)
        fun onNotification(notification: AncsNotification, updated: Boolean)
        fun onRemoved(uid: Long)
        fun onAppName(appId: String, name: String)
        /** The replayed backlog has been read: if it is [complete], anything not seen again is gone from the iPhone. */
        fun onBacklogDrained(complete: Boolean)
    }

    private class InFlight(val request: Request, val token: Int, val attempt: Int, val brief: Boolean) {
        val assembler = ResponseAssembler(request)
        var cancelled = false
        var refetch: SourceEvent? = null
    }

    /** Failed reads of a request, so that a lost answer never loses a notification. */
    private val failures = mutableMapOf<Request, Int>()
    private val fresh = ArrayDeque<Request>()
    private val backlog = ArrayDeque<Request>()
    private var inFlight: InFlight? = null
    private var token = 0
    private var announced = mutableSetOf<Long>()
    private var drained = false
    private var unread = 0
    private var replayWindowElapsed = false

    /** Names are asked once per connection, so a renamed or updated app is picked up later. */
    /** Notifications that could only be read briefly. Kept across connections: it depends on the devices. */
    private var briefReads = 0

    private val requestedApps = mutableSetOf<String>()

    val pendingRequests: Int get() = fresh.size + backlog.size + if (inFlight != null) 1 else 0

    /** UIDs are only valid within a connection. */
    fun reset() {
        fresh.clear()
        backlog.clear()
        failures.clear()
        inFlight = null
        token++
        announced = mutableSetOf()
        drained = false
        unread = 0
        replayWindowElapsed = false
        requestedApps.clear()
    }

    fun onNotificationSource(bytes: ByteArray) {
        val event = SourceEvent.parse(bytes) ?: return
        val current = inFlight?.takeIf { (it.request as? Request.Notification)?.event?.uid == event.uid }
        if (event.kind == SourceEvent.Kind.REMOVED) {
            fresh.removeAll { it.concerns(event.uid) }
            backlog.removeAll { it.concerns(event.uid) }
            current?.cancelled = true
            announced.remove(event.uid)
            listener.onRemoved(event.uid)
            return
        }
        if (current != null && !current.cancelled) {
            // The answer being received may predate this change: read it again afterwards.
            current.refetch = event
            return
        }
        fresh.removeAll { it.concerns(event.uid) }
        backlog.removeAll { it.concerns(event.uid) }
        val request = Request.Notification(event)
        when {
            event.category == Category.INCOMING_CALL -> fresh.addFirst(request)
            event.preExisting -> backlog.addLast(request)
            else -> fresh.addLast(request)
        }
        pump()
    }

    fun onDataSource(fragment: ByteArray) {
        val current = inFlight ?: return
        when (val result = current.assembler.append(fragment)) {
            ResponseAssembler.Result.Incomplete -> listener.scheduleTimeout(current.token)
            ResponseAssembler.Result.Invalid -> retry(current)
            is ResponseAssembler.Result.Complete -> {
                deliver(current, result.values)
                finish(current)
            }
        }
    }

    /** iOS refused the write, typically because the notification no longer exists. */
    fun onControlPointError() {
        inFlight?.let(::retry)
    }

    fun onTimeout(expired: Int) {
        inFlight?.takeIf { it.token == expired }?.let(::retry)
    }

    /** Asks iOS to perform an action. False when the notification is unknown to this connection. */
    fun performAction(uid: Long, positive: Boolean): Boolean {
        if (uid !in announced) return false
        listener.writeControlPoint(encodeAction(uid, positive))
        return true
    }

    /** Call once after subscribing, so an empty Notification Center is also reported as drained. */
    fun onReplayWindowElapsed() {
        drainIfIdle(force = true)
    }

    private fun deliver(current: InFlight, values: Map<Int, String>) {
        when (val request = current.request) {
            is Request.App -> values[Attribute.APP_DISPLAY_NAME]?.takeIf(String::isNotBlank)
                ?.let { listener.onAppName(request.appId, it) }

            is Request.Notification -> {
                if (current.cancelled) return
                if (current.attempt > 1 && values.isNotEmpty()) briefReads++
                val event = request.event
                val appId = values[Attribute.APP_IDENTIFIER].orEmpty()
                val updated = !announced.add(event.uid)
                listener.onNotification(
                    AncsNotification(
                        uid = event.uid,
                        category = event.category,
                        appId = appId,
                        title = values[Attribute.TITLE].orEmpty(),
                        subtitle = values[Attribute.SUBTITLE].orEmpty(),
                        message = values[Attribute.MESSAGE].orEmpty().let { if (current.brief && it.toByteArray().size > Request.MAX_BRIEF_MESSAGE - 4) "$it…" else it },
                        date = values[Attribute.DATE].orEmpty(),
                        silent = event.silent,
                        important = event.important,
                        preExisting = event.preExisting,
                        positiveLabel = values[Attribute.POSITIVE_LABEL]?.takeIf(String::isNotBlank),
                        negativeLabel = values[Attribute.NEGATIVE_LABEL]?.takeIf(String::isNotBlank),
                    ),
                    updated,
                )
                if (appId.isNotEmpty() && requestedApps.add(appId)) backlog.addLast(Request.App(appId))
            }
        }
    }

    /** Reads again, then shows what is known: a notification without its text is better than none. */
    private fun retry(current: InFlight) {
        val request = current.request
        when {
            current.cancelled || current.refetch != null -> Unit
            current.attempt < MAX_ATTEMPTS -> {
                failures[request] = current.attempt
                if (request is Request.Notification && !request.event.preExisting) fresh.addLast(request) else backlog.addLast(request)
            }
            request is Request.Notification && !request.event.preExisting -> deliver(current, emptyMap())
            request is Request.Notification -> unread++
        }
        finish(current)
    }

    private fun finish(current: InFlight) {
        inFlight = null
        token++
        current.refetch?.takeIf { !current.cancelled }?.let { fresh.addLast(Request.Notification(it)) }
        pump()
    }

    private fun pump() {
        if (inFlight != null) return
        val request = fresh.removeFirstOrNull() ?: backlog.removeFirstOrNull() ?: return drainIfIdle(force = false)
        val attempt = (failures.remove(request) ?: 0) + 1
        val next = InFlight(request, ++token, attempt, brief = attempt > 1 || briefReads >= BRIEF_READS_TO_LEARN)
        inFlight = next
        listener.scheduleTimeout(next.token)
        listener.writeControlPoint(request.encode(next.brief))
    }

    private fun drainIfIdle(force: Boolean) {
        if (force) replayWindowElapsed = true
        if (!replayWindowElapsed || drained || pendingRequests > 0) return
        drained = true
        listener.onBacklogDrained(complete = unread == 0)
    }

    private fun Request.concerns(uid: Long) = this is Request.Notification && event.uid == uid

    companion object {
        const val REQUEST_TIMEOUT_MS = 5_000L
        const val REPLAY_WINDOW_MS = 5_000L
        const val MAX_ATTEMPTS = 3
        private const val BRIEF_READS_TO_LEARN = 2
    }
}
