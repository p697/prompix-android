package ai.prompix.android

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.toSize
import coil3.Image
import coil3.compose.asPainter

internal val LocalGalleryTwoPane = staticCompositionLocalOf { false }
internal val LocalGalleryMotionEnabled = staticCompositionLocalOf { true }
internal val LocalArtworkSourcesEnabled = staticCompositionLocalOf { true }
internal val LocalGalleryBackEnabled = staticCompositionLocalOf { true }

/** What the artwork of one navigation entry needs to leave for a reader and to be found again. */
internal data class ArtworkNavigation(
    val entry: String,
    val sourceEntry: String?,
    val posters: ArtworkPosters? = null,
    val places: ArtworkPlaces? = null,
    val openFrom: (String, () -> Unit) -> Unit,
)

internal val LocalArtworkNavigation = staticCompositionLocalOf<ArtworkNavigation?> { null }
internal data class ArtworkKey(val from: String, val workId: String)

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

/** Where the artwork of the composed entries lies in the window, and which of it is out in a reader's hand. */
internal class ArtworkPlaces {
    internal class Seat { var coordinates: LayoutCoordinates? = null; var image: Image? = null }
    private val seats = HashMap<ArtworkKey, Seat>()
    private val away = mutableStateMapOf<ArtworkKey, Unit>()

    fun add(key: ArtworkKey, seat: Seat) { seats[key] = seat }
    fun remove(key: ArtworkKey, seat: Seat) { if (seats[key] === seat) seats.remove(key) }
    fun take(key: ArtworkKey) { away[key] = Unit }
    fun putBack(key: ArtworkKey) { away.remove(key) }
    fun isAway(key: ArtworkKey): Boolean = key in away

    /** The whole artwork in root coordinates while any of it can be seen. */
    fun find(key: ArtworkKey): Rect? {
        val coordinates = seats[key]?.coordinates?.takeIf { it.isAttached } ?: return null
        val seen = coordinates.boundsInRoot()
        if (seen.width < 1f || seen.height < 1f) return null
        return Rect(coordinates.positionInRoot(), coordinates.size.toSize())
    }
    fun image(key: ArtworkKey): Image? = seats[key]?.image
}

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

/** Marks the artwork a reader opens from. Its frame stays empty while the picture is in the reader. */
@Composable
internal fun Modifier.workArtworkSource(workId: String, preview: Image?): Modifier {
    val navigation = LocalArtworkNavigation.current ?: return this
    val places = navigation.places ?: return this
    if (!LocalArtworkSourcesEnabled.current) return this
    val key = remember(navigation.entry, workId) { ArtworkKey(navigation.entry, workId) }
    val seat = remember(key) { ArtworkPlaces.Seat() }
    SideEffect { seat.image = preview }
    DisposableEffect(places, key) {
        places.add(key, seat)
        onDispose { places.remove(key, seat) }
    }
    return onGloballyPositioned { seat.coordinates = it }.drawWithContent { if (!places.isAway(key)) drawContent() }
}

// Keep the underlying collection at its resting coordinates throughout a push, pop or cancelled gesture.
internal fun galleryPush(motion: Boolean, direction: Int): ContentTransform =
    if (!motion) EnterTransition.None togetherWith ExitTransition.None
    else (fadeIn(tween(210)) + slideInHorizontally(tween(300)) { direction * it / 14 }) togetherWith
        fadeOut(tween(180))

internal fun galleryPop(motion: Boolean, direction: Int): ContentTransform =
    if (!motion) EnterTransition.None togetherWith ExitTransition.None
    else fadeIn(tween(220)) togetherWith
        (fadeOut(tween(300, easing = LinearEasing)) + slideOutHorizontally(tween(300)) { direction * it / 8 })
