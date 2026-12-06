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
        val metadata = resource(repository, category, refresh) { repository.browse(kind = category) }
        val issue = if (kind.isEmpty() && family.isEmpty() && sort == "recommended")
            resource(repository, refresh) { repository.pack() }.value else null
        val sessionKey = "$kind/$sort/$family"
        val seed = if (sort in listOf("recommended", "random")) rememberSaveable(sessionKey, refresh) {
            model.session(sessionKey)
        } else null
        // A cursor is bound to the interests chosen at the start of its session.
        var sessionInterests by rememberSaveable(model.interests, model.learning, seed) {
            mutableStateOf<ArrayList<String>?>(if (sort == "recommended") null else arrayListOf())
        }
        LaunchedEffect(model.interests, model.learning, seed) {
            if (sessionInterests == null) sessionInterests = ArrayList(model.newSessionTopics())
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
                        IconButton(onClick = { refreshAll() }) { Icon(Icons.Outlined.Refresh, stringResource(R.string.discover_refresh)) }
                        IconButton(onClick = { showFilters = true }) { Icon(Icons.Outlined.Tune, stringResource(R.string.discover_filters)) }
                        IconButton(onClick = settings) { Icon(Icons.Outlined.Settings, stringResource(R.string.discover_settings)) }
                    }
                    Chips(kindLabels.keys.toList(), kind, { stringResource(kindLabels.getValue(it)) }) { kind = it }
                    val uses = metadata.value?.uses.orEmpty().filter { it.count > 0 }
                    LazyRow(contentPadding = PaddingValues(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(uses.take(9), key = Facet::id) { facet ->
                            val name = facetName(facet.id, facet.name)
                            AssistChip(onClick = { navigate("facet/$kind", facet.id, name) }, label = { Text(name) },
                                leadingIcon = facet.coverUrl?.let { url -> { AsyncImage(url, null,
                                    Modifier.size(24.dp).clip(RoundedCornerShape(4.dp)), contentScale = ContentScale.Crop) } })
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
                SectionTitle(stringResource(R.string.discover_sort))
                Chips(sortLabels.keys.toList(), sort, { stringResource(sortLabels.getValue(it)) }) {
                    if (it == "random" && sort == it) refreshAll()
                    sort = it
                }
                val models = metadata.value?.models.orEmpty().filter { it.count > 0 }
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
            FilterChip(selected = selection == id, onClick = { pick(id) }, label = { Text(label(id)) })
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
                RemoteWall(model, repository, FeedQuery(kind = kind.ifBlank { null }, q = committed), library,
                    { work -> model.rememberSearch(committed); focus.clearFocus(); onOpen(work) }, action)
            }
            else -> {
                val browse = resource(repository, kind, retry) { repository.browse(kind.ifBlank { null }) }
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
                    item { SheetRow(creatorsTitle) { navigate("creators", "", creatorsTitle) } }
                    if (browse.failed) item { EmptyState(stringResource(R.string.discover_load_error)) { retry++ } }
                    else if (browse.value == null) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                    browse.value?.let { directory ->
                        val groups = listOf(R.string.discover_uses to directory.uses, R.string.discover_styles to directory.styles,
                            R.string.discover_subjects to directory.subjects, R.string.discover_models to directory.models)
                        groups.forEach { (heading, entries) ->
                            val active = entries.filter { it.count > 0 }
                            if (active.isNotEmpty()) item(key = heading) {
                                SectionTitle(stringResource(heading))
                                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    items(active, key = Facet::id) { facet ->
                                        val name = facetName(facet.id, facet.name)
                                        Column(Modifier.widthIn(max = 150.dp).clip(RoundedCornerShape(8.dp))
                                            .clickable { navigate(if (heading == R.string.discover_models) "model/$kind" else "facet/$kind", facet.id, name) }
                                            .padding(4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                            if (facet.coverUrl != null) AsyncImage(facet.coverUrl, null,
                                                Modifier.size(width = 94.dp, height = 72.dp).clip(RoundedCornerShape(8.dp)),
                                                contentScale = ContentScale.Crop)
                                            Box(Modifier.heightIn(min = 48.dp).padding(horizontal = 8.dp), contentAlignment = Alignment.Center) {
                                                Text(name, style = MaterialTheme.typography.labelLarge)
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
