package ai.prompix.android.discover

import androidx.compose.runtime.Composable
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.ui.res.stringResource
import ai.prompix.android.R
import ai.prompix.android.data.Browse
import ai.prompix.android.data.Creator
import ai.prompix.android.data.Facet
import ai.prompix.android.data.FilterCounts
import ai.prompix.android.data.WallCount
import ai.prompix.android.data.modelFamilyLabel

/** What a wall can be narrowed or ordered by, in the order the panel lists it. A wall takes one choice of each. */
internal enum class FilterGroup(val title: Int) {
    USE(R.string.discover_uses), STYLE(R.string.discover_styles), SUBJECT(R.string.discover_subjects),
    MODEL(R.string.discover_models), CREATOR(R.string.discover_creators), SORT(R.string.discover_sort)
}

/** One word that can be tapped, on the line above the works or in the panel. */
internal data class FilterChoice(val group: FilterGroup, val id: String, val creator: Creator? = null) {
    val key get() = "${group.name.lowercase()}-$id"
}

internal const val RECOMMENDED = "recommended"

/** Everything chosen for one wall. The recommended order is what a wall has when nothing is. */
internal data class WallFilter(private val chosen: Map<FilterGroup, FilterChoice> = emptyMap()) {
    val choices: List<FilterChoice> get() = FilterGroup.entries.mapNotNull(chosen::get)
    val isSet get() = chosen.isNotEmpty()
    val isNarrowed get() = chosen.keys.any { it != FilterGroup.SORT }
    val sort get() = this[FilterGroup.SORT] ?: RECOMMENDED
    val facet get() = listOf(FilterGroup.USE, FilterGroup.STYLE, FilterGroup.SUBJECT).mapNotNull { this[it] }.joinToString(",").ifEmpty { null }
    /** Tells the sessions of two walls of one kind apart; empty for a wall that is not narrowed. */
    val session get() = choices.filter { it.group != FilterGroup.SORT }.joinToString("/", transform = FilterChoice::key)

    operator fun get(group: FilterGroup): String? = chosen[group]?.id
    fun has(choice: FilterChoice) = if (choice.group == FilterGroup.SORT) sort == choice.id else this[choice.group] == choice.id

    /** A tap chooses, another choice of the same group takes its place, and a second tap lets go. */
    fun toggle(choice: FilterChoice) = WallFilter(
        if (has(choice) || choice.group == FilterGroup.SORT && choice.id == RECOMMENDED) chosen - choice.group else chosen + (choice.group to choice))

    fun counted(kind: String?) = WallCount(kind, facet, this[FilterGroup.MODEL], this[FilterGroup.CREATOR])

    companion object {
        val Saver = listSaver<WallFilter, String>(
            save = { filter -> filter.choices.flatMap { listOf(it.group.name, it.id, it.creator?.name.orEmpty(), it.creator?.avatarUrl.orEmpty()) } },
            restore = { saved ->
                WallFilter(saved.chunked(4).associate { (group, id, name, avatar) ->
                    val place = FilterGroup.valueOf(group)
                    place to FilterChoice(place, id, if (place == FilterGroup.CREATOR) Creator(id, name, avatar.ifEmpty { null }) else null)
                })
            })
    }
}

@Composable
internal fun FilterChoice.title(): String = when (group) {
    FilterGroup.MODEL -> modelFamilyLabel(id) ?: id
    FilterGroup.CREATOR -> creator?.name ?: id
    FilterGroup.SORT -> stringResource(sortLabels.getValue(id))
    else -> facetName(id, id.replace('-', ' '))
}

/** The directory of a kind says how many works each word has while nothing is chosen. */
internal fun Browse.counts() = FilterCounts(0, uses.associate { it.id to it.count }, styles.associate { it.id to it.count },
    subjects.associate { it.id to it.count }, models.associate { it.id to it.count }, emptyList())

/** How many works the wall would hold with this choice; null when nobody has counted it. */
internal fun FilterCounts.leaves(choice: FilterChoice): Int? = when (choice.group) {
    FilterGroup.USE -> uses[choice.id] ?: 0
    FilterGroup.STYLE -> styles[choice.id] ?: 0
    FilterGroup.SUBJECT -> subjects[choice.id] ?: 0
    FilterGroup.MODEL -> models[choice.id] ?: 0
    FilterGroup.CREATOR -> creators.firstOrNull { it.id == choice.id }?.count
    FilterGroup.SORT -> null
}

/** Which words a wall offers, and in what order. */
internal object FilterOffer {
    /** The uses each kind is made for, in the order of its row. A use of another kind can gather a dozen mislabelled works. */
    private val kindUses = mapOf(
        "image" to listOf("portraits", "fashion", "posters", "illustration", "travel", "product-ads", "fun", "food", "characters", "social-content",
            "photo-editing", "wallpapers", "spaces", "infographics", "stickers", "storyboards", "everyday"),
        "video" to listOf("short-films", "social-content", "storyboards", "fun", "characters", "product-ads", "travel", "fashion", "food", "portraits", "spaces"),
        "game" to emptyList())
    const val LINE = 14
    /** A word shows only when its wall has this many works; games are few, so they need fewer. */
    private fun floor(kind: String) = if (kind == "game") 3 else 12

    /** The uses pictured above the works. Everything keeps the directory's order, as its row always had. */
    fun tiles(kind: String, uses: List<Facet>): List<Facet> {
        if (kind.isEmpty()) return uses.filter { it.count > 0 }.take(9)
        val known = uses.filter { it.count >= floor(kind) && it.coverUrl != null }.associateBy(Facet::id)
        return kindUses[kind].orEmpty().mapNotNull(known::get)
    }

    /**
     * The panel's words for one group. They come from the whole kind, so that no word moves while one is choosing; a word
     * that leads nowhere beside the other choices is dimmed where it stands.
     */
    fun words(group: FilterGroup, kind: String, base: FilterCounts?): List<FilterChoice> {
        val counts = when (group) {
            FilterGroup.USE -> {
                val own = (if (kind.isEmpty()) kindUses.values.flatten() else kindUses[kind].orEmpty()).toSet()
                base?.uses?.filterKeys(own::contains)
            }
            FilterGroup.STYLE -> base?.styles
            FilterGroup.SUBJECT -> base?.subjects
            FilterGroup.MODEL -> return ranked(base?.models.orEmpty().filter { it.value > 0 }).filter { modelFamilyLabel(it) != null }.map { FilterChoice(group, it) }
            else -> null
        }.orEmpty()
        return ranked(counts.filter { it.value >= floor(kind) && isFacet(it.key) }).map { FilterChoice(group, it) }
    }

    /** The line above the works when nothing is chosen: the two models most used, then styles and subjects in turn. */
    fun idle(kind: String, base: FilterCounts): List<FilterChoice> = words(FilterGroup.MODEL, kind, base).take(2) +
        interleaved(listOf(words(FilterGroup.STYLE, kind, base), words(FilterGroup.SUBJECT, kind, base))).take(LINE - 2)

    /** What still narrows the wall that has been chosen. A word that every work left already carries would change nothing. */
    fun refinements(kind: String, filter: WallFilter, counts: FilterCounts): List<FilterChoice> {
        val least = if (kind == "game") 2 else 6
        fun open(group: FilterGroup, values: Map<String, Int>, known: (String) -> Boolean) = if (filter[group] != null) emptyList()
            else ranked(values.filter { it.value >= least && it.value < counts.count && known(it.key) }).map { FilterChoice(group, it) }
        return interleaved(listOf(open(FilterGroup.STYLE, counts.styles, ::isFacet), open(FilterGroup.SUBJECT, counts.subjects, ::isFacet),
            open(FilterGroup.MODEL, counts.models) { modelFamilyLabel(it) != null })).take(LINE)
    }

    private fun ranked(counts: Map<String, Int>) = counts.entries.sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key }).map { it.key }
    private fun interleaved(groups: List<List<FilterChoice>>) =
        (0 until (groups.maxOfOrNull { it.size } ?: 0)).flatMap { index -> groups.mapNotNull { it.getOrNull(index) } }
}

/** The idle line as a device last saw it, so that a visit opens on words instead of a gap and none of them moves in view. */
internal object FilterLine {
    private val marks = mapOf('m' to FilterGroup.MODEL, 't' to FilterGroup.STYLE, 's' to FilterGroup.SUBJECT)
    /** Live counts on 2026-12-28. */
    private val bundled = mapOf(
        "" to "m:gpt-image m:seedance t:photorealistic s:person t:cinematic s:character t:editorial s:woman t:anime s:story t:dramatic-light s:apparel t:fantasy s:nature",
        "image" to "m:gpt-image m:nano-banana t:photorealistic s:woman t:editorial s:person t:cinematic s:apparel t:anime s:character t:dreamy s:text-lettering t:hand-drawn s:nature",
        "video" to "m:seedance m:wan t:cinematic s:story t:photorealistic s:character t:3d-render s:person t:playful s:city t:fantasy s:creature t:dramatic-light s:nature",
        "game" to "m:claude m:gpt t:3d-render s:vehicle t:playful s:character t:cinematic s:interface t:sci-fi s:code t:dark s:nature t:pixel-art s:story")

    fun read(kind: String, kept: String?): List<FilterChoice> = (kept ?: bundled[kind].orEmpty()).split(' ').mapNotNull { word ->
        val group = word.firstOrNull()?.let(marks::get) ?: return@mapNotNull null
        val id = word.drop(2)
        FilterChoice(group, id).takeIf { if (group == FilterGroup.MODEL) modelFamilyLabel(id) != null else isFacet(id) }
    }
    fun write(line: List<FilterChoice>): String = line.mapNotNull { choice ->
        marks.entries.firstOrNull { it.value == choice.group }?.let { "${it.key}:${choice.id}" }
    }.joinToString(" ")
}
