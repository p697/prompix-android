package ai.prompix.android.discover

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import ai.prompix.android.data.*
import coil3.SingletonImageLoader
import coil3.decode.BlackholeDecoder
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import java.io.IOException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.json.JSONArray
import java.time.LocalDate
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
    val bundled: Boolean = false,
    val window: RecommendationWindow? = null,
    val matchedTopic: String? = null
) {
    /** These works are kept ones and no others are on their way. */
    val kept: Boolean get() = (offline || bundled) && !loading
}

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

/** How long the first page may stay in its frame before the works that come with the app are shown. */
private const val STUDIO_AFTER = 2500L
/** The most that the first frame of a visit may wait for what is on the disk. */
private const val OPENING = 350L
private const val HOME_SESSION = "/recommended/"

internal class ExploreModel(
    private val repository: PrompixRepository,
    context: Context,
    val recommendations: LocalRecommendations = LocalRecommendations.get(context),
) : ViewModel() {
    private val appContext = context.applicationContext
    private val prefs = context.getSharedPreferences("explore", Context.MODE_PRIVATE)
    val walls = mutableStateMapOf<FeedQuery, Wall>()
    val directories = ResourceMemory<Browse>()
    val issues = ResourceMemory<Issue>()
    val creatorResults = ResourceMemory<List<Creator>>()
    val creatorRails = ResourceMemory<List<Creator>>()
    /** The counts of every combination asked for in this session. */
    private val counted = mutableStateMapOf<WallCount, FilterCounts>()
    /** The last counts of each kind stay on show while the next ones are on their way, so nothing blinks. */
    private val latestCounts = mutableStateMapOf<String, FilterCounts>()

    fun counts(kind: String, wall: WallCount, directory: Browse?): WallCounts {
        val exact = counted[wall]
        return WallCounts(counted[WallCount(wall.kind)] ?: directory?.counts(), exact ?: latestCounts[kind], exact != null)
    }

    suspend fun count(kind: String, wall: WallCount) {
        val answer = counted[wall] ?: try { repository.filterCounts(wall) }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { return } // Every word stays open.
        if (counted.size >= 60) counted.keys.firstOrNull { it != WallCount(it.kind) }?.let(counted::remove)
        counted[wall] = answer
        latestCounts[kind] = answer
    }

    fun forgetCounts() = counted.clear()

    private val lines = mutableMapOf<String, List<FilterChoice>>()
    /** This visit keeps the order it opened with, so that no word moves under a finger; its counts order the next one's. */
    fun line(kind: String): List<FilterChoice> = lines.getOrPut(kind) { FilterLine.read(kind, prefs.getString("line/$kind", null)) }
    fun rememberLine(kind: String, base: FilterCounts) {
        val next = FilterLine.write(FilterOffer.idle(kind, base))
        if (next.isNotEmpty() && next != prefs.getString("line/$kind", null)) prefs.edit().putString("line/$kind", next).apply()
    }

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
    var generation by mutableStateOf(prefs.getLong("learningGeneration", 0L))
        private set
    fun session(key: String): String = sessions.getOrPut(key) { UUID.randomUUID().toString().replace("-", "") }

    /** Mixes the wall of a session anew. The one on screen stays until the next can take its place, pictures and all. */
    suspend fun renew(key: String, query: FeedQuery) {
        val fresh = UUID.randomUUID().toString().replace("-", "")
        val chosen = interests
        val current = generation
        fun retired() = query.sort == "recommended" && (current != generation || chosen != interests)
        val topics = if (query.sort == "recommended") newSessionTopics(chosen) else query.interests
        if (retired()) return
        val next = query.copy(seed = fresh, interests = topics)
        fetch(next)
        // A reset can remove the entire session while a request or image warm-up is pending.
        val wall = snapshotFlow { walls[next] }.first { it == null || !it.loading } ?: return
        if (retired()) return
        if (!wall.ready || wall.failed || wall.offline || wall.bundled) throw IOException("The wall could not be renewed")
        withTimeoutOrNull(900) { warm(wall.items) }
        if (retired()) return
        if (query.sort == "recommended") prepared = chosen to topics
        sessions[key] = fresh
    }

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
            var standIn: Job? = null
            try {
                if (!old.ready && !append) {
                    val cached = repository.cachedFeed(query)
                    suspend fun showCached() {
                        val display = checkpoint?.ordered(cached!!.items) ?:
                            if (query.sort == "recommended") recommendations.ranked(cached!!.items, interests, varied = query.open) else cached!!.items
                        walls[query] = Wall(display, release = cached!!.release, matchedTopic = cached.matchedTopic, loading = true, ready = true, offline = true)
                    }
                    // A list in a fixed order hardly changes when the answer comes. One that is mixed anew does as a whole.
                    val stays = checkpoint != null || query.seed == null
                    if (cached != null && stays && (checkpoint == null || checkpoint.release == cached.release && checkpoint.complete(cached.items))) {
                        showCached()
                    } else if (checkpoint == null) {
                        // Works that are taken away again a moment later are worse than an empty frame. They come only when
                        // the network is late, and stay when it fails.
                        standIn = launch {
                            delay(STUDIO_AFTER)
                            if (cached != null) showCached() else showStudio(query)
                        }
                    } else if (checkpoint.leadingNotice && checkpoint.release == null) {
                        val works = repository.bundledHome(query)
                        if (works.isNotEmpty() && checkpoint.complete(works)) walls[query] = Wall(works, loading = true, ready = true, bundled = true)
                    }
                }
                val cursor = old.cursor.takeIf { append }
                var continued = append
                var page = try {
                    repository.feed(query.forPage(cursor, old.matchedTopic), cursor, if (append) old.release else null)
                } catch (expired: SnapshotExpired) {
                    if (!append) throw expired
                    // The list has been made anew since. What is on the wall stays, and the new one goes on below it.
                    continued = false
                    repository.feed(query)
                }
                val topic = if (continued) old.matchedTopic else page.matchedTopic
                if (checkpoint != null && !append)
                    page = checkpoint.restorePages(page) { next, release -> repository.feed(query.forPage(next, topic), next, release) }
                standIn?.cancel()
                val window = if (query.sort != "recommended") null else
                    (if (append) old.window else null) ?: RecommendationWindow(recommendations.changes.value)
                val ranked = if (window != null) recommendations.ranked(page.items, interests, if (append) old.items else emptyList(), query.open) else page.items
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
                val items = if (append && topic == old.matchedTopic) (old.items + display).distinctBy(Work::id) else display
                walls[query] = Wall(items, page.nextCursor?.takeUnless { append && it == old.cursor }, page.release,
                    ready = true, offline = page.offline, window = window, matchedTopic = topic)
            } catch (e: CancellationException) {
                throw e
            } catch (error: Exception) {
                standIn?.cancel()
                if (error is IOException && error.allowsOffline && walls[query]?.ready != true) showStudio(query)
                val current = walls[query] ?: old
                walls[query] = if (error !is IOException || !error.allowsOffline) {
                    Wall(failed = true)
                } else current.copy(loading = false, failed = true, refreshing = false)
            } finally {
                standIn?.cancel()
                jobs.remove(query)
            }
        }
    }

    private suspend fun showStudio(query: FeedQuery) {
        val works = repository.bundledHome(query)
        val now = walls[query] ?: return
        if (works.isNotEmpty() && !now.ready) walls[query] = Wall(works, loading = now.loading, ready = true, bundled = true)
    }

    /** Has the first pictures of a page decoded before it is shown. They are found again by any cell that is not larger. */
    suspend fun warm(works: List<Work>) = warmCovers(works.mapNotNull(Work::previewUrl))
    suspend fun warmCovers(urls: List<String>, fromDisk: Boolean = false) = coroutineScope {
        val loader = SingletonImageLoader.get(appContext)
        urls.distinct().take(8).forEach { url ->
            launch { loader.execute(ImageRequest.Builder(appContext).data(url).size(540, 960)
                .networkCachePolicy(if (fromDisk) CachePolicy.DISABLED else CachePolicy.ENABLED).build()) }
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
        if (learning == value) return
        learning = value
        restartRecommendations()
    }

    fun clearLearning() {
        recommendations.clear()
        restartRecommendations()
    }

    private fun restartRecommendations() {
        generation++
        prefs.edit().putBoolean("learning", learning).putLong("learningGeneration", generation).apply()
        prepared = null
        aside = null
        sessions.keys.removeAll { "/recommended/" in it }
        if (returning?.query?.sort == "recommended") returning = null
        for (query in order.filter { it.sort == "recommended" }) {
            jobs.remove(query)?.cancel()
            walls.remove(query)
            order.remove(query)
        }
    }

    /** Nothing already measured by the grid may move, including on a return from a reader. */
    suspend fun adapt(query: FeedQuery, wall: Wall, revision: Long, idle: () -> Boolean) {
        val window = wall.window ?: return
        if (window.revision == revision || walls[query] !== wall || !idle()) return
        val start = window.through.coerceAtMost(wall.items.size)
        val end = minOf(start + 144, wall.items.size)
        val before = wall.items.subList(0, start)
        val unseen = wall.items.subList(start, end)
        val ranked = recommendations.ranked(unseen, interests, before, query.open)
        if (walls[query] !== wall || window.through != start || !idle()) return
        window.revision = revision
        if (ranked == unseen) return
        val next = wall.copy(items = before + ranked + wall.items.subList(end, wall.items.size))
        walls[query] = next
        returning?.takeIf { it.query == query }?.let { returning = it.copy(wall = next) }
    }

    suspend fun newSessionTopics(chosen: Set<String> = interests): List<String> =
        recommendations.suggestedTopics(chosen)

    /** The issue the visitor opened from the home page, so that its page begins with it. */
    var openedIssue: Issue? = null
    private var prepared: Pair<Set<String>, List<String>>? = null
    /** The topics of the first page that was asked for early, so that it can be shown in its first frame. */
    fun preparedTopics(): List<String>? = prepared?.takeIf { it.first == interests }?.second

    /** Asks for the gallery these interests will open with, while the visitor is still choosing them. */
    suspend fun prepareHome(chosen: Set<String>) {
        val current = generation
        val topics = prepared?.takeIf { it.first == chosen }?.second ?: newSessionTopics(chosen)
        if (current != generation) return
        prepared = chosen to topics
        val query = FeedQuery(sort = "recommended", interests = topics, seed = session(HOME_SESSION))
        fetch(query)
        val wall = snapshotFlow { walls[query] }.first { it == null || it.ready || it.failed } ?: return
        if (!wall.bundled) warm(wall.items)
    }

    /** False until all that the last visit left for this one lies ready. It takes a moment, and spares an empty wall. */
    var opened by mutableStateOf(!tourComplete)
        private set
    init {
        if (!opened) viewModelScope.launch {
            try {
                val works = repository.aside(generation = generation)?.let { (query, page) ->
                    // A narrowed topic can occupy a chosen slot. Reuse only the whole matching request,
                    // including its original seed and cursor. Later actions may have changed the next visit.
                    if (page.items.size < 8 || query.interests != newSessionTopics() || HOME_SESSION in sessions) return@let null
                    sessions[HOME_SESSION] = query.seed!!
                    prepared = interests to query.interests
                    order.add(query)
                    walls[query] = Wall(recommendations.ranked(page.items, interests), page.nextCursor, page.release, ready = true,
                        window = RecommendationWindow(recommendations.changes.value))
                    walls.getValue(query).items
                }
                withTimeoutOrNull(OPENING) { layOut(works.orEmpty()) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // The first page is asked for as if nothing had been set aside.
            } finally { opened = true }
        }
    }

    /** Puts the row of uses, today's issue and the first pictures in place, as far as they are on the disk. */
    private suspend fun layOut(works: List<Work>) = coroutineScope {
        val locale = contentLocale()
        val day = LocalDate.now().toString()
        val visibility = GalleryVisibility(repository.library.first())
        val main = async { repository.keptBrowse() }
        val images = async { repository.keptBrowse("image") }
        val issue = async { repository.keptPack(day) }
        launch { warmCovers(works.take(6).mapNotNull(Work::previewUrl), fromDisk = true) }
        main.await()?.let { directories[listOf(repository, null, visibility, locale)] = Resource(it) }
        images.await()?.let { found ->
            directories[listOf(repository, "image", visibility, locale)] = Resource(found)
            val order = main.await()?.uses.orEmpty().filter { it.count > 0 }.map(Facet::id)
            val covers = found.uses.associate { it.id to it.coverUrl }
            launch { warmCovers(order.take(4).mapNotNull(covers::get).map(::coverThumbnail), fromDisk = true) }
        }
        issue.await()?.let { found ->
            issues[listOf(repository, day, locale)] = Resource(found)
            launch { warmCovers(found.items.take(6).mapNotNull(Work::previewUrl), fromDisk = true) }
        }
        Unit
    }

    fun isHome(query: FeedQuery) = query.sort == "recommended" && query.seed == sessions[HOME_SESSION]

    /** Asks for the pictures and the videos while the first page is being looked at, so that a change of kind finds them there. */
    suspend fun lookAhead() {
        val current = generation
        val chosen = interests
        val topics = preparedTopics() ?: newSessionTopics(chosen)
        for (kind in listOf("image", "video")) {
            if (current != generation || chosen != interests) return
            val query = FeedQuery(kind = kind, sort = "recommended", interests = topics, seed = session("$kind/recommended/"))
            fetch(query)
            val wall = snapshotFlow { walls[query] }.first { it == null || !it.loading } ?: return
            if (wall.ready && !wall.bundled) warmCovers(wall.items.mapNotNull(Work::previewUrl).take(6))
        }
    }

    private var aside: Set<String>? = null
    /** Fetches the page the next visit will open with, and brings its first pictures to the disk. */
    suspend fun setAside() {
        val chosen = interests
        val current = generation
        if (aside == chosen) return
        try {
            val topics = newSessionTopics(chosen)
            if (current != generation || chosen != interests) return
            repository.setAside(FeedQuery(sort = "recommended", interests = topics,
                seed = UUID.randomUUID().toString().replace("-", "")), current) { works ->
                if (current != generation || chosen != interests) throw CancellationException()
                val loader = SingletonImageLoader.get(appContext)
                recommendations.ranked(works, chosen).mapNotNull(Work::previewUrl).take(10).forEach { url ->
                    loader.execute(ImageRequest.Builder(appContext).data(url).memoryCachePolicy(CachePolicy.DISABLED)
                        .decoderFactory(BlackholeDecoder.Factory()).build())
                }
            }
            if (current == generation) aside = chosen
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // The next visit asks for itself.
        }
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
