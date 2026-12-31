package ai.prompix.android.data

import java.net.URI
import java.util.Locale

fun contentLocale(locale: Locale = Locale.getDefault()): String = when (locale.language) {
    "zh" -> if (locale.script == "Hant" || (locale.script != "Hans" && locale.country in setOf("TW", "HK", "MO"))) "zh-Hant" else "zh-Hans"
    "pt" -> "pt-BR"
    "ja", "ko", "es", "fr", "de" -> locale.language
    else -> "en"
}

data class FeedQuery(
    val kind: String? = null,
    val q: String = "",
    val sort: String? = null,
    val creator: String? = null,
    val facet: String? = null,
    val modelFamily: String? = null,
    val like: String? = null,
    val seed: String? = null,
    val interests: List<String> = emptyList(),
    val locale: String = contentLocale(),
    val collection: String? = null,
    val mode: String? = null,
    val tag: String? = null,
    val model: String? = null,
    val recoverTopic: Boolean = false,
) {
    /** Not narrowed to a subject, a maker or a search: the walls whose cast is kept varied. */
    internal val open get() = q.isBlank() && creator == null && facet == null && like == null && collection == null && tag == null

    internal fun parameters(): Map<String, String?> = mapOf(
        "kind" to kind, "q" to q.trim().replace(Regex("\\s+"), " ").ifEmpty { null },
        "sort" to sort, "creator" to creator, "facet" to facet, "modelFamily" to modelFamily,
        "like" to like, "seed" to seed,
        "interests" to if (sort == "recommended" && q.isBlank()) interests.filter { it in interestTopicIds || it in visualParents }
            .distinct().take(3).sorted().joinToString(",").ifEmpty { null } else null,
        "locale" to locale, "collection" to collection, "mode" to mode, "model" to model, "tag" to tag,
        "supports" to "game", "limit" to "30",
    ).let { values -> if (recoverTopic && q.isNotBlank()) values + ("recover" to "topic") else values }
}

data class Page<T>(val items: List<T>, val nextCursor: String?, val release: String, val offline: Boolean = false, val matchedTopic: String? = null)
data class Creator(val id: String, val name: String, val avatarUrl: String? = null, val profileUrl: String? = null, val count: Int = 0,
    val previewUrl: String? = null, val previewWorkId: String? = null)
data class Variable(val key: String, val label: String, val value: String, val role: String? = null)
/** One of the few colors the catalogue keeps for a picture, and how much of it that color takes. */
data class PaletteColor(val hex: String, val weight: Double)
data class Shot(val time: String, val text: String)
data class Work(
    val id: String,
    val revision: String = "",
    val kind: String = "image",
    val title: String = "",
    val summary: String = "",
    val model: String = "",
    val prompt: String = "",
    val originalPrompt: String = "",
    val excerpt: String = "",
    val imageUrl: String? = null,
    val videoUrl: String? = null,
    val demoUrl: String? = null,
    val images: List<String> = emptyList(),
    val aspectRatio: Float = 1f,
    val creator: Creator? = null,
    val tags: List<String> = emptyList(),
    val languages: List<String> = emptyList(),
    val shareUrl: String = "",
    val sourceUrl: String? = null,
    val license: String? = null,
    val variables: List<Variable> = emptyList(),
    val shots: List<Shot> = emptyList(),
    val raw: String = "",
    val locale: String = "original",
    val topics: List<String> = emptyList(),
    val modelFamily: String? = null,
    val palette: List<PaletteColor> = emptyList(),
    val hints: WorkHints = WorkHints(),
    val guide: WorkGuide = WorkGuide(),
    val general: Boolean = false,
    val sample: Int? = null,
) {
    /** The hosted 480px cover preserves bandwidth and decode memory on a two-column wall. */
    val previewUrl: String?
        get() = imageUrl?.let(::coverThumbnail)
}

private val hostedImage = Regex("""https://api[.]prompix[.](dev|ai)/media/[a-f0-9]{64}[.](jpg|png|webp)""")
internal fun coverThumbnail(url: String): String =
    if (hostedImage.matches(url)) url.replace("/media/", "/media/w480/") else url

data class Issue(val date: String, val title: String, val items: List<Work>, val number: Int?)
data class Facet(val id: String, val name: String, val count: Int, val coverUrl: String?)
data class Browse(val uses: List<Facet>, val styles: List<Facet>, val subjects: List<Facet>, val models: List<Facet>)
/** The part of a filter that changes how many works a wall holds; an order does not. */
data class WallCount(val kind: String? = null, val facet: String? = null, val modelFamily: String? = null, val creator: String? = null)
/** How many works a wall holds, and how many it would hold with any other word: each group is counted beside the choices of the others. */
data class FilterCounts(val count: Int, val uses: Map<String, Int>, val styles: Map<String, Int>, val subjects: Map<String, Int>,
    val models: Map<String, Int>, val creators: List<Creator>)
data class Deck(val id: String, val name: String, val workIds: List<String>)
data class Version(val id: String, val workId: String, val name: String, val text: String, val updatedAt: Long, val work: Work, val template: FilledTemplate? = null)
data class CopiedWork(val work: Work, val versionId: String?)

data class LibraryState(
    val works: List<Work> = emptyList(),
    val decks: List<Deck> = emptyList(),
    val versions: List<Version> = emptyList(),
    val creators: List<Creator> = emptyList(),
    val hiddenCreators: List<Creator> = emptyList(),
    val dismissed: Set<String> = emptySet(),
    val removed: Set<String> = emptySet(),
    val missingRevisions: Map<String, String> = emptyMap(),
    val copied: List<CopiedWork> = emptyList(),
)

internal val workIdPattern = Regex("[a-z0-9-]{1,200}")
private val publicPath = Regex("/(?:[a-z]{2}(?:-[A-Za-z]{2,4})?/)?prompts/([a-z0-9-]{1,200})/?")

/** Accept only public work addresses belonging to Prompix, including old readable IDs. */
fun workIdFromLink(url: String): String? {
    val uri = runCatching { URI(url) }.getOrNull() ?: return null
    if (uri.scheme != "https" || uri.host != "prompix.ai" || uri.userInfo != null || uri.port !in listOf(-1, 443)) return null
    val segment = publicPath.matchEntire(uri.rawPath.orEmpty())?.groupValues?.get(1) ?: return null
    if (segment.startsWith("fp-")) return segment
    val code = segment.substringAfterLast('-')
    return when {
        Regex("x[0-9a-z]{8,17}").matches(code) -> code.drop(1).toBigInteger(36).takeIf { it.signum() > 0 }?.let { "x-post-" + it } ?: segment
        Regex("p[0-9a-z]{16}").matches(code) -> code.drop(1).toBigInteger(36).takeIf { it.bitLength() <= 80 }?.let { "pc-" + it.toString(16).padStart(20, '0') } ?: segment
        else -> segment
    }
}
