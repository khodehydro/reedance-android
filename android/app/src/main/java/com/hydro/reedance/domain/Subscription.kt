package com.hydro.reedance.domain

import com.hydro.reedance.BuildConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Process-wide Premium, from two verified sources only (no user-facing or debug switch may grant it):
 * - the server's signed subscription envelope ([Entitlement], PREMIUM_ACCESS_ANDROID_FA.md §5–§7), kept encrypted on
 *   the device and judged offline with a clock that never goes back ([refreshLocal]);
 * - the account server's invite reward ([updateFromVerifiedInviteReward]: three days of Premium per successful invite).
 * [active] is true while either one is. Until [attach] (Application.onCreate) nothing is active.
 *
 * One exception, for the test builds only: [DemoOpensPremium] makes `debug` and `fastDemo` open every Premium lesson
 * without a subscription (there is no server to buy one from yet), while the `release` build never does.
 */
object PremiumEntitlement {
    /** Where the envelope lives and how this phone tells time; the Android side is `EntitlementRuntime`. */
    interface Source {
        val deviceId: String
        val verify: Verify
        fun read(): StoredEntitlement?
        fun write(stored: StoredEntitlement)
        fun clear()
        fun clock(): DeviceClock
    }

    private var source: Source? = null
    private var rewardEnd: Long? = null
    private var lastSavedHighWater = 0L
    private val mutableState = MutableStateFlow<EntEvaluation?>(null)
    /** The last judgement of the envelope (null before the first [refreshLocal]: Premium content waits, it never opens). */
    val state: StateFlow<EntEvaluation?> = mutableState.asStateFlow()
    private val mutableActive = MutableStateFlow(false)
    val active: StateFlow<Boolean> = mutableActive.asStateFlow()
    private val mutableRewardUntil = MutableStateFlow<Long?>(null)
    /** When the Premium earned with invites ends (epoch ms), if any is left; shown in the account tab and the sheet. */
    val inviteRewardUntil: StateFlow<Long?> = mutableRewardUntil.asStateFlow()

    @Synchronized fun attach(source: Source) {
        this.source = source
        refreshLocal()
    }

    /**
     * Judges the stored envelope now. Saves the highest trusted time it has seen when it moved a minute or more (or the
     * subscription is off), so turning the clock back later does not bring days back (§7.1).
     */
    @Synchronized fun refreshLocal() {
        val source = source ?: return publish(System.currentTimeMillis())
        val clock = source.clock()
        val stored = runCatching { source.read() }.getOrNull()
        val result = Entitlement.evaluate(stored, source.deviceId, clock, source.verify)
        if(stored != null && result.nextHighWaterMs > stored.highWaterMs &&
            (result.nextHighWaterMs - lastSavedHighWater >= 60_000 || !result.active)) {
            runCatching { source.write(stored.copy(highWaterMs = result.nextHighWaterMs)) }
                .onSuccess { lastSavedHighWater = result.nextHighWaterMs }
        }
        mutableState.value = result
        publish(result.trustedNowMs)
    }

    /** A fresh envelope from a purchase, a refresh or a sign-in: kept (true) or refused (the reason). */
    @Synchronized fun accept(envelope: EntEnvelope): AcceptResult {
        val source = source ?: return AcceptResult.Refused("not-ready")
        val previous = runCatching { source.read() }.getOrNull()
        val result = Entitlement.accept(envelope, previous, source.deviceId, source.clock(), source.verify)
        if(result is AcceptResult.Ok) {
            source.write(result.stored)
            lastSavedHighWater = result.stored.highWaterMs
            refreshLocal()
        }
        return result
    }

    /** Sign-out (§6.4): the envelope and the invite reward go; packs and progress stay. */
    @Synchronized fun signOut() {
        runCatching { source?.clear() }
        rewardEnd = null
        lastSavedHighWater = 0L
        refreshLocal()
    }

    /** What the next sync sends as `knownSeq` (0: nothing kept). */
    @Synchronized fun knownSeq(): Long = runCatching { source?.read()?.highestSeq }.getOrNull() ?: 0L

    /** The end of the invite reward as the account server computed it ([untilMs] null or past: nothing left). */
    @Synchronized
    fun updateFromVerifiedInviteReward(untilMs: Long?, nowMs: Long = System.currentTimeMillis()) {
        rewardEnd = untilMs
        publish(nowMs)
    }

    private fun publish(nowMs: Long) {
        val reward = rewardEnd?.takeIf { it > nowMs }
        mutableRewardUntil.value = reward
        mutableActive.value = DemoOpensPremium || mutableState.value?.active == true || reward != null
    }
}

/** Days of Premium a user gets for each successful invite (a friend installs Reedance and signs in with their code). */
internal const val InviteRewardDays = 3
private const val DayMs = 86_400_000L

/** All the Premium days earned with [confirmed] successful invites. */
internal fun inviteRewardDays(confirmed: Int): Int = confirmed.coerceAtLeast(0) * InviteRewardDays

/**
 * The server's rule, kept here so the app and the server agree: each successful invite adds [InviteRewardDays] days
 * after whatever is still left (the reward never restarts a running one, and days are not lost while one runs).
 * [currentUntilMs] is the present end (null: none); returns the new end.
 */
internal fun extendInviteReward(currentUntilMs: Long?, nowMs: Long, newInvites: Int = 1): Long? {
    if(newInvites <= 0) return currentUntilMs
    val start = maxOf(currentUntilMs ?: nowMs, nowMs)
    return start + inviteRewardDays(newInvites) * DayMs
}

/** Whole days left until [untilMs] (a part of a day counts as one); 0 when none or over. */
internal fun inviteRewardDaysLeft(untilMs: Long?, nowMs: Long): Int =
    if(untilMs == null || untilMs <= nowMs) 0 else ((untilMs - nowMs + DayMs - 1) / DayMs).toInt()

/**
 * Test builds (`debug` and `fastDemo`) open every Premium lesson without a subscription: their `DEMO_BUILD` field is
 * true in `android/app/build.gradle.kts`, the release build's is false, so a shipped APK is never unlocked. It is a
 * build-type fact, not a setting — nothing in the UI can turn Premium on — and [PremiumEntitlement.active] stays the
 * one gate the whole app reads (locks, downloads, background playback, the free manual-word cap).
 *
 * `BuildConfig.DEBUG` would be the wrong flag here: `fastDemo` is the build that gets installed for judging the app
 * and it is not debuggable, so its `DEBUG` is false while it is still a demo build.
 */
internal val DemoOpensPremium: Boolean = BuildConfig.DEMO_BUILD

/** Temporary device testing gate: does not grant Premium or unlock paid content. */
internal fun backgroundPlaybackAllowed(verifiedPremium: Boolean): Boolean = BuildConfig.DEMO_BUILD || verifiedPremium
