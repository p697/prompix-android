package ai.prompix.android.discover

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import ai.prompix.android.R
import ai.prompix.android.data.Facet
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class GalleryLayoutTest {
    @get:Rule val compose = createComposeRule()

    @Test fun compactHomeAlignsTheTitleKindRailAndUsesWithBothWallEdges() {
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, 1f)) {
                MaterialTheme {
                    var kind by remember { mutableStateOf("") }
                    val position = galleryTabPosition(kindLabels.keys.toList(), kind)
                    Box(Modifier.width(320.dp).height(500.dp).testTag("screen")) {
                        ArtworkGrid {
                            item(span = StaggeredGridItemSpan.FullLine) {
                                DiscoverHeader(kind, position, false, { kind = it }, {}, {}) {
                                    HomeUses((1..5).map { Facet("fixture-$it", "Study $it", 1, null) }, { _, _ -> }, {})
                                }
                            }
                            items(4) { index ->
                                Spacer(Modifier.fillMaxWidth().height(56.dp).testTag("art-$index"))
                            }
                        }
                    }
                }
            }
        }
        fun bounds(tag: String) = compose.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot
        val screen = bounds("screen")
        val first = bounds("art-0")
        val second = bounds("art-1")
        val density = compose.density.density
        fun near(expected: Float, actual: Float) = assertEquals(expected, actual, 2f)
        near(8 * density, first.left - screen.left)
        near(first.left, compose.onNodeWithText("Prompix").fetchSemanticsNode().boundsInRoot.left)
        near(first.left, bounds("gallery-tab-").left)
        near(first.left, bounds("home-uses").left)
        near(first.left, bounds("use-fixture-1").left)
        near(second.right, bounds("use-fixture-3").right)
        near(6 * density, bounds("use-fixture-2").left - bounds("use-fixture-1").right)
        near(screen.right - 8 * density, second.right)
        near(second.right, bounds("gallery-tab-game").right)
        near(bounds("gallery-tab-").width, bounds("gallery-tab-video").width)
        near(6 * density, second.left - first.right)
        near(6 * density, bounds("art-2").top - first.bottom)
        compose.onNodeWithTag("gallery-tab-video").performClick().assertIsSelected()
    }

    @Test fun largeTranslatedCategoriesScrollAndDirectoryExpansionRetainsEveryDestination() {
        val ids = listOf("a", "b", "c")
        val labels = listOf("Alle Kategorien", "Videoprojekte", "Interaktive Spiele")
        var opened = ""
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, 2f)) {
                MaterialTheme {
                    var selected by remember { mutableStateOf("a") }
                    Column(Modifier.width(280.dp).fillMaxHeight().verticalScroll(rememberScrollState())) {
                        GalleryTabs(ids, selected, { labels[ids.indexOf(it)] }) { selected = it }
                        DirectoryGroup("Uses", (1..7).map { Facet("fixture-$it", "Study $it", 3, null) }, images = true) { facet, _ ->
                            opened = facet.id
                        }
                    }
                }
            }
        }
        compose.onNodeWithTag("gallery-tab-c").performScrollTo().performClick().assertIsSelected()
        compose.onNodeWithText("Study 7").assertDoesNotExist()
        val show = InstrumentationRegistry.getInstrumentation().targetContext.getString(R.string.gallery_show_all)
        compose.onNodeWithText(show).performScrollTo().performClick()
        compose.onNodeWithText("Study 7").performScrollTo().performClick()
        compose.runOnIdle { assertEquals("fixture-7", opened) }
    }
}
