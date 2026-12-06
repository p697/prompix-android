package ai.prompix.android.reader

import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Alignment
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ai.prompix.android.discover.LocalRecommendations
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.items
import ai.prompix.android.LocalArtworkSourcesEnabled
import ai.prompix.android.discover.ArtworkCard
import ai.prompix.android.discover.ArtworkGrid
import ai.prompix.android.discover.GalleryWallMemory
import ai.prompix.android.discover.LocalGalleryWallMemory
import ai.prompix.android.discover.WallViewport
import ai.prompix.android.discover.LocalAction
import ai.prompix.android.R
import ai.prompix.android.data.*
import coil3.compose.AsyncImage
import kotlinx.coroutines.CancellationException

@Composable
internal fun NameDialog(label: Int, initial: String, busy: Boolean, dismiss: () -> Unit, submit: (String) -> Unit) {
    var name by rememberSaveable { mutableStateOf(initial) }
    AlertDialog(onDismissRequest = dismiss, title = { Text(stringResource(label)) },
        text = { OutlinedTextField(name, { if (it.length <= 100) name = it }, singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { if (!busy && name.isNotBlank()) submit(name.trim()) }),
            label = { Text(stringResource(R.string.reader_name)) }) },
        dismissButton = { TextButton(onClick = dismiss) { Text(stringResource(R.string.reader_cancel)) } },
        confirmButton = { TextButton(enabled = name.isNotBlank() && !busy, onClick = { submit(name.trim()) }) { Text(stringResource(R.string.reader_save)) } })
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DeckSheet(work: Work, library: LibraryState, saved: Boolean, busy: Boolean, dismiss: () -> Unit,
                       change: (suspend () -> Unit) -> Unit, repo: PrompixRepository) {
    val learning = LocalRecommendations.get(androidx.compose.ui.platform.LocalContext.current)
    var creating by rememberSaveable { mutableStateOf(false) }
    ModalBottomSheet(onDismissRequest = dismiss) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                work.previewUrl?.let { url ->
                    AsyncImage(url, null, Modifier.size(52.dp).clip(RoundedCornerShape(6.dp)), contentScale = ContentScale.Crop)
                }
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.reader_collections), Modifier.semantics { heading() },
                        style = MaterialTheme.typography.titleLarge)
                    Text(work.title, style = MaterialTheme.typography.bodyMedium, maxLines = 2,
                        overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            library.decks.forEach { deck ->
                val included = work.id in deck.workIds
                ListItem(headlineContent = { Text(deck.name) }, trailingContent = { Checkbox(included, onCheckedChange = null) },
                    colors = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
                    modifier = Modifier.toggleable(value = included, enabled = !busy, role = Role.Checkbox) { member ->
                        change {
                            repo.setDeckMember(deck.id, work, member)
                            if (!saved && member) learning.record(work, LocalAction.SAVED)
                        }
                    })
            }
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                TextButton(enabled = !busy, onClick = { creating = true }) { Text(stringResource(R.string.reader_new_collection)) }
                if (saved) OutlinedButton(modifier = Modifier.fillMaxWidth(), enabled = !busy, onClick = {
                    change { repo.unsave(work.id); learning.record(work, LocalAction.UNSAVED); dismiss() }
                }) { Text(stringResource(R.string.reader_unsave)) }
                else Button(modifier = Modifier.fillMaxWidth(), enabled = !busy, onClick = {
                    change { repo.save(work); learning.record(work, LocalAction.SAVED); dismiss() }
                }) { Text(stringResource(R.string.reader_save)) }
            }
        }
    }
    if (creating) NameDialog(R.string.reader_new_collection, "", busy, { creating = false }) { title ->
        change {
            repo.createDeck(title, firstWork = work)
            if (!saved) learning.record(work, LocalAction.SAVED)
            creating = false
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FillSheet(template: FilledTemplate, editing: Boolean, busy: Boolean, dismiss: () -> Unit, save: (FilledTemplate, String) -> Unit) {
    val vars = template.variables
    val fills = vars.map { variable -> rememberSaveable(variable.key) { mutableStateOf(template.values[variable.key].orEmpty()) } }
    ModalBottomSheet(onDismissRequest = dismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).imePadding().padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.reader_fill), style = MaterialTheme.typography.titleLarge)
            vars.forEachIndexed { index, variable ->
                OutlinedTextField(fills[index].value, { fills[index].value = it }, Modifier.fillMaxWidth(), enabled = !busy,
                    label = { Text(variable.label.ifBlank { variable.key }) }, placeholder = { Text(variable.value) })
            }
            val fallback = stringResource(R.string.reader_version)
            val values = vars.mapIndexed { index, variable -> variable.key to fills[index].value.trim() }.toMap().filterValues(String::isNotBlank)
            Button(enabled = !busy && values != template.values, onClick = {
                val name = values.values.map(String::trim).filter(String::isNotEmpty).take(2).joinToString(" · ") { it.take(20) }
                save(template.copy(values = values), name.ifBlank { fallback })
            }) { Text(stringResource(if (editing) R.string.reader_save else R.string.reader_save_version)) }
        }
    }
}

internal fun relatedFeedQuery(work: Work, facets: List<String>, locale: String): FeedQuery =
    if (facets.isNotEmpty()) FeedQuery(like = work.id, locale = locale)
    else FeedQuery(kind = work.kind, sort = "curated", locale = locale)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FilteredWorks(title: String, query: FeedQuery, repo: PrompixRepository, library: LibraryState,
                           onDismiss: () -> Unit, onOpen: (Work) -> Unit, excluding: String? = null, openingPage: Page<Work>? = null,
                           galleryMemory: GalleryWallMemory? = null, onPageLoaded: (Page<Work>) -> Unit = {},
                           sheetState: SheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
    var cards by remember(query) { mutableStateOf(openingPage?.items.orEmpty()) }
    var cursor by remember(query) { mutableStateOf(openingPage?.nextCursor) }
    var release by remember(query) { mutableStateOf(openingPage?.release) }
    var loading by remember(query) { mutableStateOf(openingPage == null) }
    var failed by remember { mutableStateOf(false) }
    var request by remember(query) { mutableIntStateOf(0) }
    LaunchedEffect(query, request) {
        if (request == 0 && openingPage != null) return@LaunchedEffect
        loading = true; failed = false
        try {
            val page = repo.feed(query, cursor, release)
            cards = if (cursor == null) page.items else (cards + page.items).distinctBy(Work::id)
            cursor = page.nextCursor?.takeUnless { it == cursor }
            onPageLoaded(page.copy(items = cards, nextCursor = cursor))
            release = page.release
        } catch (e: CancellationException) { throw e }
          catch (_: SnapshotExpired) { cursor = null; release = null; failed = true }
          catch (_: Exception) { failed = true }
        finally { loading = false }
    }
    val visible = cards.filter { it.id != excluding && library.allows(it) }
    // The catalogue already leaves headroom above its drag handle. Applying the status bar
    // inset inside its fractional height changes its first measurement as the sheet anchors.
    // Read the host window's safe sides and bottom before entering the separate dialog window.
    val catalogueInsets = if (galleryMemory != null) {
        WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)
    } else null
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState,
        contentWindowInsets = { catalogueInsets ?: BottomSheetDefaults.windowInsets }) {
        val footer: @Composable () -> Unit = {
            if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            else if (failed || cursor != null) TextButton(onClick = { request++ }) {
                Text(stringResource(if (failed) R.string.reader_retry else R.string.reader_more))
            } else if (visible.isEmpty()) Text(stringResource(R.string.reader_no_works), Modifier.padding(16.dp))
        }
        if (galleryMemory != null) {
            Column(Modifier.fillMaxHeight(.90f).testTag("related-catalogue")) {
                Text(title, Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp).semantics { heading() },
                    style = MaterialTheme.typography.titleLarge)
                // A modal sheet is a separate window. Only an in-page card can own the shared transition.
                CompositionLocalProvider(LocalArtworkSourcesEnabled provides false, LocalGalleryWallMemory provides galleryMemory) {
                    WallViewport(query) { grid, retain ->
                        ArtworkGrid(grid) {
                            items(visible, key = { it.id }, contentType = { "work" }) { work ->
                                ArtworkCard(work, onOpen = { retain(); onOpen(work) })
                            }
                            item(key = "catalogue-footer", span = StaggeredGridItemSpan.FullLine) {
                                Box(Modifier.fillMaxWidth().heightIn(min = 56.dp), contentAlignment = Alignment.Center) { footer() }
                            }
                        }
                    }
                }
            }
        } else androidx.compose.foundation.lazy.LazyColumn(contentPadding = PaddingValues(vertical = 12.dp)) {
            item { Text(title, Modifier.padding(horizontal = 16.dp).semantics { heading() }, style = MaterialTheme.typography.titleLarge) }
            items(visible, key = { it.id }) { work ->
                ListItem(headlineContent = { Text(work.title, maxLines = 3, overflow = TextOverflow.Ellipsis) },
                    colors = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
                    leadingContent = work.previewUrl?.let { image -> { AsyncImage(image, null, Modifier.size(56.dp).clip(RoundedCornerShape(6.dp)), contentScale = ContentScale.Crop) } },
                    modifier = Modifier.clickable { onOpen(work) })
            }
            item { footer() }
        }
    }
}

internal fun LibraryState.allows(work: Work): Boolean = work.id !in removed && work.id !in dismissed &&
    missingRevisions[work.id] != work.revision &&
    hiddenCreators.none { it.id == work.creator?.id }
