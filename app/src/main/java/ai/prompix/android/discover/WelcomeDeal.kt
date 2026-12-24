package ai.prompix.android.discover

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import kotlin.math.roundToInt

private const val DEAL = 640
private const val STAGGER = .035f
private val Dealt = CubicBezierEasing(.36f, .02f, .12f, 1f)

/**
 * The six cards of the fan become the six interests. They are the same cards all the way: each leaves the fan from where it
 * lies, turns upright and changes its picture on the way, so no picture is ever seen twice or replaced by another.
 */
@Stable
internal class Deal(step: Int) {
    /** 0 while the cards are a fan, 1 once they are the interests. */
    private val clock = Animatable(step.toFloat())
    val time get() = clock.value
    val fanned by derivedStateOf { clock.value == 0f }
    val dealt by derivedStateOf { clock.value == 1f }

    var home: LayoutCoordinates? = null
    private val places = mutableStateListOf<LayoutCoordinates?>(null, null, null, null, null, null)
    fun place(index: Int, coordinates: LayoutCoordinates) { if (places[index] !== coordinates) places[index] = coordinates }

    /** An interest that cannot be chosen any more is fainter, and so is the card that leaves it. */
    val strength = mutableStateListOf(1f, 1f, 1f, 1f, 1f, 1f)

    suspend fun run(step: Int, motion: Boolean) {
        val to = step.toFloat()
        if (!motion) { clock.snapTo(to); return }
        // The interests have to be laid out before a card can go to one.
        if (step == 1 && clock.value == 0f) repeat(2) { withFrameNanos { } }
        val left = kotlin.math.abs(to - clock.value)
        clock.animateTo(to, tween(((if (step == 1) DEAL else DEAL - 140) * left).roundToInt(), easing = LinearEasing))
    }

    /** How far the card that becomes this interest has gone. The front card goes first. */
    fun way(index: Int): Float {
        val span = 1 - STAGGER * 5
        return Dealt.transform(((time - STAGGER * index) / span).coerceIn(0f, 1f))
    }

    /** The words of the fan are gone before the cards arrive, and those of the interests come on the cards that have. */
    val leaving get() = 1 - (time / .28f).coerceIn(0f, 1f)
    val arriving get() = ((time - .55f) / .45f).coerceIn(0f, 1f)

    private fun target(index: Int): Rect? {
        val from = home?.takeIf { it.isAttached } ?: return null
        val to = places[index]?.takeIf { it.isAttached } ?: return null
        return from.localBoundingBoxOf(to, clipBounds = false)
    }

    /** Lays a card between its place in the fan, which it always reports as its own, and the interest it becomes. */
    fun travel(index: Int) = Modifier.layout { measurable, constraints ->
        val own = Size(constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat())
        val way = way(index)
        val there = if (way > 0f) target(index) else null
        if (there == null) {
            val card = measurable.measure(Constraints.fixed(constraints.maxWidth, constraints.maxHeight))
            return@layout layout(card.width, card.height) { card.place(0, 0) }
        }
        val here = Rect(androidx.compose.ui.geometry.Offset.Zero, own)
        val now = androidx.compose.ui.geometry.lerp(here, there, way)
        val card = measurable.measure(Constraints.fixed(now.width.roundToInt().coerceAtLeast(1), now.height.roundToInt().coerceAtLeast(1)))
        layout(constraints.maxWidth, constraints.maxHeight) { card.place(now.left.roundToInt(), now.top.roundToInt()) }
    }
}

@Composable
internal fun rememberDeal(step: Int): Deal = remember { Deal(step) }

/** Which interest the card in this place of the fan becomes: the front one the first, then by turns to its right and left. */
internal fun interestOf(slot: Int): Int = when (slot) { 0 -> 0; 1 -> 1; -1 -> 2; 2 -> 3; -2 -> 4; else -> 5 }
