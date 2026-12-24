package ai.prompix.android.discover

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.staggeredgrid.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ai.prompix.android.R
import ai.prompix.android.artworkPlaceholder
import ai.prompix.android.artworkOpen
import ai.prompix.android.workArtworkSource
import ai.prompix.android.data.*
import coil3.compose.AsyncImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged

internal typealias Action = (suspend () -> Unit) -> Unit
internal typealias Navigate = (String, String, String) -> Unit

internal fun LibraryState.visible(work: Work): Boolean = work.id !in removed && missingRevisions[work.id] != work.revision &&
    hiddenCreators.none { it.id == work.creator?.id }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RemoteWall(model: ExploreModel, repository: PrompixRepository, query: FeedQuery,
                        library: LibraryState, onOpen: (Work) -> Unit, action: Action,
                        onRefresh: (() -> Unit)? = null, lead: (@Composable () -> Unit)? = null,
                        extras: WallExtras? = null, headerReady: Boolean = true, header: (@Composable () -> Unit)? = null) = WallViewport(query) { grid, retain ->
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
    val notice = wall.offline || wall.bundled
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
                if (moving && index >= visibleCount - 5 && current.cursor != null &&
                    !current.failed && !current.offline) model.fetch(query, append = true)
            }
    }
    val currentItems by rememberUpdatedState(visible)
    LaunchedEffect(query, grid, model.learning, wall.bundled) {
        if (wall.bundled || !model.learning || query.sort != "recommended") return@LaunchedEffect
        snapshotFlow {
            if (grid.isScrollInProgress) emptySet() else grid.layoutInfo.visibleItemsInfo
                .mapNotNull { (it.key as? String)?.takeIf { key -> key.startsWith("work-") }?.removePrefix("work-") }.toSet()
        }.distinctUntilChanged().collectLatest { ids ->
            if (ids.isNotEmpty()) {
                delay(700)
                model.recommendations.record(currentItems.filter { it.id in ids }, LocalAction.SEEN)
            }
        }
    }
    PullToRefreshBox(
        isRefreshing = wall.refreshing,
        onRefresh = { model.releaseReturn(query); memory?.leaveCheckpoint(query); imageAttempt++; if (onRefresh != null) onRefresh() else model.fetch(query, refresh = true) },
        modifier = Modifier.fillMaxSize()
    ) {
        // A four-item Studio selection or ten skeletons must never measure and clamp a restored lane anchor.
        if (!wall.ready && !wall.failed || !anchorReady) ArtworkGrid {
            if (header != null) item(span = StaggeredGridItemSpan.FullLine) { header() }
            wallPlaceholders()
        } else ArtworkGrid(state = grid) {
            if (header != null) item(key = "header", span = StaggeredGridItemSpan.FullLine) { header() }
            if (noticeAtHead) item(key = "offline", span = StaggeredGridItemSpan.FullLine) {
                WallNotice(wall) { model.releaseReturn(query); memory?.leaveCheckpoint(query); model.fetch(query, refresh = true) }
            }
            if (lead != null) item(key = "daily-issue") { lead() }
            items(visible.size, key = { "work-" + visible[it].id }, contentType = { "work" }) { index ->
                val work = visible[index]
                ArtworkCard(work, onOpen = {
                    retain()
                    memory?.mark(WallCheckpoint.capture(query, wall, visible, grid, extras))
                    model.rememberReturn(query, wall, extras)
                    onOpen(work)
                }, onLongClick = { operations = work },
                    imageAttempt = imageAttempt, leaf = query.q.isEmpty() && work.excerpt.isNotBlank() && Math.floorMod(work.id.hashCode(), 4) == 1,
                    onCopy = {
                        val full = if (work.prompt.isNotBlank()) work else repository.detail(work.id, work.revision)
                        require(full.prompt.isNotBlank())
                        context.copyPrompt(full.prompt)
                        model.recommendations.record(full, LocalAction.COPIED)
                    }, action = action)
            }
            item(key = "status", span = StaggeredGridItemSpan.FullLine) {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    if (notice && !noticeAtHead) WallNotice(wall) {
                        model.releaseReturn(query); memory?.leaveCheckpoint(query); model.fetch(query, refresh = true)
                    }
                    when {
                        wall.loading -> LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 12.dp))
                        wall.failed && !wall.bundled -> EmptyState(stringResource(R.string.discover_load_error)) {
                            model.fetch(query, append = wall.cursor != null, refresh = true)
                        }
                        wall.cursor != null -> TextButton(onClick = { model.releaseReturn(query); memory?.leaveCheckpoint(query); model.fetch(query, append = true) }) {
                            Text(stringResource(R.string.discover_more))
                        }
                        wall.ready && visible.isEmpty() -> EmptyState(stringResource(R.string.discover_empty))
                    }
                }
            }
        }
    }
    operations?.let { work ->
        val saved = library.works.any { it.id == work.id }
        ModalBottomSheet(onDismissRequest = { operations = null }) {
            Text(work.title, Modifier.padding(horizontal = 20.dp), style = MaterialTheme.typography.titleMedium)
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
            .background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(GallerySpacing.corner)))
    }
}

@Composable
internal fun SheetRow(label: String, onClick: () -> Unit) {
    ListItem(headlineContent = { Text(label) }, modifier = Modifier.fillMaxWidth().clickable(onClick = onClick))
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ArtworkCard(work: Work, onOpen: () -> Unit, onLongClick: (() -> Unit)? = null,
                         leaf: Boolean = false, imageAttempt: Int = 0, onCopy: suspend () -> Unit = {}, action: Action = {},
                         fillFrame: Boolean = false) {
    var decoded by remember(work.previewUrl, imageAttempt) { mutableStateOf<coil3.Image?>(null) }
    val returning = artworkPlaceholder(work.id, source = true)
    var copied by remember(work.id) { mutableStateOf(false) }
    LaunchedEffect(copied) { if (copied) { delay(1500); copied = false } }
    val shape = RoundedCornerShape(GallerySpacing.corner)
    val swatch = remember(work.palette) {
        val hex = work.palette.firstOrNull()?.hex?.removePrefix("#")
        if (hex?.length == 6) hex.toLongOrNull(16)?.let { Color((0xFF000000 or it).toInt()) } else null
    }
    val paper = MaterialTheme.colorScheme.surface
    val leafColor = lerp(paper, swatch ?: MaterialTheme.colorScheme.onSurface, if (swatch == null) .06f else .17f)
    Column(Modifier.fillMaxWidth().clip(shape).background(MaterialTheme.colorScheme.surfaceVariant)
        .combinedClickable(role = Role.Button, onClick = artworkOpen(work.id, decoded, onOpen),
            onLongClickLabel = stringResource(R.string.discover_actions), onLongClick = onLongClick)) {
        val ratio = work.aspectRatio.takeIf { it.isFinite() && it > 0f }?.coerceIn(.55f, 2.15f) ?: .82f
        var attempt by remember(work.previewUrl, imageAttempt) { mutableIntStateOf(0) }
        var failed by remember(work.previewUrl, imageAttempt, attempt) { mutableStateOf(false) }
        var loaded by remember(work.previewUrl, imageAttempt, attempt) { mutableStateOf(false) }
        var showText by remember(work.previewUrl, imageAttempt, attempt) { mutableStateOf(false) }
        LaunchedEffect(work.previewUrl, imageAttempt, attempt, loaded) {
            if (!loaded && work.previewUrl != null) {
                delay(350)
                showText = true
            }
        }
        val frame = if (fillFrame) Modifier.fillMaxSize() else Modifier.fillMaxWidth().aspectRatio(ratio)
        Box(frame
            .then(if (work.previewUrl != null) Modifier.workArtworkSource(work.id, decoded) else Modifier).background(leafColor)) {
            if (!loaded && returning != null) {
                androidx.compose.foundation.Image(returning, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            } else if (!loaded && (showText || failed || work.previewUrl == null)) {
                Column(Modifier.align(Alignment.CenterStart).padding(12.dp)) {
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
                    AsyncImage(model = work.previewUrl, contentDescription = if (loaded || !showText) work.title else null,
                        modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop,
                        onSuccess = { decoded = it.result.image; loaded = true }, onError = { decoded = null; failed = true })
                }
            }
            if (failed) {
                IconButton(onClick = { attempt++ }, modifier = Modifier.align(Alignment.BottomEnd)) {
                    Icon(Icons.Outlined.Refresh, stringResource(R.string.discover_retry), Modifier.size(19.dp))
                }
            }
            if (work.kind == "video" || work.kind == "game") Surface(Modifier.align(Alignment.BottomStart).padding(6.dp),
                color = Color.Black.copy(alpha = .64f), shape = RoundedCornerShape(14.dp)) {
                Icon(if (work.kind == "video") Icons.Outlined.PlayArrow else Icons.Outlined.SportsEsports,
                    stringResource(kindLabels.getValue(work.kind)), Modifier.padding(4.dp).size(17.dp), tint = Color.White)
            }
        }
        if (leaf) {
            Column(Modifier.fillMaxWidth().background(leafColor).padding(start = 12.dp, end = 9.dp, top = 10.dp)) {
                val promptLabel = stringResource(R.string.reader_prompt)
                val model = modelLabel(work.model, work.modelFamily)
                Text(if (model != null) "$promptLabel ▸ $model" else promptLabel, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.labelSmall)
                Spacer(Modifier.height(4.dp))
                Text(work.excerpt, maxLines = 4, overflow = TextOverflow.Ellipsis, fontFamily = FontFamily.Serif,
                    style = MaterialTheme.typography.bodyMedium)
                Box(Modifier.align(Alignment.End).heightIn(min = 48.dp).clickable(role = Role.Button) {
                    action { onCopy(); copied = true }
                }, contentAlignment = Alignment.Center) {
                    Row(Modifier.border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = .45f), RoundedCornerShape(50))
                        .padding(horizontal = 9.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(if (copied) Icons.Outlined.Check else Icons.Outlined.ContentCopy, null, Modifier.size(13.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(if (copied) R.string.discover_copied else R.string.discover_copy),
                            style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
    }
}

@Composable
internal fun PlainGrid(id: String, works: List<Work>, onOpen: (Work) -> Unit, message: String) = WallViewport("deck/$id") { grid, retain ->
    ArtworkGrid(grid) {
        if (works.isEmpty()) item(key = "empty", span = StaggeredGridItemSpan.FullLine) { EmptyState(message) }
        items(works.size, key = { works[it].id }) { index -> ArtworkCard(works[index], { retain(); onOpen(works[index]) }) }
    }
}

@Composable
internal fun IssueContactSheet(issue: Issue, library: LibraryState, open: () -> Unit) {
    val works = issue.items.filter(library::visible).take(6)
    val label = stringResource(R.string.discover_today)
    Box(Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(RoundedCornerShape(6.dp))
        .background(MaterialTheme.colorScheme.surfaceVariant).clickable(role = Role.Button, onClick = open)
        .semantics { contentDescription = label + " · " + issue.title }) {
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            repeat(3) { row ->
                Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    repeat(2) { column ->
                        val work = works.getOrNull(row * 2 + column)
                        AsyncImage(work?.previewUrl, null, Modifier.weight(1f).fillMaxHeight(), contentScale = ContentScale.Crop)
                    }
                }
            }
        }
        Text(label, Modifier.align(Alignment.BottomStart).padding(7.dp)
            .background(Color.Black.copy(alpha = .68f), RoundedCornerShape(50)).padding(horizontal = 8.dp, vertical = 3.dp),
            color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}
