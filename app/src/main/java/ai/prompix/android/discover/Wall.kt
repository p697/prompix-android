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
import ai.prompix.android.R
import ai.prompix.android.data.*
import coil3.compose.AsyncImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged

internal typealias Action = (suspend () -> Unit) -> Unit
internal typealias Navigate = (String, String, String) -> Unit

internal fun LibraryState.visible(work: Work): Boolean = work.id !in removed &&
    hiddenCreators.none { it.id == work.creator?.id }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RemoteWall(model: ExploreModel, repository: PrompixRepository, query: FeedQuery,
                        library: LibraryState, onOpen: (Work) -> Unit, action: Action,
                        onRefresh: (() -> Unit)? = null, header: @Composable () -> Unit = {}) {
    val wall = model.walls[query] ?: Wall()
    var operations by remember { mutableStateOf<Work?>(null) }
    val context = LocalContext.current
    val latestWall by rememberUpdatedState(wall)
    val visible = remember(wall.items, library, query) {
        wall.items.filter { work ->
            work.id !in library.removed && (query.creator != null || library.hiddenCreators.none { it.id == work.creator?.id }) &&
                (query.sort != "recommended" || work.id !in library.dismissed)
        }
    }
    val grid = rememberLazyStaggeredGridState()
    val visibleCount by rememberUpdatedState(visible.size)
    LaunchedEffect(query) { model.fetch(query) }
    LaunchedEffect(query, grid) {
        snapshotFlow { (grid.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) to grid.isScrollInProgress }
            .distinctUntilChanged().collect { (index, moving) ->
                val current = latestWall
                if (moving && index >= visibleCount - 5 && current.cursor != null &&
                    !current.failed && !current.offline) model.fetch(query, append = true)
            }
    }
    val currentItems by rememberUpdatedState(visible)
    LaunchedEffect(query, grid, model.learning) {
        if (!model.learning || query.sort != "recommended") return@LaunchedEffect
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
        onRefresh = onRefresh ?: { model.fetch(query, refresh = true) },
        modifier = Modifier.fillMaxSize()
    ) {
        LazyVerticalStaggeredGrid(
            columns = StaggeredGridCells.Adaptive(if (LocalDensity.current.fontScale >= 1.5f) 220.dp else 145.dp), state = grid,
            modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp), verticalItemSpacing = 6.dp
        ) {
            item(key = "header", span = StaggeredGridItemSpan.FullLine) { header() }
            if (wall.offline) item(key = "offline", span = StaggeredGridItemSpan.FullLine) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.discover_offline), Modifier.weight(1f).padding(start = 12.dp),
                        style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { model.fetch(query, refresh = true) }) { Text(stringResource(R.string.discover_retry)) }
                }
            }
            if (!wall.ready && wall.loading) {
                items(4, key = { "placeholder-$it" }) { index ->
                    Spacer(Modifier.fillMaxWidth().aspectRatio(if (index % 2 == 0) .75f else 1.15f)
                        .clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceVariant))
                }
            }
            items(visible.size, key = { "work-" + visible[it].id }, contentType = { "work" }) { index ->
                val work = visible[index]
                ArtworkCard(work, onOpen = { onOpen(work) }, onLongClick = { operations = work },
                    leaf = query.q.isEmpty() && work.excerpt.isNotBlank() && Math.floorMod(work.id.hashCode(), 4) == 1,
                    onCopy = {
                        val full = if (work.prompt.isNotBlank()) work else repository.detail(work.id, work.revision)
                        require(full.prompt.isNotBlank())
                        context.copyPrompt(full.prompt)
                        model.recommendations.record(full, LocalAction.COPIED)
                    }, action = action)
            }
            item(key = "status", span = StaggeredGridItemSpan.FullLine) {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    when {
                        wall.loading -> LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 12.dp))
                        wall.failed -> EmptyState(stringResource(R.string.discover_load_error)) {
                            model.fetch(query, append = wall.cursor != null, refresh = true)
                        }
                        wall.cursor != null -> TextButton(onClick = { model.fetch(query, append = true) }) {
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
                    if (saved) repository.unsave(work.id) else repository.save(repository.detail(work.id, work.revision))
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
internal fun SheetRow(label: String, onClick: () -> Unit) {
    ListItem(headlineContent = { Text(label) }, modifier = Modifier.fillMaxWidth().clickable(onClick = onClick))
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ArtworkCard(work: Work, onOpen: () -> Unit, onLongClick: (() -> Unit)? = null,
                         leaf: Boolean = false, onCopy: suspend () -> Unit = {}, action: Action = {}) {
    var copied by remember(work.id) { mutableStateOf(false) }
    LaunchedEffect(copied) { if (copied) { delay(1500); copied = false } }
    val shape = RoundedCornerShape(8.dp)
    Column(Modifier.fillMaxWidth().clip(shape).background(MaterialTheme.colorScheme.surfaceVariant)
        .combinedClickable(role = Role.Button, onClick = onOpen, onLongClickLabel = stringResource(R.string.discover_actions), onLongClick = onLongClick)) {
        val ratio = work.aspectRatio.takeIf { it.isFinite() && it > 0f }?.coerceIn(.55f, 2.15f) ?: .82f
        var failed by remember(work.previewUrl) { mutableStateOf(false) }
        Box(Modifier.fillMaxWidth().aspectRatio(ratio)) {
            if (work.previewUrl != null && !failed) {
                AsyncImage(model = work.previewUrl, contentDescription = work.title, modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop, onError = { failed = true })
            } else {
                Column(Modifier.align(Alignment.CenterStart).padding(12.dp)) {
                    Text(work.title, fontFamily = FontFamily.Serif, style = MaterialTheme.typography.titleMedium,
                        maxLines = 4, overflow = TextOverflow.Ellipsis)
                    if (work.previewUrl == null && work.summary.isNotBlank())
                        Text(work.summary, style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
            }
            if (work.kind == "video" || work.kind == "game") Surface(Modifier.align(Alignment.BottomStart).padding(6.dp),
                color = Color.Black.copy(alpha = .64f), shape = RoundedCornerShape(14.dp)) {
                Icon(if (work.kind == "video") Icons.Outlined.PlayArrow else Icons.Outlined.SportsEsports,
                    stringResource(kindLabels.getValue(work.kind)), Modifier.padding(4.dp).size(17.dp), tint = Color.White)
            }
        }
        if (leaf) {
            Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                Text(modelLabel(work.model, work.modelFamily) ?: stringResource(R.string.reader_prompt), maxLines = 1, overflow = TextOverflow.Ellipsis,
                    fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.labelSmall)
                Spacer(Modifier.height(4.dp))
                Text(work.excerpt, maxLines = 4, overflow = TextOverflow.Ellipsis, fontFamily = FontFamily.Serif,
                    style = MaterialTheme.typography.bodyMedium)
                TextButton(onClick = { action { onCopy(); copied = true } }, modifier = Modifier.align(Alignment.End)) {
                    Text(stringResource(if (copied) R.string.discover_copied else R.string.discover_copy),
                        style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}

@Composable
internal fun PlainGrid(works: List<Work>, onOpen: (Work) -> Unit, message: String, header: @Composable () -> Unit = {}) {
    LazyVerticalStaggeredGrid(columns = StaggeredGridCells.Adaptive(if (LocalDensity.current.fontScale >= 1.5f) 220.dp else 145.dp), modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalItemSpacing = 6.dp) {
        item(key = "header", span = StaggeredGridItemSpan.FullLine) { header() }
        if (works.isEmpty()) item(key = "empty", span = StaggeredGridItemSpan.FullLine) { EmptyState(message) }
        items(works.size, key = { works[it].id }) { index -> ArtworkCard(works[index], { onOpen(works[index]) }) }
    }
}
