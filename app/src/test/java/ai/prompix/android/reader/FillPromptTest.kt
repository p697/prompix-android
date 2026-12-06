package ai.prompix.android.reader

import org.junit.Assert.assertEquals
import org.junit.Test

class FillPromptTest {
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

    @Test fun longestLiteralWinsAtTheSameOffset() {
        assertEquals("WHO & PLACE", fillPrompt("{a}+ & {a}", linkedMapOf("{a}" to "PLACE", "{a}+" to "WHO")))
    }
}
