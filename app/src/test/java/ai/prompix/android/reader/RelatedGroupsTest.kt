package ai.prompix.android.reader

import ai.prompix.android.data.Creator
import ai.prompix.android.data.Work
import ai.prompix.android.data.WorkHints
import org.junit.Assert.*
import org.junit.Test

class RelatedGroupsTest {
    private val style = "style:ink"
    private val subject = "subject:sky"
    private val visible = "visible:grain"
    private fun card(id: String, vararg tags: String, context: Set<String> = setOf("form:poster")) =
        Work(id, creator = Creator(id, id), imageUrl = "cover-$id",
            hints = WorkHints(tags.toSet(), context = context, family = id, fromCard = true))
    private val anchor = card("origin", style, subject, context = setOf("form:poster", visible))

    @Test fun onlyDistinctCrossCreatorSetsRemainInTheTabs() {
        val common = card("all", style, subject, context = setOf(visible))
        val ink = card("ink", style)
        val sky = card("sky", subject)
        val grain = card("grain", context = setOf(visible))
        val works = listOf(ink, sky, grain, common, common,
            card("duplicate", style).copy(imageUrl = ink.imageUrl),
            card("again", style).copy(creator = ink.creator),
            card("same", style).copy(creator = anchor.creator),
            card("origin-family", style).copy(hints = anchor.hints))
        val result = relatedGroups(anchor, works)
        assertEquals(listOf(common, grain), result[Relation.TECHNIQUE])
        assertEquals(listOf(common, sky), result[Relation.SUBJECT])
        assertEquals(listOf(common, ink), result[Relation.STYLE])
        assertEquals(works.distinct(), result.getValue(Relation.ALL).sortedBy { works.indexOf(it) })
    }

    @Test fun oneWeakSignalOrIdenticalGroupsKeepThePlainSection() {
        val peers = listOf(card("one", style), card("two", style))
        assertEquals(mapOf(Relation.ALL to peers), relatedGroups(anchor, peers))
        val weak = peers.map { it.copy(hints = it.hints.copy(context = emptySet())) } + card("other")
        assertEquals(mapOf(Relation.ALL to weak), relatedGroups(anchor, weak))
        assertEquals(mapOf(Relation.ALL to weak), relatedGroups(null, weak))
    }
}
