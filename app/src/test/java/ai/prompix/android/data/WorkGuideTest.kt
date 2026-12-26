package ai.prompix.android.data

import ai.prompix.android.discover.resumable
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class WorkGuideTest {
    private fun guide(vararg edits: Pair<String, String>) = JSONObject()
        .put("edits", JSONArray().also { array ->
            for ((token, role) in edits) array.put(JSONObject().put("token", token).put("role", role))
        })

    private fun item() = JSONObject().put("kind", "image").put("title", "Test").put("id", "example")
        .put("prompt", "Light blue sky. Soft light.")
        .put("guide", guide("Soft light" to "light", "blue sky" to "scene")
            .put("inputNeed", "required").put("inputType", "product"))

    private fun read(json: JSONObject) = decodeWork(json, "c".repeat(64), "de", null, emptyList())

    @Test fun exactRangesRoundTripAndNeverRewriteAReplacement() {
        val work = read(item())
        assertEquals("product", work.guide.inputType)
        assertFalse(work.guide.optional)
        assertEquals(listOf("scene", "light"), work.guide.edits.map(Variable::role))
        val saved = FilledTemplate(work.prompt, work.guide.edits, mapOf("blue sky" to "Soft light", "Soft light" to "Moon"))
        assertEquals(saved, FilledTemplate.decode(saved.encode()))
        assertEquals("Light Soft light. Moon.", saved.render())
        assertEquals(work.originalPrompt, saved.copy(values = emptyMap()).render())
    }

    @Test fun translationNeverInheritsAnOriginalEditEvenWhenThePhraseAppearsInBoth() {
        val translated = JSONObject().put("prompt", "blue sky und Soft light")
        val raw = item().put("localization", JSONObject().put("translations", JSONObject().put("de", translated)))
        assertEquals(WorkGuide("product"), read(raw).guide)
        translated.put("guide", guide("Soft light" to "light").put("inputType", "video"))
        val work = read(raw)
        assertEquals("product", work.guide.inputType)
        assertEquals("Soft light", work.guide.edits.single().key)
        assertEquals("Light blue sky. Soft light.", work.originalPrompt)
        assertEquals(work.guide, read(JSONObject(work.raw)).guide)
    }

    @Test fun malformedOrAmbiguousFieldsRetainTheOrdinaryReader() {
        for (bad in listOf(
            guide("Soft" to "unknown"), guide("Soft" to "subject"), guide("sky " to "style"),
            guide("Soft" to "scene", "sky" to "scene"), guide("sky" to "scene", "blue sky" to "light"),
            guide("missing" to "style"), guide("y" to "light"), guide("a".repeat(49) to "light"),
            guide("Soft" to "light", "sky" to "scene", "blue" to "color", "Light" to "time"),
            JSONObject().put("edits", JSONArray().put(false)),
        )) {
            val raw = item().put("guide", bad.put("inputNeed", "required"))
            assertEquals(WorkGuide("other"), read(raw).guide)
        }
        assertTrue(read(item().put("prompt", "blue sky. Soft light. blue sky.")).guide.edits.isEmpty())
        assertTrue(read(item().put("kind", "video")).guide.edits.isEmpty())
        assertEquals(WorkGuide(), read(item().put("contentType", "skill")).guide)
        assertTrue(read(item().put("shots", JSONArray().put(JSONObject()))).guide.edits.isEmpty())
        val explicit = JSONObject().put("token", "blue sky").put("name", "Sky")
        assertTrue(read(item().put("variables", JSONArray().put(explicit))).guide.edits.isEmpty())
    }

    @Test fun topicRecoveryAppliesToFirstPageOnlyAndKeepsFilters() {
        val query = FeedQuery(q = "cartoon prompts", kind = "image", tag = "sky", locale = "en", recoverTopic = true)
        assertEquals("topic", query.forPage(null, null).parameters()["recover"])
        assertEquals(query.copy(q = "cartoon", recoverTopic = false), query.forPage("more", "cartoon"))
        val exact = query.copy(recoverTopic = false)
        assertEquals(exact, query.forPage("more", null))
        assertEquals(exact, exact.forPage("more", "unrelated"))
        assertFalse(exact.parameters().containsKey("recover"))
        assertEquals(query, query.forPage(null, "cartoon"))
        assertNull(JSONObject().put("matchedTopic", "x&y").recoveredTopic())
    }

    @Test fun homeExposesOnlyAVisibleGeneralVersionAfterRemovalsSync() {
        val author = Creator("creator", "Name")
        val work = Work("id", revision = "one", general = true, imageUrl = "cover", creator = author)
        val version = Version("v", work.id, "Name", "private", 10, work)
        val state = LibraryState(versions = listOf(version))
        assertEquals(version, state.resumable(true))
        assertNull(state.resumable(false))
        assertNull(state.copy(hiddenCreators = listOf(author)).resumable(true))
        assertNull(state.copy(removed = setOf(work.id)).resumable(true))
        assertNull(state.copy(dismissed = setOf(work.id)).resumable(true))
        assertNull(state.copy(missingRevisions = mapOf(work.id to work.revision)).resumable(true))
        assertNull(state.copy(versions = listOf(version.copy(work = work.copy(general = false)))).resumable(true))
    }
}
