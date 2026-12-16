package com.hydro.reedance

import com.hydro.reedance.domain.EntEvaluation
import com.hydro.reedance.domain.EntPayload
import com.hydro.reedance.domain.RemainingParts
import com.hydro.reedance.domain.SubscriptionStatus
import com.hydro.reedance.domain.expiryReminderThreshold
import com.hydro.reedance.domain.lockedSinceMs
import com.hydro.reedance.domain.reminderDaysLeft
import com.hydro.reedance.domain.remainingParts
import com.hydro.reedance.domain.subscriptionStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** PREMIUM_ACCESS_ANDROID_FA.md §10: what the subscription page, the lock text and the home reminder read. */
class SubscriptionStatusTest {
    private val day = 86_400_000L
    private fun payload(status: String = "active", count: Long = 2, expires: Long = 100 * day) =
        EntPayload("u", "d", 1, status, "quarterly", count, 180, 0, expires, 0, null, emptyList())
    private fun eval(active: Boolean, reason: String, remaining: Long = 0, p: EntPayload? = payload()) =
        EntEvaluation(active, reason, 50 * day, remaining, p?.expiresAtMs ?: 0, false, 50 * day, p)

    @Test fun statusFollowsTheReason() {
        assertEquals(SubscriptionStatus.NONE, subscriptionStatus(null))
        assertEquals(SubscriptionStatus.ACTIVE, subscriptionStatus(eval(true, "active", day)))
        assertEquals(SubscriptionStatus.EXPIRED, subscriptionStatus(eval(false, "expired")))
        assertEquals(SubscriptionStatus.REVOKED, subscriptionStatus(eval(false, "not-active", p = payload(status = "revoked"))))
        assertEquals(SubscriptionStatus.NONE, subscriptionStatus(eval(false, "no-entitlement", p = null)))
        assertEquals(SubscriptionStatus.NOT_STARTED, subscriptionStatus(eval(false, "not-started")))
        assertEquals(SubscriptionStatus.OFFLINE_TOO_LONG, subscriptionStatus(eval(false, "offline-too-long")))
        for(reason in listOf("other-device", "bad-signature", "unknown-key", "malformed", "older"))
            assertEquals(reason, SubscriptionStatus.UNVERIFIED, subscriptionStatus(eval(false, reason, p = null)))
    }

    @Test fun remainingIsDaysAndHoursOrHoursAndMinutes() {
        assertEquals(RemainingParts(19, 3, 0), remainingParts(19 * day + 3 * 3_600_000L))
        val short = remainingParts(5 * 3_600_000L + 12 * 60_000L)
        assertEquals(RemainingParts(0, 5, 12), short)
        assertEquals(true, short.underADay)
        assertEquals(RemainingParts(0, 0, 0), remainingParts(-5))
    }

    @Test fun theReminderComesThreeDaysAndOneDayBefore() {
        assertNull(expiryReminderThreshold(eval(true, "active", 3 * day + 1)))
        assertEquals(3, expiryReminderThreshold(eval(true, "active", 3 * day)))
        assertEquals(3, expiryReminderThreshold(eval(true, "active", day + 1)))
        assertEquals(1, expiryReminderThreshold(eval(true, "active", day)))
        assertNull(expiryReminderThreshold(eval(false, "expired")))
        assertEquals(3L, reminderDaysLeft(eval(true, "active", 2 * day + 1)))
        assertEquals(1L, reminderDaysLeft(eval(true, "active", 60_000)))
    }

    @Test fun theLockTextNamesTheEndOnlyForAnEndedSubscription() {
        assertEquals(100 * day, lockedSinceMs(eval(false, "expired")))
        assertNull(lockedSinceMs(eval(false, "expired", p = payload(count = 0))))
        assertNull(lockedSinceMs(eval(false, "no-entitlement", p = null)))
        assertNull(lockedSinceMs(eval(false, "not-active", p = payload(status = "revoked"))))
        assertNull(lockedSinceMs(eval(true, "active", day)))
    }
}
