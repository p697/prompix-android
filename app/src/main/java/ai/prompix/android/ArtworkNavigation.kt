package ai.prompix.android

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.painter.Painter
import coil3.Image
import coil3.compose.asPainter
import androidx.compose.ui.Modifier
import androidx.navigation3.ui.LocalNavAnimatedContentScope

internal val LocalGalleryTwoPane = staticCompositionLocalOf { false }
internal val LocalGalleryMotionEnabled = staticCompositionLocalOf { true }
internal val LocalArtworkSourcesEnabled = staticCompositionLocalOf { true }
internal val LocalGalleryBackEnabled = staticCompositionLocalOf { true }

@OptIn(ExperimentalSharedTransitionApi::class)
internal data class ArtworkNavigation(
    val scope: SharedTransitionScope,
    val entry: String,
    val sourceEntry: String?,
    val posters: ArtworkPosters? = null,
    val openFrom: (String, () -> Unit) -> Unit,
)

@OptIn(ExperimentalSharedTransitionApi::class)
internal val LocalArtworkNavigation = staticCompositionLocalOf<ArtworkNavigation?> { null }
private data class ArtworkKey(val from: String, val workId: String)

/** The latest visible decoded thumbnail, shared only inside this activity. */
internal class ArtworkPosters {
    private var key: ArtworkKey? = null
    private var image: Image? = null

    fun keep(entry: String, id: String, preview: Image) {
        key = ArtworkKey(entry, id)
        image = preview.takeIf { it.shareable && it.size <= 8L * 1024 * 1024 }
    }

    fun get(entry: String?, id: String): Image? =
        if (entry != null && key == ArtworkKey(entry, id)) image else null

    fun release(entry: String, id: String) {
        if (key == ArtworkKey(entry, id)) { key = null; image = null }
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
internal fun artworkPlaceholder(id: String, source: Boolean): Painter? {
    val navigation = LocalArtworkNavigation.current ?: return null
    val entry = if (source) navigation.entry else navigation.sourceEntry
    val context = LocalContext.current
    val image = navigation.posters?.get(entry, id)
    return remember(image, context) { image?.asPainter(context) }
}

/** Only a click on the actual artwork may create a return anchor in its navigation entry. */
internal class ArtworkAnchor {
    private var current: ArtworkKey? = null

    fun open(entry: String, id: String, action: () -> Unit) {
        val previous = current
        current = ArtworkKey(entry, id)
        try { action() } finally { current = previous }
    }

    fun matches(entry: String, id: String): Boolean = current == ArtworkKey(entry, id)
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
internal fun artworkOpen(workId: String?, preview: Image? = null, action: () -> Unit): () -> Unit {
    val navigation = LocalArtworkNavigation.current
    return if (workId != null && preview != null && navigation != null && LocalArtworkSourcesEnabled.current) {
        {
            navigation.posters?.keep(navigation.entry, workId, preview)
            navigation.openFrom(workId, action)
        }
    } else action
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
internal fun Modifier.workArtworkSource(workId: String): Modifier {
    val navigation = LocalArtworkNavigation.current ?: return this
    if (!LocalArtworkSourcesEnabled.current) return this
    return matchingArtwork(navigation, navigation.entry, workId)
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
internal fun Modifier.workArtworkDestination(workId: String): Modifier {
    val navigation = LocalArtworkNavigation.current ?: return this
    val from = navigation.sourceEntry ?: return this
    return matchingArtwork(navigation, from, workId)
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun Modifier.matchingArtwork(navigation: ArtworkNavigation, origin: String, id: String): Modifier =
    with(navigation.scope) {
        // The entering async image may not have recorded a layer in the very first draw.
        // Carry the outgoing pixels in the same moving bounds underneath it.
        sharedBounds(
            enter = EnterTransition.None,
            exit = fadeOut(tween(80, delayMillis = 140)),
            resizeMode = SharedTransitionScope.ResizeMode.RemeasureToBounds,
            sharedContentState = rememberSharedContentState(ArtworkKey(origin, id)),
            animatedVisibilityScope = LocalNavAnimatedContentScope.current,
            boundsTransform = { _, _ -> tween(300) }
        )
    }

internal fun galleryPush(motion: Boolean, direction: Int): ContentTransform =
    if (!motion) EnterTransition.None togetherWith ExitTransition.None
    else (fadeIn(tween(210)) + slideInHorizontally(tween(300)) { direction * it / 14 }) togetherWith
        (fadeOut(tween(180)) + scaleOut(tween(300), targetScale = .985f))

internal fun galleryPop(motion: Boolean, direction: Int): ContentTransform =
    if (!motion) EnterTransition.None togetherWith ExitTransition.None
    else (fadeIn(tween(220)) + scaleIn(tween(300), initialScale = .985f)) togetherWith
        (fadeOut(tween(300, easing = LinearEasing)) + slideOutHorizontally(tween(300)) { direction * it / 8 })
