package com.pradotec.wearsync

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.core.content.edit
import com.pradotec.wearsync.bluetooth.LinkLog
import com.pradotec.wearsync.health.Goals
import com.pradotec.wearsync.health.Intervals
import com.pradotec.wearsync.health.ReminderSettings
import com.pradotec.wearsync.health.Vault
import com.pradotec.wearsync.messages.NumberKind
import com.pradotec.wearsync.messages.PhoneNumber
import com.pradotec.wearsync.protocol.Agenda
import com.pradotec.wearsync.protocol.ByteReader
import com.pradotec.wearsync.protocol.ByteWriter
import com.pradotec.wearsync.protocol.Card
import com.pradotec.wearsync.protocol.Cards
import com.pradotec.wearsync.protocol.HealthSummary
import com.pradotec.wearsync.protocol.LoginCode
import com.pradotec.wearsync.protocol.LoginCodes
import com.pradotec.wearsync.protocol.Weather
import com.pradotec.wearsync.protocol.NotificationSettings
import com.pradotec.wearsync.protocol.P256KeyPair
import com.pradotec.wearsync.protocol.QuickReplies
import com.pradotec.wearsync.protocol.Route
import com.pradotec.wearsync.protocol.TaskList
import com.pradotec.wearsync.protocol.WireException
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.time.LocalDate
import java.security.ProviderException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class Favourite(val name: String, val phone: PhoneNumber)

/**
 * Everything WearSync writes to disk: its identity key, the paired iPhone, its agenda and health summary, favourite numbers and the preferences. Values are
 * encrypted with a key that never leaves the Android Keystore, as are queued health batches. Notifications are never written.
 */
class Storage(context: Context) : Vault {
    private val preferences = context.getSharedPreferences("wearsync", Context.MODE_PRIVATE)

    val identity: P256KeyPair by lazy {
        read(IDENTITY)?.let { runCatching { P256KeyPair.import(it) }.getOrNull() }
            ?: P256KeyPair.generate().also { write(IDENTITY, it.export()) }
    }

    /** Public key of the one trusted iPhone app. */
    var trustedPeer: ByteArray?
        get() = read(PEER)
        set(value) = write(PEER, value)

    var phoneAddress: String?
        get() = read(ADDRESS)?.toString(Charsets.US_ASCII)
        set(value) {
            if (value != phoneAddress) write(ADDRESS, value?.toByteArray(Charsets.US_ASCII))
        }

    var settings: NotificationSettings
        get() = try {
            read(SETTINGS)?.let(NotificationSettings::decode) ?: NotificationSettings()
        } catch (_: WireException) {
            NotificationSettings()
        }
        set(value) = write(SETTINGS, value.encode())

    /** Kept for the watch face and for when the iPhone is away. */
    var agenda: Agenda
        get() = try {
            read(AGENDA)?.let(Agenda::decode) ?: Agenda()
        } catch (_: WireException) {
            Agenda()
        }
        set(value) = write(AGENDA, value.takeIf { it.items.isNotEmpty() }?.encode())

    /** The last one, with its time, for when the iPhone is away or locked. */
    var healthSummary: HealthSummary?
        get() = try {
            read(HEALTH_SUMMARY)?.let(HealthSummary::decode)
        } catch (_: WireException) {
            null
        }
        set(value) = write(HEALTH_SUMMARY, value?.encode())

    var cards: List<Card>
        get() = try {
            read(CARDS)?.let(Cards::decode).orEmpty()
        } catch (_: WireException) {
            emptyList()
        }
        set(value) = write(CARDS, value.takeIf { it.isNotEmpty() }?.let(Cards::encode))

    var loginCodes: List<LoginCode>
        get() = try {
            read(LOGIN_CODES)?.let(LoginCodes::decode).orEmpty()
        } catch (_: WireException) {
            emptyList()
        }
        set(value) = write(LOGIN_CODES, value.takeIf { it.isNotEmpty() }?.let(LoginCodes::encode))

    var routes: List<Route>
        get() = routes(ROUTES)
        set(value) = write(ROUTES, value.takeIf { it.isNotEmpty() }?.let(Route::encodeAll))

    /** Also after a restart in the middle of a workout. */
    var followedRoute: Route?
        get() = routes(FOLLOWED).firstOrNull()
        set(value) = write(FOLLOWED, value?.let { Route.encodeAll(listOf(it)) })

    private fun routes(name: String) = try {
        read(name)?.let(Route::decodeAll).orEmpty()
    } catch (_: WireException) {
        emptyList()
    }

    /** App identifiers, and until when they do not vibrate. */
    var mutedApps: Map<String, Long>
        get() = try {
            read(MUTED)?.let(::ByteReader)?.run { List(u16()) { string() to u64() }.toMap() }.orEmpty().filterValues { it > System.currentTimeMillis() }
        } catch (_: WireException) {
            emptyMap()
        }
        set(value) = write(MUTED, value.takeIf { it.isNotEmpty() }?.let { apps ->
            ByteWriter().u16(apps.size).apply { apps.forEach { (app, untilMs) -> string(app).u64(untilMs) } }.toByteArray()
        })

    /** The user's own: forgetting an iPhone leaves it alone. */
    var clock: ClockState
        get() = try {
            read(CLOCK)?.let(ClockState::decode) ?: ClockState()
        } catch (_: WireException) {
            ClockState()
        }
        set(value) = write(CLOCK, value.encode())

    var lists: List<TaskList>
        get() = try {
            read(LISTS)?.let(TaskList::decodeAll).orEmpty()
        } catch (_: WireException) {
            emptyList()
        }
        set(value) = write(LISTS, value.takeIf { it.isNotEmpty() }?.let(TaskList::encodeAll))

    /** Reminders ticked while the iPhone was away. */
    var ticked: List<String>
        get() = try {
            read(TICKED)?.let(::ByteReader)?.run { List(u16()) { string() } }.orEmpty()
        } catch (_: WireException) {
            emptyList()
        }
        set(value) = write(TICKED, value.takeIf { it.isNotEmpty() }?.let { ids -> ByteWriter().u16(ids.size).apply { ids.forEach(::string) }.toByteArray() })

    var quiet: Quiet
        get() = Quiet(preferences.getBoolean(QUIET_PHONE, false), preferences.getBoolean(QUIET_HERE, false))
        set(value) = preferences.edit { putBoolean(QUIET_PHONE, value.phone).putBoolean(QUIET_HERE, value.here) }

    var water: Water
        get() = try {
            read(WATER)?.let(::ByteReader)?.run { Water(LocalDate.ofEpochDay(u32()), u32().toInt()) } ?: Water()
        } catch (_: WireException) {
            Water()
        }
        set(value) = write(WATER, ByteWriter().u32(value.date.toEpochDay()).u32(value.millilitres.toLong()).toByteArray())

    var place: Place?
        get() = try {
            read(PLACE)?.let(::ByteReader)?.run { Place(f64(), f64(), u64()) }
        } catch (_: WireException) {
            null
        }
        set(value) = write(PLACE, value?.let { ByteWriter().f64(it.latitude).f64(it.longitude).u64(it.atMs).toByteArray() })

    var weather: Weather?
        get() = try {
            read(WEATHER)?.let(Weather::decode)
        } catch (_: WireException) {
            null
        }
        set(value) = write(WEATHER, value?.encode())

    /** The numbers the user chose to keep on the watch. */
    var favourites: List<Favourite>
        get() = try {
            read(FAVOURITES)?.let(::ByteReader)?.run { List(u8()) { Favourite(string(), PhoneNumber(string(), NumberKind.entries.getOrElse(u8()) { NumberKind.OTHER })) } }.orEmpty()
        } catch (_: WireException) {
            emptyList()
        }
        set(value) = write(FAVOURITES, value.takeIf { it.isNotEmpty() }?.let { list ->
            val writer = ByteWriter().u8(list.size)
            list.forEach { writer.string(it.name).string(it.phone.number).u8(it.phone.kind.ordinal) }
            writer.toByteArray()
        })

    /** Android removed the keys of the iPhone. */
    var keysLost: Boolean
        get() = preferences.getBoolean("keys_lost", false)
        set(value) = preferences.edit { putBoolean("keys_lost", value) }

    var separationAlert: Boolean
        get() = preferences.getBoolean(SEPARATION, false)
        set(value) = preferences.edit { putBoolean(SEPARATION, value) }

    var quickReplies: List<String>
        get() = try {
            read(QUICK_REPLIES)?.let(QuickReplies::decode).orEmpty()
        } catch (_: WireException) {
            emptyList()
        }
        set(value) = write(QUICK_REPLIES, value.takeIf { it.isNotEmpty() }?.let(QuickReplies::encode))

    var reminders: ReminderSettings
        get() = ReminderSettings(
            preferences.getBoolean(REMIND_STAND, false),
            preferences.getInt(REMIND_BREATHE, OFF).takeIf { it != OFF },
            preferences.getInt(REMIND_HEART, OFF).takeIf { it != OFF },
            preferences.getBoolean(REMIND_WORKOUT, false),
        )
        set(value) = preferences.edit {
            putBoolean(REMIND_STAND, value.stand).putInt(REMIND_BREATHE, value.breatheAt ?: OFF).putInt(REMIND_HEART, value.heartRateAbove ?: OFF)
                .putBoolean(REMIND_WORKOUT, value.workouts)
        }

    var batteryAlert: Boolean
        get() = preferences.getBoolean(BATTERY_ALERT, true)
        set(value) = preferences.edit { putBoolean(BATTERY_ALERT, value) }

    var goals: Goals
        get() = Goals().let {
            Goals(
                preferences.getInt(GOAL_STEPS, it.steps), preferences.getInt(GOAL_ACTIVE, it.activeMinutes),
                preferences.getInt(GOAL_HOURS, it.hours), preferences.getInt(MAX_HEART_RATE, it.maxHeartRate),
                preferences.getInt(REST_SECONDS, it.restSeconds), preferences.getBoolean(SPOKEN, it.spoken),
                Intervals(preferences.getInt(ROUNDS, 0), preferences.getInt(EFFORT, 60), preferences.getInt(RECOVERY, 60)),
            )
        }
        set(value) = preferences.edit { putInt(GOAL_STEPS, value.steps).putInt(GOAL_ACTIVE, value.activeMinutes).putInt(GOAL_HOURS, value.hours).putInt(MAX_HEART_RATE, value.maxHeartRate).putInt(REST_SECONDS, value.restSeconds).putBoolean(SPOKEN, value.spoken).putInt(ROUNDS, value.intervals.rounds).putInt(EFFORT, value.intervals.effortSeconds).putInt(RECOVERY, value.intervals.recoverySeconds) }

    fun forgetPhone() {
        agenda = Agenda()
        favourites = emptyList()
        healthSummary = null
        weather = null
        lists = emptyList()
        ticked = emptyList()
        quiet = quiet.copy(phone = false)
        mutedApps = emptyMap()
        cards = emptyList()
        loginCodes = emptyList()
        routes = emptyList()
        followedRoute = null
        quickReplies = emptyList()
        trustedPeer = null
        phoneAddress = null
        settings = NotificationSettings()
    }

    private fun write(name: String, value: ByteArray?) {
        val stored = try {
            value?.let { Base64.encodeToString(seal(it), Base64.NO_WRAP) }
        } catch (e: GeneralSecurityException) { // rather an old value than no app
            return LinkLog.add("not stored: ${e.javaClass.simpleName}")
        } catch (e: ProviderException) {
            return LinkLog.add("not stored: ${e.javaClass.simpleName}")
        }
        preferences.edit(commit = true) { putString(name, stored) }
    }

    /** Null when absent, or unreadable because the Keystore was reset: the watch must then pair again. */
    private fun read(name: String): ByteArray? {
        val stored = preferences.getString(name, null)?.let { Base64.decode(it, Base64.NO_WRAP) } ?: return null
        return open(stored)
    }

    override fun seal(plain: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION).apply { init(Cipher.ENCRYPT_MODE, masterKey()) }
        return cipher.iv + cipher.doFinal(plain)
    }

    override fun open(sealed: ByteArray): ByteArray? {
        if (sealed.size <= IV_SIZE) return null
        return try {
            Cipher.getInstance(TRANSFORMATION).run {
                init(Cipher.DECRYPT_MODE, masterKey(), GCMParameterSpec(128, sealed, 0, IV_SIZE))
                doFinal(sealed, IV_SIZE, sealed.size - IV_SIZE)
            }
        } catch (e: GeneralSecurityException) {
            LinkLog.add("stored value unreadable: ${e.javaClass.simpleName}")
            null
        } catch (e: ProviderException) { // the Keystore itself failed
            LinkLog.add("stored value unreadable: ${e.javaClass.simpleName}")
            null
        }
    }

    private fun masterKey(): SecretKey {
        val keyStore = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE).run {
            init(
                KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build(),
            )
            generateKey()
        }
    }

    private companion object {
        const val KEYSTORE = "AndroidKeyStore"
        const val KEY_ALIAS = "wearsync-storage"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_SIZE = 12
        const val IDENTITY = "identity"
        const val PEER = "peer"
        const val ADDRESS = "address"
        const val SETTINGS = "settings"
        const val AGENDA = "agenda"
        const val HEALTH_SUMMARY = "healthSummary"
        const val WEATHER = "weather"
        const val CLOCK = "clock"
        const val LISTS = "lists"
        const val TICKED = "ticked"
        const val QUIET_PHONE = "quietPhone"
        const val QUIET_HERE = "quietHere"
        const val WATER = "water"
        const val PLACE = "place"
        const val MUTED = "muted"
        const val CARDS = "cards"
        const val LOGIN_CODES = "loginCodes"
        const val ROUTES = "routes"
        const val FOLLOWED = "followed"
        const val FAVOURITES = "favourites"
        const val SEPARATION = "separation"
        const val QUICK_REPLIES = "quickReplies"
        const val REMIND_STAND = "remindStand"
        const val REMIND_BREATHE = "remindBreathe"
        const val REMIND_HEART = "remindHeart"
        const val REMIND_WORKOUT = "remindWorkout"
        const val OFF = -1
        const val BATTERY_ALERT = "batteryAlert"
        const val GOAL_STEPS = "goalSteps"
        const val GOAL_ACTIVE = "goalActive"
        const val GOAL_HOURS = "goalHours"
        const val MAX_HEART_RATE = "maxHeartRate"
        const val REST_SECONDS = "restSeconds"
        const val SPOKEN = "spoken"
        const val ROUNDS = "rounds"
        const val EFFORT = "effort"
        const val RECOVERY = "recovery"
    }
}
