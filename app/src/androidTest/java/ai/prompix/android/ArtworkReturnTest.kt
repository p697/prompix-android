package ai.prompix.android

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.ui.NavDisplay
import androidx.navigationevent.NavigationEvent
import androidx.navigationevent.NavigationEventInput
import ai.prompix.android.data.Work
import ai.prompix.android.letter.GroundColours
import ai.prompix.android.letter.LetterDesk
import ai.prompix.android.letter.PageText
import ai.prompix.android.letter.rememberLetterPage
import ai.prompix.android.reader.ReaderLayout
import ai.prompix.android.reader.ReaderScaffold
import coil3.asImage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** A card, the sheet that unfolds from it, and the way back, with the app's own desk, page and layout. */
class ArtworkReturnTest {
    @get:Rule val compose = createComposeRule()

    private class Gesture : NavigationEventInput() {
        fun start(edge: Int) = dispatchOnBackStarted(NavigationEvent(swipeEdge = edge))
        fun drag(edge: Int) = dispatchOnBackProgressed(NavigationEvent(swipeEdge = edge, progress = .55f))
        fun cancel() = dispatchOnBackCancelled()
        fun commit() = dispatchOnBackCompleted()
    }

    private val gesture = Gesture()
    private var pops = 0
    private lateinit var gallery: LazyListState
    private lateinit var desk: LetterDesk

    @Composable private fun Page(id: String) {
        val work = remember(id) { Work(id = id, title = "Title of $id", imageUrl = "android.resource://invalid/0", aspectRatio = .75f, prompt = "Words") }
        val page = rememberLetterPage(work, ready = true)
        val list = rememberLazyListState()
        GroundColours(page) {
            ReaderScaffold(list, page, hasArtwork = true, work.title, { desk.close(id) }, remember { SnackbarHostState() }, actions = {}, bottomBar = {}) { _, sheet ->
                ReaderLayout(work, list, Modifier.fillMaxSize().testTag("reader"), detailReady = true, onRetry = null, page = page.takeIf { sheet },
                    title = { PageText(work.title) }) {
                    items(20) { PageText("Paragraph $it", Modifier.height(40.dp)) }
                }
            }
        }
    }

    private fun show() {
        compose.setContent {
            val activity = LocalActivity.current as ComponentActivity
            DisposableEffect(activity) {
                activity.navigationEventDispatcher.addInput(gesture)
                onDispose { activity.navigationEventDispatcher.removeInput(gesture) }
            }
            var stack by remember { mutableStateOf(listOf("gallery")) }
            desk = remember { LetterDesk { pops++; stack = stack.dropLast(1) } }
            val anchor = remember { ArtworkAnchor() }
            val poster = remember { Bitmap.createBitmap(30, 40, Bitmap.Config.ARGB_8888).asImage() }
            MaterialTheme {
                Box(Modifier.size(360.dp, 640.dp)) {
                    NavDisplay(backStack = stack, onBack = {}, sceneStrategy = remember { GalleryLayout(false, desk) },
                        entryProvider = { route -> NavEntry(route) {
                            CompositionLocalProvider(LocalArtworkNavigation provides ArtworkNavigation(route, "gallery", desk.posters, desk.places) { id, action ->
                                anchor.open(route, id, action)
                            }) {
                                if (route == "gallery") {
                                    gallery = rememberLazyListState()
                                    LazyColumn(Modifier.fillMaxSize().testTag("gallery"), state = gallery) {
                                        items(80, key = { it }) { index ->
                                            val id = "work-$index"
                                            val open = artworkOpen(id, poster) {
                                                desk.open(id, ArtworkKey(route, id).takeIf { anchor.matches(route, id) })
                                                stack = stack + id
                                            }
                                            Box(Modifier.fillMaxWidth().height(120.dp).workArtworkSource(id, poster)
                                                .background(Color.Blue).testTag(id).clickable(onClick = open)) { Text("Card $index") }
                                        }
                                    }
                                } else Page(route)
                            }
                        } })
                }
            }
        }
        compose.onNodeWithTag("gallery").performScrollToIndex(24)
    }

    @Test fun cancelledBackKeepsReaderAndCommittedBackRestoresOriginalArtwork() {
        show()
        val position = compose.runOnIdle { gallery.firstVisibleItemIndex to gallery.firstVisibleItemScrollOffset }
        compose.onNodeWithTag("work-24").performClick()
        compose.onNodeWithTag("reader").assertIsDisplayed()
        // The wall stays laid out under the page, but nobody can meet it there.
        compose.onNodeWithTag("work-24").assertDoesNotExist()
        for (edge in listOf(NavigationEvent.EDGE_LEFT, NavigationEvent.EDGE_RIGHT)) {
            compose.runOnIdle { gesture.start(edge) }
            compose.runOnIdle { gesture.drag(edge) }
            compose.runOnIdle { assertTrue(desk.flight("work-24").folding && desk.places.isAway(ArtworkKey("gallery", "work-24"))) }
            compose.onNodeWithTag("work-24").assertExists()
            compose.runOnIdle { gesture.cancel() }
            compose.onNodeWithTag("reader").assertIsDisplayed()
            compose.runOnIdle { assertEquals(0, pops); assertFalse(desk.flight("work-24").up) }
        }
        compose.runOnIdle { gesture.start(NavigationEvent.EDGE_LEFT) }
        compose.runOnIdle { gesture.drag(NavigationEvent.EDGE_LEFT) }
        compose.runOnIdle { gesture.commit() }
        compose.onNodeWithTag("work-24").assertIsDisplayed()
        compose.onNodeWithTag("reader").assertDoesNotExist()
        compose.runOnIdle {
            assertEquals(1, pops)
            assertFalse(desk.places.isAway(ArtworkKey("gallery", "work-24")))
            assertEquals(position, gallery.firstVisibleItemIndex to gallery.firstVisibleItemScrollOffset)
        }
    }

    @Test fun theWordsAreWholeFromTheFirstFrameAndGoingBackMayInterruptThem() {
        show()
        compose.mainClock.autoAdvance = false
        compose.onNodeWithTag("work-25").performClick()
        compose.mainClock.advanceTimeByFrame(); compose.mainClock.advanceTimeByFrame(); compose.mainClock.advanceTimeByFrame()
        compose.onNodeWithText("Title of work-25").assertExists()
        compose.runOnUiThread { assertTrue(desk.flight("work-25").folding) }
        compose.mainClock.advanceTimeBy(200)
        compose.runOnUiThread { desk.close("work-25") }
        compose.mainClock.autoAdvance = true
        compose.onNodeWithTag("work-25").assertIsDisplayed()
        compose.runOnIdle { assertEquals(1, pops) }
    }

    @Test fun goingBackTwiceEndsTheFirstReturnAtOnce() {
        show()
        compose.onNodeWithTag("work-24").performClick()
        compose.onNodeWithTag("reader").assertIsDisplayed()
        compose.mainClock.autoAdvance = false
        compose.runOnUiThread { desk.close("work-24") }
        compose.mainClock.advanceTimeBy(64)
        compose.runOnUiThread { assertEquals(0, pops); desk.close("work-24"); assertEquals(1, pops) }
        compose.mainClock.autoAdvance = true
        compose.onNodeWithTag("work-24").assertIsDisplayed()
    }

    @Test fun aPageOpenedWithoutItsCardFadesInAndStillFoldsAway() {
        show()
        compose.runOnIdle { desk.folds = false }
        compose.onNodeWithTag("work-24").performClick()
        compose.onNodeWithTag("reader").assertIsDisplayed()
        compose.runOnIdle {
            assertFalse(desk.places.isAway(ArtworkKey("gallery", "work-24")))
            desk.folds = true
            desk.close("work-24")
        }
        compose.onNodeWithTag("work-24").assertIsDisplayed()
        compose.runOnIdle { assertEquals(1, pops) }
    }
}
