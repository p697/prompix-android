package ai.prompix.android.letter

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WordFlightTest {
    @Test fun everyLetterLeavesFromThePicturesLowerPartAndKeepsItsScatter() {
        for (order in 1..1500) {
            val plan = planLetter(order, across = order % 40 / 40f, row = order / 40, rows = 37, whole = true, large = false)
            assertTrue(plan.reachU in .02f..0.98f && plan.reachV in .62f..0.98f)
            assertTrue(plan.lasts in 500f..590f)
            assertEquals(plan, planLetter(order, order % 40 / 40f, order / 40, 37, whole = true, large = false))
        }
    }

    @Test fun theLowestLinesOfAFreshPageGoFirstAndLaterWordsReadDownwards() {
        fun at(row: Int, whole: Boolean) = planLetter(1, .5f, row, 9, whole, large = false).at
        assertTrue(at(9, true) < at(0, true))
        assertTrue(at(0, false) < at(9, false))
    }

    @Test fun aLongPromptTakesNoLongerThanAShortOne() {
        fun span(rows: Int) = planLetter(1, 0f, 0, rows, whole = true, large = false).at - planLetter(1, 0f, rows, rows, whole = true, large = false).at
        assertEquals(span(9), span(40), .5f)
        assertTrue(span(3) < span(9))
    }

    @Test fun lettersNeverLeaveInAColourThatIsLostOnTheGround() {
        fun brightest(rgb: Int) = maxOf(rgb shr 16 and 255, rgb shr 8 and 255, rgb and 255)
        assertTrue(brightest(departure(0x000000)) > 150)
        assertTrue(brightest(departure(0xFFFFFF)) < 140)
        assertEquals(0x9A5030, departure(0x9A5030))
    }

    @Test fun easingStartsAndEndsAtRest() {
        assertEquals(0f, wordEase(0f), 0f); assertEquals(1f, wordEase(1f), 0f)
        var last = 0f
        for (i in 1..100) { val e = wordEase(i / 100f); assertTrue(e >= last); last = e }
    }

    private fun kept(old: String, new: String) = follow(old, new).also { found ->
        found.forEachIndexed { i, at -> if (at >= 0) assertEquals(old[i], new[at]) }
    }.count { it >= 0 }

    private fun letters(text: String) = text.count { !it.isWhitespace() }

    @Test fun theLettersACardShowedKeepTheirFlightWhenTheFullPromptComes() {
        val opening = "A quiet street. Soft light"
        assertEquals(letters(opening), kept(opening, "A quiet street.\n\nSoft light, long shadows"))
        val list = "Role: photographer Light: soft and even"
        assertEquals(letters(list), kept(list, "- **Role:** photographer\n- **Light:** soft and even"))
    }

    @Test fun otherWordsAreNotTakenForTheSame() {
        assertEquals(0, kept("一只橘猫坐在窗边", "A cat by the window, in the evening light"))
        assertEquals(letters("Red car"), kept("Red car on a bridge", "Red car in the rain at night"))
    }
}
