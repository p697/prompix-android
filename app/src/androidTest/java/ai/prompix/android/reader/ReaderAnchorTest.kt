package ai.prompix.android.reader

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import ai.prompix.android.R
import ai.prompix.android.data.Work
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ReaderAnchorTest {
    @get:Rule val compose = createComposeRule()
    private val stub = Work(id = "study")
    private val full = stub.copy(title = "Study", prompt = "Study the horizon.", videoUrl = "https://example.invalid/video.mp4")
    private val work = mutableStateOf(stub)
    private lateinit var list: LazyListState

    private fun show(initial: Work = stub, restoredIndex: Int = 0) {
        work.value = initial
        compose.setContent {
            list = rememberLazyListState(initialFirstVisibleItemIndex = restoredIndex)
            MaterialTheme {
                ReaderLayout(work.value, list, Modifier.size(320.dp, 420.dp), work.value.prompt.isNotBlank(),
                    onRetry = null, title = { Text(work.value.title) }) {
                    items(28, key = { "paragraph-$it" }) { Text("Paragraph $it", Modifier.height(60.dp)) }
                }
            }
        }
    }

    @Test fun coldLinkShowsCoverWhenDetailArrives() {
        show()
        compose.onNodeWithText("Paragraph 0").assertDoesNotExist()
        compose.runOnIdle { work.value = full }
        val play = InstrumentationRegistry.getInstrumentation().targetContext.getString(R.string.reader_play)
        compose.onNodeWithContentDescription(play, useUnmergedTree = true).assertIsDisplayed()
        compose.runOnIdle {
            assertEquals(0, list.firstVisibleItemIndex)
            assertEquals(0, list.firstVisibleItemScrollOffset)
        }
    }

    @Test fun shortPortraitReaderShowsPromptBelowTheArtwork() {
        val portrait = full.copy(title = "A drummer on the neon-lit stage", aspectRatio = 3f / 4f)
        compose.setContent {
            val density = Density(LocalDensity.current.density, 1f)
            CompositionLocalProvider(LocalDensity provides density) {
                MaterialTheme {
                    // The fixed bottom actions and system bars have already been deducted from this viewport.
                    ReaderLayout(portrait, rememberLazyListState(), Modifier.size(375.dp, 500.dp).testTag("viewport"),
                        detailReady = true, onRetry = null, title = {
                            Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("Image model · 3:4", Modifier.height(48.dp))
                                Text(portrait.title, style = MaterialTheme.typography.headlineMedium, minLines = 2)
                            }
                        }) {
                        item {
                            Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("Prompt · English", Modifier.height(48.dp))
                                Text("First complete line.\nSecond complete line.", Modifier.testTag("prompt"),
                                    style = MaterialTheme.typography.bodyLarge)
                            }
                        }
                    }
                }
            }
        }
        val viewport = compose.onNodeWithTag("viewport").getUnclippedBoundsInRoot()
        val cover = compose.onNode(hasClickAction()).getUnclippedBoundsInRoot()
        val prompt = compose.onNodeWithTag("prompt").getUnclippedBoundsInRoot()
        assertTrue(cover.bottom - cover.top <= (viewport.bottom - viewport.top) * .48f + 1.dp)
        assertTrue(prompt.bottom <= viewport.bottom + 1.dp)
    }

    @Test fun overlayToolbarKeepsTheViewportFixedAsItsTitleAppears() {
        compose.setContent {
            val font = Density(LocalDensity.current.density, 1f)
            CompositionLocalProvider(LocalDensity provides font) {
                val state = rememberLazyListState()
                Box(Modifier.size(280.dp, 480.dp).testTag("window")) {
                    ReaderScaffold(state, with(font) { 160.dp.roundToPx() }, true, "Toolbar title", {},
                        remember { SnackbarHostState() }, actions = {}, bottomBar = {}) { insets ->
                        LazyColumn(Modifier.fillMaxSize().padding(insets).testTag("reader-list"), state = state) {
                            item("heading") { Text("Work", Modifier.height(220.dp)) }
                            items(15) { Text("Paragraph $it", Modifier.height(60.dp)) }
                        }
                    }
                }
            }
        }
        val top = compose.onNodeWithTag("window").getUnclippedBoundsInRoot().top
        compose.onNodeWithText("Toolbar title").assertDoesNotExist()
        assertEquals(top, compose.onNodeWithTag("reader-list").getUnclippedBoundsInRoot().top)
        compose.onNodeWithTag("reader-list").performScrollToIndex(5)
        compose.onNodeWithText("Toolbar title").assertIsDisplayed()
        assertEquals(top, compose.onNodeWithTag("reader-list").getUnclippedBoundsInRoot().top)
    }

    @Test fun arrivingCoverPreservesScrolledParagraph() {
        show(initial = stub.copy(title = "Study"))
        compose.onNode(hasScrollAction()).performScrollToIndex(8)
        compose.runOnIdle { work.value = full }
        compose.runOnIdle { assertEquals("paragraph-7", list.layoutInfo.visibleItemsInfo.first().key) }
    }

    @Test fun restoringDeepLinkWaitsForContentBeforeMeasuringScroll() {
        show(restoredIndex = 8)
        compose.onNodeWithText("Paragraph 0").assertDoesNotExist()
        compose.runOnIdle { work.value = full }
        compose.runOnIdle { assertEquals("paragraph-7", list.layoutInfo.visibleItemsInfo.first().key) }
    }
}
