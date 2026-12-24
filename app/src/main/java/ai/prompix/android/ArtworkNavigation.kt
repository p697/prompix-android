package ai.prompix.android

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.snap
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
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import ai.prompix.android.data.Work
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
    /** A finger has come down on a work that will most likely be opened. */
    val expect: (Work) -> Unit = {},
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
        // With the card's own scale, so that a sheet leaves from the picture as it is under the finger.
        return coordinates.findRootCoordinates().localBoundingBoxOf(coordinates, clipBounds = false)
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

/*
 * One page over another. The lower one stands whole and still for the whole change and the upper one, which has a ground
 * of its own, comes or goes on it: two pages are never seen through each other at half strength.
 */
internal fun galleryPush(motion: Boolean, direction: Int): ContentTransform =
    if (!motion) EnterTransition.None togetherWith ExitTransition.None
    else (fadeIn(tween(100)) + slideInHorizontally(tween(300, easing = FastOutSlowInEasing)) { direction * it / 16 }) togetherWith
        stands(300)

internal fun galleryPop(motion: Boolean, direction: Int): ContentTransform =
    if (!motion) EnterTransition.None togetherWith ExitTransition.None
    else ContentTransform(EnterTransition.None, fadeOut(tween(130)) + slideOutHorizontally(tween(240, easing = FastOutSlowInEasing)) { direction * it / 16 },
        targetContentZIndex = -1f)

/** The page underneath stays as it is until the other one covers it. */
private fun stands(millis: Int) = fadeOut(snap(delayMillis = millis))

/** For pages that have nothing in common: the first is gone before the second comes. */
internal fun galleryTurn(motion: Boolean): ContentTransform =
    if (!motion) EnterTransition.None togetherWith ExitTransition.None
    else fadeIn(tween(220, delayMillis = 90)) togetherWith fadeOut(tween(100))

/** Pages of equal standing: the new one comes up over the old one. */
internal fun gallerySwitch(motion: Boolean): ContentTransform =
    if (!motion) EnterTransition.None togetherWith ExitTransition.None
    else fadeIn(tween(100)) togetherWith stands(100)
