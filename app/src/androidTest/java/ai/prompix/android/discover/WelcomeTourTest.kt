package ai.prompix.android.discover

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.junit4.createComposeRule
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

    @Test fun thePromptCopiesOfflineAndOnePressEndsTheTour() {
        var finished = 0
        compose.setContent {
            MaterialTheme { WelcomeTour { finished++ } }
        }
        text(R.string.discover_copy).performScrollTo().performClick()
        text(R.string.discover_copied).assertExists()
        text(R.string.discover_start).performClick()
        compose.runOnIdle { assertEquals(1, finished) }
    }

    @Test fun oversizedTypeLeavesThePromptAndThePrimaryActionReachable() {
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale = 2f)) {
                MaterialTheme { WelcomeTour { } }
            }
        }
        text(R.string.discover_copy).performScrollTo().assertIsDisplayed()
        text(R.string.discover_start).assertIsDisplayed().assertIsEnabled()
    }
}
