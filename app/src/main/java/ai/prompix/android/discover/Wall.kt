package ai.prompix.android.discover

import ai.prompix.android.reader.copyPrompt
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.staggeredgrid.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ai.prompix.android.LocalArtworkNavigation
import ai.prompix.android.R
import ai.prompix.android.artworkPlaceholder
import ai.prompix.android.artworkOpen
import ai.prompix.android.workArtworkSource
import ai.prompix.android.data.*
import coil3.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged

internal typealias Action = (suspend () -> Unit) -> Unit
internal typealias Navigate = (String, String, String) -> Unit

/** The next page is asked for this many works before the end: more than a hard fling passes until it has come. */
private const val AHEAD = 18

internal fun LibraryState.visible(work: Work): Boolean = work.id !in removed && missingRevisions[work.id] != work.revision &&
    hiddenCreators.none { it.id == work.creator?.id }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RemoteWall(model: ExploreModel, repository: PrompixRepository, query: FeedQuery,
                        library: LibraryState, onOpen: (Work) -> Unit, action: Action,
                        onRefresh: (() -> Unit)? = null, renewing: Boolean = false, lead: (@Composable () -> Unit)? = null,
                        extras: WallExtras? = null, headerReady: Boolean = true, clear: (() -> Unit)? = null,
                        /** Walls that share a place also share their grid: what stands above the works stays as it is while they change.
                         *  `restart` says where the next one begins, given how far the head is scrolled while it can be seen. */
                        place: Any = query, restart: (at: Int?) -> Int = { 0 },
                        over: (@Composable BoxScope.(away: Boolean) -> Unit)? = null, header: (@Composable () -> Unit)? = null) = WallViewport(place) { grid, retain ->
    val shownQuery = remember(grid) { arrayOf(query) }
    // Before the new works are laid out, so that they never stand for a frame where the old ones were scrolled to.
    SideEffect {
        if (shownQuery[0] != query) {
            shownQuery[0] = query
            grid.requestScrollToItem(0, restart(grid.firstVisibleItemScrollOffset.takeIf { grid.firstVisibleItemIndex == 0 }))
        }
    }
    val memory = LocalGalleryWallMemory.current
    val checkpoint = remember(query, memory?.restored) { memory?.restored?.takeIf { it.matches(query) } }
    var anchorReady by remember(query, checkpoint) { mutableStateOf(checkpoint == null) }
    val wall = model.displayedWall(query)
    var imageAttempt by remember(query) { mutableIntStateOf(0) }
    var operations by remember { mutableStateOf<Work?>(null) }
    val context = LocalContext.current
    val latestWall by rememberUpdatedState(wall)
    val visible = remember(wall.items, library, query) {
        wall.items.filter { work ->
            work.id !in library.removed && library.missingRevisions[work.id] != work.revision && (query.creator != null || library.hiddenCreators.none { it.id == work.creator?.id }) &&
                (query.sort != "recommended" || work.id !in library.dismissed)
        }
    }
    val visibleCount by rememberUpdatedState(visible.size)
    val notice = wall.kept || checkpoint?.leadingNotice == true && (wall.offline || wall.bundled)
    val noticeAtHead = notice && checkpoint?.leadingNotice != false
    LaunchedEffect(query) { model.fetch(query, checkpoint = checkpoint) }
    LaunchedEffect(checkpoint, wall.ready, wall.failed, headerReady, visible) {
        if (checkpoint != null && !anchorReady && headerReady && (wall.ready || wall.failed)) {
            val anchor = checkpoint.neighbours.firstNotNullOfOrNull { id ->
                visible.indexOfFirst { it.id == id }.takeIf { it >= 0 }
            }
            if (anchor == null) grid.requestScrollToItem(0)
            else {
                val slot = anchor + listOf(header != null, noticeAtHead, lead != null).count { it }
                if (slot != checkpoint.gridIndex || grid.firstVisibleItemIndex == 0 && slot > 3)
                    grid.requestScrollToItem(slot, checkpoint.offset)
            }
            if (wall.ready) model.rememberReturn(query, wall, extras)
            anchorReady = true
        }
    }
    LaunchedEffect(query, grid) {
        var wasMoving = false
        snapshotFlow { (grid.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) to grid.isScrollInProgress }
            .distinctUntilChanged().collect { (index, moving) ->
                if (wasMoving && !moving && grid.firstVisibleItemIndex == 0 && grid.firstVisibleItemScrollOffset == 0) {
                    model.releaseReturn(query)
                    memory?.leaveCheckpoint(query)
                }
                wasMoving = moving
                val current = latestWall
                if (moving && index >= visibleCount - AHEAD && current.cursor != null &&
                    !current.failed && !current.offline) model.fetch(query, append = true)
            }
    }
    val ready = remember(query) { mutableStateMapOf<String, Boolean>() }
    WallAttention(model, query, wall, grid, ready, uncovered = operations == null && anchorReady && !renewing)
    PullToRefreshBox(
        isRefreshing = wall.refreshing || renewing,
        onRefresh = { model.releaseReturn(query); memory?.leaveCheckpoint(query); imageAttempt++; if (onRefresh != null) onRefresh() else model.fetch(query, refresh = true) },
        modifier = Modifier.fillMaxSize()
    ) {
        val waiting = !wall.ready && !wall.failed
        // A four-item Studio selection or ten skeletons must never measure and clamp a restored lane anchor.
        if (!anchorReady || waiting && checkpoint != null) ArtworkGrid {
            if (header != null) item(span = StaggeredGridItemSpan.FullLine) { header() }
            wallPlaceholders()
        } else ArtworkGrid(state = grid) {
            if (header != null) item(key = "header", span = StaggeredGridItemSpan.FullLine) { header() }
            if (!waiting && noticeAtHead) item(key = "offline", span = StaggeredGridItemSpan.FullLine) {
                WallNotice(wall) { model.releaseReturn(query); memory?.leaveCheckpoint(query); model.fetch(query, refresh = true) }
            }
            if (lead != null) item(key = "daily-issue") { lead() }
            // The same grid the works come into: what stands above them keeps its place and its pictures.
            if (waiting) { wallPlaceholders(); return@ArtworkGrid }
            items(visible.size, key = { "work-" + visible[it].id }, contentType = { "work" }) { index ->
                val work = visible[index]
                ArtworkCard(work, onOpen = {
                    retain()
                    memory?.mark(WallCheckpoint.capture(query, wall, visible, grid, extras))
                    model.rememberReturn(query, wall, extras)
                    onOpen(work)
                }, onLongClick = { operations = work },
                    onShown = { shown -> if (shown) ready[work.id] = true else ready.remove(work.id) },
                    imageAttempt = imageAttempt, leaf = query.q.isEmpty() && work.excerpt.isNotBlank() && Math.floorMod(work.id.hashCode(), 4) == 1,
                    onCopy = {
                        val full = if (work.prompt.isNotBlank()) work else repository.detail(work.id, work.revision)
                        require(full.prompt.isNotBlank())
                        check(copyPrompt(context, full.prompt))
                        repository.rememberCopy(full)
                        model.recommendations.record(work, LocalAction.COPIED)
                    }, action = action)
            }
            item(key = "status", span = StaggeredGridItemSpan.FullLine) {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    if (notice && !noticeAtHead) WallNotice(wall) {
                        model.releaseReturn(query); memory?.leaveCheckpoint(query); model.fetch(query, refresh = true)
                    }
                    when {
                        wall.loading -> Spacer(Modifier.height(48.dp))
                        wall.failed && !wall.bundled -> EmptyState(stringResource(R.string.discover_load_error)) {
                            model.fetch(query, append = wall.cursor != null, refresh = true)
                        }
                        wall.cursor != null -> TextButton(onClick = { model.releaseReturn(query); memory?.leaveCheckpoint(query); model.fetch(query, append = true) }) {
                            Text(stringResource(R.string.discover_more))
                        }
                        wall.ready && visible.isEmpty() -> EmptyState(stringResource(R.string.discover_empty), label = R.string.discover_clear, retry = clear)
                    }
                }
            }
        }
        if (over != null) {
            val away by remember(grid) { derivedStateOf { grid.firstVisibleItemIndex > 0 } }
            over(away)
        }
    }
    operations?.let { work ->
        val saved = library.works.any { it.id == work.id }
        ModalBottomSheet(onDismissRequest = { operations = null }) {
            Text(work.title, Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.titleMedium)
            SheetRow(stringResource(if (saved) R.string.discover_unsave else R.string.discover_save)) {
                operations = null
                action {
                    if (saved) repository.unsave(work.id) else repository.save(
                        if (work.prompt.isNotBlank()) work else repository.detail(work.id, work.revision))
                    model.recommendations.record(work, if (saved) LocalAction.UNSAVED else LocalAction.SAVED)
                }
            }
            SheetRow(stringResource(R.string.discover_not_interested)) {
                operations = null
                action { repository.dismiss(work.id, true); model.recommendations.record(work, LocalAction.DISMISSED) }
            }
            work.creator?.let { creator ->
                SheetRow(stringResource(R.string.discover_hide_creator)) {
                    operations = null
                    action { repository.hideCreator(creator, true) }
                }
            }
        }
    }
}

@Composable
private fun WallNotice(wall: Wall, retry: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(if (wall.bundled) R.string.discover_studio_edition else R.string.discover_offline),
            Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
        if (!wall.loading) TextButton(onClick = retry) { Text(stringResource(R.string.discover_retry)) }
    }
}

internal fun LazyStaggeredGridScope.wallPlaceholders() {
    val ratios = listOf(.75f, 1f, .8f, .67f, .56f)
    items(10, key = { "placeholder-$it" }, contentType = { "placeholder" }) { index ->
        Spacer(Modifier.fillMaxWidth().aspectRatio(ratios[index % ratios.size])
            .background(MaterialTheme.colorScheme.surfaceContainerHigh))
    }
}

@Composable
internal fun SheetRow(label: String, onClick: () -> Unit) {
    ListItem(colors = ListItemDefaults.colors(containerColor = Color.Transparent), headlineContent = { Text(label) }, modifier = Modifier.fillMaxWidth().clickable(onClick = onClick))
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ArtworkCard(work: Work, onOpen: () -> Unit, onLongClick: (() -> Unit)? = null,
                         leaf: Boolean = false, imageAttempt: Int = 0, onCopy: suspend () -> Unit = {}, action: Action = {},
                         fillFrame: Boolean = false, onShown: ((Boolean) -> Unit)? = null) {
    var decoded by remember(work.previewUrl, imageAttempt) { mutableStateOf<coil3.Image?>(null) }
    val returning = artworkPlaceholder(work.id, source = true)
    var copied by remember(work.id) { mutableStateOf(false) }
    LaunchedEffect(copied) { if (copied) { delay(1500); copied = false } }
    val waiting = waitingColor(work)
    val touch = remember { MutableInteractionSource() }
    val navigation = LocalArtworkNavigation.current
    Column(Modifier.fillMaxWidth().gives(touch) { navigation?.expect(work) }.background(waiting)
        .combinedClickable(touch, null, role = Role.Button, onClick = artworkOpen(work.id, decoded, onOpen),
            onLongClickLabel = stringResource(R.string.discover_actions), onLongClick = onLongClick)) {
        val ratio = work.aspectRatio.takeIf { it.isFinite() && it > 0f }?.coerceIn(.55f, 2.15f) ?: .82f
        var attempt by remember(work.previewUrl, imageAttempt) { mutableIntStateOf(0) }
        var failed by remember(work.previewUrl, imageAttempt, attempt) { mutableStateOf(false) }
        var loaded by remember(work.previewUrl, imageAttempt, attempt) { mutableStateOf(false) }
        if (onShown != null && (loaded || work.previewUrl == null || returning != null)) {
            DisposableEffect(work.id, onShown) {
                onShown(true)
                onDispose { onShown(false) }
            }
        }
        var late by remember(work.previewUrl, imageAttempt, attempt) { mutableStateOf(false) }
        val reveal = rememberReveal(work.previewUrl, imageAttempt, attempt)
        LaunchedEffect(work.previewUrl, imageAttempt, attempt, loaded) {
            // Words that stand in for a picture help only when the picture is really late. Before that they are a flash.
            if (!loaded && work.previewUrl != null) { delay(1600); late = true }
        }
        val frame = if (fillFrame) Modifier.fillMaxSize() else Modifier.fillMaxWidth().aspectRatio(ratio)
        Box(frame.paperEdge().then(if (work.previewUrl != null) Modifier.workArtworkSource(work.id, decoded) else Modifier)) {
            if (!loaded && returning != null) {
                androidx.compose.foundation.Image(returning, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            } else if (!loaded && (late || failed || work.previewUrl == null)) {
                val words = remember { Animatable(if (failed || work.previewUrl == null) 1f else 0f) }
                LaunchedEffect(Unit) { words.animateTo(1f, tween(300)) }
                Column(Modifier.align(Alignment.CenterStart).padding(12.dp).graphicsLayer { alpha = words.value }) {
                    Text(work.title, fontFamily = FontFamily.Serif, style = MaterialTheme.typography.titleMedium,
                        maxLines = 3, overflow = TextOverflow.Ellipsis)
                    val excerpt = work.excerpt.ifBlank { work.summary }
                    if (excerpt.isNotBlank() && !leaf && ratio < 1.25f) {
                        Spacer(Modifier.height(6.dp))
                        Text(excerpt, fontFamily = FontFamily.Serif, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            if (work.previewUrl != null && !failed) {
                key(attempt, imageAttempt) {
                    AsyncImage(model = work.previewUrl, contentDescription = if (loaded || !late) work.title else null,
                        modifier = Modifier.fillMaxSize().reveals(reveal), contentScale = ContentScale.Crop,
                        onSuccess = { decoded = it.result.image; loaded = true; reveal.show(it) }, onError = { decoded = null; failed = true })
                }
            }
            if (failed) {
                IconButton(onClick = { attempt++ }, modifier = Modifier.align(Alignment.BottomEnd)) {
                    Icon(Icons.Outlined.Refresh, stringResource(R.string.discover_retry), Modifier.size(19.dp))
                }
            }
            if (work.kind == "video" || work.kind == "game") Box(Modifier.align(Alignment.BottomStart).background(LabelBlack).padding(4.dp)) {
                Icon(if (work.kind == "video") Icons.Outlined.PlayArrow else Icons.Outlined.SportsEsports,
                    stringResource(kindLabels.getValue(work.kind)), Modifier.size(16.dp), tint = Color.White)
            }
        }
        // The opening of the prompt, printed on the colour the work's own page has.
        if (leaf) Printed(groundOf(work, decoded), Modifier.fillMaxWidth()) {
            Column(Modifier.padding(start = 12.dp, end = 12.dp, top = 11.dp, bottom = 4.dp)) {
                Text(work.excerpt, maxLines = 5, overflow = TextOverflow.Ellipsis, fontFamily = FontFamily.Serif,
                    style = MaterialTheme.typography.bodyMedium)
                Box(Modifier.heightIn(min = 48.dp).clickable(role = Role.Button) {
                    action { onCopy(); copied = true }
                }, contentAlignment = Alignment.CenterStart) { CopyBlock(copied) }
            }
        }
    }
}

/** The one solid block on a sheet of words: it copies them. */
@Composable
internal fun CopyBlock(copied: Boolean, paper: Color = MaterialTheme.colorScheme.inverseSurface, ink: Color = MaterialTheme.colorScheme.inverseOnSurface) {
    Row(Modifier.background(paper).heightIn(min = 32.dp).padding(horizontal = 11.dp, vertical = 5.dp),
        Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
        Icon(if (copied) Icons.Outlined.Check else Icons.Outlined.ContentCopy, null, Modifier.size(14.dp), tint = ink)
        Text(stringResource(if (copied) R.string.discover_copied else R.string.discover_copy), color = ink,
            style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
internal fun PlainGrid(id: String, works: List<Work>, onOpen: (Work) -> Unit, message: String,
                       header: @Composable () -> Unit) = WallViewport("deck/$id") { grid, retain ->
    ArtworkGrid(grid) {
        item(key = "header", span = StaggeredGridItemSpan.FullLine) { header() }
        if (works.isEmpty()) item(key = "empty", span = StaggeredGridItemSpan.FullLine) { EmptyState(message) }
        items(works.size, key = { works[it].id }) { index -> ArtworkCard(works[index], { retain(); onOpen(works[index]) }) }
    }
}

/** The day's issue in the first cell. While it is not known yet the same frame stands there empty. */
@Composable
internal fun IssueContactSheet(issue: Issue?, library: LibraryState, open: () -> Unit) {
    val works = issue?.items?.filter(library::visible)?.take(6).orEmpty()
    val label = stringResource(R.string.discover_today)
    val touch = remember { MutableInteractionSource() }
    val cell = MaterialTheme.colorScheme.surfaceContainerHigh
    var first by remember(works.firstOrNull()?.id) { mutableStateOf<coil3.Image?>(null) }
    val ground = groundOf(works.firstOrNull(), first)
    Column(Modifier.fillMaxWidth().testTag("daily-issue").gives(touch)
        .then(if (issue == null) Modifier else Modifier.clickable(touch, null, role = Role.Button, onClick = open)
            .semantics { contentDescription = label + " · " + issue.title })) {
        Column(Modifier.fillMaxWidth().aspectRatio(.76f).paperEdge(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            repeat(3) { row ->
                Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    repeat(2) { column ->
                        val work = works.getOrNull(row * 2 + column)
                        val reveal = rememberReveal(work?.previewUrl)
                        Box(Modifier.weight(1f).fillMaxHeight().background(if (work == null) cell else waitingColor(work))) {
                            if (work != null) AsyncImage(work.previewUrl, null, Modifier.fillMaxSize().reveals(reveal), contentScale = ContentScale.Crop,
                                onSuccess = { if (row + column == 0) first = it.result.image; reveal.show(it) })
                        }
                    }
                }
            }
        }
        Slip(ground, height = 56.dp) {
            if (issue != null) Column(Modifier.weight(1f).clearAndSetSemantics { }) {
                Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                Text(issue.title, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
