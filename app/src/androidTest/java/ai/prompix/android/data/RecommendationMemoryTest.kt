package ai.prompix.android.data

import android.content.Context
import android.content.ContextWrapper
import androidx.test.platform.app.InstrumentationRegistry
import ai.prompix.android.discover.ExploreModel
import ai.prompix.android.discover.LocalRecommendations
import ai.prompix.android.discover.RecommendationWindow
import ai.prompix.android.discover.Wall
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

class RecommendationMemoryTest {
    private val host = InstrumentationRegistry.getInstrumentation().targetContext
    private val namespace = "fixture-" + UUID.randomUUID() + "-"
    private val context = object : ContextWrapper(host) {
        override fun getSharedPreferences(name: String, mode: Int) = host.getSharedPreferences(namespace + name, mode)
    }
    private val sample = Work("study", topics = listOf("lifestyle"), hints = WorkHints(setOf("subject:nature")),
        title = "Private name", prompt = "Private body", raw = "Private payload")

    @After fun cleanup() {
        host.deleteSharedPreferences(namespace + "local-recommendations")
        host.deleteSharedPreferences(namespace + "explore")
    }

    @Test fun sparseEventsSurviveReopeningButPersonalDataNeverEntersTheFile() {
        val now = System.currentTimeMillis()
        val memory = RecommendationMemory(context)
        memory.apply(listOf(sample), LocalAction.SAVED, now)
        memory.apply(listOf(sample), LocalAction.SEEN, now + 1000)
        val storage = context.getSharedPreferences("local-recommendations", Context.MODE_PRIVATE)
        assertFalse(storage.getString("study", "")!!.contains("Private"))
        storage.edit().putString("broken", "{").apply()
        val reopened = RecommendationMemory(context)
        val row = reopened.snapshot(now).getValue("study")
        assertEquals(now, row.events[LocalAction.SAVED])
        assertEquals(now + 1000, row.events[LocalAction.SEEN])
        assertFalse(storage.contains("broken"))
        reopened.clear()
        assertTrue(RecommendationMemory(context).snapshot(now).isEmpty())
    }

    @Test fun feedbackChangesOnlyTheUnseenPartOfTheSamePage() = runBlocking {
        val recommendations = LocalRecommendations(context)
        val model = ExploreModel(PrompixRepository(context), context, recommendations)
        val query = FeedQuery(sort = "recommended", seed = model.session("/recommended/"))
        val window = RecommendationWindow(0)
        val other = WorkHints(setOf("subject:city"))
        val items = List(12) { index -> sample.copy(id = "item-$index", hints = if (index == 11) sample.hints else other) }
        val wall = Wall(items = items, ready = true, release = "fixture", cursor = "next", window = window)
        model.walls[query] = wall
        model.rememberReturn(query, wall, null)
        window.protect(3, items.size)
        recommendations.record(sample, LocalAction.SAVED)
        assertEquals(listOf("lifestyle"), recommendations.suggestedTopics())
        val revision = recommendations.changes.value
        model.adapt(query, wall, revision) { false }
        assertSame(wall, model.displayedWall(query))
        model.adapt(query, wall, revision) { true }
        val shifted = model.displayedWall(query)
        assertEquals(items.take(6), shifted.items.take(6))
        assertEquals(items.last(), shifted.items[6])
        assertEquals(items.toSet(), shifted.items.toSet())
        assertEquals("next", shifted.cursor)
        assertEquals("fixture", shifted.release)
        model.clearLearning()
        assertTrue(recommendations.suggestedTopics().isEmpty())
        assertNotEquals(query.seed, model.session("/recommended/"))
    }

    @Test fun disablingSkipsNewSignalsAndRestoringRemovesOnlyTheRejection() = runBlocking {
        val recommendations = LocalRecommendations(context)
        val prefs = context.getSharedPreferences("explore", Context.MODE_PRIVATE)
        prefs.edit().putBoolean("learning", false).apply()
        recommendations.record(sample, LocalAction.SAVED)
        assertTrue(recommendations.suggestedTopics().isEmpty())
        prefs.edit().putBoolean("learning", true).apply()
        assertTrue(recommendations.suggestedTopics().isEmpty())
        recommendations.record(sample, LocalAction.SAVED)
        assertEquals(listOf("lifestyle"), recommendations.suggestedTopics())
        recommendations.record(sample, LocalAction.DISMISSED)
        assertTrue(recommendations.suggestedTopics().isEmpty())
        prefs.edit().putBoolean("learning", false).apply()
        recommendations.record(Work(sample.id), LocalAction.RESTORED)
        assertTrue(recommendations.suggestedTopics().isEmpty())
        prefs.edit().putBoolean("learning", true).apply()
        assertEquals(listOf("lifestyle"), recommendations.suggestedTopics())
        recommendations.clear()
        assertTrue(recommendations.suggestedTopics().isEmpty())
    }
}
