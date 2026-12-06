package ai.prompix.android.discover

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ai.prompix.android.R
import ai.prompix.android.data.*
import coil3.compose.AsyncImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import java.time.LocalDate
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
internal fun <T> resource(vararg keys: Any?, cache: ResourceMemory<T>? = null, block: suspend () -> T): Resource<T> {
    val key = keys.toList()
    var state by remember(cache, key) { mutableStateOf(cache?.get(key) ?: Resource<T>()) }
    LaunchedEffect(*keys) {
        try {
            state = Resource(block())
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
    val main = resource(repository, kind, refresh, visibility, locale, cache = model.directories) { repository.browse(kind) }
    val counts = main.value ?: return main
    if (kind != null || counts.uses.isEmpty() || counts.uses.any { it.coverUrl != null }) return main
    val sample = resource(repository, "image", refresh, visibility, locale, cache = model.directories) { repository.browse("image") }.value ?: return main
    return remember(counts, sample) {
        val covers = sample.uses.associate { it.id to it.coverUrl }
        Resource(counts.copy(uses = counts.uses.map { it.copy(coverUrl = covers[it.id]) }))
    }
}

internal fun List<Facet>.displayModels(): List<Facet> = mapNotNull { facet ->
    modelFamilyLabel(facet.id)?.takeIf { facet.count > 0 }?.let { facet.copy(name = it) }
}

private val sortLabels = linkedMapOf("recommended" to R.string.discover_recommended, "latest" to R.string.discover_latest,
    "heat" to R.string.discover_heat, "random" to R.string.discover_random)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun Home(model: ExploreModel, repository: PrompixRepository, library: LibraryState, settings: () -> Unit,
                  navigate: Navigate, onOpen: (Work) -> Unit, action: Action) {
    var kind by rememberSaveable { mutableStateOf("") }
    val holder = rememberSaveableStateHolder()
    val kinds = kindLabels.keys.toList()
    val tabPosition = galleryTabPosition(kinds, kind)
    val context = LocalContext.current
    holder.SaveableStateProvider(kind) {
        var sort by rememberSaveable { mutableStateOf("recommended") }
        var family by rememberSaveable { mutableStateOf("") }
        var showFilters by rememberSaveable { mutableStateOf(false) }
        var refresh by rememberSaveable { mutableIntStateOf(0) }
        val category = kind.ifBlank { null }
        val metadata = directory(model, repository, category, refresh, library)
        val day = LocalDate.now().toString()
        val issueResult = if (kind.isEmpty() && family.isEmpty() && sort == "recommended")
            resource(repository, day, contentLocale(), refresh, cache = model.issues) { repository.pack(date = day) } else Resource<Issue>()
        val sessionKey = "$kind/$sort/$family"
        val seed = if (sort in listOf("recommended", "random")) rememberSaveable(sessionKey, refresh) {
            model.session(sessionKey)
        } else null
        // A cursor is bound to the interests chosen at the start of its session.
        var sessionInterests by rememberSaveable(model.interests, model.learning, seed) {
            mutableStateOf<List<String>?>(if (sort == "recommended") null else emptyList())
        }
        LaunchedEffect(model.interests, model.learning, seed) {
            if (sessionInterests == null) sessionInterests = model.newSessionTopics()
        }
        val interests = sessionInterests
        val query = FeedQuery(kind = category, sort = sort, modelFamily = family.ifBlank { null },
            interests = if (sort == "recommended") interests.orEmpty() else emptyList(), seed = seed)
        val issueLabel = stringResource(R.string.discover_today)
        val originMemory = LocalGalleryWallMemory.current
        fun refreshAll() {
            model.releaseReturn(query)
            originMemory?.leaveCheckpoint(query)
            if (seed != null) model.rotateSession(sessionKey)
            refresh++
            if (seed == null) model.fetch(query, refresh = true)
        }
        val uses = metadata.value?.uses.orEmpty().filter { it.count > 0 }
        val wall = model.displayedWall(query)
        val directoryFinished = metadata.value != null || metadata.failed
        val showShortcuts = uses.isNotEmpty() || (directoryFinished && wall.ready &&
            !wall.bundled && !wall.offline && !wall.failed)
        val visibility = GalleryVisibility(library)
        val pendingOrigin = originMemory?.restored
        val checkpoint = remember(query, pendingOrigin) { pendingOrigin?.takeIf { it.matches(query) } }
        val toolsVisible = kind.isEmpty() && family.isEmpty() && sort == "recommended" && showShortcuts && checkpoint?.shortcuts != false
        val original = model.displayedHome(query, WallExtras.Home(day, visibility, uses, toolsVisible,
            issueResult.value?.takeIf { checkpoint?.issue != false && it.homeEligible(library) }))
        val shown = if (metadata.failed || issueResult.failed) original.copy(
            uses = if (metadata.failed) emptyList() else original.uses,
            issue = if (issueResult.failed) null else original.issue
        ) else original
        val headerReady = (checkpoint?.issue != true || issueResult.value != null || issueResult.failed) &&
            (checkpoint?.shortcuts != true || directoryFinished)
        val header: @Composable () -> Unit = {
            DiscoverHeader(kind, tabPosition, filtered = family.isNotEmpty() || sort != "recommended",
                pick = { kind = it }, filters = { showFilters = true }, settings = settings) {
                if (kind.isEmpty() && family.isEmpty() && sort == "recommended" && shown.tools) {
                    Spacer(Modifier.height(4.dp))
                    HomeUses(shown.uses, { facet, name -> navigate("facet/$kind", facet.id, name) },
                        { action { context.visit("image-to-prompt") } })
                }
            }
        }
        if (interests == null) {
            ArtworkGrid {
                item(span = androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan.FullLine) { header() }
                wallPlaceholders()
            }
        } else key(query) {
            RemoteWall(model, repository, query, library, onOpen, action, onRefresh = ::refreshAll,
                extras = shown, headerReady = headerReady, lead = shown.issue?.let { edition ->
                    @Composable { IssueContactSheet(edition, library) { navigate("issue", edition.date, issueLabel) } }
                }, header = header)
        }
        if (showFilters) ModalBottomSheet(onDismissRequest = { showFilters = false }) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) { SectionTitle(stringResource(R.string.discover_sort)) }
                    TextButton(onClick = { showFilters = false; refreshAll() }, modifier = Modifier.padding(end = 8.dp)) {
                        Icon(Icons.Outlined.Refresh, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.discover_refresh))
                    }
                }
                Chips(sortLabels.keys.toList(), sort, { stringResource(sortLabels.getValue(it)) }) {
                    if (it == "random" && sort == it) refreshAll()
                    sort = it
                }
                val models = metadata.value?.models.orEmpty().displayModels()
                if (models.isNotEmpty()) {
                    SectionTitle(stringResource(R.string.discover_models))
                    SheetRow(stringResource(R.string.discover_all)) { family = ""; showFilters = false }
                    models.forEach { facet ->
                        ListItem(headlineContent = { Text(facet.name) },
                            trailingContent = { if (family == facet.id) Icon(Icons.Outlined.Check, null) },
                            modifier = Modifier.clickable { family = facet.id; showFilters = false })
                    }
                }
                TextButton(onClick = { showFilters = false }, modifier = Modifier.align(Alignment.End).padding(end = 16.dp)) {
                    Text(stringResource(R.string.discover_apply))
                }
            }
        }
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
                        .background(MaterialTheme.colorScheme.onSurface, CircleShape))
                }
            }
            IconButton(onClick = settings) { Icon(Icons.Outlined.Settings, stringResource(R.string.discover_settings)) }
        }
        GalleryTabs(kindLabels.keys.toList(), kind, { stringResource(kindLabels.getValue(it)) }, position = position, onSelect = pick)
        shortcuts()
    }
}

@Composable
internal fun Chips(ids: List<String>, selection: String, label: @Composable (String) -> String, pick: (String) -> Unit) {
    LazyRow(contentPadding = PaddingValues(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        items(ids, key = { it }) { id ->
            FilterChip(selected = selection == id, onClick = { pick(id) }, label = { Text(label(id)) },
                shape = CircleShape, colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = MaterialTheme.colorScheme.onSurface,
                    selectedLabelColor = MaterialTheme.colorScheme.surface))
        }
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
        SearchInput(raw, { raw = it }) {
            if (valid && query.isNotEmpty()) { model.rememberSearch(query); committed = query; focus.clearFocus() }
        }
        GalleryTabs(kindLabels.keys.toList(), kind, { stringResource(kindLabels.getValue(it)) },
            modifier = Modifier.padding(horizontal = GallerySpacing.page)) { kind = it }
        when {
            !valid -> EmptyState(stringResource(R.string.discover_search_limit))
            query.isNotEmpty() && query != committed -> LinearProgressIndicator(Modifier.fillMaxWidth())
            query.isNotEmpty() -> key(kind, committed) {
                val matchResult = resource(repository, committed, kind, library.hiddenCreators, retry, cache = model.creatorResults) {
                    repository.creators(q = committed, kind = kind.ifBlank { null }).items.take(6)
                }
                val workQuery = FeedQuery(kind = kind.ifBlank { null }, q = committed)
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
                    if (matches.isNotEmpty()) {
                        Column {
                            SectionTitle(stringResource(R.string.discover_creators), inset = GallerySpacing.page - GallerySpacing.wall)
                            LazyRow(contentPadding = PaddingValues(horizontal = GallerySpacing.page - GallerySpacing.wall),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(matches, key = Creator::id) { creator ->
                                    AssistChip(onClick = {
                                        model.rememberSearch(committed)
                                        focus.clearFocus()
                                        navigate("creator", creator.id, creator.name)
                                    }, label = { Text(creator.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                        leadingIcon = {
                                            if (creator.avatarUrl != null) AsyncImage(creator.avatarUrl, null,
                                                Modifier.size(24.dp).clip(CircleShape), contentScale = ContentScale.Crop)
                                            else Icon(Icons.Outlined.Person, null)
                                        })
                                }
                            }
                        }
                    }
                }
            }
            else -> {
                val browse = directory(model, repository, kind.ifBlank { null }, retry, library)
                val creatorPreviews = resource(repository, kind, library.removed, library.hiddenCreators, retry) {
                    repository.creators(kind = kind.ifBlank { null }).items.filter { it.avatarUrl != null }.take(3)
                }.value.orEmpty()
                val creatorsTitle = stringResource(R.string.discover_creators)
                LazyColumn(contentPadding = PaddingValues(bottom = 16.dp)) {
                    if (model.recent.isNotEmpty()) {
                        item {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.weight(1f)) { SectionTitle(stringResource(R.string.discover_recent)) }
                                TextButton(onClick = model::clearRecent) { Text(stringResource(R.string.discover_clear)) }
                            }
                            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                items(model.recent, key = { it }) { term -> SuggestionChip(onClick = { raw = term }, label = { Text(term) }) }
                            }
                        }
                    }
                    item {
                        CreatorDirectoryRow(creatorPreviews) { navigate("creators", "", creatorsTitle) }
                    }
                    if (browse.failed) item { EmptyState(stringResource(R.string.discover_load_error)) { retry++ } }
                    else if (browse.value == null) item { DirectoryLoading() }
                    browse.value?.let { directory ->
                        val groups = listOf(R.string.discover_uses to directory.uses, R.string.discover_styles to directory.styles,
                            R.string.discover_subjects to directory.subjects, R.string.discover_models to directory.models.displayModels())
                        groups.forEach { (heading, entries) ->
                            val available = entries.filter { it.count > 0 }
                            if (available.isNotEmpty()) item(key = "$kind/$heading") {
                                DirectoryGroup(stringResource(heading), available, images = heading == R.string.discover_uses) { facet, name ->
                                    navigate(if (heading == R.string.discover_models) "model/$kind" else "facet/$kind", facet.id, name)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}


@Composable
internal fun SearchInput(value: String, onChange: (String) -> Unit, submit: () -> Unit) {
    val hint = stringResource(R.string.discover_search_hint)
    OutlinedTextField(value = value, onValueChange = { onChange(it.take(140)) }, singleLine = true,
        placeholder = { Text(stringResource(R.string.discover_search_hint)) }, modifier = Modifier.fillMaxWidth()
            .padding(horizontal = GallerySpacing.page).semantics { contentDescription = hint },
        shape = RoundedCornerShape(24.dp), colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            unfocusedBorderColor = Color.Transparent), leadingIcon = { Icon(Icons.Outlined.Search, null) },
        trailingIcon = {
            if (value.isNotEmpty()) IconButton(onClick = { onChange("") }) {
                Icon(Icons.Outlined.Close, stringResource(R.string.discover_clear))
            }
        },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { submit() }))
}
