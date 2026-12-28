package ai.prompix.android.discover

import ai.prompix.android.data.Creator
import ai.prompix.android.data.Facet
import ai.prompix.android.data.FilterCounts
import ai.prompix.android.data.WallCount
import org.junit.Assert.*
import org.junit.Test

class WallFilterTest {
    private val use = FilterChoice(FilterGroup.USE, "portraits")
    private val style = FilterChoice(FilterGroup.STYLE, "cinematic")
    private val model = FilterChoice(FilterGroup.MODEL, "gpt-image")
    private val person = FilterChoice(FilterGroup.CREATOR, "x-1", Creator("x-1", "Ada"))
    private val counts = FilterCounts(40, mapOf("portraits" to 40, "coding" to 30), mapOf("cinematic" to 20, "anime" to 40, "dreamy" to 5, "unheard-of" to 30),
        mapOf("woman" to 30, "city" to 12), mapOf("gpt-image" to 25, "unheard-of" to 40), listOf(Creator("x-1", "Ada", count = 3)))

    @Test fun oneChoiceOfEachGroupStandsAndASecondTapLetsGo() {
        val filter = WallFilter().toggle(style).toggle(use).toggle(model).toggle(person)
        assertEquals("portraits,cinematic", filter.facet)
        assertEquals(listOf(use, style, model, person), filter.choices)
        assertEquals(WallCount("image", "portraits,cinematic", "gpt-image", "x-1"), filter.counted("image"))
        val other = FilterChoice(FilterGroup.USE, "travel")
        assertEquals("travel", filter.toggle(other)[FilterGroup.USE])
        assertEquals("cinematic", filter.toggle(use).facet)
    }

    @Test fun anOrderAloneNarrowsNothingAndRecommendedIsNoChoice() {
        val heat = WallFilter().toggle(FilterChoice(FilterGroup.SORT, "heat"))
        assertTrue(heat.isSet)
        assertFalse(heat.isNarrowed)
        assertEquals("", heat.session)
        assertEquals(WallFilter(), heat.toggle(FilterChoice(FilterGroup.SORT, RECOMMENDED)))
        assertTrue(WallFilter().has(FilterChoice(FilterGroup.SORT, RECOMMENDED)))
    }

    @Test fun refinementsStillNarrowTheWallAndLeaveOutWhatIsChosen() {
        val offered = FilterOffer.refinements("image", WallFilter().toggle(use), counts)
        // A word that all forty works carry, a word with five works and unknown words are left out.
        assertEquals(listOf("style-cinematic", "subject-woman", "model-gpt-image", "subject-city"), offered.map(FilterChoice::key))
        assertTrue(FilterOffer.refinements("image", WallFilter().toggle(use).toggle(style), counts).none { it.group == FilterGroup.STYLE })
    }

    @Test fun panelWordsAreTheOnesOfTheirKindInAFixedOrder() {
        assertEquals(listOf("portraits"), FilterOffer.words(FilterGroup.USE, "image", counts).map(FilterChoice::id))
        assertEquals(listOf("anime", "cinematic"), FilterOffer.words(FilterGroup.STYLE, "", counts).map(FilterChoice::id))
        assertEquals(emptyList<FilterChoice>(), FilterOffer.words(FilterGroup.USE, "game", counts))
        assertEquals(0, counts.leaves(FilterChoice(FilterGroup.SUBJECT, "music")))
        assertEquals(3, counts.leaves(person))
        assertNull(counts.leaves(FilterChoice(FilterGroup.CREATOR, "x-2")))
    }

    @Test fun onlyAnExactCountDimsAWord() {
        val nowhere = FilterChoice(FilterGroup.SUBJECT, "music")
        assertTrue(WallCounts(counts, counts, exact = true).isEmpty(nowhere))
        assertFalse(WallCounts(counts, counts, exact = false).isEmpty(nowhere))
        assertFalse(WallCounts(counts, null, exact = true).isEmpty(nowhere))
    }

    @Test fun aLineIsKeptForTheNextVisit() {
        val line = FilterOffer.idle("image", counts)
        assertEquals(listOf("model-gpt-image", "style-anime", "subject-woman", "style-cinematic", "subject-city"), line.map(FilterChoice::key))
        assertEquals(line, FilterLine.read("image", FilterLine.write(line)))
        assertEquals(emptyList<FilterChoice>(), FilterLine.read("image", "m:unheard-of t:unheard-of x"))
        for (kind in kindLabels.keys) assertEquals(FilterOffer.LINE, FilterLine.read(kind, null).size)
    }

    @Test fun aKindPicturesItsOwnUsesInItsOwnOrder() {
        fun facet(id: String, count: Int = 20, cover: String? = "https://example.test/$id.jpg") = Facet(id, id, count, cover)
        val uses = listOf(facet("short-films"), facet("travel"), facet("portraits"), facet("food", 3), facet("fun", cover = null))
        assertEquals(listOf("portraits", "travel"), FilterOffer.tiles("image", uses).map(Facet::id))
        assertEquals(listOf("short-films", "travel", "portraits"), FilterOffer.tiles("video", uses).map(Facet::id))
        assertEquals(uses, FilterOffer.tiles("", uses))
        assertTrue(FilterOffer.tiles("game", uses).isEmpty())
    }
}
