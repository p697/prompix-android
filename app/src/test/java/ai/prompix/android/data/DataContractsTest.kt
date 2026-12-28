package ai.prompix.android.data

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.util.Locale

class DataContractsTest {
    private val revision = "b".repeat(64)
    private val release = "feed-" + revision

    @Test fun publicLinksDecodeOnlyOfficialHttpsPaths() {
        val id = "129384726394827319"
        val code = "x" + id.toBigInteger().toString(36)
        assertEquals("x-post-" + id, workIdFromLink("https://prompix.ai/zh/prompts/test-art-" + code + "?ref=share"))
        assertEquals("pc-00000000000000000001", workIdFromLink("https://prompix.ai/prompts/p0000000000000001"))
        assertEquals("fp-original", workIdFromLink("https://prompix.ai/prompts/fp-original"))
        assertNull(workIdFromLink("https://prompix.ai.example/prompts/fp-example"))
        assertNull(workIdFromLink("https://untrusted@prompix.ai/prompts/fp-example"))
        assertNull(workIdFromLink("https://prompix.ai/prompts/fp%2Fexample"))
    }

    @Test fun queryUsesSortedDistinctInterestsAndSystemLanguage() {
        val query = FeedQuery(sort = "recommended", interests = listOf("portrait", "fashion", "portrait"))
        assertEquals("fashion,portrait", query.parameters()["interests"])
        assertEquals("game", query.parameters()["supports"])
        assertEquals("zh-Hant", contentLocale(Locale.forLanguageTag("zh-HK")))
        assertEquals("zh-Hans", contentLocale(Locale.forLanguageTag("zh-Hans-TW")))
        assertEquals("pt-BR", contentLocale(Locale.forLanguageTag("pt-PT")))
        assertEquals("en", contentLocale(Locale.forLanguageTag("nl-NL")))
    }

    @Test fun detailKeepsOriginalAndLanguageAndFiltersMedia() {
        val item = JSONObject().put("id", "example").put("kind", "image").put("prompt", "An example").put("title", "Example")
            .put("media", JSONObject().put("imageURL", "https://api.prompix.ai/media/example.webp")
                .put("imageURLs", JSONArray(listOf("https://api.prompix.ai/media/example.webp", "https://invalid.example/image.png"))))
            .put("localization", JSONObject().put("translations", JSONObject().put("fr", JSONObject().put("prompt", "Un exemple"))))
        val work = decodeWork(item, revision, "fr", "/prompts/example", listOf("fr"))
        assertEquals("Un exemple", work.prompt)
        assertEquals("An example", work.originalPrompt)
        assertEquals(1, work.images.size)
        assertEquals(work, decodeDetail(JSONObject(work.payload()), "fr"))
        assertEquals("An example", decodeDetail(JSONObject(work.payload()), "original").prompt)
        assertEquals("original", decodeDetail(JSONObject(work.payload()), "ja").locale)
    }

    @Test fun aTranslationSaysItsBlanksInItsOwnLanguage() {
        val item = JSONObject("""{"id":"blanks","kind":"image","title":"Mirror","prompt":"Person: a tall man. Hat: {hat}.","source":{"url":"https://example.org"},
            "variables":[{"token":"a tall man","name":{"en":"Person","zh":"人物"},"default":"a tall man"},{"token":"{hat}","name":{"en":"Hat"},"default":"red"}],
            "localization":{"translations":{"fr":{"prompt":"Personne : a tall man. Chapeau : {hat}.","variables":[{"token":"a tall man","name":"Personne","value":"un homme grand"},{"token":"{hat}","name":"Chapeau"}]}}}}""")
        val work = decodeWork(item, "a".repeat(64), "fr", null, listOf("fr"))
        assertEquals("Personne : un homme grand. Chapeau : {hat}.", work.prompt)
        assertEquals(listOf(Variable("un homme grand", "Personne", "un homme grand"), Variable("{hat}", "Chapeau", "red")),
            work.variables.filter { it.key in work.prompt })
        val original = decodeWork(item, "a".repeat(64), "original", null, listOf("fr"))
        assertEquals("Person: a tall man. Hat: {hat}.", original.prompt)
        assertEquals(listOf("a tall man", "{hat}"), original.variables.map(Variable::key))
    }

    @Test fun restrictedDetailCannotBecomeAPersistedWork() {
        val item = JSONObject().put("id", "example").put("presentation", "suggestive")
        assertEquals(404, assertThrows(ContentUnavailable::class.java) {
            decodeWork(item, revision, "en", null, emptyList())
        }.status)
    }

    @Test fun paginationChecksProgressReleaseAndIdentity() {
        fun decode(body: JSONObject, expected: String? = null, cursor: String? = null): Page<String> =
            readPage(body, expected, cursor, { it.getString("id") }, { it })
        val rows = JSONArray().put(JSONObject().put("id", "one"))
        val page = JSONObject().put("release", release).put("items", rows).put("nextCursor", "next")
        assertEquals(listOf("one"), decode(page).items)
        assertThrows(SnapshotExpired::class.java) { decode(page, "feed-" + "c".repeat(64)) }
        assertThrows(InvalidResponse::class.java) { decode(page, release, "next") }
        rows.put(JSONObject().put("id", "one"))
        assertThrows(InvalidResponse::class.java) { decode(page) }
    }

    @Test fun filterCountsKeepEachGroupAndRejectNegativeNumbers() {
        val body = JSONObject("""{"schemaVersion":3,"count":7,"facets":{"useCase":[{"id":"travel","count":3}],"style":[],"subject":[{"id":"city","count":2}]},
            "modelFamilies":[{"id":"gpt-image","count":5}],"creators":[{"creator":{"id":"x-1","displayName":"Ada"},"count":4}]}""")
        val counts = body.asFilterCounts()
        assertEquals(7, counts.count)
        assertEquals(mapOf("travel" to 3), counts.uses)
        assertEquals(mapOf("city" to 2), counts.subjects)
        assertEquals(listOf(4), counts.creators.map(Creator::count))
        body.getJSONArray("modelFamilies").getJSONObject(0).put("count", -1)
        assertThrows(InvalidResponse::class.java) { body.asFilterCounts() }
    }
}
