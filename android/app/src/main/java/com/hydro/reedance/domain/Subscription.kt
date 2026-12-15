package com.hydro.reedance.domain

import com.hydro.reedance.BuildConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Process-wide entitlement state, from two verified sources only: the purchase verifier ([updateFromVerifiedStore]) and
 * the account server's invite reward ([updateFromVerifiedInviteReward]: three days of Premium per successful invite).
 * No user-facing/debug switch may grant Premium. Both are refreshed after a purchase, on startup and when the account
 * tab reads the invite stats.
 */
object PremiumEntitlement {
    private var storeActive = false
    private var rewardEnd: Long? = null
    private val mutableActive = MutableStateFlow(false)
    val active: StateFlow<Boolean> = mutableActive.asStateFlow()
    private val mutableRewardUntil = MutableStateFlow<Long?>(null)
    /** When the Premium earned with invites ends (epoch ms), if any is left; shown in the account tab and the sheet. */
    val inviteRewardUntil: StateFlow<Long?> = mutableRewardUntil.asStateFlow()

    @Synchronized
    fun updateFromVerifiedStore(isActive: Boolean) {
        storeActive = isActive
        publish(System.currentTimeMillis())
    }

    /** The end of the invite reward as the account server computed it ([untilMs] null or past: nothing left). */
    @Synchronized
    fun updateFromVerifiedInviteReward(untilMs: Long?, nowMs: Long = System.currentTimeMillis()) {
        rewardEnd = untilMs
        publish(nowMs)
    }

    private fun publish(nowMs: Long) {
        val reward = rewardEnd?.takeIf { it > nowMs }
        mutableRewardUntil.value = reward
        mutableActive.value = storeActive || reward != null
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

/** Temporary device testing gate: does not grant Premium or unlock paid content. */
internal fun backgroundPlaybackAllowed(verifiedPremium: Boolean): Boolean = BuildConfig.DEMO_BUILD || verifiedPremium
