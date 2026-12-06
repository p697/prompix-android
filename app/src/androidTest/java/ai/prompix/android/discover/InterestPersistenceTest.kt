package ai.prompix.android.discover

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.platform.app.InstrumentationRegistry
import ai.prompix.android.R
import ai.prompix.android.data.PrompixRepository
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class InterestPersistenceTest {
    @get:Rule val compose = createComposeRule()

    @Test fun diskFailureKeepsTheTourOpenAndTheSameSelectionCanBeRetried() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "interest-write-test-" + UUID.randomUUID()
        val backing = app.getSharedPreferences(name, Context.MODE_PRIVATE)
        assertTrue(backing.edit().putStringSet("interests", setOf("fashion")).commit())
        val failNext = AtomicBoolean(true)
        val storage = object : SharedPreferences by backing {
            override fun edit(): SharedPreferences.Editor {
                val work = backing.edit()
                return object : SharedPreferences.Editor by work {
                    override fun putStringSet(key: String?, values: MutableSet<String>?): SharedPreferences.Editor {
                        work.putStringSet(key, values)
                        return this
                    }
                    override fun putBoolean(key: String?, value: Boolean): SharedPreferences.Editor {
                        work.putBoolean(key, value)
                        return this
                    }
                    override fun commit(): Boolean {
                        // Like SharedPreferences, expose the new in-memory values even on reported failure.
                        return work.commit() && !failNext.getAndSet(false)
                    }
                }
            }
        }
        val isolated = object : ContextWrapper(app) {
            override fun getSharedPreferences(name: String, mode: Int): SharedPreferences =
                if (name == "explore") storage else super.getSharedPreferences(name, mode)
        }
        val repository = PrompixRepository(app)
        val model = ExploreModel(repository, isolated)
        try {
            compose.setContent {
                MaterialTheme {
                    WelcomeTour(model.interests, model.savingInterests, model.failedInterests) {
                        model.updateInterests(it, finishTour = true)
                    }
                }
            }
            compose.onNodeWithText(app.getString(R.string.discover_start)).performClick()
            compose.onNodeWithTag("interest-portrait").performScrollTo().performClick()
            compose.onNodeWithText(app.getString(R.string.discover_enter)).performClick()
            compose.waitUntil(8000) { model.failedInterests != null }
            compose.onNodeWithText(app.getString(R.string.welcome_save_error)).assertIsDisplayed()
            compose.onNodeWithTag("interest-portrait").assertIsOn()
            assertFalse(model.tourComplete)
            assertEquals(setOf("fashion"), backing.getStringSet("interests", null))
            assertFalse(backing.getBoolean("tour", false))
            compose.onNodeWithText(app.getString(R.string.discover_retry)).performClick()
            compose.waitUntil(8000) { model.tourComplete }
            val reopened = ExploreModel(repository, isolated)
            assertTrue(reopened.tourComplete)
            assertEquals(setOf("portrait", "fashion"), reopened.interests)
        } finally {
            app.deleteSharedPreferences(name)
        }
    }
}
