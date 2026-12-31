package ai.prompix.android.data

import org.json.JSONObject

/** Small, optional vocabulary from the catalogue. Deliberately contains no free text. */
data class WorkHints(
    val primary: Set<String> = emptySet(),
    val secondary: Set<String> = emptySet(),
    val context: Set<String> = emptySet(),
    val family: String? = null,
    val visual: String? = null,
    val fromCard: Boolean = false,
    val cues: Set<String> = emptySet(),
    /** Who the cover mainly shows, drawn people included. It only spaces recommended works apart. */
    val figure: String? = null,
)

private val token = Regex("[a-z0-9-]{1,48}")
private val category = Regex("(useCase|style|subject):[a-z0-9-]{1,48}")
private val contextTag = Regex("(form|visible|kind|mode|inputType|inputNeed):[a-z0-9-]{1,48}")
private val familyCode = Regex("[0-9a-f]{20}")
private val coverCode = Regex("[A-Za-z0-9_-]{86}")
private val people = setOf("subject:woman", "subject:man", "subject:couple", "subject:family", "subject:child")

/** Older cards carry no figure. Their photographic subject still says who it is. */
private fun figure(item: JSONObject, fields: JSONObject?): String? {
    fields?.string("figure")?.takeIf { it == "woman" || it == "man" || it == "people" }?.let { return it }
    val subject = item.optJSONObject("facets")?.strings("subject").orEmpty()
    return when {
        "woman" in subject -> "woman"
        "man" in subject -> "man"
        subject.any { it == "couple" || it == "family" || it == "child" } -> "people"
        else -> null
    }
}

private val visualVocabulary = setOf(
    "direction:portrait", "direction:illustration", "direction:anime", "direction:cartoon", "direction:landscape",
    "look:cinematic", "look:editorial", "look:candid", "look:retro", "look:dreamy", "look:surreal", "look:fantasy",
    "look:science-fiction", "look:miniature", "look:render", "look:minimal", "look:dark", "look:luxury", "look:cute",
    "look:playful", "look:pixel", "look:street", "look:portrait-studio", "look:portrait-fashion",
    "texture:film", "texture:watercolor", "texture:paint", "texture:drawing", "texture:clay", "texture:paper",
    "texture:print", "texture:oil", "texture:ink", "texture:pencil", "texture:glass", "texture:cel",
    "light:golden", "light:flash", "light:studio", "light:dramatic", "light:back", "light:side", "light:silhouette", "light:neon",
    "layout:open", "layout:overlay", "layout:split", "layout:flat", "layout:isometric", "layout:depth", "layout:cutaway",
    "layout:macro", "layout:tilt-shift", "layout:overhead", "layout:collage", "layout:type", "layout:panorama",
    "layout:symmetry", "layout:grid", "layout:close",
    "palette:mono", "palette:limited", "palette:light", "palette:dark", "palette:warm", "palette:cool",
    "palette:muted", "palette:vivid",
)

internal fun readHints(item: JSONObject, stored: Boolean = false): WorkHints {
    val fields = if (stored) item else item.optJSONObject("taste")
    val kind = item.string("kind")
    fun words(key: String) = fields?.strings(key).orEmpty().asSequence().take(16).filter(category::matches)
        .filter { stored || kind == "image" || it !in people }.toSet()
    // An explicit empty primary list can correct a stale historical facet. Do not fill it back in.
    val primary = if (stored || fields?.optJSONArray("primary") != null) words("primary") else buildSet {
        val facets = item.optJSONObject("facets") ?: return@buildSet
        for (group in listOf("subject", "style", "useCase")) {
            for (id in facets.strings(group).take(4)) {
                val key = "$group:$id"
                if (token.matches(id) && (kind == "image" || key !in people)) add(key)
            }
        }
    }
    val context = if (stored) item.strings("context").take(8).filter(contextTag::matches).toSet() else buildSet {
        fun accept(name: String, value: String?) {
            if (value != null && token.matches(value)) add("$name:$value")
        }
        accept("kind", kind)
        accept("mode", item.optJSONObject("generation")?.string("mode"))
        for (name in listOf("form", "inputType", "inputNeed")) accept(name, fields?.string(name))
        fields?.strings("visible")?.take(3)?.forEach { accept("visible", it) }
    }
    // Respect an explicit correction. Only an absent field allows the legacy style fallback.
    val cues = if (fields?.has("cues") == true) {
        fields.strings("cues").asSequence().filter(visualVocabulary::contains).distinct().take(10).toSet()
    } else {
        val style = primary.singleOrNull { it == "style:anime" || it == "style:cartoon" }
        if (style == null) emptySet() else setOf("direction:" + style.substringAfter(':'))
    }
    return WorkHints(primary, words("secondary") - primary, context,
        fields?.string("family")?.takeIf(familyCode::matches), fields?.string("visual")?.takeIf(coverCode::matches),
        if (stored) item.optBoolean("card") else fields != null, cues, if (stored) null else figure(item, fields))
}
