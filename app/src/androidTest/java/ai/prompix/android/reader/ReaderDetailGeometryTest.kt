package ai.prompix.android.reader

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import ai.prompix.android.R
import ai.prompix.android.data.FeedTransport
import ai.prompix.android.data.LibraryDatabase
import ai.prompix.android.data.LibraryState
import ai.prompix.android.data.PrompixRepository
import ai.prompix.android.data.Work
import ai.prompix.android.data.contentLocale
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class ReaderDetailGeometryTest {
    @get:Rule val compose = createComposeRule()
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val name = "reader-geometry-" + UUID.randomUUID()
    private val db = LibraryDatabase(context, name)
    private val requestStarted = CountDownLatch(1)
    private val respond = CountDownLatch(1)
    private val revision = "a".repeat(64)
    private val seed = Work("test-geometry", revision = revision, title = "A portrait",
        imageUrl = "android.resource://${context.packageName}/${R.drawable.studio_drummer}", aspectRatio = .75f)
    private val prompt = "An original, synthetic prompt for this test."
    private val resolved = AtomicReference<ReaderSnapshot?>()
    private val revisions = CopyOnWriteArrayList<String?>()

    @After fun close() {
        respond.countDown()
        db.close()
        context.deleteDatabase(name)
    }

    private fun repository(title: String): PrompixRepository {
        val transport = FeedTransport(OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val body = JSONObject().put("schemaVersion", 3)
            if (request.url.encodedPath.startsWith("/v3/contents/")) {
                revisions.add(request.url.queryParameter("revision"))
                requestStarted.countDown()
                check(respond.await(20, TimeUnit.SECONDS))
                val item = JSONObject().put("id", seed.id).put("kind", "image").put("presentation", "general")
                    .put("title", title).put("prompt", prompt).put("model", "Image model")
                    .put("generation", JSONObject().put("outputAspect", "16:9"))
                    .put("media", JSONObject().put("aspectRatio", 2.2))
                body.put("revision", revision).put("item", item).put("availableLanguages", JSONArray())
            } else {
                body.put("release", "feed-" + revision).put("items", JSONArray()).put("nextCursor", JSONObject.NULL)
            }
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("Fixture")
                .body(body.toString().toResponseBody("application/json".toMediaType())).build()
        }.build())
        return PrompixRepository(context, db, transport)
    }

    private fun show(title: String, previous: ReaderSnapshot? = null) {
        val repo = repository(title)
        compose.setContent {
            MaterialTheme {
                Box(Modifier.size(360.dp, 620.dp).testTag("reader-window")) {
                    Reader(seed, repo, LibraryState(), {}, {}, initialDetail = previous, onResolved = resolved::set)
                }
            }
        }
        assertTrue("The real reader requested its detail", requestStarted.await(8, TimeUnit.SECONDS))
    }

    @Test fun aCopyAskedForBeforeThePromptIsMadeWhenItArrives() {
        show(seed.title)
        compose.onNodeWithText(context.getString(R.string.reader_copy)).performClick()
        compose.waitForIdle()
        compose.onNodeWithText(context.getString(R.string.reader_copied)).assertDoesNotExist()
        respond.countDown()
        compose.waitUntil(5_000) { compose.onAllNodesWithText(context.getString(R.string.reader_copied)).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun verifyArrival(title: String) {
        show(title)
        val copy = compose.onNodeWithText(context.getString(R.string.reader_copy))
        val label = context.getString(R.string.reader_prompt)
        copy.assertIsEnabled()
        val button = copy.getUnclippedBoundsInRoot()
        val firstCover = compose.onNodeWithContentDescription(seed.title, useUnmergedTree = true).getUnclippedBoundsInRoot()
        val firstTitle = compose.onNodeWithText(seed.title).getUnclippedBoundsInRoot()
        val firstPrompt = compose.onNodeWithText(label).getUnclippedBoundsInRoot()
        val edit = compose.onNodeWithContentDescription(context.getString(R.string.reader_write))
        val window = compose.onNodeWithTag("reader-window")
        val before = "window=${window.getUnclippedBoundsInRoot()} write=${edit.getUnclippedBoundsInRoot()} copy=$button title=$firstTitle prompt=$firstPrompt"
        respond.countDown()
        compose.waitUntil(5_000) { resolved.get() != null }
        compose.waitForIdle()
        copy.assertIsEnabled()
        val after = "window=${window.getUnclippedBoundsInRoot()} write=${edit.getUnclippedBoundsInRoot()} copy=${copy.getUnclippedBoundsInRoot()} title=${compose.onNodeWithText(title).getUnclippedBoundsInRoot()}"
        assertEquals("Before $before; after $after", button, copy.getUnclippedBoundsInRoot())
        assertEquals("Before $before; after $after", firstCover,
            compose.onNodeWithContentDescription(title, useUnmergedTree = true).getUnclippedBoundsInRoot())
        assertEquals(firstTitle.top, compose.onNodeWithText(title).getUnclippedBoundsInRoot().top)
        if (title == seed.title) assertEquals(firstPrompt, compose.onNodeWithText(label).getUnclippedBoundsInRoot())
        assertEquals(prompt, resolved.get()?.work?.prompt)
    }

    @Test fun delayedNewAspectAndMetadataKeepCoverTitleAndCopyAligned() = verifyArrival(seed.title)

    @Test fun aLongerTranslatedTitleWrapsBelowTheOriginalCover() =
        verifyArrival("A portrait against tall windows in the evening light of a quiet studio")

    @Test fun restoredRouteWithoutItsCardKeepsTheOriginalRevisionAndCover() {
        val restoration = StateRestorationTester(compose)
        val repo = repository(seed.title)
        var card: Work = seed
        var restoredLibrary = LibraryState()
        restoration.setContent {
            MaterialTheme {
                Box(Modifier.size(360.dp, 620.dp).testTag("reader-window")) {
                    Reader(card, repo, restoredLibrary, {}, {}, onResolved = resolved::set)
                }
            }
        }
        assertTrue(requestStarted.await(8, TimeUnit.SECONDS))
        val before = compose.onNodeWithContentDescription(seed.title, useUnmergedTree = true).getUnclippedBoundsInRoot()
        respond.countDown()
        compose.waitUntil(5_000) { resolved.get() != null }
        // A real process restart drops the activity ViewModel's work, detail and bitmap maps.
        val saved = requireNotNull(resolved.get()).work.copy(imageUrl = seed.imageUrl)
        card = Work(seed.id)
        resolved.set(null)
        restoredLibrary = LibraryState(works = listOf(saved))
        restoration.emulateSavedInstanceStateRestore()
        compose.waitUntil(5_000) { revisions.size >= 2 && resolved.get() != null }
        assertEquals(listOf(revision, revision), revisions.toList())
        assertEquals(before, compose.onNodeWithContentDescription(seed.title, useUnmergedTree = true).getUnclippedBoundsInRoot())
        compose.onNodeWithText(context.getString(R.string.reader_copy)).assertIsEnabled()
    }

    @Test fun revisitingWorkCanUseResolvedContentBeforeCacheOrNetwork() {
        val full = seed.copy(prompt = prompt, locale = "original")
        val requested = contentLocale(context.resources.configuration.locales[0])
        show(seed.title, ReaderSnapshot(requested, full))
        compose.onNodeWithText(context.getString(R.string.reader_copy)).assertIsEnabled()
        compose.onNodeWithText(prompt).assertExists()
        assertTrue(compose.onAllNodesWithText(context.getString(R.string.reader_retry_load)).fetchSemanticsNodes().isEmpty())
        respond.countDown()
        compose.waitUntil(5_000) { resolved.get() != null }
    }
}
