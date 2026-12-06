package ai.prompix.android.reader

import ai.prompix.android.data.FilledTemplate
import ai.prompix.android.data.Variable
import ai.prompix.android.data.fillPrompt
import org.junit.Assert.assertEquals
import org.junit.Test

class FillPromptTest {
    @Test fun attributionOmitsSourceEmailsAndKeepsFacetOrder() {
        val work = ai.prompix.android.data.Work(id = "study", raw = """{"source":{"author":"Artist <test@example.invalid>"},"facets":{"useCase":["portraits"],"style":["studio","portraits"]}}""")
        val info = readingMetadata(work, java.util.Locale.US)
        assertEquals("Artist", info.credit)
        assertEquals(listOf("portraits", "studio"), info.facets)
    }

    @Test fun readingProjectionKeepsJsonAndFencedSpacing() {
        val json = "{\n  \"name\": \"**literal**\"\n}"
        assertEquals(json, promptText(json).text)
        val fence = "```"
        val source = listOf("# Scene", fence + "text", "  **literal**", fence, "Use **soft light**.").joinToString("\n")
        assertEquals("Scene\n  **literal**\nUse soft light.", promptText(source).text)
    }

    @Test fun repeatedTokensUseOneValueAndNeverReparseInsertedTokens() {
        val original = "Scene: [subject] in [place]. Again, [subject]."
        val filled = fillPrompt(original, mapOf("[subject]" to "a [place] sign", "[place]" to "京都"))
        assertEquals("Scene: a [place] sign in 京都. Again, a [place] sign.", filled)
    }

    @Test fun emptyAndUnusedValuesLeaveTheOriginalAlone() {
        assertEquals("A [place]", fillPrompt("A [place]", mapOf("[place]" to "  ", "[subject]" to "a cat", "" to "ignored")))
        assertEquals("original", fillPrompt("original", emptyMap()))
    }

    @Test fun unfilledLongTokenIsNeverPartiallySubstituted() {
        val draft = FilledTemplate("{a}+ / {a}", listOf(Variable("{a}", "", ""), Variable("{a}+", "", "")),
            mapOf("{a}" to "filled"))
        assertEquals("{a}+ / filled", draft.render())
        assertEquals(draft, FilledTemplate.decode(draft.encode()))
        assertEquals(null, FilledTemplate.decode("{broken"))
    }

    @Test fun longestLiteralWinsAtTheSameOffset() {
        assertEquals("WHO & PLACE", fillPrompt("{a}+ & {a}", linkedMapOf("{a}" to "PLACE", "{a}+" to "WHO")))
    }
}
