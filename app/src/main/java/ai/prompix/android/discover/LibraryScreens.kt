package ai.prompix.android.discover

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.input.ImeAction
import ai.prompix.android.DarkroomBackground
import ai.prompix.android.GraphiteBackground
import ai.prompix.android.PaperBackground
import ai.prompix.android.R
import ai.prompix.android.data.*
import coil3.compose.AsyncImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

@Composable
internal fun Saved(repository: PrompixRepository, library: LibraryState, navigate: Navigate, discover: () -> Unit,
                   onOpen: (Work) -> Unit, onVersion: (Work, String) -> Unit, action: Action) {
    var section by rememberSaveable { mutableStateOf("decks") }
    var create by rememberSaveable { mutableStateOf(false) }
    val sections = mapOf("decks" to R.string.discover_collections, "creators" to R.string.discover_creators,
        "drafts" to R.string.discover_versions)
    val allTitle = stringResource(R.string.discover_all_saved)
    val savedById = remember(library.works) { library.works.associateBy(Work::id) }
    Column {
        Heading(stringResource(R.string.discover_saved)) {
            if (section == "decks") IconButton(onClick = { create = true }) {
                Icon(Icons.Outlined.CreateNewFolder, stringResource(R.string.discover_add_collection))
            }
        }
        GalleryTabs(sections.keys.toList(), section, { stringResource(sections.getValue(it)) },
            modifier = Modifier.padding(horizontal = GallerySpacing.page)) { section = it }
        when (section) {
            "decks" -> LazyColumn {
                if (library.works.isNotEmpty() || library.decks.isNotEmpty())
                    item { FolderRow(allTitle, library.works, library.works.size) { navigate("deck", "", allTitle) } }
                items(library.decks, key = Deck::id) { deck ->
                    FolderRow(deck.name, deck.workIds.take(4).mapNotNull(savedById::get), deck.workIds.size) {
                        navigate("deck", deck.id, deck.name)
                    }
                }
                if (library.works.isEmpty() && library.decks.isEmpty()) item {
                    Column(Modifier.fillParentMaxSize().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center) {
                        Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
                            Icon(Icons.Outlined.Bookmarks, null, Modifier.padding(16.dp).size(32.dp))
                        }
                        Text(stringResource(R.string.discover_saved_empty), Modifier.padding(vertical = 16.dp),
                            style = MaterialTheme.typography.bodyLarge,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                        OutlinedButton(onClick = discover) { Text(stringResource(R.string.discover_discover)) }
                    }
                }
            }
            "creators" -> LazyColumn {
                if (library.creators.isEmpty()) item { EmptyState(stringResource(R.string.discover_creators_empty)) }
                items(library.creators, key = Creator::id) { creator -> CreatorRow(creator, library.removed) { navigate("creator", creator.id, creator.name) } }
            }
            else -> LazyColumn {
                if (library.versions.isEmpty()) item { EmptyState(stringResource(R.string.discover_versions_empty)) }
                items(library.versions, key = Version::id) { version ->
                    ListItem(headlineContent = { Text(version.name.ifBlank { stringResource(R.string.discover_untitled) }) },
                        overlineContent = { Text(version.work.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        supportingContent = { Text(version.text, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                        modifier = Modifier.clickable { onVersion(version.work, version.id) })
                }
            }
        }
    }
    if (create) NameDialog(stringResource(R.string.discover_add_collection), "", { create = false }) { name ->
        repository.createDeck(name); create = false
    }
}

@Composable
private fun FolderRow(name: String, works: List<Work>, count: Int, onClick: () -> Unit) {
    ListItem(headlineContent = { Text(name, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        trailingContent = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(count.toString(), style = MaterialTheme.typography.labelLarge)
                Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, Modifier.size(18.dp))
            }
        }, leadingContent = {
            val covers = works.mapNotNull(Work::previewUrl).take(4)
            Box(Modifier.size(60.dp).clip(RoundedCornerShape(GallerySpacing.corner))
                .background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
                if (covers.isEmpty()) Icon(Icons.Outlined.FolderOpen, null)
                else Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    val columns = if (covers.size < 3) covers.map { listOf(it) } else covers.chunked(2)
                    columns.forEach { column ->
                        Column(Modifier.fillMaxHeight().weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            column.forEach { url ->
                                AsyncImage(url, null, Modifier.fillMaxWidth().weight(1f), contentScale = ContentScale.Crop)
                            }
                        }
                    }
                }
            }
        }, modifier = Modifier.clickable(onClick = onClick))
}

@Composable
internal fun CollectionPage(repository: PrompixRepository, library: LibraryState, id: String, back: () -> Unit,
                           onOpen: (Work) -> Unit, action: Action) {
    val deck = library.decks.find { it.id == id }
    var edit by rememberSaveable { mutableStateOf("") }
    var menu by remember { mutableStateOf(false) }
    val works = if (id.isEmpty()) library.works else {
        val byId = remember(library.works) { library.works.associateBy(Work::id) }
        deck?.workIds.orEmpty().mapNotNull(byId::get)
    }
    Column {
        Heading(deck?.name ?: stringResource(R.string.discover_all_saved), back = back) {
            if (deck != null) Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreVert, stringResource(R.string.discover_actions)) }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text(stringResource(R.string.discover_rename)) }, onClick = { menu = false; edit = "rename" })
                    DropdownMenuItem(text = { Text(stringResource(R.string.discover_delete)) }, onClick = { menu = false; edit = "delete" })
                }
            }
        }
        PlainGrid(id, works, onOpen, stringResource(R.string.discover_saved_empty))
    }
    if (edit == "rename" && deck != null) NameDialog(stringResource(R.string.discover_rename), deck.name, { edit = "" }) {
        repository.renameDeck(id, it); edit = ""
    }
    if (edit == "delete") AlertDialog(onDismissRequest = { edit = "" }, text = { Text(stringResource(R.string.discover_collection_delete)) },
        confirmButton = { TextButton(onClick = {
            edit = ""; action { repository.deleteDeck(id); back() }
        }) { Text(stringResource(R.string.discover_delete)) } }, dismissButton = {
            TextButton(onClick = { edit = "" }) { Text(stringResource(R.string.discover_cancel)) }
        })
}

@Composable
private fun NameDialog(title: String, initial: String, dismiss: () -> Unit, save: suspend (String) -> Unit) {
    var text by rememberSaveable { mutableStateOf(initial) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    LaunchedEffect(saving) {
        if (saving) {
            try { save(text.trim()) } catch (e: CancellationException) { throw e }
            catch (_: Exception) { error = true }
            finally { saving = false }
        }
    }
    AlertDialog(onDismissRequest = dismiss, title = { Text(title) }, text = {
        OutlinedTextField(value = text, onValueChange = { text = it.take(80); error = false }, singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { if (!saving && text.isNotBlank()) saving = true }),
            isError = error, label = { Text(stringResource(R.string.discover_name)) },
            supportingText = if (error) ({ Text(stringResource(R.string.discover_name_in_use)) }) else null)
    }, confirmButton = { TextButton(onClick = { saving = true }, enabled = !saving && text.isNotBlank()) {
        Text(stringResource(R.string.discover_apply))
    } }, dismissButton = { TextButton(onClick = dismiss) { Text(stringResource(R.string.discover_cancel)) } })
}

@Composable
private fun CreatorRow(creator: Creator, removed: Set<String>, onClick: () -> Unit) {
    ListItem(headlineContent = { Text(creator.name) }, leadingContent = {
        Box(Modifier.size(44.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center) {
            if (creator.avatarUrl != null) AsyncImage(creator.avatarUrl, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            else Text(creator.name.take(1))
        }
    }, trailingContent = {
        if (creator.previewUrl != null && creator.previewWorkId !in removed)
            AsyncImage(creator.previewUrl, null, Modifier.size(62.dp, 52.dp).clip(RoundedCornerShape(6.dp)), contentScale = ContentScale.Crop)
        else Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null)
    }, modifier = Modifier.clickable(onClick = onClick))
}

@Composable
internal fun CreatorDirectory(repository: PrompixRepository, library: LibraryState, back: () -> Unit, open: (Creator) -> Unit) {
    var sort by rememberSaveable { mutableStateOf("recommended") }
    var kind by rememberSaveable { mutableStateOf("") }
    var filters by rememberSaveable { mutableStateOf(false) }
    val orders = mapOf("recommended" to R.string.discover_recommended, "latest" to R.string.discover_recently_active,
        "count" to R.string.discover_work_count, "name" to R.string.discover_name)
    var text by rememberSaveable { mutableStateOf("") }
    var query by rememberSaveable { mutableStateOf("") }
    var retry by remember { mutableIntStateOf(0) }
    var page by remember(query, sort, kind) { mutableStateOf<Page<Creator>?>(null) }
    var items by remember(query, sort, kind) { mutableStateOf(emptyList<Creator>()) }
    var append by remember(query, sort, kind) { mutableIntStateOf(0) }
    var failed by remember(query, sort, kind) { mutableStateOf(false) }
    var loading by remember(query, sort, kind) { mutableStateOf(true) }
    LaunchedEffect(text) { delay(300); query = text.trim() }
    LaunchedEffect(query, sort, kind, retry, append) {
        loading = true
        try {
            val next = try {
                repository.creators(query, page?.nextCursor, page?.release, sort, kind.ifBlank { null })
            } catch (expired: SnapshotExpired) {
                if (page?.nextCursor == null) throw expired
                val first = repository.creators(query, sort = sort, kind = kind.ifBlank { null })
                items = emptyList()
                first
            }
            items = (items + next.items).distinctBy(Creator::id)
            page = next; failed = false
        } catch (e: CancellationException) { throw e } catch (_: Exception) { failed = true }
        finally { loading = false }
    }
    Column {
        Heading(stringResource(R.string.discover_creators), back = back) {
            IconButton(onClick = { filters = !filters }) { Icon(Icons.Outlined.Tune, stringResource(R.string.discover_filters)) }
        }
        if (filters) {
            Chips(kindLabels.keys.toList(), kind, { stringResource(kindLabels.getValue(it)) }) { kind = it }
            Chips(orders.keys.toList(), sort, { stringResource(orders.getValue(it)) }) { sort = it }
        }
        OutlinedTextField(value = text, onValueChange = { text = it.take(120) }, singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(horizontal = GallerySpacing.page), label = { Text(stringResource(R.string.discover_search_creators)) })
        LazyColumn {
            val visible = items.filterNot { creator -> library.hiddenCreators.any { it.id == creator.id } }
            items(visible, key = Creator::id) { creator -> CreatorRow(creator, library.removed) { open(creator) } }
            item {
                when {
                    loading -> LinearProgressIndicator(Modifier.fillMaxWidth())
                    failed -> EmptyState(stringResource(R.string.discover_load_error)) { retry++ }
                    page?.nextCursor != null -> TextButton(onClick = { append++ }) { Text(stringResource(R.string.discover_more)) }
                    visible.isEmpty() -> EmptyState(stringResource(R.string.discover_empty))
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun Settings(model: ExploreModel, repository: PrompixRepository, library: LibraryState, back: () -> Unit,
                      replayWelcome: () -> Unit, feedback: () -> Unit, action: Action) {
    val context = LocalContext.current
    val themes = linkedMapOf("system" to R.string.discover_system, "paper" to R.string.discover_paper,
        "graphite" to R.string.discover_graphite, "darkroom" to R.string.discover_darkroom)
    LazyColumn {
        item { Heading(stringResource(R.string.discover_settings), back = back) }
        item {
            SectionTitle(stringResource(R.string.discover_appearance))
            FlowRow(Modifier.padding(horizontal = GallerySpacing.page).selectableGroup(),
                horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                themes.forEach { (id, label) ->
                    AppearanceOption(id, stringResource(label), id == model.theme) { model.setAppearance(id) }
                }
            }
            SectionTitle(stringResource(R.string.discover_interests))
            FlowRow(Modifier.padding(horizontal = GallerySpacing.page), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                interestLabels.forEach { (id, label) ->
                    FilterChip(selected = id in model.interests, enabled = !model.savingInterests,
                        onClick = { model.updateInterests(if (id in model.interests) model.interests - id else model.interests + id) },
                        label = { Text(stringResource(label)) })
                }
            }
            model.failedInterests?.let { pending ->
                ListItem(headlineContent = { Text(stringResource(R.string.welcome_save_error),
                    Modifier.semantics { liveRegion = androidx.compose.ui.semantics.LiveRegionMode.Polite }) },
                    trailingContent = { TextButton(onClick = { model.updateInterests(pending) }) {
                        Text(stringResource(R.string.discover_retry))
                    } })
            }
            ListItem(headlineContent = { Text(stringResource(R.string.discover_learn)) },
                trailingContent = { Switch(checked = model.learning, onCheckedChange = null) },
                modifier = Modifier.toggleable(value = model.learning, role = Role.Switch, onValueChange = model::setLearningEnabled))
            SheetRow(stringResource(R.string.discover_reset_learning), model::clearLearning)
            if (library.dismissed.isNotEmpty()) SheetRow(stringResource(R.string.discover_reset_hidden)) {
                action { library.dismissed.forEach { repository.dismiss(it, false) } }
            }
        }
        if (library.hiddenCreators.isNotEmpty()) {
            item { SectionTitle(stringResource(R.string.discover_hidden)) }
            items(library.hiddenCreators, key = Creator::id) { creator ->
                ListItem(headlineContent = { Text(creator.name) }, trailingContent = {
                    TextButton(onClick = { action { repository.hideCreator(creator, false) } }) { Text(stringResource(R.string.discover_restore)) }
                })
            }
        }
        item {
            HorizontalDivider(Modifier.padding(horizontal = GallerySpacing.page, vertical = 8.dp))
            SettingsLink(stringResource(R.string.replay_welcome), onClick = replayWelcome)
            SettingsLink(stringResource(R.string.discover_feedback), onClick = feedback)
            SettingsLink(stringResource(R.string.discover_privacy), external = true) {
                action { context.openPage("https://github.com/p697/prompix-android/blob/main/docs/privacy.md") }
            }
            SettingsLink(stringResource(R.string.discover_source_code), external = true) {
                action { context.openPage("https://github.com/p697/prompix-android") }
            }
        }
    }
}

@Composable
private fun SettingsLink(label: String, external: Boolean = false, onClick: () -> Unit) {
    ListItem(headlineContent = { Text(label) }, trailingContent = {
        Icon(if (external) Icons.Outlined.OpenInNew else Icons.AutoMirrored.Outlined.KeyboardArrowRight,
            null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }, modifier = Modifier.clickable(onClick = onClick))
}

@Composable
private fun AppearanceOption(id: String, label: String, selected: Boolean, pick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(12.dp)
    Column(Modifier.widthIn(min = 64.dp).clip(shape)
        .background(if (selected) colors.surfaceVariant else colors.surface)
        .border(if (selected) 2.dp else 1.dp, if (selected) colors.onSurface else colors.outlineVariant, shape)
        .selectable(selected, role = Role.RadioButton, onClick = pick)
        .padding(horizontal = 10.dp, vertical = 9.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        val sample = when (id) {
            "graphite" -> GraphiteBackground
            "darkroom" -> DarkroomBackground
            else -> PaperBackground
        }
        Canvas(Modifier.size(20.dp).clip(CircleShape).background(sample)
            .border(1.dp, colors.outlineVariant, CircleShape)) {
            if (id == "system") drawArc(GraphiteBackground, -90f, 180f, useCenter = true)
        }
        Text(label, style = MaterialTheme.typography.labelMedium)
    }
}
