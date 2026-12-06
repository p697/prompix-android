package ai.prompix.android.reader

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import ai.prompix.android.LocalGalleryBackEnabled
import ai.prompix.android.R
import ai.prompix.android.data.*
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class RelatedWorksTest {
    @get:Rule val compose = createComposeRule()

    @Test fun shortAndEmptyRepliesNeverClampTheBottomOfTheReader() {
        var reply by mutableStateOf<List<Work>?>(null)
        lateinit var list: LazyListState
        compose.setContent {
            MaterialTheme {
                list = rememberLazyListState()
                LazyColumn(Modifier.size(320.dp, 280.dp).testTag("reader"), state = list) {
                    items(12) { Spacer(Modifier.height(40.dp)) }
                    item("related") {
                        RelatedSection(reply.orEmpty(), loading = reply == null, failed = false, hasMore = false,
                            onRetry = {}, onAll = {}, onOpen = {})
                    }
                }
            }
        }
        compose.onNodeWithTag("reader").performScrollToKey("related")
        val heading = compose.onNodeWithTag("related-heading")
        val before = heading.getUnclippedBoundsInRoot()
        val anchor = compose.runOnIdle { list.firstVisibleItemIndex to list.firstVisibleItemScrollOffset }
        for (count in 0..2) {
            compose.runOnIdle { reply = List(count) { Work(id = "sparse-$it", title = "Sparse $it") } }
            assertEquals(before, heading.getUnclippedBoundsInRoot())
            assertEquals(anchor, compose.runOnIdle { list.firstVisibleItemIndex to list.firstVisibleItemScrollOffset })
            if (count == 0) compose.onNodeWithTag("related-preview").assertDoesNotExist()
            else compose.onNodeWithTag("related-preview").assertExists()
        }
    }

    @Test fun delayedResultsKeepTheirHeadingAndSecondPageReturnsToItsCard() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "related-reader-" + UUID.randomUUID()
        val db = LibraryDatabase(context, name)
        val allow = CountDownLatch(1)
        val allowNext = CountDownLatch(1)
        val cursors = CopyOnWriteArrayList<String>()
        val revision = "b".repeat(64)
        fun title(i: Int) = if (i == 2) "A work with a long enough title to wrap across several lines" else "Study $i"
        fun response(start: Int): String {
            val items = JSONArray()
            for (i in start until start + 12) {
                val media = JSONObject().put("aspectRatio", listOf(.67, 1.78, .75, 1.0)[i % 4])
                items.put(JSONObject().put("id", "work-$i").put("revision", revision)
                    .put("title", title(i)).put("kind", "image").put("media", media))
            }
            return JSONObject().put("schemaVersion", 3).put("release", "feed-$revision").put("items", items)
                .put("nextCursor", if (start == 0) "next" else JSONObject.NULL).toString()
        }
        val transport = FeedTransport(OkHttpClient.Builder().addInterceptor { chain ->
            val cursor = chain.request().url.queryParameter("cursor")
            cursors += cursor ?: "opening"
            check((if (cursor == null) allow else allowNext).await(20, TimeUnit.SECONDS))
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("Fixture")
                .body(response(if (cursor == null) 0 else 12).toResponseBody("application/json".toMediaType())).build()
        }.build())
        val repo = PrompixRepository(context, db, transport)
        val library = LibraryState(missingRevisions = mapOf("work-0" to revision), removed = setOf("work-1"))
        var keepOutgoing by mutableStateOf(true)
        try {
            compose.setContent {
                MaterialTheme {
                    var reading by remember { mutableStateOf(false) }
                    val visits = rememberSaveableStateHolder()
                    Box {
                        if (!reading || keepOutgoing) visits.SaveableStateProvider("reader") {
                            CompositionLocalProvider(LocalGalleryBackEnabled provides !reading) {
                                Box(Modifier.width(320.dp)) {
                                    RelatedWorks("work-3", FeedQuery(like = "work-3", locale = "en"), repo, library) { reading = true }
                                }
                            }
                        }
                        if (reading) TextButton(onClick = { keepOutgoing = true; reading = false }) { Text("Back to related works") }
                    }
                }
            }
            val preview = compose.onNodeWithTag("related-preview")
            val heading = compose.onNodeWithTag("related-heading")
            val initialHeading = heading.getUnclippedBoundsInRoot()
            preview.assertDoesNotExist()
            allow.countDown()
            compose.waitUntil(5_000) { compose.onAllNodesWithText(title(2)).fetchSemanticsNodes().isNotEmpty() }
            assertEquals(initialHeading, heading.getUnclippedBoundsInRoot())
            compose.onNodeWithText(title(0)).assertDoesNotExist()
            compose.onNodeWithText(title(1)).assertDoesNotExist()
            compose.onNodeWithText(title(3)).assertDoesNotExist()
            val longTitle = compose.onNodeWithText(title(2))
            val original = longTitle.getUnclippedBoundsInRoot()
            val settledPlate = preview.getUnclippedBoundsInRoot()
            longTitle.performClick()
            compose.runOnIdle { keepOutgoing = false }
            compose.onNodeWithText("Back to related works").performClick()
            assertEquals(original, longTitle.getUnclippedBoundsInRoot())
            assertEquals(settledPlate, preview.getUnclippedBoundsInRoot())

            compose.onNodeWithText(context.getString(R.string.gallery_show_all)).performClick()
            val sheet = hasAnyAncestor(hasTestTag("related-catalogue"))
            val grid = compose.onNode(hasScrollAction() and sheet)
            grid.performScrollToKey("catalogue-footer")
            compose.onNode(hasText(context.getString(R.string.reader_more)) and sheet).performClick()
            compose.waitUntil(5_000) { "next" in cursors }
            val progress = sheet and SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo)
            compose.onNode(progress).assertExists()
            allowNext.countDown()
            compose.waitUntil(5_000) { compose.onAllNodes(progress).fetchSemanticsNodes().isEmpty() }
            grid.performScrollToKey("work-19")
            val selected = compose.onNode(hasText(title(19)) and sheet)
            val atSelection = selected.getUnclippedBoundsInRoot()
            val sheetTop = compose.onNodeWithTag("related-catalogue").getUnclippedBoundsInRoot().top
            selected.performClick()
            compose.onNodeWithTag("related-catalogue").assertDoesNotExist()
            // Mirror NavDisplay: first deactivate the outgoing reader, then dispose its composition.
            compose.runOnIdle { keepOutgoing = false }
            compose.waitForIdle()
            compose.mainClock.autoAdvance = false
            try {
                compose.onNodeWithText("Back to related works").performClick()
                // The dialog has a separate Android composition. Inspect the very first frame
                // exposing its nodes, without advancing through any sheet animation.
                for (frame in 1..4) {
                    compose.mainClock.advanceTimeByFrame()
                    if (compose.onAllNodesWithTag("related-catalogue").fetchSemanticsNodes().isNotEmpty()) break
                }
                val returnedSheet = compose.onNodeWithTag("related-catalogue")
                assertEquals("Restored sheet must start expanded", sheetTop, returnedSheet.getUnclippedBoundsInRoot().top)
                assertEquals("First returned artwork frame", atSelection, selected.getUnclippedBoundsInRoot())
                compose.mainClock.advanceTimeBy(300)
                assertEquals("Settled artwork frame", atSelection, selected.getUnclippedBoundsInRoot())
            } finally { compose.mainClock.autoAdvance = true }
            assertEquals(listOf("opening", "next"), cursors.toList())
            assertTrue(atSelection.right - atSelection.left > 48.dp && atSelection.bottom - atSelection.top > 48.dp)
        } finally {
            allow.countDown()
            allowNext.countDown()
            db.close()
            context.deleteDatabase(name)
        }
    }
}
