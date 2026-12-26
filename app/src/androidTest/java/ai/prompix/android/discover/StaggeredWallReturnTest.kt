package ai.prompix.android.discover

import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import ai.prompix.android.data.*
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.time.LocalDate

class StaggeredWallReturnTest {
    @get:Rule val compose = createComposeRule()
    private val first = (0 until 60).map { index ->
        Work("fixture-$index", title = "Study $index",
            aspectRatio = listOf(.75f, 1.5f, .9f, 1.2f, .65f)[index % 5],
            excerpt = if (index % 4 == 0) "A short paper study." else "")
    }
    private val query = FeedQuery(sort = "recommended", seed = "1".repeat(32))
    private val day = LocalDate.now().toString()
    private val deferredIssue = CompletableDeferred<Issue>()
    private val deferredDirectory = CompletableDeferred<Browse>()
    private val edition = Issue(day, "Daily", first.take(6), 1)
    private val uses = listOf("portrait", "film", "fashion").map { Facet(it, it, 1, null) }
    private lateinit var model: ExploreModel
    private var visits = 0
    private var visibleAtOpen = emptySet<String>()
    private lateinit var repository: PrompixRepository

    private fun launch(restoration: StateRestorationTester? = null) {
        repository = PrompixRepository(InstrumentationRegistry.getInstrumentation().targetContext)
        model = ExploreModel(repository, InstrumentationRegistry.getInstrumentation().targetContext)
        model.walls[query] = Wall(items = first, ready = true, window = RecommendationWindow(model.recommendations.changes.value))
        val screen: @Composable () -> Unit = {
            val memory = rememberSaveable(saver = GalleryWallMemory.Saver) { GalleryWallMemory() }
            val originalDensity = LocalDensity.current
            val holder = rememberSaveableStateHolder()
            var open by rememberSaveable { mutableStateOf<String?>(null) }
            CompositionLocalProvider(LocalGalleryWallMemory provides memory,
                LocalDensity provides Density(originalDensity.density, 1f)) {
                MaterialTheme {
                    Box(Modifier.width(320.dp).height(486.dp).testTag("viewport")) {
                        if (open == null) holder.SaveableStateProvider("gallery") {
                            val library = LibraryState()
                            val browse = resource("uses", cache = model.directories) { deferredDirectory.await() }.value
                            val issue = resource(day, cache = model.issues) { deferredIssue.await() }.value
                            val extras = model.displayedHome(query, WallExtras.Home(day, GalleryVisibility(library),
                                browse?.uses.orEmpty(), browse != null, issue))
                            RemoteWall(model, repository, query, library, { work ->
                                model.recommendations.record(work, LocalAction.OPENED)
                                visits++
                                val info = requireNotNull(memory.sourceGrid).layoutInfo
                                visibleAtOpen = info.visibleItemsInfo.filter {
                                    it.offset.y < info.viewportEndOffset && it.offset.y + it.size.height > info.viewportStartOffset
                                }.mapNotNull { node ->
                                    val key = (node.key as? String)?.removePrefix("work-")
                                    first.firstOrNull { it.id == key }?.title
                                }.toSet()
                                open = work.title
                            }, {}, lead = extras.issue?.let { value -> { IssueContactSheet(value, library) {} } },
                                extras = extras, header = {
                                    if (extras.tools) HomeUses(extras.uses, { _, _ -> }, {})
                                })
                        } else TextButton(onClick = { open = null }, modifier = Modifier.testTag("back")) {
                            Text(open.orEmpty())
                        }
                    }
                }
            }
        }
        if (restoration != null) restoration.setContent(screen) else compose.setContent(screen)
    }

    private fun completeHeader() {
        deferredIssue.complete(edition)
        deferredDirectory.complete(Browse(uses, emptyList(), emptyList(), emptyList()))
    }

    private fun positions(): Map<String, Rect> {
        val viewport = compose.onNodeWithTag("viewport").fetchSemanticsNode().boundsInRoot
        return compose.onAllNodes(hasClickAction() and hasText("Study ", substring = true)).fetchSemanticsNodes()
            .mapNotNull { node ->
                val title = node.config[SemanticsProperties.Text].firstOrNull { it.text.startsWith("Study ") }?.text
                val bounds = node.boundsInRoot
                if (title != null && bounds.width > 0 && bounds.height > 0 &&
                    bounds.top >= viewport.top && bounds.bottom <= viewport.bottom) title to bounds else null
            }.toMap()
    }

    private fun checkReturn(previous: Map<String, Rect>) {
        val viewport = compose.onNodeWithTag("viewport").fetchSemanticsNode().boundsInRoot
        val left = previous.filterValues { it.center.x < viewport.center.x }
        val right = previous.filterValues { it.center.x > viewport.center.x }
        assertTrue("Both staggered lanes must be visible", left.isNotEmpty() && right.isNotEmpty())
        assertTrue("Check the tapped card and its neighbours", previous.size >= 3)
        compose.onNodeWithText(right.maxBy { it.value.height }.key).performClick()
        compose.onNodeWithTag("back").assertIsDisplayed()
        val measured = previous.filterKeys(visibleAtOpen::contains)
        assertTrue("At least three measured neighbours", measured.size >= 3)
        compose.runOnIdle {
            // A different first page can finish while the source has no composition.
            model.walls[query] = Wall(items = first.reversed(), ready = true)
            completeHeader()
        }
        compose.mainClock.autoAdvance = false
        try {
            compose.onNodeWithTag("back").performClick()
            compose.mainClock.advanceTimeByFrame()
            assertEquals("First return measure", measured, positions().filterKeys(visibleAtOpen::contains))
            compose.mainClock.advanceTimeBy(400)
            assertEquals("After header and images settle", measured, positions().filterKeys(visibleAtOpen::contains))
        } finally { compose.mainClock.autoAdvance = true }
        assertEquals(1, visits)
    }

    @Test fun middleReturnKeepsBothLanesWithAnIssueAndBrowseRow() {
        completeHeader()
        launch()
        compose.onNodeWithTag("home-uses").assertIsDisplayed()
        compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)).performScrollToIndex(24)
        val previous = positions()
        assertFalse(previous.containsKey("Study 0"))
        checkReturn(previous)
    }

    @Test fun processRestorationWaitsForTheSecondPageBeforeMeasuringTheSavedGrid() {
        completeHeader()
        val restoration = StateRestorationTester(compose)
        launch(restoration)
        compose.onNodeWithTag("home-uses").assertIsDisplayed()
        compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)).performScrollToIndex(44)
        val before = positions()
        val viewport = compose.onNodeWithTag("viewport").fetchSemanticsNode().boundsInRoot
        val source = before.filterValues { it.center.x > viewport.center.x }.maxBy { it.value.height }.key
        compose.onNodeWithText(source).performClick()
        compose.onNodeWithTag("back").assertIsDisplayed()
        val measured = before.filterKeys(visibleAtOpen::contains)
        assertTrue(measured.size >= 3 && source in measured)
        restoration.emulateSavedInstanceStateRestore()
        compose.onNodeWithTag("back").assertIsDisplayed()
        // A fresh ViewModel has no session pages or retained LazyStaggeredGridState. Hold I/O at the skeleton.
        compose.runOnIdle {
            model = ExploreModel(repository, InstrumentationRegistry.getInstrumentation().targetContext)
            model.walls[query] = Wall(loading = true)
        }
        compose.onNodeWithTag("back").performClick()
        compose.onNodeWithText(source).assertDoesNotExist()
        compose.runOnIdle { model.walls[query] = Wall(items = first, ready = true) }
        compose.onNodeWithText(source).assertIsDisplayed()
        assertEquals(measured, positions().filterKeys(visibleAtOpen::contains))
    }

    @Test fun lateIssueAndRecommendationDoNotMoveAnAlreadyOpenedRightColumnCard() {
        launch()
        compose.onNodeWithTag("home-uses").assertDoesNotExist()
        checkReturn(positions())
        compose.runOnIdle { model.releaseReturn(query) }
        compose.onNodeWithTag("home-uses").assertIsDisplayed()
        assertTrue("A new session can display its new ranking", positions().keys.any { it == "Study 59" })
    }
}
