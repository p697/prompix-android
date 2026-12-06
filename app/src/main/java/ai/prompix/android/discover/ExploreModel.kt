package ai.prompix.android.discover

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import ai.prompix.android.data.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.json.JSONArray
import java.util.UUID

internal data class Wall(
    val items: List<Work> = emptyList(),
    val cursor: String? = null,
    val release: String? = null,
    val loading: Boolean = false,
    val ready: Boolean = false,
    val failed: Boolean = false,
    val offline: Boolean = false,
    val refreshing: Boolean = false
)

internal class ExploreModel(
    private val repository: PrompixRepository,
    context: Context
) : ViewModel() {
    private val prefs = context.getSharedPreferences("explore", Context.MODE_PRIVATE)
    val walls = mutableStateMapOf<FeedQuery, Wall>()
    private val knownCreators = LinkedHashMap<String, Creator>()
    fun retain(creator: Creator) {
        knownCreators.remove(creator.id)
        knownCreators[creator.id] = creator
        if (knownCreators.size > 50) knownCreators.remove(knownCreators.keys.first())
    }
    fun creator(id: String): Creator? = knownCreators[id]

    private val jobs = mutableMapOf<FeedQuery, Job>()
    private val order = LinkedHashSet<FeedQuery>()
    private val sessions = mutableMapOf<String, String>()
    var recent by mutableStateOf(readRecent())
        private set
    var interests by mutableStateOf(prefs.getStringSet("interests", emptySet()).orEmpty().toSet())
        private set
    var learning by mutableStateOf(prefs.getBoolean("learning", true))
        private set
    var tourComplete by mutableStateOf(prefs.getBoolean("tour", false))
        private set
    var theme by mutableStateOf(prefs.getString("theme", "system") ?: "system")
        private set
    val recommendations = LocalRecommendations.get(context)
    fun session(key: String): String = sessions.getOrPut(key) { UUID.randomUUID().toString().replace("-", "") }
    fun rotateSession(key: String) { sessions.remove(key) }

    fun fetch(query: FeedQuery, append: Boolean = false, refresh: Boolean = false) {
        val old = walls[query] ?: Wall()
        if (old.loading || (append && old.cursor == null) || (!append && !refresh && old.ready)) return
        order.remove(query)
        order.add(query)
        while (order.size > 24) {
            val obsolete = order.first()
            order.remove(obsolete)
            jobs.remove(obsolete)?.cancel()
            walls.remove(obsolete)
        }
        walls[query] = old.copy(loading = true, failed = false, refreshing = refresh && !append)
        jobs[query] = viewModelScope.launch {
            try {
                var continuing = append
                if (!old.ready && !append) {
                    repository.cachedFeed(query)?.let { cached ->
                        val display = if (query.sort == "recommended") recommendations.ranked(cached.items, interests) else cached.items
                        walls[query] = Wall(display, release = cached.release, loading = true, ready = true, offline = true)
                    }
                }
                val page = try {
                    repository.feed(query, if (append) old.cursor else null, if (append) old.release else null)
                } catch (expired: SnapshotExpired) {
                    if (!append) throw expired
                    continuing = false
                    repository.feed(query)
                }
                val display = if (query.sort == "recommended") recommendations.ranked(page.items, interests) else page.items
                val items = if (continuing) (old.items + display).distinctBy(Work::id) else display
                walls[query] = Wall(items, page.nextCursor?.takeUnless { append && it == old.cursor }, page.release,
                    ready = true, offline = page.offline)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                walls[query] = (walls[query] ?: old).copy(loading = false, failed = true, refreshing = false)
            } finally {
                jobs.remove(query)
            }
        }
    }

    fun rememberSearch(text: String) {
        val value = text.trim()
        if (value.isEmpty()) return
        recent = (listOf(value) + recent.filterNot { it.equals(value, true) }).take(8)
        prefs.edit().putString("recent", JSONArray(recent).toString()).apply()
    }

    fun clearRecent() {
        recent = emptyList()
        prefs.edit().remove("recent").apply()
    }

    fun setAppearance(value: String) {
        theme = value
        prefs.edit().putString("theme", value).apply()
    }

    fun updateInterests(value: Set<String>, finishTour: Boolean = false) {
        interests = value.intersect(interestLabels.keys)
        if (finishTour) tourComplete = true
        prefs.edit().putStringSet("interests", interests).putBoolean("tour", tourComplete).apply()
    }

    fun setLearningEnabled(value: Boolean) {
        learning = value
        prefs.edit().putBoolean("learning", value).apply()
    }

    fun clearLearning() {
        recommendations.clear()
    }

    fun learn(work: Work) { recommendations.record(work, LocalAction.OPENED) }

    suspend fun newSessionTopics(): List<String> {
        val learned = if (learning) recommendations.suggestedTopics() else emptyList()
        return (interests.sorted() + learned).distinct().take(3).sorted()
    }

    private fun readRecent(): List<String> = try {
        val array = JSONArray(prefs.getString("recent", "[]") ?: "[]")
        (0 until minOf(array.length(), 8)).map { array.getString(it) }
    } catch (_: org.json.JSONException) { emptyList() }

    companion object {
        fun factory(repository: PrompixRepository, context: Context) = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                ExploreModel(repository, context.applicationContext) as T
        }
    }
}
