package ai.prompix.android.discover

import android.os.Bundle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import ai.prompix.android.data.FeedQuery
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection

/** Only the last opened gallery keeps its lane assignments while the reader is on screen. */
internal class GalleryWallMemory {
    private var latest: WallCheckpoint? = null
    var restored by mutableStateOf<WallCheckpoint?>(null)
        private set

    fun mark(value: WallCheckpoint?) { latest = value; restored = null }
    fun leaveCheckpoint(query: FeedQuery) {
        if (restored?.matches(query) == true) restored = null
        if (latest?.matches(query) == true) latest = null
    }

    companion object {
        val Saver = androidx.compose.runtime.saveable.Saver<GalleryWallMemory, Bundle>(
            save = { it.latest?.bundle() ?: Bundle() },
            restore = { saved -> GalleryWallMemory().apply { restored = WallCheckpoint.restore(saved); latest = restored } }
        )
    }

    internal data class Viewport(val wall: Any, val width: Int, val density: Float,
                                 val fontScale: Float, val direction: LayoutDirection)
    private var source: Viewport? = null
    var sourceGrid: LazyStaggeredGridState? = null
        private set

    fun keep(viewport: Viewport, grid: LazyStaggeredGridState) {
        source = viewport
        sourceGrid = grid
    }

    fun restore(viewport: Viewport) = sourceGrid?.takeIf { source == viewport }
}

internal val LocalGalleryWallMemory = staticCompositionLocalOf<GalleryWallMemory?> { null }

@Composable
internal fun WallViewport(identity: Any, content: @Composable (LazyStaggeredGridState, () -> Unit) -> Unit) {
    val memory = LocalGalleryWallMemory.current
    val density = LocalDensity.current
    val direction = LocalLayoutDirection.current
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val viewport = GalleryWallMemory.Viewport(identity, constraints.maxWidth,
            density.density, density.fontScale, direction)
        val saver = remember(memory, viewport) {
            val fallback = LazyStaggeredGridState.Saver
            Saver<LazyStaggeredGridState, Any>(
                save = { state -> with(fallback) { save(state) } },
                restore = { saved -> memory?.restore(viewport) ?: fallback.restore(saved) }
            )
        }
        val state = rememberSaveable(viewport, saver = saver) {
            memory?.restore(viewport) ?: LazyStaggeredGridState()
        }
        content(state) { memory?.keep(viewport, state) }
    }
}
