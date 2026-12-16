package com.hydro.reedance

import com.hydro.reedance.domain.InviteRewardDays
import com.hydro.reedance.domain.PremiumEntitlement
import com.hydro.reedance.domain.extendInviteReward
import com.hydro.reedance.domain.inviteRewardDays
import com.hydro.reedance.domain.inviteRewardDaysLeft
import org.junit.Assert.*
import org.junit.Test

class InviteRewardTest {
    private val day = 86_400_000L
    private val now = 1_800_000_000_000L

    @Test fun everySuccessfulInviteIsThreeDays() {
        assertEquals(3, InviteRewardDays)
        assertEquals(0, inviteRewardDays(0))
        assertEquals(9, inviteRewardDays(3))
        assertEquals(0, inviteRewardDays(-2))
    }

    @Test fun invitesAddAfterWhatIsLeftAndRestartWhenOver() {
        assertEquals(now + 3 * day, extendInviteReward(null, now))
        // Two days left: the new three come after them.
        assertEquals(now + 5 * day, extendInviteReward(now + 2 * day, now))
        // Over long ago: counts from now.
        assertEquals(now + 6 * day, extendInviteReward(now - 30 * day, now, newInvites = 2))
        assertEquals(now + day, extendInviteReward(now + day, now, newInvites = 0))
    }

    @Test fun daysLeftRoundUpAndStopAtTheEnd() {
        assertEquals(0, inviteRewardDaysLeft(null, now))
        assertEquals(0, inviteRewardDaysLeft(now, now))
        assertEquals(1, inviteRewardDaysLeft(now + 1, now))
        assertEquals(5, inviteRewardDaysLeft(now + 5 * day, now))
        assertEquals(5, inviteRewardDaysLeft(now + 4 * day + 3_600_000L, now))
    }

    @Test fun aRunningRewardTurnsPremiumOnAndAnEndedOneOff() {
        PremiumEntitlement.signOut() // no envelope, no reward
        PremiumEntitlement.updateFromVerifiedInviteReward(now + 5 * day, now)
        assertTrue(PremiumEntitlement.active.value)
        assertEquals(now + 5 * day, PremiumEntitlement.inviteRewardUntil.value)
        PremiumEntitlement.updateFromVerifiedInviteReward(now - 1, now)
        assertFalse(PremiumEntitlement.active.value)
        assertNull(PremiumEntitlement.inviteRewardUntil.value)
        PremiumEntitlement.updateFromVerifiedInviteReward(null, now)
        assertFalse(PremiumEntitlement.active.value)
    }
}
