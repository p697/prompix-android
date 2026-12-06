package ai.prompix.android

import androidx.compose.foundation.layout.*
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.scene.Scene
import androidx.navigation3.scene.SceneStrategy
import androidx.navigation3.scene.SceneStrategyScope

/** Keep the live gallery beside the selected work while there is room for both. */
internal class GalleryLayout(private val wide: Boolean, private val split: Dp? = null, private val gap: Dp = 0.dp) : SceneStrategy<String> {
    override fun SceneStrategyScope<String>.calculateScene(entries: List<NavEntry<String>>): Scene<String>? {
        if (!wide || entries.size < 2) return null
        return GalleryScene(entries.first(), entries.last(), entries.dropLast(1), split, gap)
    }
}

private data class GalleryScene(
    val gallery: NavEntry<String>,
    val reader: NavEntry<String>,
    override val previousEntries: List<NavEntry<String>>,
    val split: Dp?,
    val gap: Dp
) : Scene<String> {
    override val key: Any = "gallery-and-reader"
    override val entries = listOf(gallery, reader)
    override val content: @Composable () -> Unit = {
        Row(Modifier.fillMaxSize()) {
            val galleryWidth = split?.let { Modifier.width(it) } ?: Modifier.weight(0.44f)
            Box(galleryWidth.fillMaxHeight()) { gallery.Content() }
            if (split != null && gap > 0.dp) Spacer(Modifier.width(gap)) else VerticalDivider()
            Box(Modifier.weight(0.56f).fillMaxHeight()) { reader.Content() }
        }
    }
}
