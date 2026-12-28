package com.pradotec.wearsync

import android.app.ActivityManager
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import androidx.annotation.StringRes
import com.pradotec.wearsync.bluetooth.LinkStateMachine
import com.pradotec.wearsync.protocol.HealthKind
import com.pradotec.wearsync.protocol.SleepSource
import com.pradotec.wearsync.protocol.WatchReport
import com.pradotec.wearsync.protocol.WatchReport.Grade

/** Tells whether this watch suits its owner, while it can still be sent back. Only what was really seen counts as good. */
object WatchCheck {
    const val GOOGLE_WALLET = "com.google.android.apps.walletnfcrel"
    private const val PLAY_STORE = "com.android.vending"

    /** Everything the verdicts depend on. */
    data class Facts(
        val canAdvertise: Boolean?,
        val link: LinkStateMachine.State,
        val paired: Boolean,
        val received: Long,
        val notificationsAllowed: Boolean,
        val calls: HandsFree.Status,
        val hasMicrophone: Boolean,
        val hasSpeaker: Boolean,
        val available: Set<HealthKind>?,
        val permitted: Set<HealthKind>,
        val sleep: SleepSource,
        val hasGps: Boolean,
        val canPay: Boolean,
        val hasWallet: Boolean,
        val hasStore: Boolean,
        val restricted: Boolean,
        val time: ClockCheck.Verdict = ClockCheck.Verdict.RIGHT,
    )

    data class Verdict(@param:StringRes val title: Int, val grade: Grade, @param:StringRes val text: Int)

    fun verdicts(facts: Facts): List<Verdict> = listOf(
        when (facts.canAdvertise) {
            true -> Verdict(R.string.check_bluetooth, Grade.GOOD, R.string.check_bluetooth_good)
            false -> Verdict(R.string.check_bluetooth, Grade.MISSING, R.string.check_bluetooth_missing)
            null -> Verdict(R.string.check_bluetooth, Grade.UNKNOWN, R.string.help_bluetooth_off)
        },
        notifications(facts),
        when {
            facts.calls == HandsFree.Status.CONNECTED && facts.hasMicrophone && facts.hasSpeaker -> Verdict(R.string.check_calls, Grade.GOOD, R.string.check_calls_good)
            !facts.hasMicrophone || !facts.hasSpeaker -> Verdict(R.string.check_calls, Grade.MISSING, R.string.check_calls_silent)
            facts.calls == HandsFree.Status.NOT_ALLOWED -> Verdict(R.string.check_calls, Grade.UNKNOWN, R.string.check_calls_allow)
            !facts.paired -> Verdict(R.string.check_calls, Grade.UNKNOWN, R.string.check_pair_first)
            else -> Verdict(R.string.check_calls, Grade.PARTIAL, if (HandsFree.mayBeReserved) R.string.check_calls_reserved else R.string.check_calls_partial)
        },
        sleep(facts),
        measured(facts, R.string.check_heart, HealthKind.HEART_RATE),
        measured(facts, R.string.check_steps, HealthKind.STEPS),
        if (facts.hasGps) Verdict(R.string.check_gps, Grade.GOOD, R.string.check_gps_good) else Verdict(R.string.check_gps, Grade.UNKNOWN, R.string.check_gps_missing),
        when {
            !facts.canPay -> Verdict(R.string.check_pay, Grade.MISSING, R.string.no_nfc)
            !facts.hasWallet -> Verdict(R.string.check_pay, Grade.PARTIAL, R.string.wallet_missing)
            else -> Verdict(R.string.check_pay, Grade.PARTIAL, R.string.check_pay_card)
        },
        if (facts.hasStore) Verdict(R.string.check_store, Grade.GOOD, R.string.check_store_good) else Verdict(R.string.check_store, Grade.MISSING, R.string.check_store_missing),
        if (facts.restricted) Verdict(R.string.check_background, Grade.MISSING, R.string.check_background_missing) else Verdict(R.string.check_background, Grade.GOOD, R.string.check_background_good),
    ) + listOfNotNull(
        when (facts.time) {
            ClockCheck.Verdict.RIGHT -> null
            ClockCheck.Verdict.TIME -> Verdict(R.string.wrong_time_title, Grade.PARTIAL, R.string.wrong_time)
            ClockCheck.Verdict.ZONE -> Verdict(R.string.wrong_time_title, Grade.PARTIAL, R.string.wrong_zone)
        },
    )

    private fun notifications(facts: Facts): Verdict {
        val (grade, text) = when {
            !facts.paired -> Grade.UNKNOWN to R.string.check_pair_first
            !facts.notificationsAllowed -> Grade.MISSING to R.string.check_notifications_allow
            facts.link == LinkStateMachine.State.READY && facts.received > 0 -> Grade.GOOD to R.string.check_notifications_good
            facts.link == LinkStateMachine.State.READY -> Grade.UNKNOWN to R.string.check_notifications_wait
            facts.link == LinkStateMachine.State.LIMITED -> Grade.PARTIAL to R.string.check_notifications_share
            else -> Grade.UNKNOWN to R.string.not_connected
        }
        return Verdict(R.string.notifications, grade, text)
    }

    private fun sleep(facts: Facts): Verdict {
        val (grade, text) = when {
            facts.sleep == SleepSource.SESSIONS -> Grade.GOOD to R.string.check_sleep_good
            facts.sleep == SleepSource.SYSTEM_STATE -> Grade.PARTIAL to R.string.check_sleep_partial
            facts.available == null -> Grade.UNKNOWN to R.string.check_health_wait
            HealthKind.SLEEP !in facts.available -> Grade.MISSING to R.string.check_sleep_missing
            HealthKind.SLEEP !in facts.permitted -> Grade.UNKNOWN to R.string.check_health_allow
            else -> Grade.UNKNOWN to R.string.check_sleep_wait
        }
        return Verdict(R.string.sleep, grade, text)
    }

    private fun measured(facts: Facts, @StringRes title: Int, kind: HealthKind) = when {
        facts.available == null -> Verdict(title, Grade.UNKNOWN, R.string.check_health_wait)
        kind !in facts.available -> Verdict(title, Grade.MISSING, R.string.check_not_measured)
        kind !in facts.permitted -> Verdict(title, Grade.UNKNOWN, R.string.check_health_allow)
        else -> Verdict(title, Grade.GOOD, R.string.check_measured)
    }

    fun facts(context: Context, state: WatchState, calls: HandsFree.Status, notificationsAllowed: Boolean): Facts {
        val packages = context.packageManager
        val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
        return Facts(
            // Android answers "no" while Bluetooth is off.
            canAdvertise = adapter?.takeIf { it.isEnabled }?.isMultipleAdvertisementSupported,
            link = state.link, paired = state.paired, received = state.received, notificationsAllowed = notificationsAllowed, calls = calls,
            hasMicrophone = packages.hasSystemFeature(PackageManager.FEATURE_MICROPHONE),
            hasSpeaker = packages.hasSystemFeature(PackageManager.FEATURE_AUDIO_OUTPUT),
            available = state.health?.available, permitted = state.health?.permitted.orEmpty(), sleep = state.health?.sleep ?: SleepSource.NONE,
            hasGps = packages.hasSystemFeature(PackageManager.FEATURE_LOCATION_GPS),
            canPay = packages.hasSystemFeature(PackageManager.FEATURE_NFC_HOST_CARD_EMULATION),
            hasWallet = packages.getLaunchIntentForPackage(GOOGLE_WALLET) != null,
            hasStore = packages.getLaunchIntentForPackage(PLAY_STORE) != null,
            restricted = context.getSystemService(ActivityManager::class.java).isBackgroundRestricted,
            time = state.time,
        )
    }

    fun report(context: Context, facts: Facts) =
        WatchReport(verdicts(facts).map { WatchReport.Line(it.grade, context.getString(it.title), context.getString(it.text)) })
}
