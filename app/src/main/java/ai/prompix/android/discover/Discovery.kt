package ai.prompix.android.discover

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import ai.prompix.android.R
import ai.prompix.android.data.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import java.time.LocalDate
import kotlin.math.roundToInt
import java.io.IOException

internal data class Resource<T>(val value: T? = null, val failed: Boolean = false)

/** Bounded session data, used for the very first measure while the remote value revalidates. */
internal class ResourceMemory<T> {
    private val latest = LinkedHashMap<List<Any?>, Resource<T>>(12, .75f, true)
    operator fun get(key: List<Any?>) = latest[key]
    operator fun set(key: List<Any?>, value: Resource<T>) {
        latest[key] = value
        if (latest.size > 12) latest.remove(latest.keys.first())
    }
}

@Composable
internal fun <T> resource(vararg keys: Any?, cache: ResourceMemory<T>? = null, attempt: Int = 0, kept: (suspend () -> T?)? = null,
                          block: suspend () -> T): Resource<T> {
    val key = keys.toList()
    var state by remember(cache, key) { mutableStateOf(cache?.get(key) ?: Resource<T>()) }
    // A new attempt leaves what is there in place until it has an answer.
    LaunchedEffect(*keys, attempt) {
        // What was read last time stands there while the network is asked.
        if (state.value == null && kept != null) try {
            kept()?.let { state = Resource(it) }
        } catch (e: CancellationException) { throw e } catch (_: Exception) { }
        try {
            val answer = block()
            if (state.value != answer) state = Resource(answer)
            cache?.set(key, state)
        }
        catch (e: CancellationException) { throw e }
        catch (error: Exception) {
            if (state.value == null || error !is IOException || !error.allowsOffline) {
                state = Resource(failed = true)
                cache?.set(key, state)
            }
        }
    }
    return state
}

/** The service publishes usage covers on type-scoped directories. Global counts stay global. */
@Composable
private fun directory(model: ExploreModel, repository: PrompixRepository, kind: String?, refresh: Int, library: LibraryState): Resource<Browse> {
    val visibility = GalleryVisibility(library)
    val locale = contentLocale()
    val main = resource(repository, kind, visibility, locale, cache = model.directories, attempt = refresh,
        kept = { repository.keptBrowse(kind) }) { repository.browse(kind) }
    val counts = main.value ?: return main
    if (kind != null || counts.uses.isEmpty() || counts.uses.any { it.coverUrl != null }) return main
    val sample = resource(repository, "image", visibility, locale, cache = model.directories, attempt = refresh,
        kept = { repository.keptBrowse("image") }) { repository.browse("image") }.value ?: return main
    return remember(counts, sample) {
        val covers = sample.uses.associate { it.id to it.coverUrl }
        Resource(counts.copy(uses = counts.uses.map { it.copy(coverUrl = covers[it.id]) }))
    }
}

/** Asks for the directories of the other kinds while one is being read, so that a change of kind finds them there. */
@Composable
private fun OtherKinds(model: ExploreModel, repository: PrompixRepository, kind: String, retry: Int, library: LibraryState) {
    val visibility = GalleryVisibility(library)
    val locale = contentLocale()
    LaunchedEffect(repository, kind, visibility, locale, retry) {
        for (id in kindLabels.keys) if (id != kind) try {
            val category = id.ifBlank { null }
            val place = listOf(repository, category, visibility, locale)
            val found = model.directories[place]?.value ?: repository.browse(category).also { model.directories[place] = Resource(it) }
            val people = listOf(repository, id, library.removed, library.hiddenCreators, retry)
            if (model.creatorRails[people]?.value == null) model.creatorRails[people] = Resource(suggestedCreators(repository, category))
            model.warmCovers(found.uses.filter { it.count > 0 }.mapNotNull(Facet::coverUrl).take(6).map(::coverThumbnail))
        } catch (e: CancellationException) { throw e } catch (_: Exception) {
            // It is asked for again when it is chosen.
        }
    }
}

/** Only the sorted directory comes with a work of each. */
private suspend fun suggestedCreators(repository: PrompixRepository, kind: String?) = repository.creators(sort = "recommended", kind = kind).items.take(10)

/** The word as the directory has it, with its count and the cover it was tapped on. */
@Composable
internal fun knownFacet(model: ExploreModel, repository: PrompixRepository, library: LibraryState, kind: String?, type: String, id: String): Facet? {
    val directory = directory(model, repository, kind, 0, library).value ?: return null
    return (if (type == "model") directory.models else directory.uses + directory.styles + directory.subjects).firstOrNull { it.id == id }
}

internal fun List<Facet>.displayModels(): List<Facet> = mapNotNull { facet ->
    modelFamilyLabel(facet.id)?.takeIf { facet.count > 0 }?.let { facet.copy(name = it) }
}

/** What the first screen of the gallery asks for, asked while the introduction still covers it. */
@Composable
internal fun AwaitHome(model: ExploreModel, repository: PrompixRepository, library: LibraryState) {
    val uses = directory(model, repository, null, 0, library).value?.uses.orEmpty()
    val issue = resource(repository, LocalDate.now().toString(), contentLocale(), cache = model.issues, kept = { repository.keptPack(LocalDate.now().toString()) }) {
        repository.pack(date = LocalDate.now().toString())
    }.value
    LaunchedEffect(issue) { issue?.let { model.warm(it.items.filter(library::visible).take(6)) } }
    LaunchedEffect(uses) { model.warmCovers(uses.filter { it.count > 0 }.take(4).mapNotNull(Facet::coverUrl).map(::coverThumbnail)) }
}

internal val sortLabels = linkedMapOf("recommended" to R.string.discover_recommended, "latest" to R.string.discover_latest,
    "heat" to R.string.discover_heat, "random" to R.string.discover_random)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun Home(model: ExploreModel, repository: PrompixRepository, library: LibraryState, settings: () -> Unit,
                  navigate: Navigate, onOpen: (Work) -> Unit, action: Action,
                  onHome: (Work) -> Unit, onOpenVersion: (Work, String) -> Unit) {
    val synced by repository.removalsReady.collectAsState()
    val resume = remember(synced, library) { library.resumable(synced) }
    var kind by rememberSaveable { mutableStateOf("") }
    val holder = rememberSaveableStateHolder()
    val kinds = kindLabels.keys.toList()
    val tabPosition = galleryTabPosition(kinds, kind)
    val context = LocalContext.current
    holder.SaveableStateProvider(kind) {
        var filter by rememberSaveable(stateSaver = WallFilter.Saver) { mutableStateOf(WallFilter()) }
        val sort = filter.sort
        val plain = kind.isEmpty() && !filter.isSet
        var showFilters by rememberSaveable { mutableStateOf(false) }
        var refresh by rememberSaveable { mutableIntStateOf(0) }
        var round by rememberSaveable { mutableIntStateOf(0) }
        var renewing by remember { mutableStateOf(false) }
        val category = kind.ifBlank { null }
        val metadata = directory(model, repository, category, refresh, library)
        val day = LocalDate.now().toString()
        val issueResult = if (plain)
            resource(repository, day, contentLocale(), cache = model.issues, attempt = refresh, kept = { repository.keptPack(day) }) { repository.pack(date = day) } else Resource<Issue>()
        val sessionKey = "$kind/$sort/${filter.session}"
        val seed = if (sort in listOf("recommended", "random")) key(model.generation) {
            rememberSaveable(sessionKey, round) { model.session(sessionKey) }
        } else null
        // Another filter goes on with the interests of the wall before it, so that nothing waits for them again.
        val settled = remember(model.generation, model.interests) { arrayOfNulls<List<String>>(1) }
        // A cursor is bound to the interests chosen at the start of its session.
        var sessionInterests by key(model.generation, seed, model.interests) {
            rememberSaveable { mutableStateOf<List<String>?>(if (sort == RECOMMENDED) model.preparedTopics() ?: settled[0] else emptyList()) }
        }
        LaunchedEffect(model.interests, model.learning, seed) {
            if (sessionInterests == null) sessionInterests = model.newSessionTopics()
        }
        val interests = sessionInterests
        SideEffect { if (sort == RECOMMENDED && interests != null) settled[0] = interests }
        val query = FeedQuery(kind = category, sort = sort, facet = filter.facet, modelFamily = filter[FilterGroup.MODEL], creator = filter[FilterGroup.CREATOR],
            interests = if (sort == "recommended") interests.orEmpty() else emptyList(), seed = seed)
        val issueLabel = stringResource(R.string.discover_today)
        val originMemory = LocalGalleryWallMemory.current
        fun refreshAll() {
            model.releaseReturn(query)
            originMemory?.leaveCheckpoint(query)
            refresh++
            model.forgetCounts()
            if (seed == null) model.fetch(query, refresh = true)
            else if (!renewing) action {
                renewing = true
                try {
                    model.renew(sessionKey, query)
                    round++
                } finally { renewing = false }
            }
        }
        val wall = model.displayedWall(query)
        LaunchedEffect(query, wall.ready, wall.kept) {
            // Once this visit has all it needs, the first page of the next one is fetched, pictures too.
            if (model.isHome(query) && wall.ready && !wall.kept) { delay(2_500); model.setAside() }
        }
        LaunchedEffect(query, wall.ready, wall.offline) {
            if (model.isHome(query) && wall.ready && !wall.offline) { delay(1_000); model.lookAhead() }
        }
        val uses = FilterOffer.tiles(kind, metadata.value?.uses.orEmpty())
        val directoryFinished = metadata.value != null || metadata.failed
        // Until the directory has answered, its row stands there empty: nothing below it moves when it comes.
        val showShortcuts = kind != "game" && (uses.isNotEmpty() || !directoryFinished ||
            kind.isEmpty() && wall.ready && !wall.bundled && !wall.offline && !wall.failed)
        val visibility = GalleryVisibility(library)
        val pendingOrigin = originMemory?.restored
        val checkpoint = remember(query, pendingOrigin) { pendingOrigin?.takeIf { it.matches(query) } }
        val toolsVisible = showShortcuts && checkpoint?.shortcuts != false
        val original = model.displayedHome(query, WallExtras.Home(day, visibility, uses, toolsVisible,
            issueResult.value?.takeIf { checkpoint?.issue != false && it.homeEligible(library) }))
        val shown = if (metadata.failed || issueResult.failed) original.copy(
            uses = if (metadata.failed) emptyList() else original.uses,
            issue = if (issueResult.failed) null else original.issue
        ) else original
        val headerReady = (checkpoint?.issue != true || issueResult.value != null || issueResult.failed) &&
            (checkpoint?.shortcuts != true || directoryFinished)
        val issueAwaited = plain && checkpoint == null &&
            issueResult.value == null && !issueResult.failed
        val wanted = filter.counted(category)
        val counts = model.counts(kind, wanted, metadata.value)
        // The whole kind is counted once the panel asks who makes its works, each combination as soon as it is chosen.
        LaunchedEffect(wanted, showFilters, refresh) { if (filter.isNarrowed || showFilters) model.count(kind, wanted) }
        LaunchedEffect(kind, metadata.value) { metadata.value?.let { model.rememberLine(kind, it.counts()) } }
        fun choose(choice: FilterChoice) { filter = filter.toggle(choice) }
        var lineTop by remember { mutableIntStateOf(0) }
        val gridTop = with(LocalDensity.current) { GRID_TOP.roundToPx() }
        val header: @Composable () -> Unit = {
            DiscoverHeader(kind, tabPosition, filtered = filter.isSet, pick = { kind = it }, filters = { showFilters = true }, settings = settings) {
                if (shown.tools) {
                    Spacer(Modifier.height(4.dp))
                    HomeUses(shown.uses, { facet, _ -> choose(FilterChoice(FilterGroup.USE, facet.id)) },
                        if (kind.isEmpty()) ({ action { context.visit("image-to-prompt") } }) else null, waiting = !directoryFinished && shown.uses.isEmpty(),
                        chosen = filter[FilterGroup.USE].orEmpty(), resume = resume.takeIf { kind.isEmpty() }, onResume = { onOpenVersion(it.work, it.id) })
                }
                Box(Modifier.onPlaced { lineTop = it.positionInParent().y.roundToInt() + gridTop }) {
                    FilterLineRow(kind, filter, model.line(kind), counts, if (shown.tools) shown.uses.mapTo(mutableSetOf(), Facet::id) else emptySet(), ::choose)
                }
            }
        }
        if (interests == null) {
            ArtworkGrid {
                item(span = androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan.FullLine) { header() }
                if (issueAwaited) item { IssueContactSheet(null, library) { } }
                wallPlaceholders()
            }
        } else RemoteWall(model, repository, query, library, if (model.isHome(query)) onHome else onOpen,
            action, onRefresh = ::refreshAll, renewing = renewing,
            extras = shown, headerReady = headerReady, clear = if (filter.isNarrowed) ({ filter = WallFilter() }) else null,
            // A word tapped on the line stays under the finger. With the panel up there is half a window left, and it belongs to the works.
            place = "home/$kind", restart = { at -> if (showFilters) lineTop else at ?: 0 },
            over = { away -> FilterBlock(filter, away && !showFilters, Modifier.align(Alignment.TopEnd)) { showFilters = true } },
            lead = if (shown.issue == null && !issueAwaited) null else ({
                IssueContactSheet(shown.issue, library) { shown.issue?.let { model.openedIssue = it; navigate("issue", it.date, issueLabel) } }
            }), header = header)
        if (showFilters) FilterPanel(kind, filter, counts, choose = { choice ->
            // The panel lists every order, so its choice is replaced and never let go. Shuffle again deals anew.
            if (choice.group != FilterGroup.SORT) choose(choice)
            else if (!filter.has(choice)) choose(choice)
            else if (choice.id == "random") refreshAll()
        }, clear = { filter = WallFilter() }, close = { showFilters = false })
    }
}

@Composable
internal fun DiscoverHeader(kind: String, position: State<Float>, filtered: Boolean, pick: (String) -> Unit,
                            filters: () -> Unit, settings: () -> Unit, shortcuts: @Composable () -> Unit) {
    Column {
        Heading("Prompix", brand = true, inset = 0.dp) {
            IconButton(onClick = filters) {
                Box {
                    Icon(Icons.Outlined.Tune, stringResource(R.string.discover_filters))
                    if (filtered) Spacer(Modifier.align(Alignment.TopEnd).size(6.dp)
                        .background(MaterialTheme.colorScheme.onSurface))
                }
            }
            IconButton(onClick = settings) { Icon(Icons.Outlined.Settings, stringResource(R.string.discover_settings)) }
        }
        GalleryTabs(kindLabels.keys.toList(), kind, { stringResource(kindLabels.getValue(it)) }, position = position, onSelect = pick)
        shortcuts()
    }
}

@Composable
internal fun Chips(ids: List<String>, selection: String, label: @Composable (String) -> String, inset: Dp = GallerySpacing.page - 12.dp, pick: (String) -> Unit) {
    LazyRow(contentPadding = PaddingValues(horizontal = inset)) {
        items(ids, key = { it }) { id -> WordChip(label(id), selection == id, quiet = true) { pick(id) } }
    }
}

@Composable
internal fun Search(model: ExploreModel, repository: PrompixRepository, library: LibraryState, navigate: Navigate,
                    onOpen: (Work) -> Unit, action: Action) {
    var raw by rememberSaveable { mutableStateOf("") }
    var kind by rememberSaveable { mutableStateOf("") }
    var retry by rememberSaveable { mutableIntStateOf(0) }
    var committed by rememberSaveable { mutableStateOf("") }
    val query = raw.trim()
    val valid = query.length <= 120 && query.split(Regex("\\s+")).size <= 8
    val focus = LocalFocusManager.current
    LaunchedEffect(query) {
        if (query.isNotEmpty() && valid) delay(320)
        committed = query
    }
    Column(Modifier.fillMaxSize()) {
        Heading(stringResource(R.string.discover_search))
        SearchInput(raw, { raw = it }, inset = GallerySpacing.wall) {
            if (valid && query.isNotEmpty()) { model.rememberSearch(query); committed = query; focus.clearFocus() }
        }
        GalleryTabs(kindLabels.keys.toList(), kind, { stringResource(kindLabels.getValue(it)) },
            modifier = Modifier.padding(horizontal = GallerySpacing.wall)) { kind = it }
        when {
            !valid -> EmptyState(stringResource(R.string.discover_search_limit))
            // What is there stays until the next words are asked for.
            query.isNotEmpty() && committed.isNotEmpty() -> key(kind, committed) {
                val matchResult = resource(repository, committed, kind, library.hiddenCreators, retry, cache = model.creatorResults) {
                    repository.creators(q = committed, kind = kind.ifBlank { null }).items.take(6)
                }
                var exact by rememberSaveable(kind, committed) { mutableStateOf(false) }
                val workQuery = FeedQuery(kind = kind.ifBlank { null }, q = committed, recoverTopic = !exact)
                val topic = model.displayedWall(workQuery).matchedTopic
                val pendingOrigin = LocalGalleryWallMemory.current?.restored
                val checkpoint = remember(workQuery, pendingOrigin) { pendingOrigin?.takeIf { it.matches(workQuery) } }
                val liveMatches = if (checkpoint?.creatorRow == false) emptyList() else matchResult.value.orEmpty()
                val matches = (if (matchResult.failed) emptyList() else
                    (model.extrasAtOpen(workQuery) as? WallExtras.Search)?.creators ?: liveMatches)
                    .filterNot { match -> library.hiddenCreators.any { it.id == match.id } }
                RemoteWall(model, repository, workQuery, library, { work ->
                    model.rememberSearch(committed)
                    focus.clearFocus()
                    onOpen(work)
                }, action, extras = WallExtras.Search(matches),
                    headerReady = checkpoint?.creatorRow != true || matchResult.value != null || matchResult.failed, onRefresh = { retry++; model.fetch(workQuery, refresh = true) }) {
                    if (topic != null) {
                        Row(Modifier.fillMaxWidth().padding(start = GallerySpacing.page - GallerySpacing.wall),
                            verticalAlignment = Alignment.CenterVertically) {
                            Text(stringResource(R.string.guide_matched, topic), Modifier.weight(1f),
                                color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                            TextButton(onClick = { exact = true }) { Text(stringResource(R.string.guide_exact)) }
                        }
                    }
                    if (matches.isNotEmpty()) {
                        Column {
                            SectionTitle(stringResource(R.string.discover_creators), inset = GallerySpacing.page - GallerySpacing.wall)
                            LazyRow(contentPadding = PaddingValues(horizontal = GallerySpacing.page - GallerySpacing.wall),
                                horizontalArrangement = Arrangement.spacedBy(GallerySpacing.gap)) {
                                items(matches, key = Creator::id) { creator ->
                                    Row(Modifier.heightIn(min = 48.dp).widthIn(max = 240.dp).background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                        .clickable(role = Role.Button) {
                                            model.rememberSearch(committed)
                                            focus.clearFocus()
                                            navigate("creator", creator.id, creator.name)
                                        }.padding(end = 12.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                                        CreatorFace(creator, 48.dp)
                                        Text(creator.name, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                            style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                                    }
                                }
                            }
                        }
                    }
                }
            }
            else -> {
                val browse = directory(model, repository, kind.ifBlank { null }, retry, library)
                val people = resource(repository, kind, library.removed, library.hiddenCreators, retry, cache = model.creatorRails) { suggestedCreators(repository, kind.ifBlank { null }) }
                val creatorsTitle = stringResource(R.string.discover_creators)
                if (browse.value != null) OtherKinds(model, repository, kind, retry, library)
                LazyColumn(contentPadding = PaddingValues(bottom = 16.dp + LocalPageFoot.current)) {
                    if (model.recent.isNotEmpty()) {
                        item {
                            SectionTitle(stringResource(R.string.discover_recent), action = stringResource(R.string.discover_clear), onAction = model::clearRecent)
                            LazyRow(contentPadding = PaddingValues(horizontal = GallerySpacing.wall), horizontalArrangement = Arrangement.spacedBy(GallerySpacing.gap)) {
                                items(model.recent, key = { it }) { term -> WordChip(term) { raw = term } }
                            }
                        }
                    }
                    if (browse.failed) item { EmptyState(stringResource(R.string.discover_load_error)) { retry++ } }
                    else if (browse.value == null) item { DirectoryLoading() }
                    browse.value?.let { directory ->
                        val groups = listOf(R.string.discover_uses to directory.uses, R.string.discover_styles to directory.styles,
                            R.string.discover_subjects to directory.subjects, R.string.discover_models to directory.models.displayModels())
                        groups.forEach { (heading, entries) ->
                            val available = entries.filter { it.count > 0 }
                            if (available.isNotEmpty()) item(key = "$kind/$heading") {
                                // The uses of games have no pictures and are words like everything else.
                                DirectoryGroup(stringResource(heading), available, images = heading == R.string.discover_uses &&
                                    (kind.isEmpty() || available.any { it.coverUrl != null })) { facet, name ->
                                    navigate(if (heading == R.string.discover_models) "model/$kind" else "facet/$kind", facet.id, name)
                                }
                            }
                            // The people behind the works follow the uses, as on the website.
                            if (heading == R.string.discover_uses && !people.failed) item(key = "$kind/creators") {
                                CreatorRail(people.value?.filterNot { person -> library.hiddenCreators.any { it.id == person.id } }, library.removed,
                                    { navigate("creators", "", creatorsTitle) }) { model.retain(it); navigate("creator", it.id, it.name) }
                            }
                        }
                    }
                }
            }
        }
    }
}


@Composable
internal fun SearchInput(value: String, onChange: (String) -> Unit, hint: String = stringResource(R.string.discover_search_hint),
                         limit: Int = 140, inset: Dp = GallerySpacing.page, paper: Color? = null, submit: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    BasicTextField(value, { onChange(it.take(limit)) }, Modifier.fillMaxWidth().padding(horizontal = inset)
        .semantics { contentDescription = hint }, singleLine = true,
        textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.onSurface), cursorBrush = SolidColor(colors.onSurface),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { submit() })) { field ->
        Row(Modifier.heightIn(min = 48.dp).background(paper ?: colors.surfaceContainerHigh).padding(start = 13.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.Search, null, Modifier.size(21.dp), tint = colors.onSurfaceVariant)
            Spacer(Modifier.width(10.dp))
            Box(Modifier.weight(1f).padding(vertical = 10.dp), contentAlignment = Alignment.CenterStart) {
                if (value.isEmpty()) Text(hint, style = MaterialTheme.typography.bodyLarge, color = colors.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                field()
            }
            if (value.isEmpty()) Spacer(Modifier.width(16.dp)) else IconButton(onClick = { onChange("") }) {
                Icon(Icons.Outlined.Close, stringResource(R.string.discover_clear), Modifier.size(20.dp), tint = colors.onSurfaceVariant)
            }
        }
    }
}
