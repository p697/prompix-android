package ai.prompix.android.data

import org.json.JSONObject

/** Public metadata about the original. Edits belong only to the text in the selected language. */
data class WorkGuide(
    val inputType: String? = null,
    val optional: Boolean = false,
    val edits: List<Variable> = emptyList(),
)

private val supportedKinds = setOf("image", "video")
private val inputTypes = setOf("person-photo", "product", "reference", "frame", "video", "logo", "other")
internal val editRoles = setOf("subject", "scene", "color", "style", "light", "weather", "time")

internal fun readGuide(item: JSONObject, translation: JSONObject?, text: String): WorkGuide {
    if (item.string("kind") !in supportedKinds || item.string("contentType") == "skill") return WorkGuide()
    val original = item.optJSONObject("guide")
    val need = original?.string("inputNeed")
    val input = if (need == "required" || need == "optional") {
        original?.string("inputType")?.takeIf(inputTypes::contains) ?: "other"
    } else null
    val base = WorkGuide(input, need == "optional")
    if (item.string("kind") != "image" || text.isBlank() || text.length > 4000 ||
        item.hasEntries("variables") || item.hasEntries("shots") || translation?.hasEntries("variables") == true) return base
    val source = if (translation?.string("prompt") != null) translation else item
    val edits = source.optJSONObject("guide")?.optJSONArray("edits") ?: return base
    if (edits.length() !in 1..3) return base
    val locations = mutableListOf<Pair<IntRange, Variable>>()
    for (index in 0 until edits.length()) {
        val edit = edits.optJSONObject(index) ?: return base
        val role = edit.string("role")?.takeIf(editRoles::contains) ?: return base
        if (role == "subject" && (need == "required" || item.optJSONObject("generation")?.string("mode") == "i2i")) return base
        val token = edit.string("token") ?: return base
        if (token.length !in 2..48 || token.trim() != token || token.any(Char::isISOControl)) return base
        val start = text.indexOf(token)
        if (start < 0 || text.lastIndexOf(token) != start) return base
        val span = start until (start + token.length)
        if (locations.any { (other, field) -> field.role == role || span.first <= other.last && other.first <= span.last }) return base
        locations += span to Variable(token, "", token, role)
    }
    return base.copy(edits = locations.sortedBy { it.first.first }.map { it.second })
}

private fun JSONObject.hasEntries(key: String) = has(key) && !isNull(key) && optJSONArray(key)?.length() != 0

/** An expired cursor or a new query always starts from the original words. */
internal fun FeedQuery.forPage(cursor: String?, matchedTopic: String?): FeedQuery =
    if (cursor == null || !recoverTopic) this else copy(q = matchedTopic ?: q, recoverTopic = false)

internal fun JSONObject.recoveredTopic(): String? = string("matchedTopic")?.takeIf { term ->
    term.length <= 40 && term.trim() == term && term.all { it.isLetterOrDigit() || it == ' ' || it == '-' || it == 'ー' }
}
