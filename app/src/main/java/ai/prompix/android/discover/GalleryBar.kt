package ai.prompix.android.discover

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmarks
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.outlined.Bookmarks
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import ai.prompix.android.LocalGalleryMotionEnabled
import ai.prompix.android.R
import kotlin.math.roundToInt
import kotlin.math.sign

internal class GalleryPlace(val id: String, val title: Int, val icon: ImageVector, val chosen: ImageVector)

internal val galleryPlaces = listOf(
    GalleryPlace("home", R.string.discover_discover, Icons.Outlined.Explore, Icons.Filled.Explore),
    GalleryPlace("search", R.string.discover_search, Icons.Outlined.Search, Icons.Outlined.Search),
    GalleryPlace("saved", R.string.discover_saved, Icons.Outlined.Bookmarks, Icons.Filled.Bookmarks))

/** What lies over the foot of a page: the system's own signs, and the bar where there is one. Lists end above it. */
internal val LocalPageFoot = staticCompositionLocalOf { 0.dp }

private val BarHeight = 58.dp
private val BarGap = 10.dp
internal val GalleryBarRoom = BarHeight + BarGap + 8.dp

/** The bar leaves with the works that scroll up, and is back as soon as the finger turns round. */
@Stable
internal class BarScroll(private val leave: Float, private val back: Float) : NestedScrollConnection {
    var away by mutableStateOf(false); private set
    private var travel = 0f
    fun show() { away = false; travel = 0f }

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        if (consumed.y == 0f) {
            // The top or the end of the list: nothing is left to make room for.
            if (available.y > 0f) show()
            return Offset.Zero
        }
        if (consumed.y.sign != travel.sign) travel = 0f
        travel += consumed.y
        if (travel < -leave) away = true else if (travel > back) away = false
        return Offset.Zero
    }
}

@Composable
internal fun rememberBarScroll(): BarScroll {
    val density = LocalDensity.current
    return remember(density) { with(density) { BarScroll(56.dp.toPx(), 20.dp.toPx()) } }
}

/**
 * The gallery's three places, on a small sheet of paper that lies over the works. Only the place one is in has its name.
 * Below it the page sinks into its own colour, so that the system's buttons can always be read.
 */
@Composable
internal fun GalleryBar(selected: String, shown: Boolean, ground: Boolean, systemFoot: Dp, onPick: (String) -> Unit, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val motion = LocalGalleryMotionEnabled.current
    val haptics = LocalHapticFeedback.current
    val gone = remember { Animatable(if (shown) 0f else 1f) }
    LaunchedEffect(shown, motion) {
        val to = if (shown) 0f else 1f
        if (!motion) gone.snapTo(to)
        else gone.animateTo(to, if (shown) spring(dampingRatio = .82f, stiffness = 420f) else tween(200, easing = FastOutSlowInEasing))
    }
    Box(modifier.fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
        val paper = colors.background
        val under by animateFloatAsState(if (ground) 1f else 0f, if (motion) tween(220) else snap(), label = "Ground")
        Spacer(Modifier.fillMaxWidth().height(systemFoot + 30.dp).graphicsLayer { alpha = under }.background(Brush.verticalGradient(
            0f to paper.copy(alpha = 0f), 30f / (30f + systemFoot.value.coerceAtLeast(1f)) to paper.copy(alpha = .9f), 1f to paper)))
        val dark = paper.luminance() < .2f
        Box(Modifier.padding(bottom = systemFoot + BarGap).graphicsLayer {
            translationY = gone.value * (size.height + (systemFoot + BarGap).toPx() + 12.dp.toPx())
            alpha = if (gone.value >= 1f) 0f else 1f
        }.shadow(if (dark) 10.dp else 14.dp, CircleShape, ambientColor = Color.Black.copy(alpha = .5f), spotColor = Color.Black.copy(alpha = .38f))
            .background(colors.surfaceBright, CircleShape)
            .border(1.dp, colors.outlineVariant.copy(alpha = if (dark) .9f else .55f), CircleShape).padding(5.dp)) {
            val shares = galleryPlaces.map { place ->
                animateFloatAsState(if (place.id == selected) 1f else 0f,
                    if (motion) spring(dampingRatio = .84f, stiffness = 520f, visibilityThreshold = .001f) else snap(), label = "Place")
            }
            Places(shares) {
                Spacer(Modifier.background(colors.onSurface.copy(alpha = if (dark) .15f else .08f), CircleShape))
                galleryPlaces.forEachIndexed { index, place ->
                    Place(place, place.id == selected, shares[index]) {
                        if (place.id != selected) haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                        onPick(place.id)
                    }
                }
            }
        }
    }
}

/** Lays the places side by side, each as wide as it is open, and the mark under the one that is chosen. */
@Composable
private fun Places(shares: List<State<Float>>, content: @Composable () -> Unit) {
    Layout(content, Modifier.selectableGroup()) { all, constraints ->
        val height = (BarHeight - 10.dp).roundToPx()
        val closed = 58.dp.roundToPx()
        val room = constraints.maxWidth - closed * (shares.size - 1)
        val widths = shares.mapIndexed { i, share ->
            lerp(closed.toFloat(), all[i + 1].maxIntrinsicWidth(height).coerceIn(closed, maxOf(closed, room)).toFloat(), share.value.coerceIn(0f, 1.1f)).roundToInt()
        }
        val starts = widths.runningFold(0, Int::plus)
        val items = widths.mapIndexed { i, width -> all[i + 1].measure(Constraints.fixed(width, height)) }
        val whole = shares.sumOf { it.value.coerceAtLeast(0f).toDouble() }.toFloat().coerceAtLeast(.001f)
        var left = 0f
        var wide = 0f
        shares.forEachIndexed { i, share -> val part = share.value.coerceAtLeast(0f) / whole; left += starts[i] * part; wide += widths[i] * part }
        val mark = all[0].measure(Constraints.fixed(wide.roundToInt(), height))
        layout(starts.last(), height) {
            mark.placeRelative(left.roundToInt(), 0)
            items.forEachIndexed { i, item -> item.placeRelative(starts[i], 0) }
        }
    }
}

@Composable
private fun Place(place: GalleryPlace, chosen: Boolean, share: State<Float>, pick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val touch = remember { MutableInteractionSource() }
    Box(Modifier.gives(touch, corner = 24.dp).selectable(chosen, touch, null, role = Role.Tab, onClick = pick).clipToBounds(),
        contentAlignment = Alignment.CenterStart) {
        Row(Modifier.wrapContentWidth(Alignment.Start, unbounded = true).padding(start = 17.dp, end = 19.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(24.dp)) {
                Icon(place.icon, null, Modifier.graphicsLayer { alpha = 1 - share.value.coerceIn(0f, 1f) }, tint = colors.onSurface.copy(alpha = .72f))
                Icon(place.chosen, null, Modifier.graphicsLayer { alpha = share.value.coerceIn(0f, 1f) }, tint = colors.onSurface)
            }
            Spacer(Modifier.width(9.dp))
            Text(stringResource(place.title), Modifier.graphicsLayer { alpha = ((share.value - .35f) / .65f).coerceIn(0f, 1f) },
                style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = colors.onSurface, maxLines = 1, softWrap = false)
        }
    }
}
