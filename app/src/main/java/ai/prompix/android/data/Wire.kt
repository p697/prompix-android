package ai.prompix.android.data

import java.net.URI
import java.io.IOException
import org.json.JSONArray
import org.json.JSONObject

class ContentUnavailable(val status: Int, val retryAfterSeconds: Int? = null) : IOException("Content service returned HTTP " + status)
class SnapshotExpired : IOException("This page has expired. Refresh the list.")
class InvalidResponse : IOException("Invalid content service response")

internal fun JSONObject.string(name: String): String? = (opt(name) as? String)?.takeIf { it.isNotBlank() }
internal fun JSONObject.strings(name: String): List<String> {
    val array = optJSONArray(name) ?: return emptyList()
    return (0 until array.length()).mapNotNull { array.opt(it) as? String }
}
internal fun JSONArray.objects(): List<JSONObject> = (0 until length()).map { getJSONObject(it) }
internal fun JSONObject.objects(name: String) = optJSONArray(name)?.objects().orEmpty()

private fun secureUrl(value: String?, media: Boolean = false): String? {
    val uri = value?.let { runCatching { URI(it) }.getOrNull() } ?: return null
    if (uri.scheme != "https" || uri.host.isNullOrBlank() || uri.userInfo != null) return null
    if (media && (uri.host !in setOf("api.prompix.ai", "api.prompix.dev") || !uri.path.startsWith("/media/") || uri.port !in listOf(-1, 443))) return null
    return value
}

internal fun JSONObject.asCreator(count: Int = 0) = Creator(
    getString("id"), getString("displayName"), secureUrl(string("avatarURL"), true), secureUrl(string("profileURL")), count,
    secureUrl(string("previewURL"), true), string("previewWorkId")?.takeIf(workIdPattern::matches),
)

internal fun JSONObject.asFilterCounts(): FilterCounts {
    fun counts(list: List<JSONObject>) = list.associate { it.getString("id") to it.getInt("count").also { number -> if (number < 0) throw InvalidResponse() } }
    val groups = getJSONObject("facets")
    return FilterCounts(getInt("count"), counts(groups.objects("useCase")), counts(groups.objects("style")), counts(groups.objects("subject")),
        counts(objects("modelFamilies")), objects("creators").map { it.getJSONObject("creator").asCreator(it.getInt("count")) }.distinctBy(Creator::id))
}

internal fun Creator.payload() = JSONObject().put("id", id).put("displayName", name)
    .put("avatarURL", avatarUrl).put("profileURL", profileUrl).put("count", count)
    .put("previewURL", previewUrl).put("previewWorkId", previewWorkId).toString()

private fun JSONObject.palette(): List<PaletteColor> {
    val colors = optJSONArray("palette") ?: return emptyList()
    return (0 until minOf(colors.length(), 8)).mapNotNull { index ->
        val color = colors.optJSONObject(index)
        color?.string("hex")?.let { PaletteColor(it, color.optDouble("weight", .3)) }
    }
}

internal fun decodeWork(item: JSONObject, revision: String, locale: String, path: String?, languages: List<String>): Work {
    val id = item.getString("id")
    if (!workIdPattern.matches(id) || !Regex("[0-9a-f]{64}").matches(revision)) throw InvalidResponse()
    if (item.string("presentation")?.let { it != "general" } == true) throw ContentUnavailable(404)
    val media = item.optJSONObject("media")
    val images = (listOfNotNull(media?.string("imageURL")) + media?.strings("imageURLs").orEmpty())
        .mapNotNull { secureUrl(it, true) }.distinct().take(8)
    val translation = item.optJSONObject("localization")?.optJSONObject("translations")?.optJSONObject(locale)
    val original = item.string("prompt").orEmpty()
    // A translated prompt keeps the tokens of its blanks as the original has them, and says beside it what they read as.
    val blanks = translation?.objects("variables").orEmpty().mapNotNull { blank ->
        val token = blank.string("token")?.ifEmpty { null } ?: return@mapNotNull null
        Triple(token, blank.string("name"), blank.string("value")?.trim()?.ifEmpty { null })
    }
    val translated = translation?.string("prompt")?.let { text -> fillPrompt(text, blanks.associate { it.first to it.third.orEmpty() }) }
    val names = blanks.associate { it.first to it.second }
    val source = item.optJSONObject("source")
    val generation = item.optJSONObject("generation")
    val proportions = generation?.string("outputAspect")?.split(':')
    val aspect = proportions?.takeIf { it.size == 2 }?.let { (w, h) ->
        val width = w.toFloatOrNull()
        val height = h.toFloatOrNull()
        if (width != null && height != null && height > 0) width / height else null
    }?.takeIf { it in 0.1f..10f }
    val defaultAspect = when (item.getString("kind")) {
        "image" -> if (item.string("artwork") == "lake") 1.02f else 0.76f
        "video" -> 0.94f
        "game" -> 1.6f
        "web" -> 0.87f
        else -> 0.95f
    }
    val validPath = path?.takeIf { Regex("/prompts/[a-z0-9-]{1,200}").matches(it) } ?: "/prompts/" + id
    val share = "https://prompix.ai" + (if (locale.startsWith("zh")) "/zh" else "") + validPath
    return Work(
        id = id, revision = revision, kind = item.getString("kind"), title = translation?.string("title") ?: item.getString("title"),
        summary = translation?.string("summary") ?: item.string("summary").orEmpty(), model = item.string("model").orEmpty(),
        modelFamily = generation?.string("modelFamily") ?: item.string("modelFamily"),
        prompt = translated ?: original, originalPrompt = original, excerpt = item.string("excerpt").orEmpty(),
        imageUrl = images.firstOrNull(), videoUrl = secureUrl(media?.string("videoURL"), true),
        demoUrl = secureUrl(media?.string("playURL") ?: media?.string("demoURL")), images = images,
        aspectRatio = media?.optDouble("aspectRatio")?.takeIf { it in 0.1..10.0 }?.toFloat() ?: aspect ?: defaultAspect,
        creator = item.optJSONObject("creator")?.asCreator(), tags = item.strings("tags"), languages = languages,
        shareUrl = share, sourceUrl = secureUrl(source?.string("url")), license = item.optJSONObject("rights")?.string("license") ?: source?.string("license"),
        // Those of the translation come first; the original's tokens stay for its own text.
        variables = item.objects("variables").flatMap { variable ->
            val key = variable.string("token") ?: return@flatMap emptyList()
            val label = names[key] ?: variable.optJSONObject("name")?.string(if (locale.startsWith("zh")) "zh" else "en") ?: key
            listOfNotNull(blanks.firstOrNull { it.first == key }?.third?.let { Variable(it, label, it) },
                Variable(key, label, variable.string("default").orEmpty()))
        }.distinctBy(Variable::key),
        shots = item.objects("shots").mapNotNull { shot ->
            val text = shot.string("text") ?: return@mapNotNull null
            val times = listOf("startSec", "endSec").mapNotNull { key ->
                (shot.opt(key) as? Number)?.let { seconds -> seconds.toDouble().let { if (it % 1 == 0.0) it.toLong().toString() else it.toString() } }
            }
            Shot(times.joinToString("–").let { if (it.isEmpty()) it else it + "s" }, text)
        },
        raw = item.toString(), locale = if (original.isNotEmpty() && translation?.string("prompt") == null) "original" else locale,
        topics = item.strings("topics"), palette = item.palette(), hints = readHints(item),
        guide = readGuide(item, translation, translated ?: original), general = item.string("presentation") == "general",
    )
}

/** Store the public cover URL, never a temporary file or a build-specific resource ID. */
internal fun Work.publicCover(): String? {
    if (imageUrl == null || imageUrl.startsWith("https://")) return imageUrl
    val media = runCatching { JSONObject(raw).optJSONObject("media") }.getOrNull() ?: return null
    return (listOfNotNull(media.string("imageURL")) + media.strings("imageURLs")).firstNotNullOfOrNull { secureUrl(it, true) }
}

internal fun decodeCard(item: JSONObject, locale: String) = decodeWork(item, item.getString("revision"), locale, item.string("path"), item.strings("availableLanguages"))
internal fun decodeDetail(body: JSONObject, locale: String): Work {
    val work = decodeWork(body.getJSONObject("item"), body.getString("revision"), locale, body.string("path"), body.strings("availableLanguages"))
    val sample = body.optInt("sample", -1).takeIf { it in 0..3 && work.id.startsWith("fp-") } ?: return work
    return work.copy(sample = sample, shareUrl = work.shareUrl + "?sample=" + sample)
}

internal fun Work.payload() = JSONObject().put("sample", sample).put("revision", revision).put("path", URI(shareUrl).path.removePrefix("/zh"))
    .put("availableLanguages", JSONArray(languages)).put("item", JSONObject(raw)).toString()

internal fun <T> readPage(body: JSONObject, expected: String?, cursor: String?, parse: (JSONObject) -> T, id: (T) -> String): Page<T> {
    val release = body.getString("release")
    if (!Regex("feed-[0-9a-f]{64}").matches(release) || (expected != null && release != expected)) throw SnapshotExpired()
    val values = body.getJSONArray("items")
    if (values.length() > 30) throw InvalidResponse()
    val items = values.objects().map(parse)
    val next = body.string("nextCursor")
    if ((next != null && (items.isEmpty() || next.length > 2048 || next == cursor)) || items.distinctBy(id).size != items.size) throw InvalidResponse()
    return Page(items, next, release)
}
