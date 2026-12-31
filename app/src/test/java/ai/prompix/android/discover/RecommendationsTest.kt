package ai.prompix.android.discover

import ai.prompix.android.data.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.util.concurrent.TimeUnit

class RecommendationsTest {
    private val now = TimeUnit.DAYS.toMillis(130)
    private fun work(id: String, topic: String, visual: Boolean = true, by: String = id) =
        Work(id = id, topics = listOf(topic), imageUrl = if (visual) "https://example.test/$id" else null,
            creator = Creator(by, by))

    @Test fun rankingPreservesEveryCandidateAndVisualSlot() {
        val candidates = listOf(work("a", "portrait"), work("b", "cinema", false),
            work("c", "cinema"), work("d", "fashion"), work("e", "product", false))
        val ranked = rankWorks(candidates, emptyMap(), setOf("cinema"), now)
        assertEquals(candidates.map { it.id }.toSet(), ranked.map { it.id }.toSet())
        assertEquals(candidates.map { it.imageUrl != null }, ranked.map { it.imageUrl != null })
        assertEquals("c", ranked.first().id)
        assertEquals(candidates, rankWorks(candidates, emptyMap(), emptySet(), now))
    }

    @Test fun recentExposureFavorsAnotherWorkAndOldSignalsExpire() {
        val first = work("first", "cinema")
        val second = work("second", "cinema")
        val recent = InterestSignal(mapOf(LocalAction.SEEN to now), setOf("cinema"))
        val expired = InterestSignal(mapOf(LocalAction.SAVED to now - TimeUnit.DAYS.toMillis(91)), setOf("fashion"))
        assertEquals(second, rankWorks(listOf(first, second), mapOf(first.id to recent), emptySet(), now).first())
        assertTrue(SessionTopics(listOf(expired), now).weights.isEmpty())
    }

    @Test fun dismissalsOutweighSingleViewsAndSavedWorksInfluenceFuturePages() {
        val profile = SessionTopics(listOf(InterestSignal(mapOf(LocalAction.OPENED to now), setOf("portrait")),
            InterestSignal(mapOf(LocalAction.DISMISSED to now), setOf("portrait")),
            InterestSignal(mapOf(LocalAction.SAVED to now, LocalAction.COPIED to now), setOf("product"))), now)
        assertTrue(profile.weights.getValue("portrait") < 0.0)
        assertTrue(profile.weights.getValue("product") > 1.0)
    }

    @Test fun neitherChoicesNorHistoryFillTheWallWithOneKindOfPerson() {
        fun pictured(id: String, figure: String?) = work(id, if (figure == null) "lifestyle" else "portrait").copy(
            hints = WorkHints(if (figure == null) setOf("subject:nature") else setOf("subject:character", "style:anime"), figure = figure, fromCard = true))
        val history = (0 until 6).associate { n ->
            val seen = pictured("old$n", "woman")
            seen.id to InterestSignal(mapOf((if (n < 3) LocalAction.OPENED else LocalAction.SAVED) to now), seen.interestTopics(), seen.hints)
        }
        val pool = (0 until 60).map { pictured("$it", if (it % 5 < 2) "woman" else if (it % 5 == 2) "man" else null) }
        val order = rankWorks(pool, history, setOf("portrait", "fashion"), now)
        assertEquals(pool.toSet(), order.toSet())
        for (start in 0..16) {
            val near = order.subList(start, start + 8).map { it.hints.figure }
            assertTrue("$start: $near", near.take(4).count { it == "woman" } <= 1 && near.count { it != null } <= 5)
        }
        val shown = listOf(pictured("shown", "woman"))
        assertEquals(pool[3], rankWorks(listOf(pool[0], pool[3]), emptyMap(), emptySet(), now, shown).first())
        // A wall the reader narrowed to one subject keeps its own order.
        assertEquals(pool[0], rankWorks(listOf(pool[0], pool[3]), emptyMap(), emptySet(), now, shown, varied = false).first())
    }

    @Test fun cardsSayWhoTheyShowAndOlderOnesFallBackToTheirSubject() {
        fun read(text: String) = readHints(org.json.JSONObject(text)).figure
        assertEquals("woman", read("""{"kind":"image","taste":{"figure":"woman","primary":["style:anime"]}}"""))
        assertEquals("man", read("""{"kind":"image","facets":{"subject":["person","man"]}}"""))
        assertNull(read("""{"kind":"image","taste":{"figure":"someone"}}"""))
    }

    @Test fun homeShowsOnlyRecentIssuesWithFourRemainingVisibleWorks() {
        val today = LocalDate.parse("2026-01-10")
        val works = (1..4).map { work("id-$it", "cinema") }
        val issue = Issue(today.minusDays(2).toString(), "Issue", works, 1)
        assertTrue(issue.homeEligible(LibraryState(), today))
        assertFalse(issue.homeEligible(LibraryState(removed = setOf(works[0].id)), today))
        assertFalse(issue.copy(date = "2026-01-07").homeEligible(LibraryState(), today))
        assertFalse(issue.copy(date = "2026-01-11").homeEligible(LibraryState(), today))
    }

    @Test fun directoryUsesPublicModelNamesAndOmitsUnclassifiedAndEmptyFamilies() {
        val result = listOf(Facet("other", "other", 99, null), Facet("gpt-image", "gpt image", 7, null),
            Facet("flux", "flux", 2, null), Facet("claude", "claude", 0, null)).displayModels()
        assertEquals(listOf("GPT Image", "FLUX"), result.map(Facet::name))
        assertEquals(listOf("gpt-image", "flux"), result.map(Facet::id))
    }
}
