package ai.prompix.android.data

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** Keep the source snapshot and field definitions from the language the reader actually filled. */
data class FilledTemplate(val source: String, val variables: List<Variable>, val values: Map<String, String>) {
    init {
        require(variables.isNotEmpty() && variables.size <= 16)
        val tokens = variables.map(Variable::key).toSet()
        require(tokens.size == variables.size && tokens.all { it.isNotEmpty() && source.contains(it) })
        require(values.keys.all { it in tokens })
    }

    fun render(): String = fillPrompt(source, variables.associate { it.key to values[it.key].orEmpty() })

    internal fun encode(): String {
        val fields = JSONArray()
        for (item in variables) fields.put(JSONObject().put("key", item.key).put("label", item.label).put("example", item.value).put("role", item.role))
        return JSONObject().put("source", source).put("fields", fields).put("values", JSONObject(values)).toString()
    }

    companion object {
        internal fun decode(raw: String?): FilledTemplate? {
            if (raw == null) return null
            return try {
                val json = JSONObject(raw)
                val fields = json.getJSONArray("fields").objects().map { Variable(it.getString("key"), it.getString("label"), it.getString("example"), it.string("role")?.takeIf(editRoles::contains)) }
                val input = json.getJSONObject("values")
                FilledTemplate(json.getString("source"), fields, input.keys().asSequence().associateWith { input.getString(it) })
            } catch (_: JSONException) { null }
              catch (_: IllegalArgumentException) { null }
        }
    }
}

internal fun fillPrompt(text: String, fills: Map<String, String>): String {
    val tokens = fills.keys.filter(String::isNotEmpty).sortedByDescending(String::length)
    if (tokens.isEmpty()) return text
    val pattern = tokens.joinToString("|") { Regex.escape(it) }.toRegex()
    return pattern.replace(text) { match -> fills[match.value]?.trim()?.takeIf { it.isNotBlank() } ?: match.value }
}
