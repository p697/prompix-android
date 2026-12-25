package ai.prompix.android.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FilmRulesTest {
    @Test fun theReadersWordCountsForMoreThanThePhones() {
        for (auto in listOf(true, false)) {
            assertEquals(auto, FilmRules.wished(null, auto))
            assertTrue(FilmRules.wished(true, auto))
            assertFalse(FilmRules.wished(false, auto))
        }
    }

    @Test fun aFilmRestsOnceLessThanAboutHalfOfItIsLeft() {
        assertTrue(FilmRules.inSight(1f, already = false))
        assertFalse(FilmRules.inSight(.47f, already = true))
        // Between the two lines it goes on as it was.
        assertTrue(FilmRules.inSight(.55f, already = true))
        assertFalse(FilmRules.inSight(.55f, already = false))
    }

    @Test fun aFilmWithoutASoundNeverTakesThePhonesAudio() {
        assertTrue(FilmRules.heard(sound = true, hasSound = true))
        assertFalse(FilmRules.heard(sound = true, hasSound = false))
        assertFalse(FilmRules.heard(sound = false, hasSound = true))
    }
}
