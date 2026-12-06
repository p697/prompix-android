package ai.prompix.android.discover

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import ai.prompix.android.R
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class DiscoveryInteractionTest {
    @get:Rule val compose = createComposeRule()
    private fun label(id: Int) = InstrumentationRegistry.getInstrumentation().targetContext.getString(id)

    @Test fun keyboardSearchSubmitsInputAndClearIsAccessible() {
        var result = ""
        compose.setContent {
            var query by remember { mutableStateOf("") }
            MaterialTheme { SearchInput(query, { query = it }, { result = query }) }
        }
        val input = compose.onNode(hasSetTextAction())
        input.performTextInput("blue still life")
        input.performImeAction()
        compose.runOnIdle { assertEquals("blue still life", result) }
        compose.onNodeWithContentDescription(label(R.string.discover_clear)).performClick()
        input.assert(hasText("blue still life").not())
        compose.onNodeWithContentDescription(label(R.string.discover_clear)).assertDoesNotExist()
    }

    @Test fun carouselOffersNamedNonGestureActionsAndDescribesTheCurrentPrint() {
        compose.setContent { MaterialTheme { WelcomeTour(emptyList(), { error("Unexpected request") }) { } } }
        compose.onNodeWithContentDescription(label(R.string.discover_previous_work)).assertIsNotEnabled()
        compose.onNodeWithContentDescription(label(R.string.discover_next_work)).performScrollTo().performClick()
        compose.onNodeWithContentDescription(label(R.string.discover_art_two)).assertIsDisplayed()
        compose.onNodeWithContentDescription(label(R.string.discover_previous_work)).assertIsEnabled().performClick()
        compose.onNodeWithContentDescription(label(R.string.discover_art_one)).assertIsDisplayed()
    }
}
