package ai.prompix.android.discover

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import ai.prompix.android.R
import ai.prompix.android.data.FeedTransport
import ai.prompix.android.data.LibraryDatabase
import ai.prompix.android.data.LibraryState
import ai.prompix.android.data.PrompixRepository
import java.util.UUID
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** The bar lies over its pages and the rail stands beside them. Both come and go with their own pages. Neither page may move or change size while one gives way to the other. */
class SectionChangeTest {
    @get:Rule val compose = createComposeRule()

    @Test fun pagesStayStillWhileTheBarComesAndGoes() = staysStill(DpSize(400.dp, 700.dp))

    @Test fun pagesStayStillWhileTheRailComesAndGoes() = staysStill(DpSize(800.dp, 700.dp))

    /** The bar is made while the introduction covers it, and must not go on believing that it is covered. */
    @Test fun theBarAnswersRightAfterTheIntroduction() = gallery(DpSize(400.dp, 700.dp), tour = false) { app ->
        compose.onNodeWithText(app.getString(R.string.discover_start)).performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithText(app.getString(R.string.discover_enter)).fetchSemanticsNodes().isNotEmpty() }
        compose.waitForIdle()
        compose.onNodeWithText(app.getString(interestLabels.values.first())).performScrollTo().performClick()
        compose.onNodeWithText(app.getString(R.string.discover_enter)).performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithText(app.getString(R.string.discover_enter)).fetchSemanticsNodes().isEmpty() }
        compose.onNode(hasText(app.getString(R.string.discover_search)) and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab))
            .performClick().assertIsSelected()
    }

    private fun staysStill(window: DpSize) = gallery(window, tour = true) { app ->
        val home = pages().single()
        compose.mainClock.autoAdvance = false
        compose.onNodeWithContentDescription(app.getString(R.string.discover_settings)).performClick()
        val settings = follow(home, home)
        if (window.width < 720.dp) assertEquals("The bar takes no room from its pages", home, settings)
        else assertTrue("The settings page uses the room of the rail", settings.width > home.width)
        compose.onNodeWithContentDescription(app.getString(R.string.discover_back)).performClick()
        assertEquals(home, follow(settings, home))
    }

    private fun gallery(window: DpSize, tour: Boolean, review: (Context) -> Unit) {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "section-change-" + UUID.randomUUID()
        val prefs = app.getSharedPreferences(name, Context.MODE_PRIVATE)
        assertTrue(prefs.edit().putBoolean("tour", tour).commit())
        val isolated = object : ContextWrapper(app) {
            override fun getApplicationContext(): Context = this
            override fun getSharedPreferences(asked: String, mode: Int): SharedPreferences =
                if (asked == "explore") prefs else super.getSharedPreferences(asked, mode)
        }
        val db = LibraryDatabase(app, name)
        val repository = PrompixRepository(app, db, FeedTransport(OkHttpClient.Builder().addInterceptor { chain ->
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(503).message("Fixture")
                .body("{}".toResponseBody("application/json".toMediaType())).build()
        }.build()))
        try {
            compose.setContent {
                CompositionLocalProvider(LocalContext provides isolated) {
                    MaterialTheme {
                        Box(Modifier.requiredSize(window)) { Explore(repository, LibraryState(), {}, {}) }
                    }
                }
            }
            // The gallery first looks for what the last visit left for it.
            compose.waitUntil(5_000) { compose.onAllNodes(hasClickAction()).fetchSemanticsNodes().isNotEmpty() }
            compose.waitForIdle()
            review(app)
        } finally {
            compose.mainClock.autoAdvance = true
            db.close()
            app.deleteDatabase(name)
            app.deleteSharedPreferences(name)
        }
    }

    /** Advances one change frame by frame, in which [below] must not move at all, and returns the bounds of the page that is left. */
    private fun follow(from: Rect, below: Rect): Rect {
        var arriving: Rect? = null
        var together = 0
        repeat(40) {
            compose.mainClock.advanceTimeByFrame()
            val seen = pages()
            if (seen.size == 2) {
                together++
                assertTrue("The page underneath moved from $below: $seen", below in seen)
                val leaving = seen.firstOrNull { it.sameRoomAs(from) } ?: error("The page that leaves changed from $from: $seen")
                val other = seen.minus(leaving).single()
                assertTrue("The page that arrives changed from $arriving to $other", arriving?.sameRoomAs(other) != false)
                arriving = other
            }
        }
        assertTrue("Both pages are on screen during the change", together > 5)
        val left = pages().single()
        assertTrue("The page settled at $left after arriving at $arriving", left.sameRoomAs(checkNotNull(arriving)))
        return left
    }

    // A page may slide sideways as it arrives or leaves; its size and its height on screen are fixed.
    private fun Rect.sameRoomAs(other: Rect) = top == other.top && bottom == other.bottom && width == other.width

    private fun pages(): List<Rect> = compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange))
        .fetchSemanticsNodes().map(::boundsOf)

    private fun boundsOf(node: SemanticsNode) = Rect(node.positionInRoot, Size(node.size.width.toFloat(), node.size.height.toFloat()))
}
