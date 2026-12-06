package ai.prompix.android.reader

import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import ai.prompix.android.R
import ai.prompix.android.data.Work
import org.junit.Assert.assertEquals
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
