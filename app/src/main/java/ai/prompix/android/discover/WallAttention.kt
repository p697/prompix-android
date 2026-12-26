package ai.prompix.android.discover

import ai.prompix.android.LocalGalleryBackEnabled
import ai.prompix.android.data.FeedQuery
import ai.prompix.android.data.LocalAction
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlin.math.abs

@Composable
internal fun activePage(): Boolean {
    val state by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    return LocalGalleryBackEnabled.current && state == Lifecycle.State.RESUMED && LocalWindowInfo.current.isWindowFocused
}

/** The highest displayed position belongs to this particular wall, not to the current scroll direction. */
internal class RecommendationWindow(var revision: Long) {
    var through = 0
        private set
    fun protect(index: Int, count: Int) {
        if (index >= 0) through = maxOf(through, minOf(count, index + 3))
    }
}

internal data class Tile(val id: String, val y: Int, val height: Int)
internal data class Exposure(val seen: Set<String>, val linger: String?)

/** Require most of the card to be showing. Two equally central cards offer no evidence of a preference. */
internal fun exposure(tiles: List<Tile>, top: Int, bottom: Int): Exposure {
    val size = bottom - top
    if (size <= 0) return Exposure(emptySet(), null)
    val seen = mutableSetOf<String>()
    val centre = mutableListOf<Pair<String, Float>>()
    for ((id, y, height) in tiles) {
        if (height <= 0) continue
        val extent = minOf(bottom, y + height) - maxOf(top, y)
        if (extent < .65f * minOf(height, size)) continue
        seen.add(id)
        val distance = abs((y + height / 2f) - (top + size / 2f)) / size
        if (extent >= .2f * size && distance <= .22f) centre.add(id to distance)
    }
    centre.sortBy { it.second }
    val focus = centre.firstOrNull()?.takeIf { centre.size == 1 || centre[1].second - it.second >= .10f }
    return Exposure(seen, focus?.first)
}

@Composable
internal fun WallAttention(model: ExploreModel, query: FeedQuery, wall: Wall, grid: LazyStaggeredGridState,
                           ready: Map<String, Boolean>, uncovered: Boolean) {
    val window = wall.window ?: return
    val active = activePage() && uncovered && model.learning && !wall.bundled
    val positions = remember(wall.items) { wall.items.mapIndexed { i, work -> work.id to i }.toMap() }
    val latest by rememberUpdatedState(wall.items)
    val foot = with(LocalDensity.current) { LocalPageFoot.current.roundToPx() }
    fun measured(): Int = grid.layoutInfo.visibleItemsInfo.maxOfOrNull { item ->
        (item.key as? String)?.let { positions[it.removePrefix("work-")] } ?: -1
    } ?: -1

    LaunchedEffect(grid, window, positions) {
        snapshotFlow { measured() }.collect { window.protect(it, latest.size) }
    }
    if (!active) return
    val stopped by remember(grid) { derivedStateOf { !grid.isScrollInProgress } }
    val revision by model.recommendations.changes.collectAsState()
    LaunchedEffect(wall, revision, stopped) {
        if (!stopped || wall.loading || !wall.ready) return@LaunchedEffect
        window.protect(measured(), wall.items.size)
        if (window.through > 0) model.adapt(query, wall, revision) { !grid.isScrollInProgress }
    }
    LaunchedEffect(query, window, grid, foot) {
        snapshotFlow {
            if (grid.isScrollInProgress) null else {
                val layout = grid.layoutInfo
                val tiles = layout.visibleItemsInfo.mapNotNull { item ->
                    val key = item.key as? String ?: return@mapNotNull null
                    if (!key.startsWith("work-")) return@mapNotNull null
                    val id = key.removePrefix("work-")
                    if (ready[id] == true) Tile(id, item.offset.y, item.size.height) else null
                }
                exposure(tiles, layout.viewportStartOffset, layout.viewportEndOffset - foot)
            }
        }.collectLatest { view ->
            if (view == null || view.seen.isEmpty()) return@collectLatest
            delay(800)
            model.recommendations.record(latest.filter { it.id in view.seen }, LocalAction.SEEN)
            val focus = view.linger ?: return@collectLatest
            if (!grid.canScrollBackward) return@collectLatest
            delay(2400)
            latest.firstOrNull { it.id == focus }?.let { model.recommendations.record(it, LocalAction.LINGER) }
        }
    }
}
