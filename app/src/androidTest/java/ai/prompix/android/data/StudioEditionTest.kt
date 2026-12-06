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
