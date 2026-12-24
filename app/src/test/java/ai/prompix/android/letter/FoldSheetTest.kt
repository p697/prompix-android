package ai.prompix.android.letter

import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FoldSheetTest {
    private val rest = FoldRest(width = 1080f, height = 2400f, top = 0f, bottom = 1400f, shift = -30f)
    private val card = FoldPlace(left = 40f, top = 900f, width = 480f, height = 640f)
    private fun sheet() = FoldSheet(2.75f).also { it.lie(rest) }
    private fun FoldSheet.run(seconds: Float, each: (Float) -> Unit = {}): Float {
        var t = 0f
        while (t < seconds) { val going = step(1 / 60f); t += 1 / 60f; each(t); if (!going) break }
        return t
    }

    @Test fun opensFromItsCardToExactlyWhereThePageLies() {
        val sheet = sheet()
        sheet.open(card)
        assertEquals(280f, sheet.x.x, .01f); assertEquals(1540f, sheet.y.x, .01f)
        assertEquals(1f, sheet.folded, 0f); assertEquals(1f, sheet.away, 0f)
        val took = sheet.run(3f)
        assertTrue("took $took", took in .5f..1.2f)
        // What is left when the page takes over is less than a person can see.
        assertEquals(rest.width, sheet.w.x, 1.2f); assertEquals(rest.bottom, sheet.y.x, 1.2f); assertEquals(rest.shift, sheet.s.x, 1.2f)
        assertEquals(0f, sheet.a.x, .005f); assertEquals(0f, sheet.b.x, .005f)
    }

    @Test fun theSecondPanelFollowsTheFirst() {
        val sheet = sheet()
        sheet.open(card)
        sheet.run(.25f)
        assertTrue(sheet.a.x < sheet.b.x)
    }

    @Test fun closesOntoACardThatMovesOnTheWay() {
        val sheet = sheet()
        sheet.close(card)
        sheet.run(.15f)
        sheet.head(card.copy(top = 1000f))
        sheet.run(3f)
        assertEquals(1640f, sheet.y.x, 1.2f); assertEquals(card.width, sheet.w.x, 1.2f)
        assertEquals(1f, sheet.folded, .005f)
    }

    @Test fun landsWhereThePageLiesAfterTheWindowChanged() {
        val sheet = sheet()
        sheet.open(card)
        sheet.run(.2f)
        val wide = FoldRest(width = 1400f, height = 2000f, top = 100f, bottom = 900f, shift = 0f)
        sheet.fit(wide)
        sheet.run(3f)
        assertEquals(1400f, sheet.w.x, 1.2f); assertEquals(700f, sheet.x.x, 1.2f); assertEquals(900f, sheet.y.x, 1.2f)
    }

    @Test fun fallsOffTheWindowWithoutACard() {
        val sheet = sheet()
        sheet.close(null)
        sheet.run(3f)
        assertTrue(sheet.y.x - sheet.h.x > rest.height)
        assertEquals(rest.width, sheet.w.x, 1f)
    }

    @Test fun waitsInPlaceWhileItsCardIsLookedFor() {
        val sheet = sheet()
        sheet.close(null, search = true)
        repeat(6) { sheet.step(1 / 60f) }
        assertEquals(rest.bottom, sheet.y.x, .01f)
        assertTrue(sheet.b.x > 0f)
    }

    @Test fun aGestureCanBeTakenBackOrFinishedWithoutAJump() {
        val sheet = sheet()
        sheet.peek(1f, side = -1, drift = 100f)
        sheet.run(1f)
        assertEquals(rest.width * .88f, sheet.w.x, 1.2f)
        assertTrue(sheet.x.x < rest.width / 2)
        assertEquals(.52f, sheet.b.x, .01f); assertEquals(.2f, sheet.a.x, .01f)
        var last = sheet.y.x
        sheet.settle()
        sheet.run(.3f) { assertTrue(abs(sheet.y.x - last) < 60f); last = sheet.y.x }
        sheet.peek(.4f, side = 1, drift = 0f)
        sheet.run(.1f)
        sheet.settle()
        sheet.run(3f)
        assertEquals(rest.width / 2, sheet.x.x, 1.2f); assertEquals(0f, sheet.folded, .005f)
    }

    @Test fun aLateFrameNeverThrowsTheSheet() {
        val sheet = sheet()
        sheet.open(card)
        repeat(100) { sheet.step(2f); assertTrue(sheet.w.x in 0f..rest.width * 1.05f && sheet.b.x in -.2f..1.01f) }
        assertFalse(sheet.step(2f))
    }

    private fun Turned.at(x: Float, y: Float) = across(x, y) to edge(y)

    @Test fun aFlatPanelLiesWhereItIsPrinted() {
        val turned = Turned()
        turned.set(centre = 540f, top = 1400f, scale = 1f, depth = 4000f, alongY = 0f, alongZ = 0f, turn = 0f, from = 0f, length = 620f)
        assertEquals(540f - 540f to 1400f, turned.at(-540f, 0f))
        assertEquals(1080f to 2020f, turned.at(540f, 620f))
        assertTrue(turned.front)
    }

    @Test fun panelsStayJoinedAndSwingTowardsTheEyeOrAwayFromIt() {
        for (step in 0..10) {
            val a = step / 10f; val b = (step * .13f).coerceAtMost(1f)
            val upper = 90 * a; val q = Math.toRadians(upper.toDouble())
            val first = Turned(); val second = Turned()
            first.set(540f, 1400f, .8f, 4000f, 0f, 0f, upper, 0f, 620f)
            second.set(540f, 1400f, .8f, 4000f, (620 * Math.cos(q)).toFloat(), (620 * Math.sin(q)).toFloat(), upper - 179.2f * b, 620f, 380f)
            for (x in listOf(-540f, 0f, 540f)) {
                assertEquals(first.across(x, 620f), second.across(x, 620f), .3f)
                assertEquals(first.edge(620f), second.edge(620f), .3f)
            }
        }
        // Half a turn puts the lower panel's back on top of the upper panel.
        val folded = Turned()
        folded.set(540f, 1400f, 1f, 4000f, 620f, 0f, -179.2f, 620f, 380f)
        assertFalse(folded.front)
        assertTrue(folded.edge(1000f) < 1400f + 260f)
    }

    @Test fun lightLeavesTheOpenPageAsItWasPrinted() {
        val open = PanelLight(0f, 0f)
        assertEquals(0f, open.dark, 0f); assertEquals(0f, open.lit, 0f); assertEquals(0f, open.rim, 0f)
        assertEquals(0f, foldCast(0f), 0f); assertEquals(0f, foldLean(0f, 0f), 0f); assertEquals(0f, foldLean(1f, 1f), .001f)
        assertTrue(PanelLight(45f, 45f).dark > .2f)
    }

    @Test fun theSpringNeverStopsShortOfItsPlace() {
        val spring = FoldSpring(0f)
        spring.aim(100f, 14f, 1f)
        var frames = 0
        while (spring.step(1 / 300f, 1f)) { frames++; check(frames < 3000) }
        assertEquals(100f, spring.x, .4f)
    }
}
