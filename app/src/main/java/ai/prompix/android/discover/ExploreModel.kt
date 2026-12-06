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
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import java.io.IOException
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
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
    val refreshing: Boolean = false,
    val bundled: Boolean = false
)

/** A directory cover has no creator/work identifier after it has been projected into a Facet. */
internal data class GalleryVisibility(val removed: Set<String>, val missing: Map<String, String>, val dismissed: Set<String>,
                                      val hidden: Set<String>) {
    constructor(library: LibraryState) : this(library.removed, library.missingRevisions, library.dismissed,
        library.hiddenCreators.mapTo(mutableSetOf(), Creator::id))
}

internal sealed interface WallExtras {
    data class Home(val day: String, val visibility: GalleryVisibility, val uses: List<Facet>,
                    val tools: Boolean, val issue: Issue?) : WallExtras
    data class Search(val creators: List<Creator>) : WallExtras
}

internal class ExploreModel(
    private val repository: PrompixRepository,
    context: Context
) : ViewModel() {
    private val appContext = context.applicationContext
    private val prefs = context.getSharedPreferences("explore", Context.MODE_PRIVATE)
    val walls = mutableStateMapOf<FeedQuery, Wall>()
    val directories = ResourceMemory<Browse>()
    val issues = ResourceMemory<Issue>()
    val creatorResults = ResourceMemory<List<Creator>>()
    private data class Return(val query: FeedQuery, val wall: Wall, val extras: WallExtras?)
    private var returning by mutableStateOf<Return?>(null)

    fun rememberReturn(query: FeedQuery, wall: Wall, extras: WallExtras?) {
        returning = Return(query, wall, extras)
    }

    fun releaseReturn(query: FeedQuery) {
        if (returning?.query == query) returning = null
    }

    fun extrasAtOpen(query: FeedQuery): WallExtras? = returning?.takeIf { it.query == query }?.extras

    fun displayedHome(query: FeedQuery, current: WallExtras.Home): WallExtras.Home =
        (extrasAtOpen(query) as? WallExtras.Home)?.takeIf { it.day == current.day && it.visibility == current.visibility } ?: current

    fun displayedWall(query: FeedQuery): Wall {
        val live = walls[query] ?: return Wall()
        val origin = returning?.takeIf { it.query == query }?.wall ?: return live
        if (origin === live || !live.ready && live.failed) return live
        // Appending preserves the geometry above the cursor. A new first page can reorder both lanes.
        val unchangedPrefix = live.items === origin.items ||
            live.items.size >= origin.items.size && live.items.subList(0, origin.items.size) == origin.items
        return if (unchangedPrefix && live.bundled == origin.bundled && live.offline == origin.offline) live
            else origin.copy(loading = live.loading, refreshing = live.refreshing, failed = live.failed)
    }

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
    var savingInterests by mutableStateOf(false)
        private set
    var failedInterests by mutableStateOf<Set<String>?>(null)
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

    fun fetch(query: FeedQuery, append: Boolean = false, refresh: Boolean = false, checkpoint: WallCheckpoint? = null) {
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
                    val cached = repository.cachedFeed(query)
                    if (cached != null && (checkpoint == null || checkpoint.release == cached.release && checkpoint.complete(cached.items))) {
                        val display = checkpoint?.ordered(cached.items) ?:
                            if (query.sort == "recommended") recommendations.ranked(cached.items, interests) else cached.items
                        walls[query] = Wall(display, release = cached.release, loading = true, ready = true, offline = true)
                    } else if (checkpoint == null || checkpoint.leadingNotice && checkpoint.release == null) {
                        val works = repository.bundledHome(query)
                        if (works.isNotEmpty() && (checkpoint == null || checkpoint.complete(works))) {
                            walls[query] = Wall(works, loading = true, ready = true, bundled = true)
                        }
                    }
                }
                var page = try {
                    repository.feed(query, if (append) old.cursor else null, if (append) old.release else null)
                } catch (expired: SnapshotExpired) {
                    if (!append) throw expired
                    continuing = false
                    repository.feed(query)
                }
                if (checkpoint != null && !append)
                    page = checkpoint.restorePages(page) { cursor, release -> repository.feed(query, cursor, release) }
                val ranked = if (query.sort == "recommended") recommendations.ranked(page.items, interests) else page.items
                val display = if (checkpoint != null && checkpoint.release == page.release) checkpoint.ordered(ranked) else ranked
                if (!page.offline && walls[query]?.bundled == true) {
                    // Bound the first uncached handoff. Coil shares this thumbnail with the live wall.
                    display.firstOrNull()?.previewUrl?.takeIf { "/media/w480/" in it }?.let { url ->
                        withTimeoutOrNull(1500) {
                            try {
                                SingletonImageLoader.get(appContext).execute(ImageRequest.Builder(appContext)
                                    .data(url).size(480, 640).build())
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (_: Exception) {
                                // The live page is usable even if its first thumbnail cannot be decoded.
                            }
                        }
                    }
                }
                val items = if (continuing) (old.items + display).distinctBy(Work::id) else display
                walls[query] = Wall(items, page.nextCursor?.takeUnless { append && it == old.cursor }, page.release,
                    ready = true, offline = page.offline)
            } catch (e: CancellationException) {
                throw e
            } catch (error: Exception) {
                val current = walls[query] ?: old
                walls[query] = if (error !is IOException || !error.allowsOffline) {
                    Wall(failed = true)
                } else current.copy(loading = false, failed = true, refreshing = false)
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
        val chosen = value.intersect(interestLabels.keys)
        if (savingInterests || (finishTour && chosen.size !in 1..3)) return
        val previous = interests
        val wasComplete = tourComplete
        val complete = wasComplete || finishTour
        savingInterests = true
        failedInterests = null
        viewModelScope.launch {
            try {
                val saved = withContext(Dispatchers.IO) {
                    fun persist(topics: Set<String>, completed: Boolean): Boolean = try {
                        prefs.edit().putStringSet("interests", topics).putBoolean("tour", completed).commit()
                    } catch (_: RuntimeException) { false }
                    val written = persist(chosen, complete)
                    // SharedPreferences changes its in-memory map even when its disk write fails.
                    // Restore the last accepted pair so another preference write cannot publish it later.
                    if (!written) persist(previous, wasComplete)
                    written
                }
                if (saved) {
                    interests = chosen
                    tourComplete = complete
                } else failedInterests = chosen
            } finally { savingInterests = false }
        }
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
