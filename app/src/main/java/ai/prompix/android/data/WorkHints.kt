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
)

private val token = Regex("[a-z0-9-]{1,48}")
private val category = Regex("(useCase|style|subject):[a-z0-9-]{1,48}")
private val contextTag = Regex("(form|visible|kind|mode|inputType|inputNeed):[a-z0-9-]{1,48}")
private val familyCode = Regex("[0-9a-f]{20}")
private val coverCode = Regex("[A-Za-z0-9_-]{86}")
private val people = setOf("subject:woman", "subject:man", "subject:couple", "subject:family", "subject:child")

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
    return WorkHints(primary, words("secondary") - primary, context,
        fields?.string("family")?.takeIf(familyCode::matches), fields?.string("visual")?.takeIf(coverCode::matches),
        if (stored) item.optBoolean("card") else fields != null)
}
