package ai.prompix.android.discover

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.test.platform.app.InstrumentationRegistry
import ai.prompix.android.R
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class WelcomeTourTest {
    @get:Rule val compose = createComposeRule()

    private fun text(resource: Int) =
        compose.onNodeWithText(InstrumentationRegistry.getInstrumentation().targetContext.getString(resource))

    @Test fun originalPrintCopiesOfflineAndThreeSelectionsSurviveSteppingBack() {
        var chosen = emptySet<String>()
        compose.setContent {
            MaterialTheme { WelcomeTour(emptyList(), { error("Offline first run must not fetch detail") }) { chosen = it } }
        }
        text(R.string.discover_copy).performScrollTo().performClick()
        text(R.string.discover_copied).assertExists()
        text(R.string.discover_start).performClick()
        text(R.string.discover_enter).assertIsNotEnabled()
        text(R.string.discover_portrait).performScrollTo().performClick()
        text(R.string.discover_fashion).performScrollTo().performClick()
        text(R.string.discover_cinema).performScrollTo().performClick()
        text(R.string.discover_enter).assertIsEnabled()
        text(R.string.discover_illustration).assertIsNotEnabled()
        compose.onNodeWithContentDescription(InstrumentationRegistry.getInstrumentation().targetContext.getString(R.string.discover_back)).performClick()
        text(R.string.discover_start).performClick()
        text(R.string.discover_enter).performClick()
        compose.runOnIdle { assertEquals(setOf("portrait", "fashion", "cinema"), chosen) }
    }

    @Test fun oversizedTypeLeavesEveryInterestAndThePrimaryActionReachable() {
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale = 2f)) {
                MaterialTheme { WelcomeTour(emptyList(), { error("Unexpected network request") }) { } }
            }
        }
        text(R.string.discover_start).performClick()
        text(R.string.discover_lifestyle).performScrollTo().performClick()
        text(R.string.discover_product).performScrollTo().performClick()
        text(R.string.discover_illustration).performScrollTo().performClick()
        text(R.string.discover_enter).assertIsDisplayed().assertIsEnabled()
    }
}
