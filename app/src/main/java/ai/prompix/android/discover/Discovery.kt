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
import androidx.compose.ui.draw.clip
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

internal data class Resource<T>(val value: T? = null, val failed: Boolean = false)

@Composable
internal fun <T> resource(vararg keys: Any?, block: suspend () -> T): Resource<T> {
    var state by remember(*keys) { mutableStateOf(Resource<T>()) }
    LaunchedEffect(*keys) {
        try { state = Resource(block()) }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { state = Resource(failed = true) }
    }
    return state
}

/** The service publishes usage covers on type-scoped directories. Global counts stay global. */
@Composable
private fun directory(repository: PrompixRepository, kind: String?, refresh: Int, library: LibraryState): Resource<Browse> {
    val hidden = library.hiddenCreators.map { it.id }
    val main = resource(repository, kind, refresh, library.removed, hidden) { repository.browse(kind) }
    val counts = main.value ?: return main
    if (kind != null || counts.uses.isEmpty() || counts.uses.any { it.coverUrl != null }) return main
    val sample = resource(repository, refresh, library.removed, hidden) { repository.browse("image") }.value ?: return main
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
    val context = LocalContext.current
    holder.SaveableStateProvider(kind) {
        var sort by rememberSaveable { mutableStateOf("recommended") }
        var family by rememberSaveable { mutableStateOf("") }
        var showFilters by rememberSaveable { mutableStateOf(false) }
        var refresh by rememberSaveable { mutableIntStateOf(0) }
        val category = kind.ifBlank { null }
        val metadata = directory(repository, category, refresh, library)
        val issue = if (kind.isEmpty() && family.isEmpty() && sort == "recommended")
            resource(repository, refresh) { repository.pack() }.value else null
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
        if (interests == null) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            return@SaveableStateProvider
        }
        val query = FeedQuery(kind = category, sort = sort, modelFamily = family.ifBlank { null },
            interests = if (sort == "recommended") interests else emptyList(), seed = seed)
        val issueLabel = stringResource(R.string.discover_today)
        fun refreshAll() {
            if (seed != null) model.rotateSession(sessionKey)
            refresh++
            if (seed == null) model.fetch(query, refresh = true)
        }
        key(query) {
            RemoteWall(model, repository, query, library, onOpen, action, onRefresh = ::refreshAll) {
                Column {
                    Heading("Prompix", brand = true) {
                        IconButton(onClick = { showFilters = true }) { Icon(Icons.Outlined.Tune, stringResource(R.string.discover_filters)) }
                        IconButton(onClick = settings) { Icon(Icons.Outlined.Settings, stringResource(R.string.discover_settings)) }
                    }
                    Chips(kindLabels.keys.toList(), kind, { stringResource(kindLabels.getValue(it)) }) { kind = it }
                    val uses = metadata.value?.uses.orEmpty().filter { it.count > 0 }
                    LazyRow(contentPadding = PaddingValues(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(uses.take(9), key = Facet::id) { facet ->
                            val name = facetName(facet.id, facet.name)
                            Row(Modifier.clip(RoundedCornerShape(8.dp)).clickable { navigate("facet/$kind", facet.id, name) }
                                .heightIn(min = 48.dp).padding(horizontal = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                                facet.coverUrl?.let { url ->
                                    AsyncImage(url, null, Modifier.size(34.dp).clip(RoundedCornerShape(6.dp)), contentScale = ContentScale.Crop)
                                    Spacer(Modifier.width(6.dp))
                                }
                                Text(name, style = MaterialTheme.typography.labelLarge)
                            }
                        }
                        item {
                            AssistChip(onClick = { action { context.visit("image-to-prompt") } },
                                leadingIcon = { Icon(Icons.Outlined.ImageSearch, null, Modifier.size(18.dp)) },
                                label = { Text(stringResource(R.string.discover_tool)) })
                        }
                    }
                    if (issue != null && issue.homeEligible(library)) {
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surface)
                            .clickable { navigate("issue", issue.date, issueLabel) }.padding(8.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.height(72.dp).width(100.dp).clip(RoundedCornerShape(6.dp)),
                                verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                issue.items.filter(library::visible).take(6).chunked(3).forEach { row ->
                                    Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                        row.forEach { work -> AsyncImage(work.previewUrl, null,
                                            Modifier.weight(1f).fillMaxHeight(), contentScale = ContentScale.Crop) }
                                    }
                                }
                            }
                            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                                Text(issueLabel, style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace)
                                Text(issue.title.ifBlank { issue.date }, style = MaterialTheme.typography.titleMedium, maxLines = 2,
                                    overflow = TextOverflow.Ellipsis)
                            }
                            Icon(Icons.Outlined.ChevronRight, null)
                        }
                    }
                }
            }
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
        Chips(kindLabels.keys.toList(), kind, { stringResource(kindLabels.getValue(it)) }) { kind = it }
        when {
            !valid -> EmptyState(stringResource(R.string.discover_search_limit))
            query.isNotEmpty() && query != committed -> LinearProgressIndicator(Modifier.fillMaxWidth())
            query.isNotEmpty() -> key(kind, committed) {
                val matches = resource(repository, committed, kind, library.hiddenCreators, retry) {
                    repository.creators(q = committed, kind = kind.ifBlank { null }).items.take(6)
                }.value.orEmpty()
                val workQuery = FeedQuery(kind = kind.ifBlank { null }, q = committed)
                RemoteWall(model, repository, workQuery, library, { work ->
                    model.rememberSearch(committed)
                    focus.clearFocus()
                    onOpen(work)
                }, action, onRefresh = { retry++; model.fetch(workQuery, refresh = true) }) {
                    if (matches.isNotEmpty()) {
                        Column {
                            SectionTitle(stringResource(R.string.discover_creators))
                            LazyRow(contentPadding = PaddingValues(horizontal = 8.dp),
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
                val browse = directory(repository, kind.ifBlank { null }, retry, library)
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
                        ListItem(headlineContent = { Text(creatorsTitle, style = MaterialTheme.typography.titleMedium) },
                            leadingContent = { Icon(Icons.Outlined.PeopleOutline, null) },
                            trailingContent = {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                                    creatorPreviews.forEach { creator ->
                                        AsyncImage(creator.avatarUrl, null, Modifier.size(26.dp).clip(CircleShape), contentScale = ContentScale.Crop)
                                    }
                                    Icon(Icons.Outlined.ChevronRight, null)
                                }
                            }, modifier = Modifier.clickable { navigate("creators", "", creatorsTitle) })
                        HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
                    }
                    if (browse.failed) item { EmptyState(stringResource(R.string.discover_load_error)) { retry++ } }
                    else if (browse.value == null) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                    browse.value?.let { directory ->
                        val groups = listOf(R.string.discover_uses to directory.uses, R.string.discover_styles to directory.styles,
                            R.string.discover_subjects to directory.subjects, R.string.discover_models to directory.models.displayModels())
                        groups.forEach { (heading, entries) ->
                            val active = entries.filter { it.count > 0 }
                            if (active.isNotEmpty()) item(key = heading) {
                                SectionTitle(stringResource(heading))
                                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    items(active, key = Facet::id) { facet ->
                                        val name = facetName(facet.id, facet.name)
                                        val open = { navigate(if (heading == R.string.discover_models) "model/$kind" else "facet/$kind", facet.id, name) }
                                        if (heading == R.string.discover_uses && facet.coverUrl != null) {
                                            Column(Modifier.width(100.dp).clip(RoundedCornerShape(8.dp)).clickable(onClick = open)) {
                                                AsyncImage(facet.coverUrl, null, Modifier.size(width = 100.dp, height = 76.dp)
                                                    .clip(RoundedCornerShape(8.dp)), contentScale = ContentScale.Crop)
                                                Text(name, Modifier.padding(vertical = 6.dp, horizontal = 2.dp),
                                                    style = MaterialTheme.typography.labelLarge)
                                            }
                                        } else {
                                            SuggestionChip(onClick = open, shape = RoundedCornerShape(10.dp),
                                                label = { Text(name) })
                                        }
                                    }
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
    OutlinedTextField(value = value, onValueChange = { onChange(it.take(140)) }, singleLine = true,
        label = { Text(stringResource(R.string.discover_search_hint)) }, modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
        shape = RoundedCornerShape(18.dp), leadingIcon = { Icon(Icons.Outlined.Search, null) },
        trailingIcon = {
            if (value.isNotEmpty()) IconButton(onClick = { onChange("") }) {
                Icon(Icons.Outlined.Close, stringResource(R.string.discover_clear))
            }
        },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { submit() }))
}
