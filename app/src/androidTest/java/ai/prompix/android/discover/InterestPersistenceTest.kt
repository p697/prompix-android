package ai.prompix.android.discover

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import androidx.compose.ui.test.junit4.createComposeRule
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

    @Test fun diskFailureKeepsTheLastChoiceAndTheSameOneCanBeRetried() {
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
            compose.runOnUiThread { model.updateInterests(setOf("fashion", "portrait")) }
            compose.waitUntil(8000) { model.failedInterests != null }
            assertEquals(setOf("fashion", "portrait"), model.failedInterests)
            assertEquals(setOf("fashion"), model.interests)
            assertEquals(setOf("fashion"), backing.getStringSet("interests", null))
            compose.runOnUiThread { model.updateInterests(model.failedInterests.orEmpty()) }
            compose.waitUntil(8000) { model.interests.size == 2 }
            assertNull(model.failedInterests)
            assertEquals(setOf("portrait", "fashion"), ExploreModel(repository, isolated).interests)
        } finally {
            app.deleteSharedPreferences(name)
        }
    }
}
