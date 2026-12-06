package ai.prompix.android.reader

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.em

private val heading = Regex("""^#{1,6}\s+(.+)$""")
private val inlineTokens = Regex("""(\*\*([^*\n]+?)\*\*|`([^`\n]+?)`)""")
private val codeStyle = SpanStyle(fontFamily = FontFamily.Monospace, fontSize = .92.em)
private val titleStyle = SpanStyle(fontWeight = FontWeight.SemiBold, fontSize = 1.13.em)

/** Reading projection. Clipboard export and editing use the original prompt. */
internal fun promptText(source: String): AnnotatedString {
    if (source.length > 96_000) return AnnotatedString(source)
    val trimmed = source.trimStart()
    if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
        if (trimmed.contains("\":")) return buildAnnotatedString { withStyle(codeStyle) { append(source) } }
    }
    return buildAnnotatedString {
        var fence: String? = null
        val lines = source.lineSequence()
        var first = true
        for (line in lines) {
            val indent = line.trimStart()
            val fenceMarker = indent.takeWhile { it == '`' }.takeIf { it.length >= 3 }
                ?: indent.takeWhile { it == '~' }.takeIf { it.length >= 3 }
            if (fence == null && fenceMarker != null) {
                fence = fenceMarker
                continue
            }
            if (fence != null && fenceMarker != null && fenceMarker.startsWith(fence) && indent.trimEnd() == fenceMarker) {
                fence = null
                continue
            }
            if (!first) append('\n')
            first = false
            if (fence != null) { withStyle(codeStyle) { append(line) }; continue }
            val title = heading.matchEntire(line)
            if (title != null) { withStyle(titleStyle) { append(title.groupValues[1]) }; continue }
            val quote = line.startsWith("> ")
            val body = when {
                quote -> line.drop(2)
                line.startsWith("- ") || line.startsWith("* ") -> "• " + line.drop(2)
                else -> line
            }
            withStyle(if (quote) SpanStyle(fontStyle = FontStyle.Italic) else SpanStyle()) {
                var last = 0
                for (match in inlineTokens.findAll(body)) {
                    append(body.substring(last, match.range.first))
                    val bold = match.groups[2]
                    val style = if (bold != null) SpanStyle(fontWeight = FontWeight.SemiBold) else codeStyle
                    withStyle(style) { append(bold?.value ?: match.groupValues[3]) }
                    last = match.range.last + 1
                }
                append(body.substring(last))
            }
        }
    }
}
