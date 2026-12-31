package ai.prompix.android.discover

import ai.prompix.android.data.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class InterestLearningTest {
    private val now = 180L * signalDay
    private fun card(id: String, key: String, family: String? = null, bits: String? = null) =
        Work(id = id, imageUrl = "https://example.test/art", topics = listOf("illustration"),
            hints = WorkHints(setOf(key), family = family, visual = bits, fromCard = true))

    private fun signal(work: Work, action: LocalAction, time: Long = now) =
        InterestSignal(mapOf(action to time), work.interestTopics(), work.hints)

    @Test fun hintsAreBoundedAndCorrectedPrimaryCanBeEmpty() {
        val poster = JSONObject("""{"kind":"video","facets":{"subject":["woman","nature"]}}""")
        assertEquals(setOf("subject:nature"), readHints(poster).primary)
        poster.put("taste", JSONObject("""{"primary":[],"secondary":["subject:woman","style:cartoon","title:bad"],
            "form":"poster","family":"unbounded","visual":"incorrect","visible":["macro","wrong value"]}"""))
        val hints = readHints(poster)
        assertTrue(hints.primary.isEmpty())
        assertEquals(setOf("style:cartoon"), hints.secondary)
        assertEquals(setOf("kind:video","form:poster","visible:macro"), hints.context)
        assertNull(hints.family)
        assertNull(hints.visual)
    }

    @Test fun impressionsAndSparseDetailsDoNotRenewSavesOrOverwriteEvidence() {
        val original = card("study", "style:anime", "b".repeat(20), "A".repeat(86)).copy(title = "Private words")
        val row = signal(original, LocalAction.SAVED, now - 89 * signalDay)
            .withAction(Work("study", prompt = "Private words"), LocalAction.SEEN, now)
        val stored = row.encode()
        assertFalse(stored.contains("Private"))
        val renewed = InterestSignal.decode(stored)!!.current(now + signalDay)!!
        assertEquals(mapOf(LocalAction.SEEN to now), renewed.events)
        assertEquals(original.hints, renewed.hints)
        assertTrue(SessionTopics(listOf(renewed), now + signalDay).weights.isEmpty())
        assertNull(renewed.current(now + 90 * signalDay))
    }

    @Test fun oldRowsMigrateAndActionsCanBeReversedIndependently() {
        val original = """{"topics":["portrait","invalid"],"saved":true,"seen":123,"updated":$now}"""
        val work = Work("art")
        val saved = InterestSignal.decode(original)!!.current(now)!!
        assertEquals(setOf("portrait"), saved.topics)
        val opened = saved.withAction(work, LocalAction.OPENED, now)
        val dismissed = opened.withAction(work, LocalAction.DISMISSED, now)
        assertTrue(SessionTopics(listOf(dismissed), now).weights.getValue("portrait") < 0)
        assertEquals(opened, dismissed.withAction(work, LocalAction.RESTORED, now))
        val unsaved = opened.withAction(work, LocalAction.UNSAVED, now)
        assertEquals(mapOf(LocalAction.OPENED to now), unsaved.events)
        assertEquals(unsaved, unsaved.withAction(work, LocalAction.OPENED, now + 1000))
        assertEquals(now + 61_000, unsaved.withAction(work, LocalAction.OPENED, now + 61_000).events[LocalAction.REVISIT])
        assertNull(InterestSignal.decode("broken"))
    }

    @Test fun stableExposureNeedsARealCardAndAnUnambiguousCentre() {
        val centre = Tile("focus", 300, 400)
        val view = exposure(listOf(centre, Tile("edge", 930, 300), Tile("top", -10, 230)), 0, 1000)
        assertEquals(setOf("focus", "top"), view.seen)
        assertEquals("focus", view.linger)
        assertNull(exposure(listOf(centre, Tile("second", 310, 400)), 0, 1000).linger)
        assertTrue(exposure(listOf(centre), 0, 0).seen.isEmpty())
        val window = RecommendationWindow(1)
        window.protect(15, 30)
        window.protect(0, 30)
        assertEquals(18, window.through)
    }

    @Test fun relatedCoversHelpButARecentTemplateOrRejectedFamilyMovesBack() {
        val black = "A".repeat(86)
        val other = "_".repeat(86)
        val family = "b".repeat(20)
        val prior = card("old", "style:anime", family, black)
        val preferred = card("new", "style:anime", family, black)
        val regular = card("first", "style:anime", null, other)
        val options = listOf(regular, preferred)
        val history = mapOf(prior.id to signal(prior, LocalAction.COPIED))
        assertEquals(preferred, rankWorks(options, history, emptySet(), now).first())
        assertEquals(regular, rankWorks(options, history, emptySet(), now, listOf(prior)).first())
        val refusal = mapOf(prior.id to signal(prior, LocalAction.DISMISSED))
        assertEquals(regular, rankWorks(options.reversed(), refusal, emptySet(), now).first())
    }

    @Test fun narrowInterestsSurviveAndCurrentIntentCanChange() {
        val first = card("old", "subject:nature")
        val recent = card("new", "style:anime")
        val history = mapOf(first.id to signal(first, LocalAction.SAVED, now - 28 * signalDay),
            recent.id to signal(recent, LocalAction.OPENED).let { it.copy(events = it.events + (LocalAction.READ to now)) })
        val ranked = rankWorks(listOf(card("a", "style:cartoon"), first.copy(id = "b"), recent.copy(id = "c")),
            history, emptySet(), now)
        assertEquals(listOf("c", "b", "a"), ranked.map(Work::id))
    }

    @Test fun mixedFeedSimulationPreservesExplorationAndDistinguishesSpecificInterests() {
        val labels = listOf("subject:woman", "style:anime", "style:cartoon", "subject:nature", "style:watercolor")
        var matching = 0
        var cold = 0
        var rejected = 0
        var changed = 0
        repeat(500) { session ->
            val target = labels[session % labels.size]
            val previous = labels[(session + 1) % labels.size]
            val items = List(30) { card("w-$it", labels[it % labels.size]) }.shuffled(Random(session))
            fun hits(ranked: List<Work>) = ranked.take(5).count { target in it.hints.primary }
            val positive = card("yes", target)
            val saved = mapOf("yes" to signal(positive, LocalAction.SAVED))
            val ranked = rankWorks(items, saved, emptySet(), now)
            cold += hits(items)
            matching += hits(ranked)
            changed += hits(rankWorks(items, saved + ("old" to signal(card("old", previous), LocalAction.SAVED,
                now - 7 * signalDay)), emptySet(), now))
            rejected += hits(rankWorks(items, mapOf("no" to signal(positive, LocalAction.DISMISSED)), emptySet(), now))
            assertEquals(items.toSet(), ranked.toSet())
            assertEquals(items.first { it !in ranked.take(4) }, ranked[4])
        }
        println("Synthetic top-five matches / 2500: cold=$cold saved=$matching switched=$changed dismissed=$rejected")
        assertTrue(matching >= 2000 && changed >= 2000 && rejected < cold / 2)
    }
}
