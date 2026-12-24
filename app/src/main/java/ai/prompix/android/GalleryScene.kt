package ai.prompix.android

import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.layout.*
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.navigation3.ui.LocalNavAnimatedContentScope
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.scene.Scene
import androidx.navigation3.scene.SceneStrategy
import androidx.navigation3.scene.SceneStrategyScope
import ai.prompix.android.letter.DeskScene
import ai.prompix.android.letter.LetterDesk

/** The live gallery beside the selected work while there is room for both, else one page on the desk. */
internal class GalleryLayout(private val wide: Boolean, private val desk: LetterDesk, private val split: Dp? = null, private val gap: Dp = 0.dp, private val motion: Boolean = true) : SceneStrategy<String> {
    override fun SceneStrategyScope<String>.calculateScene(entries: List<NavEntry<String>>): Scene<String>? {
        if (!wide) return DeskScene(entries.takeLast(2), desk)
        if (entries.size < 2) return null
        return GalleryScene(entries.first(), entries.last(), entries.dropLast(1), split, gap, motion)
    }
}

private data class GalleryScene(
    val gallery: NavEntry<String>,
    val reader: NavEntry<String>,
    override val previousEntries: List<NavEntry<String>>,
    val split: Dp?,
    val gap: Dp,
    val motion: Boolean
) : Scene<String> {
    override val key: Any = reader.contentKey
    override val entries = listOf(gallery, reader)
    override val content: @Composable () -> Unit = {
        Row(Modifier.fillMaxSize()) {
            val galleryWidth = split?.let { Modifier.width(it) } ?: Modifier.weight(0.44f)
            Box(galleryWidth.fillMaxHeight()) { gallery.Content() }
            if (split != null && gap > 0.dp) Spacer(Modifier.width(gap)) else VerticalDivider()
            Box(Modifier.weight(0.56f).fillMaxHeight().clipToBounds()) {
                val direction = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1 else 1
                val pane = if (motion) with(LocalNavAnimatedContentScope.current) {
                    Modifier.animateEnterExit(
                        enter = fadeIn(tween(200)) + slideInHorizontally(tween(260)) { direction * it / 12 },
                        exit = fadeOut(tween(200)) + slideOutHorizontally(tween(260)) { direction * it / 12 }
                    )
                } else Modifier
                Box(Modifier.fillMaxSize().then(pane)) { reader.Content() }
            }
        }
    }
}
