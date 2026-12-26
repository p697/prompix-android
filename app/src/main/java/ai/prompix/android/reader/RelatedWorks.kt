package ai.prompix.android.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import ai.prompix.android.LocalGalleryBackEnabled
import ai.prompix.android.R
import ai.prompix.android.data.*
import ai.prompix.android.discover.ArtworkCard
import ai.prompix.android.discover.GallerySpacing
import ai.prompix.android.discover.GalleryWallMemory
import ai.prompix.android.letter.PageText
import ai.prompix.android.letter.ReaderColours
import ai.prompix.android.letter.pagePiece
import java.util.UUID
import kotlinx.coroutines.CancellationException

private data class RelatedVisit(val visit: String, val id: String, val query: FeedQuery)

/** Keep the visible catalogue, including its loaded pages, while a nested reader is open. */
private class RelatedCatalogue {
    var page by mutableStateOf<Page<Work>?>(null)
    val grid = GalleryWallMemory()
}

private class RelatedPages : ViewModel() {
    private val visits = LinkedHashMap<RelatedVisit, RelatedCatalogue>(8, .75f, true)
    fun get(visit: RelatedVisit): RelatedCatalogue = visits.getOrPut(visit) { RelatedCatalogue() }.also {
        if (visits.size > 8) visits.remove(visits.keys.first())
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RelatedWorks(id: String, query: FeedQuery, repo: PrompixRepository, library: LibraryState, onCover: (Boolean) -> Unit = {}, anchor: Work? = null, onOpen: (Work) -> Unit) {
    val visit = rememberSaveable(id, query) { UUID.randomUUID().toString() }
    val key = remember(visit, id, query) { RelatedVisit(visit, id, query) }
    val pages = viewModel<RelatedPages> { RelatedPages() }
    val catalogue = remember(key, pages) { pages.get(key) }
    var failed by remember(key) { mutableStateOf(false) }
    var attempt by remember(key) { mutableIntStateOf(0) }
    var openAll by rememberSaveable(id, query) { mutableStateOf(false) }
    LaunchedEffect(key, attempt) {
        if (catalogue.page != null) return@LaunchedEffect
        failed = false
        try {
            catalogue.page = repo.feed(query)
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { failed = true }
    }
    val opening = catalogue.page
    val visible = remember(opening, id, library) {
        opening?.items?.asSequence()?.filter { it.id != id && library.allows(it) }?.take(18)?.toList().orEmpty()
    }
    val groups = remember(anchor, visible) { relatedGroups(anchor, visible) }
    var choice by rememberSaveable(id, query) { mutableStateOf(Relation.ALL) }
    val selected = choice.takeIf { it in groups } ?: Relation.ALL
    RelatedSection(groups.getValue(selected), loading = opening == null && !failed, failed = failed,
        hasMore = opening?.nextCursor != null, onRetry = { attempt++ }, onAll = { openAll = true }, onOpen = onOpen,
        choices = groups.keys, selected = selected, select = { choice = it })
    if (openAll && opening != null) {
        DisposableEffect(Unit) { onCover(true); onDispose { onCover(false) } }
        // Navigation deactivates the outgoing entry before disposing it. Retain Expanded in
        // the reader entry so Back restores its original sheet without replaying the entrance.
        val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        if (LocalGalleryBackEnabled.current) ReaderColours {
            FilteredWorks(stringResource(R.string.reader_related), query, repo, library,
                { openAll = false }, onOpen, excluding = id, openingPage = opening, galleryMemory = catalogue.grid,
                onPageLoaded = { loaded -> catalogue.page = loaded }, sheetState = sheet)
        }
    }
}

@Composable
internal fun RelatedSection(works: List<Work>, loading: Boolean, failed: Boolean, hasMore: Boolean,
                            onRetry: () -> Unit, onAll: () -> Unit, onOpen: (Work) -> Unit,
                            choices: Set<Relation> = emptySet(), selected: Relation = Relation.ALL,
                            select: (Relation) -> Unit = {}) {
    Column(Modifier.fillMaxWidth().padding(top = 10.dp)) {
        // Unknown result counts occupy just the heading. Zero, one or two matches can never
        // shorten a three-row skeleton and clamp a reader who has scrolled to the bottom.
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp).heightIn(min = 48.dp)
            .testTag("related-heading"), verticalAlignment = Alignment.CenterVertically) {
            if (choices.size < 2) PageText(stringResource(R.string.reader_related), Modifier.weight(1f).semantics { heading() },
                style = MaterialTheme.typography.titleSmall)
            else Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                for (relation in choices) {
                    val current = relation == selected
                    Text(stringResource(relation.label), Modifier.selectable(current, role = Role.Tab) { select(relation) }
                        .heightIn(min = 48.dp).padding(end = 16.dp).wrapContentHeight(),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = if (current) FontWeight.Bold else FontWeight.Normal,
                        textDecoration = if (current) TextDecoration.Underline else TextDecoration.None)
                }
            }
            when {
                failed -> TextButton(onClick = onRetry) { PageText(stringResource(R.string.reader_retry)) }
                loading -> Spacer(Modifier.padding(end = 12.dp).size(width = 48.dp, height = 9.dp)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh))
                selected != Relation.ALL -> Unit
                works.isNotEmpty() || hasMore -> TextButton(onClick = onAll,
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurfaceVariant)) {
                    PageText(stringResource(R.string.gallery_show_all))
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, Modifier.size(18.dp).pagePiece())
                }
                else -> PageText(stringResource(R.string.reader_no_works), modifier = Modifier.padding(end = 12.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            }
        }
        if (works.isNotEmpty()) RelatedPreview(works, onOpen)
    }
}

/** A short, artwork-only contact sheet measured by the parent reader. Full pagination lives in the catalogue. */
@Composable
private fun RelatedPreview(works: List<Work>, onOpen: (Work) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 16.dp).pagePiece().testTag("related-preview")) {
        val columns = when {
            maxWidth < 240.dp || LocalDensity.current.fontScale >= 1.8f && maxWidth < 400.dp -> 1
            maxWidth >= 600.dp -> 3
            else -> 2
        }
        val limit = if (columns == 1) 3 else 6
        val count = minOf(limit, works.size)
        val ratios = remember(works, count) {
            List(count) { i ->
                works[i].aspectRatio.takeIf { it.isFinite() && it > 0f }?.coerceIn(.65f, 1.8f) ?: 1f
            }
        }
        // Pack each consecutive pair into the two lanes, giving the taller work the shorter lane.
        // This keeps adjacent catalogue results together and avoids a severely overfilled lane.
        val lanes = remember(ratios, columns) {
            val result = List(columns) { mutableListOf<Int>() }
            val heights = FloatArray(columns)
            for (row in ratios.indices.chunked(columns)) {
                val slots = heights.indices.sortedBy { heights[it] }
                val ordered = if (slots.all { heights[it] == heights[slots.first()] }) row else row.sortedBy { ratios[it] }
                ordered.forEachIndexed { i, index ->
                    val lane = slots[i]
                    result[lane].add(index)
                    heights[lane] += 1f / ratios[index]
                }
            }
            result
        }
        val gap = GallerySpacing.gap
        val width = (maxWidth - gap * (columns - 1)) / columns
        val rows = (count + columns - 1) / columns
        // The six-piece preview keeps the same footprint when thumbnails and fallback text appear.
        val height = width * 1.18f * rows + gap * (rows - 1)
        Row(Modifier.fillMaxWidth().height(height), horizontalArrangement = Arrangement.spacedBy(gap)) {
            lanes.forEach { lane ->
                Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(gap)) {
                    lane.forEach { index ->
                        val work = works[index]
                        key(work.id) {
                            Box(Modifier.fillMaxWidth().weight(1f / ratios[index])) {
                                ArtworkCard(work, onOpen = { onOpen(work) }, fillFrame = true)
                            }
                        }
                    }
                    if (lane.size < rows) Spacer(Modifier.weight((rows - lane.size).toFloat()))
                }
            }
        }
    }
}
