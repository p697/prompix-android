package ai.prompix.android.discover

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.input.ImeAction
import ai.prompix.android.DarkroomBackground
import ai.prompix.android.GraphiteBackground
import ai.prompix.android.PaperBackground
import ai.prompix.android.R
import ai.prompix.android.data.*
import ai.prompix.android.letter.Grounds
import coil3.compose.AsyncImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

@Composable
internal fun Saved(repository: PrompixRepository, library: LibraryState, navigate: Navigate, discover: () -> Unit,
                   onOpen: (Work) -> Unit, onVersion: (Work, String) -> Unit, action: Action) {
    var section by rememberSaveable { mutableStateOf("decks") }
    var create by rememberSaveable { mutableStateOf(false) }
    var clear by rememberSaveable { mutableStateOf(false) }
    val sections = mapOf("decks" to R.string.discover_collections, "copies" to R.string.copies_title,
        "creators" to R.string.discover_creators,
        "drafts" to R.string.discover_versions)
    val allTitle = stringResource(R.string.discover_all_saved)
    val savedById = remember(library.works) { library.works.associateBy(Work::id) }
    val counts = mapOf("decks" to library.decks.size, "copies" to library.copied.size, "creators" to library.creators.size, "drafts" to library.versions.size)
    Column {
        Heading(stringResource(R.string.discover_saved)) {
            if (section == "copies" && library.copied.isNotEmpty()) TextButton(onClick = { clear = true }) {
                Text(stringResource(R.string.discover_clear))
            }
            if (section == "decks") IconButton(onClick = { create = true }) {
                Icon(Icons.Outlined.CreateNewFolder, stringResource(R.string.discover_add_collection))
            }
        }
        GalleryTabs(sections.keys.toList(), section, {
            val count = counts.getValue(it)
            stringResource(sections.getValue(it)) + if (count > 0) "  " + counted(count) else ""
        }, modifier = Modifier.padding(horizontal = GallerySpacing.wall)) { section = it }
        when (section) {
            "copies" -> if (library.copied.isEmpty()) LazyColumn {
                item { EmptyPlace(stringResource(R.string.copies_empty), stringResource(R.string.discover_discover), discover) }
            } else LazyColumn(contentPadding = PaddingValues(start = GallerySpacing.wall, end = GallerySpacing.wall,
                top = 4.dp, bottom = 12.dp + LocalPageFoot.current), verticalArrangement = Arrangement.spacedBy(GallerySpacing.gap)) {
                items(library.copied, key = { it.work.id }) { entry ->
                    CopiedRow(entry, open = {
                        val version = entry.versionId
                        if (version == null) onOpen(entry.work) else onVersion(entry.work, version)
                    }, remove = { action { repository.removeCopy(entry.work.id) } })
                }
            }
            "decks" -> if (library.works.isEmpty() && library.decks.isEmpty()) LazyColumn {
                item { EmptyPlace(stringResource(R.string.discover_saved_empty), stringResource(R.string.discover_discover), discover) }
            } else ArtworkGrid {
                item(key = "all") { DeckPiece(allTitle, library.works, library.works.size) { navigate("deck", "", allTitle) } }
                items(library.decks.size, key = { library.decks[it].id }) { index ->
                    val deck = library.decks[index]
                    DeckPiece(deck.name, deck.workIds.take(4).mapNotNull(savedById::get), deck.workIds.size) {
                        navigate("deck", deck.id, deck.name)
                    }
                }
            }
            "creators" -> if (library.creators.isEmpty()) LazyColumn { item { EmptyPlace(stringResource(R.string.discover_creators_empty)) } }
            else ArtworkGrid {
                items(library.creators.size, key = { library.creators[it].id }) { index ->
                    val creator = library.creators[index]
                    CreatorPiece(creator, library.removed) { navigate("creator", creator.id, creator.name) }
                }
            }
            else -> if (library.versions.isEmpty()) LazyColumn { item { EmptyPlace(stringResource(R.string.discover_versions_empty)) } }
            else LazyColumn(contentPadding = PaddingValues(start = GallerySpacing.wall, end = GallerySpacing.wall, top = 4.dp, bottom = 12.dp + LocalPageFoot.current),
                verticalArrangement = Arrangement.spacedBy(GallerySpacing.gap)) {
                items(library.versions, key = Version::id) { version -> VersionLetter(version) { onVersion(version.work, version.id) } }
            }
        }
    }
    if (clear) AlertDialog(onDismissRequest = { clear = false },
        text = { Text(stringResource(R.string.copies_clear_confirm)) },
        confirmButton = { TextButton(onClick = { clear = false; action { repository.clearCopies() } }) {
            Text(stringResource(R.string.discover_clear))
        } },
        dismissButton = { TextButton(onClick = { clear = false }) { Text(stringResource(R.string.discover_cancel)) } })
    if (create) NameDialog(stringResource(R.string.discover_add_collection), "", { create = false }) { name ->
        repository.createDeck(name); create = false
    }
}

@Composable
private fun CopiedRow(entry: CopiedWork, open: () -> Unit, remove: () -> Unit) {
    val work = entry.work
    Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerLow),
        verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).clickable(role = Role.Button, onClick = open),
            horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(80.dp, 96.dp).background(waitingColor(work)), contentAlignment = Alignment.Center) {
                if (work.previewUrl != null) AsyncImage(work.previewUrl, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                else Icon(Icons.Outlined.Description, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Column(Modifier.weight(1f).padding(vertical = 8.dp), Arrangement.spacedBy(5.dp)) {
                Text(work.title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                val detail = if (entry.versionId != null) stringResource(R.string.reader_version) else work.model
                if (detail.isNotBlank()) Text(detail, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            }
        }
        IconButton(onClick = remove) {
            Icon(Icons.Outlined.Close, stringResource(R.string.copies_remove, work.title),
                Modifier.size(19.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** A collection as up to four of its works, over a slip with its name in the colour of the first. */
@Composable
private fun DeckPiece(name: String, works: List<Work>, count: Int, open: () -> Unit) {
    val shown = works.filter { it.previewUrl != null }.take(4)
    var first by remember(shown.firstOrNull()?.id) { mutableStateOf<coil3.Image?>(null) }
    val ground = groundOf(shown.firstOrNull(), first)
    val touch = remember { MutableInteractionSource() }
    Column(Modifier.fillMaxWidth().gives(touch).clickable(touch, null, role = Role.Button, onClick = open)) {
        Row(Modifier.fillMaxWidth().aspectRatio(1f).paperEdge(), Arrangement.spacedBy(2.dp)) {
            if (shown.isEmpty()) Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainerHigh), contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.FolderOpen, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            val columns = if (shown.size < 3) shown.map { listOf(it) } else shown.withIndex().groupBy({ it.index % 2 }, { it.value }).values.toList()
            columns.forEach { column ->
                Column(Modifier.fillMaxHeight().weight(1f), Arrangement.spacedBy(2.dp)) {
                    column.forEach { work ->
                        val reveal = rememberReveal(work.previewUrl)
                        Box(Modifier.fillMaxWidth().weight(1f).background(waitingColor(work))) {
                            AsyncImage(work.previewUrl, null, Modifier.fillMaxSize().reveals(reveal), contentScale = ContentScale.Crop,
                                onSuccess = { if (work === shown.first()) first = it.result.image; reveal.show(it) })
                        }
                    }
                }
            }
        }
        Slip(ground, height = 38.dp) { SlipName(name); Small(counted(count)) }
    }
}

/** One's own version of a prompt, as the page it was written on: the work's colour, and the words. */
@Composable
private fun VersionLetter(version: Version, open: () -> Unit) {
    val touch = remember { MutableInteractionSource() }
    var picture by remember(version.work.id) { mutableStateOf<coil3.Image?>(null) }
    Printed(groundOf(version.work, picture), Modifier.fillMaxWidth().gives(touch).clickable(touch, null, role = Role.Button, onClick = open)) {
        Row(Modifier.padding(12.dp), Arrangement.spacedBy(14.dp)) {
            Column(Modifier.weight(1f), Arrangement.spacedBy(6.dp)) {
                Text(version.name.ifBlank { stringResource(R.string.discover_untitled) }, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                Text(version.text, maxLines = 4, overflow = TextOverflow.Ellipsis, fontFamily = FontFamily.Serif, style = MaterialTheme.typography.bodyMedium)
            }
            if (version.work.previewUrl != null) {
                val reveal = rememberReveal(version.work.previewUrl)
                AsyncImage(version.work.previewUrl, null, Modifier.width(64.dp).aspectRatio(.8f).reveals(reveal), contentScale = ContentScale.Crop,
                    onSuccess = { picture = it.result.image; reveal.show(it) })
            }
        }
    }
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
    val name = deck?.name ?: stringResource(R.string.discover_all_saved)
    val place = remember { NamePlace() }
    Column {
        WallBar(name, back, place) {
            if (deck != null) Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreVert, stringResource(R.string.discover_actions)) }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text(stringResource(R.string.discover_rename)) }, onClick = { menu = false; edit = "rename" })
                    DropdownMenuItem(text = { Text(stringResource(R.string.discover_delete)) }, onClick = { menu = false; edit = "delete" })
                }
            }
        }
        CompositionLocalProvider(LocalNamePlace provides place) {
            PlainGrid(id, works, onOpen, stringResource(R.string.discover_saved_empty)) {
                NameSheet(name, groundOf(works.firstOrNull()), count = works.size)
            }
        }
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
internal fun CreatorDirectory(repository: PrompixRepository, library: LibraryState, back: () -> Unit, open: (Creator) -> Unit) {
    var sort by rememberSaveable { mutableStateOf("recommended") }
    var kind by rememberSaveable { mutableStateOf("") }
    val orders = mapOf("recommended" to R.string.discover_recommended, "latest" to R.string.discover_recently_active,
        "count" to R.string.discover_work_count, "name" to R.string.discover_name)
    var text by rememberSaveable { mutableStateOf("") }
    var query by rememberSaveable { mutableStateOf("") }
    var retry by remember { mutableIntStateOf(0) }
    var page by remember(query, sort, kind) { mutableStateOf<Page<Creator>?>(null) }
    // Those on the wall stay until the next ones are here.
    var items by remember { mutableStateOf(emptyList<Creator>()) }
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
            items = ((if (page == null) emptyList() else items) + next.items).distinctBy(Creator::id)
            page = next; failed = false
        } catch (e: CancellationException) { throw e } catch (_: Exception) { if (page == null) items = emptyList(); failed = true }
        finally { loading = false }
    }
    val title = stringResource(R.string.discover_creators)
    val place = remember { NamePlace() }
    val visible = items.filterNot { creator -> library.hiddenCreators.any { it.id == creator.id } }
    val focus = LocalFocusManager.current
    Column {
        WallBar(title, back, place)
        CompositionLocalProvider(LocalNamePlace provides place) {
            ArtworkGrid {
                item(key = "name", span = StaggeredGridItemSpan.FullLine) {
                    NameSheet(title, null) {
                        Box(Modifier.padding(bottom = 4.dp)) {
                            SearchInput(text, { text = it }, stringResource(R.string.discover_search_creators), limit = 120, inset = 14.dp, paper = MaterialTheme.colorScheme.surfaceBright) { focus.clearFocus() }
                        }
                        Chips(kindLabels.keys.toList(), kind, { stringResource(kindLabels.getValue(it)) }, inset = 2.dp) { kind = it }
                        Chips(orders.keys.toList(), sort, { stringResource(orders.getValue(it)) }, inset = 2.dp) { sort = it }
                    }
                }
                items(visible.size, key = { visible[it].id }) { index ->
                    CreatorPiece(visible[index], library.removed) { open(visible[index]) }
                }
                if (loading) items(if (items.isEmpty()) 6 else 2) { CreatorPiece(null, library.removed) }
                item(key = "end", span = StaggeredGridItemSpan.FullLine) {
                    when {
                        loading -> Unit
                        failed -> EmptyState(stringResource(R.string.discover_load_error)) { retry++ }
                        page?.nextCursor != null -> {
                            // The next ones are asked for as the end comes into sight.
                            LaunchedEffect(page) { append++ }
                            Spacer(Modifier.height(48.dp))
                        }
                        visible.isEmpty() -> EmptyState(stringResource(R.string.discover_empty))
                    }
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
    LazyColumn(contentPadding = PaddingValues(bottom = 16.dp + LocalPageFoot.current)) {
        item { Heading(stringResource(R.string.discover_settings), back = back) }
        item {
            SectionTitle(stringResource(R.string.discover_appearance))
            val large = LocalDensity.current.fontScale >= 1.5f
            Column(Modifier.padding(horizontal = GallerySpacing.wall).selectableGroup(), Arrangement.spacedBy(GallerySpacing.gap)) {
                themes.entries.chunked(if (large) 2 else 4).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(GallerySpacing.gap)) {
                        row.forEach { (id, label) ->
                            WallChoice(id, stringResource(label), id == model.theme, Modifier.weight(1f)) { model.setAppearance(id) }
                        }
                    }
                }
            }
            SectionTitle(stringResource(R.string.discover_interests))
            FlowRow(Modifier.padding(horizontal = GallerySpacing.wall), horizontalArrangement = Arrangement.spacedBy(GallerySpacing.gap)) {
                interestLabels.forEach { (id, label) ->
                    WordChip(stringResource(label), id in model.interests) {
                        if (!model.savingInterests) model.updateInterests(if (id in model.interests) model.interests - id else model.interests + id)
                    }
                }
            }
            model.failedInterests?.let { pending ->
                ListItem(headlineContent = { Text(stringResource(R.string.welcome_save_error),
                    Modifier.semantics { liveRegion = androidx.compose.ui.semantics.LiveRegionMode.Polite }) },
                    trailingContent = { TextButton(onClick = { model.updateInterests(pending) }) {
                        Text(stringResource(R.string.discover_retry))
                    } })
            }
            Spacer(Modifier.height(14.dp))
            SheetGroup {
                SettingsLine(stringResource(R.string.discover_learn),
                    Modifier.toggleable(value = model.learning, role = Role.Switch, onValueChange = model::setLearningEnabled)) {
                    Switch(checked = model.learning, onCheckedChange = null)
                }
                Crease()
                SettingsLine(stringResource(R.string.discover_reset_learning), Modifier.clickable(role = Role.Button, onClick = model::clearLearning))
                if (library.dismissed.isNotEmpty()) {
                    Crease()
                    SettingsLine(stringResource(R.string.discover_reset_hidden), Modifier.clickable(role = Role.Button) {
                        action {
                            library.dismissed.forEach { id ->
                                repository.dismiss(id, false)
                                model.recommendations.record(Work(id), LocalAction.RESTORED)
                            }
                        }
                    })
                }
            }
        }
        if (library.hiddenCreators.isNotEmpty()) item {
            SectionTitle(stringResource(R.string.discover_hidden))
            SheetGroup {
                library.hiddenCreators.forEachIndexed { index, creator ->
                    if (index > 0) Crease()
                    SettingsLine(creator.name) {
                        TextButton(onClick = { action { repository.hideCreator(creator, false) } }) { Text(stringResource(R.string.discover_restore)) }
                    }
                }
            }
        }
        item {
            Spacer(Modifier.height(8.dp))
            SheetGroup {
                SettingsLink(stringResource(R.string.replay_welcome), onClick = replayWelcome)
                Crease()
                SettingsLink(stringResource(R.string.discover_feedback), onClick = feedback)
                Crease()
                SettingsLink(stringResource(R.string.discover_privacy), external = true) {
                    action { context.openPage("https://github.com/p697/prompix-android/blob/main/docs/privacy.md") }
                }
                Crease()
                SettingsLink(stringResource(R.string.discover_source_code), external = true) {
                    action { context.openPage("https://github.com/p697/prompix-android") }
                }
            }
        }
    }
}

@Composable
private fun Crease() = HorizontalDivider(Modifier.padding(start = 14.dp), color = MaterialTheme.colorScheme.outlineVariant)

@Composable
private fun SettingsLine(label: String, modifier: Modifier = Modifier, trailing: @Composable () -> Unit = {}) {
    Row(modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = 14.dp, vertical = 6.dp),
        Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        trailing()
    }
}

@Composable
private fun SettingsLink(label: String, external: Boolean = false, onClick: () -> Unit) {
    SettingsLine(label, Modifier.clickable(role = Role.Button, onClick = onClick)) {
        Icon(if (external) Icons.Outlined.OpenInNew else Icons.AutoMirrored.Outlined.KeyboardArrowRight,
            null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** One of the walls to choose from, as a small piece of it: a few works on its paper. */
@Composable
private fun WallChoice(id: String, label: String, selected: Boolean, modifier: Modifier, pick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val touch = remember { MutableInteractionSource() }
    Column(modifier.gives(touch).selectable(selected, touch, null, role = Role.RadioButton, onClick = pick)) {
        val edge = if (selected) colors.onSurface else colors.outlineVariant
        Canvas(Modifier.fillMaxWidth().aspectRatio(.82f).border(if (selected) 2.dp else 1.dp, edge)) {
            fun wall(ground: Color) {
                drawRect(ground)
                val gap = size.width * .07f
                val column = (size.width - gap * 3) / 2
                // The wall goes on past the foot of the picture.
                val heights = listOf(listOf(.5f, .6f), listOf(.68f, .6f))
                heights.forEachIndexed { side, prints ->
                    var top = gap
                    prints.forEachIndexed { index, share ->
                        val height = size.height * share
                        drawRect(sampleInks[side * 2 + index], Offset(gap + side * (column + gap), top), Size(column, height))
                        top += height + gap
                    }
                }
            }
            clipRect {
                when (id) {
                    "graphite" -> wall(GraphiteBackground)
                    "darkroom" -> wall(DarkroomBackground)
                    else -> wall(PaperBackground)
                }
            }
            if (id == "system") clipRect(left = size.width / 2) { wall(GraphiteBackground) }
        }
        Row(Modifier.fillMaxWidth().background(if (selected) colors.onSurface else Color.Transparent).heightIn(min = 32.dp).padding(horizontal = 4.dp),
            Arrangement.Center, Alignment.CenterVertically) {
            val type = MaterialTheme.typography.labelMedium
            Text(label, style = type, fontWeight = FontWeight.SemiBold, maxLines = 1, color = if (selected) colors.surface else colors.onSurface,
                autoSize = TextAutoSize.StepBased(minFontSize = type.fontSize * .7f, maxFontSize = type.fontSize, stepSize = .5.sp))
        }
    }
}

private val sampleInks = listOf(Color(0xFF2F5570), Color(0xFF7A3B2E), Color(0xFF3F5B3A), Color(0xFF5B4677))
