package ai.prompix.android.discover

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import ai.prompix.android.data.FilterCounts
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class WallFilterControlsTest {
    @get:Rule val compose = createComposeRule()
    private val base = FilterCounts(100, mapOf("portraits" to 60), mapOf("cinematic" to 50, "anime" to 40), mapOf("woman" to 45, "city" to 30),
        mapOf("gpt-image" to 70), emptyList())
    private val narrowed = FilterCounts(50, mapOf("portraits" to 20), mapOf("cinematic" to 50, "anime" to 40), mapOf("woman" to 25), mapOf("gpt-image" to 30), emptyList())

    @Test fun aWordOnTheLineIsChosenInPlaceAndTakenOffAgain() {
        var filter by mutableStateOf(WallFilter())
        val line = FilterOffer.idle("image", base)
        compose.setContent {
            MaterialTheme {
                Column {
                    FilterLineRow("image", filter, line, WallCounts(base, narrowed.takeIf { filter.isNarrowed }, filter.isNarrowed), emptySet()) { filter = filter.toggle(it) }
                }
            }
        }
        // A word in a scrolling row is as wide as its letters.
        compose.onNodeWithTag("filter-style-cinematic").assertWidthIsAtLeast(72.dp)
        compose.onNodeWithTag("filter-style-cinematic").assertIsNotSelected().performClick().assertIsSelected()
        assertEquals("cinematic", filter.facet)
        // The other styles make room, and a subject without works is not offered.
        compose.onNodeWithTag("filter-style-anime").assertDoesNotExist()
        compose.onNodeWithTag("filter-subject-city").assertDoesNotExist()
        compose.onNodeWithTag("filter-subject-woman").assertIsDisplayed()
        compose.onNodeWithTag("filter-style-cinematic").performClick()
        compose.runOnIdle { assertEquals(WallFilter(), filter) }
        compose.onNodeWithTag("filter-style-anime").assertExists()
    }

    @Test fun thePanelDimsWhatLeadsNowhereAndClearsEverything() {
        var filter by mutableStateOf(WallFilter().toggle(FilterChoice(FilterGroup.STYLE, "cinematic")))
        compose.setContent {
            MaterialTheme {
                FilterPanel("image", filter, WallCounts(base, narrowed, exact = true), { filter = filter.toggle(it) }, { filter = WallFilter() }, {})
            }
        }
        compose.onNodeWithTag("filter-count").assertTextEquals("50")
        compose.onNodeWithTag("filter-subject-city").assertIsNotEnabled()
        compose.onNodeWithTag("filter-subject-woman").performClick().assertIsSelected()
        compose.onNodeWithTag("filter-sort-recommended").assertIsSelected()
        compose.onNodeWithTag("filter-clear").performClick()
        compose.runOnIdle { assertEquals(WallFilter(), filter) }
    }
}
