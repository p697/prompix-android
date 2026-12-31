package ai.prompix.android.discover

import ai.prompix.android.data.*
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class VisualPreferencesTest {
    private val now = 180 * signalDay
    private fun hints(cue: String, key: String = "subject:character") =
        WorkHints(primary = setOf(key), fromCard = true, cues = setOf(cue))
    private fun history(cue: String, action: LocalAction, time: Long = now, topic: String = "illustration") =
        InterestSignal(mapOf(action to time), setOf(topic), hints(cue))

    @Test fun onlyPublicVisualTermsPersistAndOnlyOneLegacyPrimaryStyleCanRestoreADirection() {
        val old = JSONObject("""{"primary":["style:anime"],"secondary":["style:cartoon"],"card":true}""")
        assertEquals(setOf("direction:anime"), readHints(old, stored = true).cues)
        val card = JSONObject().put("kind", "image").put("taste", old)
        assertEquals(setOf("direction:anime"), readHints(card).cues)
        old.put("cues", JSONArray())
        assertTrue(readHints(card).cues.isEmpty())
        old.remove("cues")
        old.put("primary", JSONArray(listOf("style:cartoon", "style:anime", "subject:nature")))
        assertTrue(readHints(card).cues.isEmpty())
        val terms = listOf("direction:cartoon", "direction:illustration", "layout:grid", "texture:glass",
            "palette:dark", "light:golden", "palette:cool", "look:retro", "look:render", "texture:print")
        old.put("cues", JSONArray(listOf("direction:private", "look:personal", "raw text", "look:retro") + terms + "layout:flat"))
        val row = history("direction:cartoon", LocalAction.COPIED).copy(hints = readHints(card))
        assertEquals(terms.toSet(), row.hints.cues)
        val encoded = row.encode()
        assertFalse(encoded.contains("private") || encoded.contains("personal") || encoded.contains("raw text"))
        assertEquals(row, InterestSignal.decode(encoded))
    }

    @Test fun distinctChoicesCanRefineOneParentWithoutDisplacingUnrelatedInterests() {
        val opened = history("direction:anime", LocalAction.OPENED)
        val one = opened.copy(events = opened.events + (LocalAction.READ to now) + (LocalAction.REVISIT to now))
        val picks = setOf("portrait", "illustration", "product")
        assertEquals(picks.sorted(), SessionTopics(listOf(one), now).select(picks))
        // Opening twice is still curiosity; the third time it is a direction.
        assertEquals(picks.sorted(), SessionTopics(listOf(opened, opened), now).select(picks))
        val profile = SessionTopics(listOf(opened, opened, opened), now)
        assertEquals(listOf("anime", "portrait", "product"), profile.select(picks))
        val unrelated = setOf("portrait", "fashion", "product")
        assertEquals(unrelated.sorted(), profile.select(unrelated))
        val competing = SessionTopics(listOf(history("direction:cartoon", LocalAction.SAVED), opened, opened), now)
        assertEquals(listOf("cartoon"), competing.select(emptySet()))
        assertEquals(setOf("portrait", "illustration", "product"), picks)
    }

    @Test fun passiveUpdatesCannotReinstateAnOldChoiceOrOverruleRejection() {
        val muted = history("direction:landscape", LocalAction.DISMISSED, topic = "lifestyle")
        val saved = history("direction:landscape", LocalAction.SAVED, topic = "lifestyle")
        val wide = setOf("lifestyle")
        assertEquals(listOf("landscape"), SessionTopics(listOf(saved), now).select(wide))
        assertEquals(listOf("lifestyle"), SessionTopics(listOf(saved, muted), now).select(wide))
        val lingering = saved.copy(events = mapOf(LocalAction.SAVED to now - 20 * signalDay,
            LocalAction.LINGER to now, LocalAction.REVISIT to now))
        assertEquals(listOf("lifestyle"), SessionTopics(listOf(lingering), now).select(wide))
        val passive = history("direction:anime", LocalAction.LINGER)
        assertFalse("anime" in SessionTopics(List(20) { passive }, now).select(emptySet()))
        assertTrue(SessionTopics(listOf(saved), now + 90 * signalDay).select(emptySet()).isEmpty())
    }

    @Test fun queriesOnlySendApprovedCategoriesForRecommendations() {
        val query = FeedQuery(sort = "recommended", interests = listOf("not-a-topic", "portrait", "landscape",
            "portrait", "cartoon", "anime", "direction:anime"))
        assertEquals("cartoon,landscape,portrait", query.parameters()["interests"])
        assertNull(query.copy(sort = "latest").parameters()["interests"])
        assertNull(query.copy(q = "private text").parameters()["interests"])
        assertTrue(SessionTopics(emptyList(), now).select(setOf("anime", "direction:anime")).isEmpty())
    }

    @Test fun repeatedThemesAndVisualEvidenceChangeUnseenPositionsAndReduceRecentRepeats() {
        val rows = mapOf("first" to history("direction:anime", LocalAction.COPIED),
            "second" to history("direction:anime", LocalAction.OPENED))
        val cards = List(20) { i ->
            Work("work-$i", hints = when (i) {
                19 -> hints("direction:anime")
                18 -> hints("direction:cartoon")
                else -> hints("palette:warm", "subject:product")
            })
        }
        val order = rankWorks(cards, rows, emptySet(), now)
        assertEquals(cards[19], order[0])
        assertEquals(cards[18], order[1])
        assertEquals(cards.first { it !in order.take(4) }, order[4])
        val seen = rows + ("work-19" to history("direction:anime", LocalAction.SEEN))
        assertNotEquals(cards[19], rankWorks(cards, seen, emptySet(), now).first())
        assertEquals(cards[19], rankWorks(cards, seen, emptySet(), now + 10 * signalDay).first())
    }

    @Test fun pairedProfilesPreferTheSelectedDirectionWithoutLosingExploration() {
        val directions = listOf("portrait", "illustration", "anime", "cartoon", "landscape")
        for (direction in directions) {
            var previous = 0
            var current = 0
            repeat(100) { trial ->
                val choices = List(30) { i ->
                    Work("work-$i", hints = hints("direction:" + directions[i % directions.size]))
                }.shuffled(Random(trial))
                val cue = "direction:$direction"
                val row = history(cue, LocalAction.OPENED)
                val rows = mapOf("first" to row, "second" to row)
                val broad = rows.mapValues { (_, value) -> value.copy(hints = value.hints.copy(cues = emptySet())) }
                val old = rankWorks(choices, broad, emptySet(), now)
                val ranked = rankWorks(choices, rows, emptySet(), now)
                previous += old.take(8).count { cue in it.hints.cues }
                current += ranked.take(8).count { cue in it.hints.cues }
                assertEquals(choices.first { it !in ranked.take(4) }, ranked[4])
                assertEquals(choices.toSet(), ranked.toSet())
            }
            assertTrue(current > previous)
            println("$direction paired top-eight matches / 800 slots: without direction=$previous with direction=$current")
        }
    }

    @Test fun expandedReserveKeepsAllMediaSlotsAndBoundsItsReach() {
        val cards = List(180) { i ->
            Work("work-$i", imageUrl = if (i % 2 == 0) "https://example.test/art" else null,
                hints = if (i >= 142) hints("direction:anime") else hints("direction:cartoon"))
        }
        val rows = mapOf("example" to history("direction:anime", LocalAction.COPIED))
        val order = rankWorks(cards, rows, emptySet(), now)
        assertEquals(cards[142], order.first())
        assertEquals(cards[143], order[1])
        assertEquals(cards.map { it.imageUrl }, order.map { it.imageUrl })
        assertEquals(cards.drop(144), order.drop(144))
        assertEquals(cards.toSet(), order.toSet())
    }
}
