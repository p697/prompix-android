package ai.prompix.android.reader

import ai.prompix.android.R
import ai.prompix.android.data.Work

internal enum class Relation(val label: Int) {
    ALL(R.string.reader_related), TECHNIQUE(R.string.guide_same_technique),
    STYLE(R.string.guide_same_style), SUBJECT(R.string.guide_same_subject),
}

private data class Neighbour(val work: Work, val shared: Set<String>, val score: Int)

/** Only group existing, visible candidates with independent supporting evidence. */
internal fun relatedGroups(anchor: Work?, works: List<Work>): Map<Relation, List<Work>> {
    val cards = works.distinctBy(Work::id)
    val groups = linkedMapOf(Relation.ALL to cards)
    if (anchor?.creator == null || anchor.creator.id.isBlank() || anchor.kind !in setOf("image", "video") || !anchor.hints.fromCard) return groups
    val hints = anchor.hints
    val form = hints.context.firstOrNull { it.startsWith("form:") }
    val visible = hints.context.filter { it.startsWith("visible:") }
    val peers = cards.mapNotNull { card ->
        if (card.kind != anchor.kind || card.creator == null || card.creator.id.isBlank() || card.imageUrl == null || !card.hints.fromCard ||
            card.creator.id == anchor.creator.id || card.id == anchor.id || card.imageUrl == anchor.imageUrl ||
            hints.family != null && card.hints.family == hints.family) return@mapNotNull null
        val common = hints.primary.intersect(card.hints.primary)
        val techniques = visible.intersect(card.hints.context)
        val sameForm = form != null && form in card.hints.context
        if (!sameForm && common.size < 2 && techniques.isEmpty()) return@mapNotNull null
        Neighbour(card, common + techniques, common.size + techniques.size * 2 + if (sameForm) 1 else 0)
    }.sortedByDescending { it.score }
    val signatures = mutableSetOf(cards.map(Work::id).toSet())
    fun select(relation: Relation, labels: List<String>) {
        for (key in labels) {
            val selected = mutableListOf<Work>()
            for ((card, shared) in peers) {
                if (key !in shared || selected.any { it.creator?.id == card.creator?.id || it.imageUrl == card.imageUrl ||
                    it.hints.family != null && it.hints.family == card.hints.family }) continue
                selected += card
                if (selected.size == 6) break
            }
            if (selected.size >= 2 && signatures.add(selected.map(Work::id).toSet())) {
                groups[relation] = selected
                return
            }
        }
    }
    select(Relation.TECHNIQUE, visible)
    select(Relation.STYLE, hints.primary.filter { it.startsWith("style:") })
    select(Relation.SUBJECT, hints.primary.filter { it.startsWith("subject:") })
    val pair = groups.values.elementAtOrNull(1)?.take(2) ?: return groups
    groups[Relation.ALL] = pair + cards.filterNot { it in pair }
    return groups
}
