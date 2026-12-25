package ai.prompix.android.discover

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.TextAutoSize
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ai.prompix.android.LocalGalleryMotionEnabled
import ai.prompix.android.R
import kotlin.math.sign

internal class GalleryPlace(val id: String, val title: Int, val icon: ImageVector, val chosen: ImageVector)

internal val galleryPlaces = listOf(
    GalleryPlace("home", R.string.discover_discover, Icons.Outlined.Explore, Icons.Filled.Explore),
    GalleryPlace("search", R.string.discover_search, Icons.Outlined.Search, Icons.Outlined.Search),
    GalleryPlace("saved", R.string.discover_saved, Icons.Outlined.Bookmarks, Icons.Filled.Bookmarks))

/** What lies over the foot of a page: the system's own signs, and the bar where there is one. Lists end above it. */
internal val LocalPageFoot = staticCompositionLocalOf { 0.dp }

private val BarHeight = 56.dp
internal val GalleryBarRoom = BarHeight + 8.dp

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
 * The gallery's three places on a strip of paper along the foot of the window, which goes on under the system's buttons.
 * A solid block lies on the place one is in and slides to the next.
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
        else gone.animateTo(to, if (shown) spring(dampingRatio = 1f, stiffness = 420f) else tween(200, easing = FastOutSlowInEasing))
    }
    val at by animateFloatAsState(galleryPlaces.indexOfFirst { it.id == selected }.coerceAtLeast(0).toFloat(),
        if (motion) spring(dampingRatio = .82f, stiffness = 520f, visibilityThreshold = .001f) else snap(), label = "Place")
    Box(modifier.fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
        val under by animateFloatAsState(if (ground) 1f else 0f, if (motion) tween(220) else snap(), label = "Ground")
        // The system's buttons keep a ground of their own while the strip is away.
        Spacer(Modifier.fillMaxWidth().height(systemFoot).graphicsLayer { alpha = under }.background(colors.background.copy(alpha = .92f)))
        val paper = colors.surfaceBright
        val line = colors.outlineVariant
        Box(Modifier.fillMaxWidth().graphicsLayer {
            translationY = gone.value * (size.height + 16.dp.toPx())
            alpha = if (gone.value >= 1f) 0f else 1f
        }.drawBehind {
            val reach = 20.dp.toPx()
            drawRect(Brush.verticalGradient(0f to Color.Transparent, 1f to Color.Black.copy(alpha = .13f), startY = -reach, endY = 0f),
                Offset(0f, -reach), Size(size.width, reach))
            drawRect(paper)
            drawRect(line, size = Size(size.width, 1.dp.toPx()))
        }.padding(bottom = systemFoot)) {
            Row(Modifier.fillMaxWidth().height(BarHeight).selectableGroup().drawBehind {
                val cell = size.width / galleryPlaces.size
                val left = if (layoutDirection == LayoutDirection.Ltr) at * cell else size.width - (at + 1) * cell
                val edge = 6.dp.toPx()
                drawRect(colors.onSurface, Offset(left + edge, edge), Size(cell - edge * 2, size.height - edge * 2))
            }) {
                galleryPlaces.forEachIndexed { index, place ->
                    Place(place, place.id == selected, { 1f - kotlin.math.abs(at - index).coerceIn(0f, 1f) }, Modifier.weight(1f)) {
                        if (place.id != selected) haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                        onPick(place.id)
                    }
                }
            }
        }
    }
}

@Composable
private fun Place(place: GalleryPlace, chosen: Boolean, share: () -> Float, modifier: Modifier, pick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val touch = remember { MutableInteractionSource() }
    val title = stringResource(place.title)
    val type = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)
    Row(modifier.fillMaxHeight().gives(touch).selectable(chosen, touch, null, role = Role.Tab, onClick = pick).padding(horizontal = 10.dp),
        Arrangement.spacedBy(7.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
        val ink = lerp(colors.onSurface, colors.surface, share())
        Icon(if (chosen) place.chosen else place.icon, null, Modifier.size(22.dp), tint = ink)
        Text(title, Modifier.weight(1f, fill = false), color = ink, style = type, maxLines = 1, softWrap = false,
            autoSize = TextAutoSize.StepBased(minFontSize = type.fontSize * .7f, maxFontSize = type.fontSize, stepSize = .5.sp))
    }
}

/** One of the places beside the pages of a wide window, chosen in the same black as at the foot of a narrow one. */
@Composable
internal fun RailPlace(place: GalleryPlace, chosen: Boolean, pick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val touch = remember { MutableInteractionSource() }
    val ink = if (chosen) colors.surface else colors.onSurface
    val type = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold)
    Column(Modifier.padding(vertical = 2.dp).width(72.dp).heightIn(min = 60.dp).gives(touch).background(if (chosen) colors.onSurface else Color.Transparent)
        .selectable(chosen, touch, null, role = Role.Tab, onClick = pick).padding(horizontal = 4.dp, vertical = 8.dp),
        Arrangement.spacedBy(4.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
        Icon(if (chosen) place.chosen else place.icon, null, Modifier.size(22.dp), tint = ink)
        Text(stringResource(place.title), color = ink, style = type, maxLines = 1, softWrap = false,
            autoSize = TextAutoSize.StepBased(minFontSize = type.fontSize * .7f, maxFontSize = type.fontSize, stepSize = .5.sp))
    }
}
