package ai.prompix.android.letter

import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import ai.prompix.android.ArtworkKey
import ai.prompix.android.ArtworkPlaces
import ai.prompix.android.R
import androidx.compose.ui.graphics.Color as Ink
import ai.prompix.android.data.PaletteColor
import ai.prompix.android.data.Work
import ai.prompix.android.reader.ReaderActions
import ai.prompix.android.reader.ReaderLayout
import ai.prompix.android.reader.ReaderPromptPlaceholder
import ai.prompix.android.reader.ReaderScaffold
import ai.prompix.android.reader.Script
import androidx.test.platform.app.InstrumentationRegistry
import coil3.asImage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class LetterPageTest {
    @get:Rule val compose = createComposeRule()
    private val blue = Work("letter", title = "A quiet harbour", aspectRatio = .75f, palette = listOf(PaletteColor("#1e3cc8", 1.0)),
        prompt = "Words", imageUrl = "android.resource://invalid/letter-page")
    private lateinit var page: LetterPage
    private lateinit var list: LazyListState

    private fun show(work: Work = blue, flight: LetterFlight? = null, fontScale: Float = 1f, ready: Boolean = true) {
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale), LocalLetterFlight provides flight) {
                MaterialTheme {
                    Box(Modifier.size(360.dp, 700.dp).testTag("window")) {
                        page = rememberLetterPage(work, ready)
                        list = rememberLazyListState()
                        GroundColours(page) {
                            ReaderScaffold(list, page, hasArtwork = true, work.title, {}, remember { SnackbarHostState() }, actions = {},
                                bottomBar = { ReaderActions(false, false, true, true, false, {}, {}) }) { insets, sheet ->
                                ReaderLayout(work, list, Modifier.fillMaxSize(), detailReady = true, onRetry = null, page = page.takeIf { sheet },
                                    foot = insets.calculateBottomPadding(), title = { PageText(work.title, Modifier.testTag("title")) }) {
                                    items(30) { PageText("Paragraph $it", Modifier.height(60.dp).testTag("paragraph-$it")) }
                                }
                            }
                        }
                    }
                }
            }
        }
        compose.waitForIdle()
    }

    @Test fun thePageIsPrintedOnAColourOfItsPicture() {
        // Its own address: grounds are remembered by picture, and other tests open this work with a red one.
        show(blue.copy(imageUrl = "android.resource://invalid/unread"))
        val image = compose.onNodeWithTag("window").captureToImage().toPixelMap()
        // Single fibres of the paper and its crease are lighter than the ground; the sheet as a whole is not.
        val column = (image.height * 72 / 100 until image.height * 84 / 100).map { image[image.width - 3, it] }
        fun middle(channel: (Ink) -> Float) = column.map { channel(it) * 255 }.sorted()[column.size / 2]
        assertEquals(37f, middle(Ink::red), 14f); assertEquals(63f, middle(Ink::green), 14f); assertEquals(143f, middle(Ink::blue), 14f)
        assertEquals(0x253f8f, page.ground)
    }

    @Test fun thePaperStaysCleanUnlessTheWordsAreASecondLate() {
        compose.mainClock.autoAdvance = false
        compose.setContent { MaterialTheme { Box(Modifier.size(300.dp, 300.dp).testTag("paper")) { ReaderPromptPlaceholder(Script.Latin) } } }
        fun inks(): Int {
            val image = compose.onNodeWithTag("paper").captureToImage().toPixelMap()
            return (0 until image.height).map { image[image.width / 4, it] }.toSet().size
        }
        compose.mainClock.advanceTimeBy(900)
        assertEquals(1, inks())
        compose.mainClock.advanceTimeBy(500)
        assertTrue(inks() > 1)
    }

    @Test fun aBandOfThePictureStaysOverTheWordsAndTheWordsHoldTheReadingPosition() {
        show()
        val m = requireNotNull(page.measure)
        val title = compose.onNodeWithTag("title").getUnclippedBoundsInRoot()
        assertTrue(with(compose.density) { title.top.toPx() } >= m.fold - 1)
        compose.onNodeWithTag("title").assertIsDisplayed()
        compose.onNodeWithText("Paragraph 12").assertDoesNotExist()
        compose.runOnIdle { list.dispatchRawDelta(m.travel) }
        compose.runOnIdle {
            assertEquals(m.band, page.rest.bottom - page.rest.top, 1f)
            assertEquals(0, list.firstVisibleItemIndex)
        }
        compose.runOnIdle { list.requestScrollToItem(12) }
        compose.waitForIdle()
        // The paragraph the position names is the first one below the band, not one hidden under it.
        val paragraph = compose.onNodeWithTag("paragraph-11").getUnclippedBoundsInRoot()
        assertEquals(m.band, with(compose.density) { paragraph.top.toPx() }, 2f)
    }

    @Test fun theWholeTitleStandsAboveTheButtonsAtALargeSize() {
        show(blue.copy(title = "A quiet harbour in the first light of a long winter morning"), fontScale = 2f)
        val title = compose.onNodeWithTag("title").getUnclippedBoundsInRoot()
        val copy = compose.onNodeWithText(InstrumentationRegistry.getInstrumentation().targetContext.getString(R.string.reader_copy)).getUnclippedBoundsInRoot()
        assertTrue("title $title copy $copy", title.bottom <= copy.top)
    }

    @Test fun aFingerOnThePictureTurnsThePage() {
        show()
        compose.onNodeWithTag("window").performTouchInput {
            down(Offset(centerX, height * .4f)); repeat(12) { moveBy(Offset(0f, -30f)) }; up()
        }
        compose.runOnIdle { assertTrue(list.firstVisibleItemIndex > 0 || list.firstVisibleItemScrollOffset > 100) }
    }

    /** The letters are printed off the main thread, so time has to pass there too. */
    private fun pass(millis: Int) = repeat(millis / 32) { compose.mainClock.advanceTimeBy(32); Thread.sleep(8) }

    @Test fun wordsAreCompleteWhileTheirLettersFlyAndATouchSetsThemAtOnce() {
        val picture = Bitmap.createBitmap(60, 80, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }.asImage()
        val flight = LetterFlight(ArtworkPlaces()).apply { takeOff(ArtworkKey("wall", "letter"), Rect(40f, 700f, 240f, 960f), picture) }
        compose.mainClock.autoAdvance = false
        show(flight = flight)
        // Its own desk would drive it; here it lands at once.
        compose.runOnUiThread { assertTrue(page.wordFlight.busy); flight.end() }
        pass(300)
        compose.onNodeWithText(blue.title).assertExists()
        compose.onNodeWithText("Paragraph 0").assertExists()
        compose.runOnUiThread { assertTrue(page.wordFlight.busy) }
        compose.onNodeWithTag("window").performTouchInput { down(Offset(centerX, height * .8f)); up() }
        compose.mainClock.advanceTimeBy(32)
        compose.runOnUiThread { assertFalse(page.wordFlight.busy) }
    }

    @Test fun wordsLandByThemselvesInAMomentAndNothingIsLeftToDraw() {
        val picture = Bitmap.createBitmap(60, 80, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }.asImage()
        val flight = LetterFlight(ArtworkPlaces()).apply { takeOff(ArtworkKey("wall", "letter"), Rect(40f, 700f, 240f, 960f), picture) }
        compose.mainClock.autoAdvance = false
        show(flight = flight)
        compose.runOnUiThread { flight.end() }
        pass(2_500)
        compose.runOnUiThread { assertFalse(page.wordFlight.busy) }
    }
}
