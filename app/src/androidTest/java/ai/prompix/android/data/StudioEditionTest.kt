package ai.prompix.android.data

import android.content.Context
import android.net.Uri
import androidx.test.platform.app.InstrumentationRegistry
import java.io.IOException
import java.security.MessageDigest
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

class StudioEditionTest {
    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val name = "test-studio-" + UUID.randomUUID()
    private val db = LibraryDatabase(context, name)
    private val home = FeedQuery(sort = "recommended", locale = "en", interests = listOf("cinema"))
    private var answer: (HttpUrl) -> Pair<Int, JSONObject> = { throw IOException("Offline") }
    private val client = OkHttpClient.Builder().addInterceptor { chain ->
        val (status, json) = answer(chain.request().url)
        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(status).message("Fixture")
            .body(json.put("schemaVersion", 3).toString().toResponseBody("application/json".toMediaType())).build()
    }.build()
    private val repo = PrompixRepository(context, db, FeedTransport(client))

    @After fun close() {
        db.close()
        context.deleteDatabase(name)
    }

    @Test fun fourFullWorksHaveTheOriginalImageAndCanBeSavedAndEditedOffline() = runBlocking {
        assertNull(repo.cachedFeed(home))
        val works = repo.bundledHome(home)
        assertEquals(4, works.distinctBy(Work::id).size)
        for (card in works) {
            assertEquals("CC0-1.0", card.license)
            val remote = JSONObject(card.raw).getJSONObject("media").getString("imageURL")
            val bytes = context.contentResolver.openInputStream(Uri.parse(card.imageUrl!!))!!.use { it.readBytes() }
            val hash = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
            assertTrue(remote.endsWith("/$hash.jpg"))
            val original = repo.detail(card.id, card.revision, "original")
            assertTrue(original.prompt.isNotBlank())
            assertEquals(original.originalPrompt, original.prompt)
            assertNotEquals(card.prompt, repo.detail(card.id, card.revision, "ja").prompt)
            assertNull(repo.cachedDetail(card.id, "c".repeat(64), "en"))
        }
        val card = works.first()
        repo.save(card)
        val versionId = repo.createVersion(card, "Mine", "Local edit")
        val library = repo.library.first()
        assertEquals(card.imageUrl, library.works.single().imageUrl)
        assertEquals(versionId, library.versions.single().id)
        assertEquals(card.originalPrompt, library.versions.single().work.originalPrompt)
    }

    @Test fun exactHomeScopeHonorsDismissalsHiddenCreatorsAndRemovalReceipts() = runBlocking {
        val works = repo.bundledHome(home)
        assertEquals(works, repo.bundledHome(home.copy(kind = "image")))
        for (query in listOf(home.copy(q = "portrait"), home.copy(kind = "game"), home.copy(kind = "video"),
            home.copy(sort = "latest"), home.copy(sort = "heat"), home.copy(sort = "random"),
            home.copy(creator = "prompix-studio"), home.copy(facet = "nature"),
            home.copy(modelFamily = "gpt-image"), home.copy(like = works.first().id),
            home.copy(mode = "t2i"), home.copy(tag = "portrait"), home.copy(model = "image"),
            home.copy(collection = "issue"))) {
            assertTrue(repo.bundledHome(query).isEmpty())
        }
        repo.dismiss(works.first().id, true)
        assertEquals(works.drop(1), repo.bundledHome(home))
        val creator = works.first().creator!!
        repo.hideCreator(creator, true)
        assertTrue(repo.bundledHome(home).isEmpty())
        repo.hideCreator(creator, false)
        val removed = works.last().id
        answer = { 200 to JSONObject().put("items", JSONArray().put(JSONObject().put("id", removed).put("sequence", "1")))
            .put("hasMore", false).put("nextAfter", "1") }
        repo.syncRemovals()
        assertFalse(repo.bundledHome(home).any { it.id == removed })
        assertEquals(410, runCatching { repo.cachedDetail(removed) }.exceptionOrNull().let { (it as ContentUnavailable).status })
    }

    @Test fun refinedRecommendationsCanUseACachedParentOfflineWithoutItsCursor() = runBlocking {
        val card = repo.bundledHome(home).first().let { JSONObject(it.raw).put("revision", it.revision) }
        val broad = home.copy(interests = listOf("illustration"), seed = "first")
        val refined = home.copy(interests = listOf("anime"), seed = "second")
        answer = { 200 to JSONObject().put("items", JSONArray().put(card)).put("release", "feed-" + "a".repeat(64))
            .put("nextCursor", "parent") }
        val page = repo.feed(broad)
        assertEquals("parent", page.nextCursor)
        answer = { throw IOException("Offline") }
        assertEquals(page.items, repo.cachedFeed(refined)!!.items)
        val recovered = repo.feed(refined)
        assertTrue(recovered.offline)
        assertNull(recovered.nextCursor)
        assertEquals(page.items, recovered.items)
        assertNull(repo.cachedFeed(refined.copy(interests = listOf("landscape"))))
        assertNull(repo.cachedFeed(refined.copy(q = "word")))
        assertTrue(runCatching { repo.feed(refined, "second-page") }.isFailure)
        repo.dismiss(page.items.first().id, true)
        assertTrue(repo.feed(refined).items.isEmpty())
    }

    @Test fun theNextVisitOpensWithThePageThatWasSetAsideUntilAnotherIsReady() = runBlocking {
        val card = repo.bundledHome(home).first().let { JSONObject(it.raw).put("revision", it.revision) }
        fun page(release: String) = JSONObject().put("items", JSONArray().put(JSONObject(card.toString()))).put("release", release).put("nextCursor", "next")
        answer = { 200 to page("feed-" + "a".repeat(64)) }
        assertNull(repo.aside("en"))
        repo.setAside(home.copy(seed = "one")) { assertEquals(1, it.size) }
        answer = { throw IOException("Offline") }
        val (query, first) = repo.aside("en")!!
        assertEquals(home.copy(seed = "one"), query)
        assertEquals("next", first.nextCursor)
        assertFalse(first.offline)
        assertEquals("A page restored after the process has gone finds the same works", first.items, repo.cachedFeed(query)!!.items)
        assertEquals("A short visit leaves it for the next", first, repo.aside("en")!!.second)
        assertNull("Resetting learning retires the old interest context", repo.aside("en", generation = 1L))
        assertNull("Another language has a page of its own", repo.aside("ja"))
        assertNull("An old page has missed too much", repo.aside("en", youngerThan = -1))

        answer = { 200 to page("feed-" + "b".repeat(64)) }
        assertTrue(runCatching { repo.setAside(home.copy(seed = "two")) { throw IOException("Pictures failed") } }.isFailure)
        assertEquals("one", repo.aside("en")!!.first.seed)
        repo.setAside(home.copy(seed = "two")) { }
        assertEquals("two", repo.aside("en")!!.first.seed)
        repo.dismiss(first.items.single().id, true)
        assertTrue(repo.aside("en")!!.second.items.isEmpty())
    }

    @Test fun aNewerOnlineRevisionReplacesThePackagedEditionAndCannotReceiveTheOldImage() = runBlocking {
        val old = repo.bundledHome(home).first()
        val newer = "e".repeat(64)
        val card = JSONObject(old.raw).put("revision", newer)
        answer = { 200 to JSONObject().put("items", JSONArray().put(card)).put("release", "feed-" + newer) }
        val live = repo.feed(home)
        assertEquals(listOf(old.id), live.items.map(Work::id))
        assertTrue(live.items.single().imageUrl!!.startsWith("https://"))
        assertEquals(live.items, repo.cachedFeed(home)!!.items)
        assertNull(repo.cachedDetail(old.id, newer))
        assertNull(repo.cachedDetail(old.id))
        assertFalse(repo.bundledHome(home).any { it.id == old.id })
    }

    @Test fun unavailableHistoricalRevisionPreservesNewerSavedAndCachedDetails() = runBlocking {
        val old = repo.bundledHome(home).first()
        val newer = "b".repeat(64)
        val published = JSONObject(old.payload()).put("revision", newer)
        published.getJSONObject("item").apply {
            put("prompt", "Updated original")
            remove("media") // This synthetic new revision has no downloadable artwork.
        }
        answer = { 200 to published }
        val current = repo.detail(old.id, newer, "en")
        repo.save(current)
        repo.createVersion(current, "My notes", "keep")
        answer = { 404 to JSONObject() }
        assertEquals(404, (runCatching { repo.detail(old.id, old.revision) }.exceptionOrNull() as ContentUnavailable).status)
        answer = { throw IOException("Offline") }
        assertFalse(repo.bundledHome(home).any { it.id == old.id })
        assertEquals(404, (runCatching { repo.cachedDetail(old.id, old.revision) }.exceptionOrNull() as ContentUnavailable).status)
        assertEquals(newer, repo.detail(old.id, newer, "en").revision)
        assertEquals(newer, repo.cachedDetail(old.id, locale = "en")!!.revision)
        assertEquals(newer, repo.library.first().works.single().revision)
        assertEquals("My notes", repo.library.first().versions.single().name)
        assertFalse(old.id in repo.library.first().removed)
    }

    @Test fun terminalDetailResponsesSuppressLocalCopiesWhileServerFailuresPreserveThem() = runBlocking {
        val (missing, removed) = repo.bundledHome(home)
        for (status in listOf(500, 503)) {
            answer = { status to JSONObject() }
            assertEquals(missing.id, repo.detail(missing.id, missing.revision).id)
        }
        for ((card, status) in listOf(missing to 404, removed to 410)) {
            answer = { status to JSONObject() }
            val error = runCatching { repo.detail(card.id, card.revision) }.exceptionOrNull()
            assertEquals(status, (error as ContentUnavailable).status)
            assertFalse(repo.bundledHome(home).any { it.id == card.id })
            val cachedError = runCatching { repo.cachedDetail(card.id, card.revision) }.exceptionOrNull()
            assertEquals(status, (cachedError as ContentUnavailable).status)
        }
    }
}
