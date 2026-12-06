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
}
