package ai.prompix.android.letter

import androidx.activity.BackEventCompat
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.scene.Scene
import ai.prompix.android.ArtworkKey
import ai.prompix.android.ArtworkPlaces
import ai.prompix.android.ArtworkPosters
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

/**
 * The one-pane gallery as a desk: the page on top, and under it the page it was opened from. The lower page keeps its
 * place while a work is read, so a folding sheet always has a wall to come from and to go back to.
 */
internal class LetterDesk(
    val places: ArtworkPlaces = ArtworkPlaces(),
    val posters: ArtworkPosters = ArtworkPosters(),
    /** The page a route was opened from by one of its cards, as far as the session remembers it. */
    private val origin: (route: String) -> ArtworkKey? = { null },
    private val pop: () -> Unit,
) {
    private val flights = HashMap<String, LetterFlight>()
    /** The window is an upright phone on which the sheet can be folded, and movement is welcome. */
    var folds = true
    /** False where both pages lie side by side and nothing is on top of anything. */
    var single = true

    /** A route restored or linked to lies open from the start. */
    fun flight(route: String): LetterFlight = flights.getOrPut(route) { LetterFlight(places).also { it.from = origin(route) } }

    /** Called with the stack change that puts `route` on the desk. */
    fun open(route: String, from: ArtworkKey?) {
        forget(route)
        if (!single) return
        val flight = flight(route)
        flight.from = from
        val place = from?.takeIf { folds }?.let(places::find)
        val poster = from?.let { posters.get(it.from, it.workId) }
        if (from != null && place != null && poster != null) flight.takeOff(from, place, poster) else flight.fadeIn()
    }

    /** Folds the top page away and takes it off the stack when it has gone. */
    fun close(route: String) = if (single) flight(route).close(folds) { pop() } else pop()

    /** True when the page on top has just made room for a finger that came down on the window. */
    fun giveWay(route: String): Boolean = single && flights[route]?.giveWay() == true

    fun peek(route: String, event: BackEventCompat) =
        flight(route).peek(event.progress, if (event.swipeEdge == BackEventCompat.EDGE_RIGHT) -1 else 1, event.touchY, folds)

    fun release(route: String) = flight(route).letGo()

    fun forget(route: String) { flights.remove(route)?.end() }

    /** Whether the system's signs must be light over the page on top, or null where the app's own theme decides. */
    fun lightSigns(stack: List<String>): Boolean? {
        if (!single) return null
        val top = flight(stack.last())
        val shown = if (top.covers || stack.size < 2) top else flight(stack[stack.size - 2])
        return (shown.page as? LetterPage)?.let { !it.paleTop }
    }
}

internal val LocalLetterFlight = staticCompositionLocalOf<LetterFlight?> { null }

/** Both pages of the desk in one scene, so that neither is ever taken apart to move the other. */
internal data class DeskScene(
    override val entries: List<NavEntry<String>>,
    private val desk: LetterDesk,
) : Scene<String> {
    override val key: Any = "desk"
    // The desk takes back gestures itself: the page has to fold before the stack changes.
    override val previousEntries = emptyList<NavEntry<String>>()
    override val content: @Composable () -> Unit = {
        val top = entries.last().contentKey.toString()
        val flight = desk.flight(top)
        PredictiveBackHandler(enabled = entries.size > 1) { events ->
            try {
                events.collect { desk.peek(top, it) }
                desk.close(top)
            } catch (cancelled: CancellationException) {
                desk.release(top)
                throw cancelled
            }
        }
        // A page under a restored or linked one is laid out once the visitor has started reading.
        var wanted by remember { mutableStateOf(emptySet<String>()) }
        val under = entries.getOrNull(entries.size - 2)?.contentKey?.toString()
        LaunchedEffect(top, under) {
            if (under != null && under !in wanted) delay(700)
            wanted = setOfNotNull(top, under)
        }
        LaunchedEffect(flight) { flight.run() }
        Box(Modifier.fillMaxSize()) {
            for (entry in entries) {
                val route = entry.contentKey.toString()
                key(route) {
                    CompositionLocalProvider(LocalLetterFlight provides desk.flight(route)) {
                        DeskPage(flight, onTop = route == top, ready = route in wanted) { entry.Content() }
                    }
                }
            }
        }
    }
}

/** @param flight of the page on top */
@Composable
private fun DeskPage(flight: LetterFlight, onTop: Boolean, ready: Boolean, content: @Composable () -> Unit) {
    if (!onTop && !ready && !flight.up) return
    val place = when {
        onTop -> Modifier.graphicsLayer { alpha = flight.alpha.coerceAtLeast(.002f); translationX = (1 - flight.alpha) * flight.side * size.width / 8 }
        // Laid out but unseen while the page on it lies open.
        flight.up -> Modifier.drawWithContent { if (flight.up) drawContent() }
        else -> Modifier.drawWithContent { if (flight.up) drawContent() }.clearAndSetSemantics { }
    }
    val reach = if (onTop) Modifier else Modifier.focusProperties { onEnter = { cancelFocusChange() } }.focusGroup()
    Box(Modifier.fillMaxSize().then(reach).then(place)) { content() }
}
