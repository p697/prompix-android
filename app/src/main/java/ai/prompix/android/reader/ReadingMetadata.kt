package ai.prompix.android.reader

import ai.prompix.android.data.Work
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import org.json.JSONObject

internal data class ReadingMetadata(
    val credit: String?,
    val parameters: List<String>,
    val facets: List<String>,
    val published: String?,
    val source: String?,
)

private fun JSONObject?.value(key: String): String? = (this?.opt(key) as? String)?.trim()?.takeIf { it.isNotEmpty() }
private val email = Regex("""<?[^\s<>@]+@[^\s<>@]+\.[^\s<>@]+>?""")
private fun publicName(value: String?): String? = value?.replace(email, "")?.trim(' ', '(', ')', '-', ',', '·')?.takeIf(String::isNotBlank)

internal fun readingMetadata(work: Work, locale: Locale): ReadingMetadata {
    val raw = runCatching { JSONObject(work.raw) }.getOrNull()
    val source = raw?.optJSONObject("source")
    val facetData = raw?.optJSONObject("facets")
    val generation = raw?.optJSONObject("generation")
    val facets = buildList {
        for (family in listOf("useCase", "style", "subject")) {
            val values = facetData?.optJSONArray(family) ?: continue
            for (index in 0 until values.length()) {
                (values.opt(index) as? String)?.takeIf { it.isNotBlank() }?.let { add(it) }
            }
        }
    }.distinct().take(4)
    val parameters = buildList {
        if (work.kind in setOf("image", "video", "game")) generation.value("outputAspect")?.let { add(it) }
        val duration = generation?.optInt("durationSeconds", 0) ?: 0
        if (duration > 0) add(String.format(locale, "%d:%02d", duration / 60, duration % 60))
    }
    val date = source?.optJSONObject("post").value("createdAt") ?: raw.value("publishedAt")
    val published = date?.let { value ->
        val local = runCatching { Instant.parse(value).atZone(ZoneId.systemDefault()).toLocalDate() }.getOrNull()
            ?: runCatching { LocalDate.parse(value) }.getOrNull()
        local?.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale))
    }
    return ReadingMetadata(
        publicName(work.creator?.name) ?: publicName(source.value("author")) ?: publicName(source.value("name")),
        parameters, facets, published, work.sourceUrl ?: source.value("repository")
    )
}
