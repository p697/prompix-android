package ai.prompix.android.data

import android.content.Context
import android.database.sqlite.SQLiteConstraintException
import androidx.lifecycle.SavedStateHandle
import androidx.test.ext.junit.runners.AndroidJUnit4
import ai.prompix.android.reader.WriterModel
import ai.prompix.android.discover.ExploreModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import androidx.test.platform.app.InstrumentationRegistry
import java.io.IOException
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
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OfflineLibraryTest {
    private val context: Context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val dbName = "fixture-" + UUID.randomUUID() + ".db"
    private val revision = "a".repeat(64)
    private val workId = "fixture-artwork"
    private lateinit var db: LibraryDatabase
    private lateinit var repo: PrompixRepository
    @Volatile private var offline = false
    @Volatile private var removed = false
    @Volatile private var restricted = false
    @Volatile private var omitPresentation = false
    @Volatile private var throttled = false
    @Volatile private var lastCreatorUrl: HttpUrl? = null
    private val requests = java.util.concurrent.CopyOnWriteArrayList<HttpUrl>()
    @Volatile private var expired = false
    private val transport = FeedTransport(OkHttpClient.Builder().retryOnConnectionFailure(false).addInterceptor { chain ->
        if (offline) throw IOException("No network")
        val request = chain.request()
        val schema = JSONObject().put("schemaVersion", 3)
        val item = JSONObject().put("id", workId).put("kind", "image").put("title", "Example")
        val status = when (request.url.encodedPath) {
            "/v3/creators" -> {
                lastCreatorUrl = request.url
                schema.put("release", "feed-" + revision).put("items", JSONArray()).put("nextCursor", JSONObject.NULL)
                if (request.url.queryParameter("kind") != null && request.url.queryParameter("sort") == null) 400 else 200
            }
            "/v3/feed" -> {
                item.put("revision", revision).put("presentation", "general")
                requests += request.url
                val cursor = request.url.queryParameter("cursor")
                if (expired) item.put("id", "fresh") else if (cursor != null) item.put("id", "second")
                if (!expired && request.url.queryParameter("recover") == "topic") schema.put("matchedTopic", "sky")
                schema.put("release", "feed-" + revision).put("items", JSONArray().put(item))
                    .put("nextCursor", if (cursor == null) "page-two" else "page-three")
                if (expired && cursor != null) 400 else 200
            }
            "/api/sample/fp-test/2", "/api/sample/fp-test/0", "/v3/contents/fp-test" -> {
                val sample = request.url.encodedPath.startsWith("/api/")
                if (sample) {
                    assertEquals("prompix.ai", request.url.host)
                    assertEquals("zh-Hans", request.url.queryParameter("locale"))
                    schema.put("sample", 2)
                }
                item.put("id", "fp-test").put("presentation", "general")
                    .put("media", JSONObject().put("imageURL", "https://api.prompix.ai/media/test.png"))
                    .put("prompt", if (sample) "Blue" else "Green")
                schema.put("revision", revision).put("item", item)
                when {
                    removed -> 410
                    request.url.encodedPath.endsWith("/0") -> 404
                    else -> 200
                }
            }
            "/v3/contents/" + workId -> {
                if (!omitPresentation) item.put("presentation", if (restricted) "suggestive" else "general")
                schema.put("revision", revision).put("item", item.put("prompt", "Original text")).put("availableLanguages", JSONArray())
                if (removed) 410 else 200
            }
            "/v3/removals" -> {
                val entries = JSONArray()
                if (removed && request.url.queryParameter("after") == "0") entries.put(JSONObject().put("id", workId).put("sequence", "1"))
                schema.put("items", entries).put("hasMore", false).put("nextAfter", if (removed) "1" else "0")
                200
            }
            else -> error("Unexpected route " + request.url.encodedPath)
        }
        Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(if (throttled) 429 else status).message("Fixture").header("Retry-After", "60")
            .body(schema.toString().toResponseBody("application/json".toMediaType())).build()
    }.build())

    @Before fun open() {
        db = LibraryDatabase(context, dbName)
        repo = PrompixRepository(context, db, transport)
    }

    @After fun close() {
        db.close()
        context.deleteDatabase(dbName)
    }

    @Test fun creatorScopeUsesSortedDirectoryAndPreservesExplicitOrder() = runBlocking {
        for (kind in listOf(null, "image", "video", "game")) {
            for (search in listOf("", " art ")) {
                repo.creators(q = search, kind = kind)
                val request = requireNotNull(lastCreatorUrl)
                assertEquals(kind, request.queryParameter("kind"))
                assertEquals(search.trim(), request.queryParameter("q"))
                assertEquals(if (kind == null) null else "recommended", request.queryParameter("sort"))
            }
        }
        repo.creators(sort = "count", kind = "image")
        assertEquals("count", requireNotNull(lastCreatorUrl).queryParameter("sort"))
    }

    @Test fun matchedTopicContinuesUnderTheSameFiltersAndExpiresBackToTheOriginalQuery() = runBlocking {
        withContext(Dispatchers.Main) {
            val query = FeedQuery(q = "sky prompts", kind = "image", tag = "ink", recoverTopic = true)
            val model = ExploreModel(repo, context)
            suspend fun fetch(append: Boolean = false) {
                model.fetch(query, append = append)
                withTimeout(5000) { while (model.displayedWall(query).loading) delay(16) }
                assertFalse(model.displayedWall(query).failed)
            }
            fetch()
            assertEquals("sky", model.displayedWall(query).matchedTopic)
            fetch(append = true)
            assertEquals(listOf(workId, "second"), model.displayedWall(query).items.map(Work::id))
            expired = true
            fetch(append = true)
            assertNull(model.displayedWall(query).matchedTopic)
            assertEquals(listOf("fresh"), model.displayedWall(query).items.map(Work::id))
            assertEquals(listOf(query.q, "sky", "sky", query.q), requests.map { it.queryParameter("q") })
            assertEquals(listOf("topic", null, null, "topic"), requests.map { it.queryParameter("recover") })
            assertTrue(requests.all { it.queryParameter("kind") == "image" && it.queryParameter("tag") == "ink" })
        }
    }

    @Test fun recoveryUsesAnOlderLiteralPageOfflineButNeverTheReverse() = runBlocking {
        val literal = FeedQuery(q = "sky picture", kind = "image")
        val flexible = literal.copy(recoverTopic = true)
        repo.feed(literal)
        offline = true
        assertEquals(workId, repo.cachedFeed(flexible)?.items?.single()?.id)
        assertTrue(repo.feed(flexible).offline)
        assertNull(repo.feed(flexible).matchedTopic)
        offline = false
        assertEquals("sky", repo.feed(flexible).matchedTopic)
        val second = flexible.copy(q = "sky prompt")
        repo.feed(second)
        offline = true
        assertEquals("sky", repo.cachedFeed(flexible)?.matchedTopic)
        assertEquals("sky", repo.feed(flexible).matchedTopic)
        assertNull(repo.feed(literal).matchedTopic)
        assertNull(repo.cachedFeed(second.copy(recoverTopic = false)))
    }

    @Test fun homeWaitsForEveryRemovalPageAndFailsClosedAfterAnInterruption() = runBlocking {
        assertFalse(repo.removalsReady.value)
        repo.syncRemovals()
        assertTrue(repo.removalsReady.value)
        offline = true
        try {
            repo.syncRemovals()
            fail("The catalogue is offline")
        } catch (_: IOException) {}
        assertFalse(repo.removalsReady.value)
        offline = false
        removed = true
        repo.syncRemovals()
        assertTrue(repo.removalsReady.value)
        assertTrue(workId in repo.library.first().removed)
    }

    @Test fun quickChangesCoalesceAndRestoreFromTheSavedLanguage() = runBlocking {
        val work = repo.detail(workId)
        val state = SavedStateHandle()
        val fields = FilledTemplate(work.prompt, listOf(Variable("Original", "", "Original", "scene")), emptyMap())
        withContext(Dispatchers.Main) {
            val writer = WriterModel(state)
            writer.open("edit", repo, work, null, "Draft", work.prompt, fields, quick = true)
            writer.fill("Original", "First")
            writer.fill("Original", "Final")
            withTimeout(5000) { while (writer.saving) delay(16) }
            assertFalse(writer.failed)
            assertEquals("Final text", repo.library.first().versions.single().text)
            val restored = WriterModel(state)
            restored.open("edit", repo, work, null, "Draft", "Another language", null, quick = true)
            assertEquals("Final", restored.template?.values?.get("Original"))
            restored.fill("Original", "")
            withTimeout(5000) { while (restored.saving) delay(16) }
            assertEquals(work.prompt, repo.library.first().versions.single().text)
            assertEquals(work.prompt, repo.cachedDetail(work.id, work.revision)?.prompt)
        }
    }

    @Test fun filledFieldsSurviveReopeningAndFreeformEditingClearsThem() = runBlocking {
        val work = repo.detail(workId)
        val template = FilledTemplate("A [subject] in [place]",
            listOf(Variable("[subject]", "Subject", ""), Variable("[place]", "Place", "")),
            mapOf("[subject]" to "bird"))
        val id = repo.saveFilledVersion(work, null, "Bird", template)
        repo.renameVersion(id, "Sketch")
        db.close()
        db = LibraryDatabase(context, dbName)
        repo = PrompixRepository(context, db, transport)
        val reopened = repo.library.first().versions.single()
        assertEquals(template, reopened.template)
        assertEquals("A bird in [place]", reopened.text)
        val revision = template.copy(values = mapOf("[subject]" to "bird", "[place]" to "snow"))
        assertEquals(id, repo.saveFilledVersion(work, id, "Unused name", revision))
        val changed = repo.library.first().versions.single()
        assertEquals("A bird in snow", changed.text)
        assertEquals("Sketch", changed.name)
        assertEquals(revision, changed.template)
        repo.updateVersion(id, "My own sentence")
        val freeform = repo.library.first().versions.single()
        assertNull(freeform.template)
        assertEquals("My own sentence", freeform.text)
        try {
            repo.saveFilledVersion(work, id, "Old field editor", template)
            fail("A stale field editor cannot overwrite a freeform edit")
        } catch (_: IOException) {}
        assertEquals("My own sentence", repo.library.first().versions.single().text)
    }

    @Test fun oldSchemasMigrateWithoutChangingPrivateVersionText() {
        for (version in 1..3) {
            val oldName = "legacy-template-" + UUID.randomUUID() + ".db"
            try {
                context.openOrCreateDatabase(oldName, Context.MODE_PRIVATE, null).use { old ->
                    old.execSQL("CREATE TABLE versions (id TEXT PRIMARY KEY, work TEXT NOT NULL, name TEXT NOT NULL, text TEXT NOT NULL, modified INTEGER NOT NULL)")
                    if (version >= 2) old.execSQL("CREATE TABLE withheld (id TEXT PRIMARY KEY)")
                    old.execSQL("INSERT INTO versions VALUES ('v','work','Title','Private words',1)")
                    if (version == 3) old.execSQL("ALTER TABLE versions ADD COLUMN template_data TEXT")
                    old.version = version
                }
                val upgraded = LibraryDatabase(context, oldName)
                try {
                    val db = upgraded.writableDatabase
                    db.rawQuery("SELECT text,template_data FROM versions WHERE id='v'", null).use {
                        assertTrue(it.moveToFirst())
                        assertEquals("Private words", it.getString(0))
                        assertTrue(it.isNull(1))
                    }
                    assertEquals("withheld", db.one("SELECT name FROM sqlite_master WHERE name='withheld'"))
                    assertEquals(4, db.version)
                    assertEquals("0", db.one("SELECT COUNT(*) FROM copies"))
                } finally { upgraded.close() }
            } finally { context.deleteDatabase(oldName) }
        }
    }

    @Test fun samplesUseTheirOwnCacheAndHonorRemoval() = runBlocking {
        val locale = "zh-Hans"
        val id = "fp-test"
        assertEquals("Green", repo.sampleDetail(id, 0, locale).prompt)
        val sample = repo.sampleDetail(id, 2, locale)
        assertEquals(2, sample.sample)
        assertEquals("Blue", sample.prompt)
        assertTrue(repo.rememberCopy(sample.copy(imageUrl = "file:///synthetic-preview")))
        assertEquals(sample.imageUrl, repo.library.first().copied.single().work.imageUrl)
        assertEquals(2, repo.library.first().copied.single().work.sample)
        offline = true
        assertEquals("Blue", repo.sampleDetail(id, 2, locale).prompt)
        assertEquals("Green", repo.detail(id, locale = locale).prompt)
        offline = false
        removed = true
        try { repo.sampleDetail(id, 2, locale); fail("Removed samples must never fall back to the original") }
        catch (e: ContentUnavailable) { assertEquals(410, e.status) }
        assertTrue(repo.library.first().copied.isEmpty())
        assertTrue(id in repo.library.first().removed)
    }

    @Test fun copiesAreBoundedIndependentAndRecopyMovesToFront() = runBlocking {
        val work = repo.detail(workId)
        repo.save(work)
        for (index in 0..60) repo.rememberCopy(work.copy(id = "copy-$index"))
        val rows = repo.library.first().copied
        assertEquals((60 downTo 1).map { "copy-$it" }, rows.map { it.work.id })
        repo.rememberCopy(work.copy(id = "copy-8"))
        db.close()
        open()
        offline = true
        assertEquals(60, repo.library.first().copied.size)
        assertEquals("copy-8", repo.library.first().copied.first().work.id)
        repo.removeCopy("copy-8")
        assertEquals(59, repo.library.first().copied.size)
        repo.clearCopies()
        assertTrue(repo.library.first().copied.isEmpty())
        assertEquals(workId, repo.library.first().works.single().id)
    }

    @Test fun copiesReferencePrivateVersionsAndRespectVisibility() = runBlocking {
        val artist = Creator("artist", "Test")
        val work = repo.detail(workId).copy(creator = artist)
        val version = repo.createVersion(work, "Private title", "Private words")
        repo.rememberCopy(work, version)
        val entry = repo.library.first().copied.single()
        assertEquals(version, entry.versionId)
        assertEquals(work.title, entry.work.title)
        assertTrue(entry.work.prompt.isEmpty() && entry.work.raw.isEmpty())
        repo.hideCreator(artist, true)
        assertTrue(repo.library.first().copied.isEmpty())
        repo.hideCreator(artist, false)
        repo.dismiss(workId, true)
        assertTrue(repo.library.first().copied.isEmpty())
        repo.dismiss(workId, false)
        repo.deleteVersion(version)
        assertNull(repo.library.first().copied.single().versionId)
        restricted = true
        try { repo.detail(workId); fail("Restricted") } catch (_: ContentUnavailable) {}
        assertTrue(repo.library.first().copied.isEmpty())
        removed = true
        repo.syncRemovals()
        repo.rememberCopy(work)
        assertNull(db.read { one("SELECT id FROM copies") })
    }

    @Test fun invalidCollectionRollsBackImplicitSave() {
        runBlocking {
            val work = repo.detail(workId)
            try {
                repo.setDeckMember("missing-deck", work, true)
                fail("An absent deck must reject the entire transaction")
            } catch (_: SQLiteConstraintException) {}
            assertTrue(repo.library.first().works.isEmpty())
        }
    }

    @Test fun withdrawnFirstWorkRollsBackTheNewCollection() {
        runBlocking {
            val work = repo.detail(workId)
            removed = true
            repo.syncRemovals()
            try {
                repo.createDeck("Ideas", firstWork = work)
                fail("A withdrawn work must not leave an empty collection")
            } catch (e: ContentUnavailable) { assertEquals(410, e.status) }
            assertTrue(repo.library.first().decks.isEmpty())
        }
    }

    @Test fun savedDetailSurvivesRelaunchAndOfflineRemovalWinsEverywhere() {
        runBlocking {
            val query = FeedQuery(kind = "image")
            assertEquals("page-two", repo.feed(query).nextCursor)
            val work = repo.detail(workId)
            repo.createDeck("Ideas", firstWork = work)
            val version = repo.createVersion(work, "My version", "First draft")
            repo.updateVersion(version, "Revision two")
            db.close()
            open()
            offline = true
            val library = repo.library.first()
            assertEquals(workId, library.works.single().id)
            assertEquals(workId, library.decks.single().workIds.single())
            assertEquals("Revision two", library.versions.single().text)
            val page = repo.feed(query)
            assertTrue(page.offline)
            assertNull(page.nextCursor)
            assertEquals(workId, page.items.single().id)
            assertEquals("Original text", repo.detail(workId, revision).prompt)

            offline = false
            removed = true
            repo.syncRemovals()
            repo.syncRemovals()
            offline = true
            val after = repo.library.first()
            assertEquals(setOf(workId), after.removed)
            assertTrue(repo.widgetVisible(mapOf(workId to null)).isEmpty())
            assertTrue(after.works.isEmpty() && after.versions.isEmpty() && after.decks.single().workIds.isEmpty())
            assertNull(repo.cachedFeed(query))
            try {
                repo.detail(workId)
                fail("Takedowns override every offline detail")
            } catch (e: ContentUnavailable) { assertEquals(410, e.status) }
            try {
                repo.save(work)
                fail("A stale detail cannot be re-saved")
            } catch (e: ContentUnavailable) { assertEquals(410, e.status) }
        }
    }

    @Test fun directLinkWithUnknownPresentationDoesNotRevealOriginal() {
        runBlocking {
            omitPresentation = true
            try { repo.detail(workId); fail("Missing audience counts as unknown") }
            catch (e: ContentUnavailable) { assertEquals(404, e.status) }
            assertTrue(repo.widgetVisible(mapOf(workId to null)).isEmpty())
        }
    }

    @Test fun rateLimitIsSharedAcrossRoutesAndPreviousPageRemainsReadable() {
        runBlocking {
            val query = FeedQuery(kind = "image")
            repo.feed(query)
            throttled = true
            assertTrue(repo.feed(query).offline)
            throttled = false
            try { repo.detail(workId); fail("Opening a different screen must observe Retry-After") }
            catch (e: ContentUnavailable) {
                assertEquals(429, e.status)
                assertTrue((e.retryAfterSeconds ?: 0) > 0)
            }
        }
    }

    @Test fun reclassifiedWorkStaysHiddenOfflineUntilItReturnsToPublicFeed() {
        runBlocking {
            val work = repo.detail(workId)
            repo.save(work)
            repo.createVersion(work, "Idea", "Personal revision")
            restricted = true
            try { repo.detail(workId); fail("Restricted detail must not open") }
            catch (e: ContentUnavailable) { assertEquals(404, e.status) }
            offline = true
            assertTrue(repo.library.first().works.isEmpty())
            assertTrue(repo.library.first().versions.isEmpty())
            assertTrue(repo.widgetVisible(mapOf(workId to null)).isEmpty())
            try { repo.detail(workId); fail("Offline fallback must respect the last known presentation") }
            catch (e: ContentUnavailable) { assertEquals(404, e.status) }
            offline = false
            restricted = false
            repo.feed()
            assertEquals("Personal revision", repo.library.first().versions.single().text)
        }
    }

    @Test fun widgetSuppressesLocalCreatorAndDismissedWorks() {
        runBlocking {
            val creator = Creator("fixture-artist", "Test artist")
            val input = mapOf(workId to creator.id)
            assertEquals(setOf(workId), repo.widgetVisible(input))
            repo.hideCreator(creator, true)
            assertTrue(repo.widgetVisible(input).isEmpty())
            repo.hideCreator(creator, false)
            assertEquals(setOf(workId), repo.widgetVisible(input))
            repo.dismiss(workId, true)
            assertTrue(repo.widgetVisible(input).isEmpty())
        }
    }

    @Test fun unsaveKeepsPrivateVersions() {
        runBlocking {
            val work = repo.detail(workId)
            repo.save(work)
            val version = repo.createVersion(work, "Draft", "Keep my text")
            repo.unsave(workId)
            assertTrue(repo.library.first().works.isEmpty())
            assertEquals(version, repo.library.first().versions.single().id)
            repo.deleteVersion(version)
            assertTrue(repo.library.first().versions.isEmpty())
        }
    }
}
