package ai.prompix.android.review

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReviewPolicyTest {
    private val release = "ai.prompix.android"
    private val play = "com.android.vending"
    private val firstAttempt = 1_800_000_000_000L

    @Test fun acceptsOnlyTheProductionPackageInstalledByPlay() {
        assertTrue(ReviewPolicy.acceptsInstall(release, false, play))
        assertFalse(ReviewPolicy.acceptsInstall(release, true, play))
        listOf(".debug", ".preview", ".profilegen", ".benchmark").forEach { suffix ->
            assertFalse(ReviewPolicy.acceptsInstall(release + suffix, false, play))
        }
        listOf(null, "", "com.android.shell", "another.store").forEach { installer ->
            assertFalse(ReviewPolicy.acceptsInstall(release, false, installer))
        }
    }

    @Test fun fifthCopyUnlocksFirstAttemptAndCountIsBounded() {
        var copies = 0
        repeat(4) {
            copies = ReviewPolicy.countCopy(copies)
            assertFalse(ReviewPolicy.eligible(copies, "1.0", null, 0, firstAttempt))
        }
        copies = ReviewPolicy.countCopy(copies)
        assertEquals(5, copies)
        assertTrue(ReviewPolicy.eligible(copies, "1.0", null, 0, firstAttempt))
        assertEquals(5, ReviewPolicy.countCopy(Int.MAX_VALUE))
        assertFalse(ReviewPolicy.eligible(copies, "", null, 0, firstAttempt))
    }

    @Test fun sameVersionStaysQuietAndAnUpgradeRequiresNinetyDays() {
        val nextEligible = firstAttempt + ReviewPolicy.COOLDOWN_MILLIS
        assertFalse(ReviewPolicy.eligible(5, "1.0", "1.0", firstAttempt, nextEligible + 1))
        assertFalse(ReviewPolicy.eligible(5, "1.1", "1.0", firstAttempt, firstAttempt - 1))
        assertFalse(ReviewPolicy.eligible(5, "1.1", "1.0", firstAttempt, nextEligible - 1))
        assertTrue(ReviewPolicy.eligible(5, "1.1", "1.0", firstAttempt, nextEligible))
    }
}
