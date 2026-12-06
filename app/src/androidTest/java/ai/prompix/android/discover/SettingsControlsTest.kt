package ai.prompix.android.discover

import android.content.Context
import android.content.ContextWrapper
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.platform.app.InstrumentationRegistry
import ai.prompix.android.R
import ai.prompix.android.data.LibraryState
import ai.prompix.android.data.PrompixRepository
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class SettingsControlsTest {
    @get:Rule val compose = createComposeRule()

    @Test fun themeChoiceAndLearningSwitchExposeTheirPersistedState() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val prefsName = "settings-test-" + UUID.randomUUID()
        val prefs = app.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
        val isolated = object : ContextWrapper(app) {
            override fun getSharedPreferences(name: String, mode: Int) =
                if (name == "explore") prefs else super.getSharedPreferences(name, mode)
        }
        prefs.edit().putBoolean("learning", true).commit()
        val repository = PrompixRepository(app)
        val model = ExploreModel(repository, isolated)
        try {
            compose.setContent {
                MaterialTheme { Settings(model, repository, LibraryState(), {}, {}, {}, {}) }
            }
            compose.onNodeWithText(app.getString(R.string.discover_graphite)).performClick().assertIsSelected()
            val learning = compose.onNodeWithText(app.getString(R.string.discover_learn))
            learning.performScrollTo().assertIsOn().performClick().assertIsOff()
            compose.runOnIdle {
                assertEquals("graphite", prefs.getString("theme", null))
                assertEquals(false, prefs.getBoolean("learning", true))
            }
        } finally {
            app.deleteSharedPreferences(prefsName)
        }
    }
}
