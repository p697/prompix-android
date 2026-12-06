package ai.prompix.android.discover

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.staggeredgrid.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ai.prompix.android.R
import kotlin.math.roundToInt

/** A wall owns its outer margin. Text pages own their page edge. Rows inside either use their parent's edge. */
internal object GallerySpacing {
    val page = 16.dp
    val wall = 8.dp
    val gap = 6.dp
    val corner = 6.dp
}

@Composable
internal fun Heading(text: String, back: (() -> Unit)? = null, brand: Boolean = false, inset: Dp = GallerySpacing.page,
                     actions: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().heightIn(min = 54.dp)
        .padding(start = if (back == null) inset else (inset - 12.dp).coerceAtLeast(0.dp), end = inset),
        verticalAlignment = Alignment.CenterVertically) {
        if (back != null) IconButton(onClick = back) {
            Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.discover_back))
        }
        val type = if (brand) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleLarge
        Text(text, Modifier.weight(1f).semantics { heading() }, maxLines = if (brand) 1 else 2,
            overflow = TextOverflow.Ellipsis, style = type.copy(
                shadow = if (brand) Shadow(Color(0xFFF44E2C), Offset(1.5f, 2f), 0f) else null,
                letterSpacing = if (brand) (-1.1).sp else (-.4).sp,
                fontWeight = if (brand) FontWeight.Bold else FontWeight.SemiBold))
        actions()
    }
}

@Composable
internal fun SectionTitle(text: String, inset: Dp = GallerySpacing.page) {
    Text(text, Modifier.padding(start = inset, end = inset, top = 16.dp, bottom = 8.dp).semantics { heading() },
        style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
}

/** Keep the indicator in the caller when replacing an entire scrollable category and restoring its position. */
@Composable
internal fun galleryTabPosition(ids: List<String>, selection: String): State<Float> =
    animateFloatAsState(ids.indexOf(selection).coerceAtLeast(0).toFloat(), tween(215), label = "Selected category")

/** Equal columns, including the first and last. Long translations or large fonts can scroll without truncation. */
@Composable
internal fun GalleryTabs(ids: List<String>, selection: String, label: @Composable (String) -> String,
                         modifier: Modifier = Modifier, position: State<Float> = galleryTabPosition(ids, selection),
                         onSelect: (String) -> Unit) {
    if (ids.isEmpty()) return
    val labels = ids.map { label(it) }
    val measurer = rememberTextMeasurer()
    val type = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)
    val density = LocalDensity.current
    val desired = with(density) { labels.maxOf { measurer.measure(it, type, maxLines = 1).size.width }.toDp() + 22.dp }
    val scroll = rememberScrollState()
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val cell = maxOf(desired, maxWidth / ids.size)
        val viewport = maxWidth
        val selectedIndex = ids.indexOf(selection).coerceAtLeast(0)
        LaunchedEffect(selectedIndex, cell, viewport) {
            if (cell * ids.size > viewport) {
                val target = with(density) { (cell * selectedIndex + cell / 2 - viewport / 2).roundToPx() }
                scroll.animateScrollTo(target.coerceIn(0, scroll.maxValue))
            }
        }
        Box(Modifier.fillMaxWidth().horizontalScroll(scroll)) {
            Box(Modifier.width(cell * ids.size).align(Alignment.Center).heightIn(min = 48.dp), contentAlignment = Alignment.CenterStart) {
                val pillHeight = with(density) { type.lineHeight.toDp() } + 15.dp
                Spacer(Modifier.width(cell * ids.size).height(pillHeight).background(MaterialTheme.colorScheme.surfaceContainerHigh, CircleShape))
                Spacer(Modifier.offset { IntOffset((cell.toPx() * position.value).roundToInt(), 0) }
                    .width(cell).height(pillHeight).background(MaterialTheme.colorScheme.onSurface, CircleShape))
                Row(Modifier.selectableGroup()) {
                    ids.forEachIndexed { index, id ->
                        val selected = id == selection
                        Box(Modifier.width(cell).heightIn(min = maxOf(48.dp, pillHeight)).testTag("gallery-tab-$id").clip(CircleShape)
                            .selectable(selected, role = Role.Tab, onClick = { onSelect(id) }),
                            contentAlignment = Alignment.Center) {
                            Text(labels[index], style = type, maxLines = 1, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            // Repaint only the glyphs under the moving pill, including its rounded leading edge.
                            Box(Modifier.matchParentSize().clearAndSetSemantics {}.drawWithContent {
                                val direction = if (layoutDirection == LayoutDirection.Ltr) 1f else -1f
                                val left = (position.value - index) * size.width * direction
                                if (left < size.width && left + size.width > 0f) {
                                    val radius = pillHeight.toPx() / 2f
                                    val path = Path().apply {
                                        addRoundRect(RoundRect(left, center.y - radius, left + size.width,
                                            center.y + radius, CornerRadius(radius)))
                                    }
                                    clipPath(path) { this@drawWithContent.drawContent() }
                                }
                            }, contentAlignment = Alignment.Center) {
                                Text(labels[index], style = type, maxLines = 1, color = MaterialTheme.colorScheme.surface)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun ArtworkGrid(state: LazyStaggeredGridState = rememberLazyStaggeredGridState(),
                         content: LazyStaggeredGridScope.() -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wideText = LocalDensity.current.fontScale >= 1.5f
        val columns = when {
            maxWidth < 280.dp || (wideText && maxWidth < 480.dp) -> 1
            maxWidth < 600.dp -> 2
            else -> ((maxWidth - GallerySpacing.wall * 2 + GallerySpacing.gap) /
                ((if (wideText) 240.dp else 180.dp) + GallerySpacing.gap)).toInt().coerceAtLeast(2)
        }
        LazyVerticalStaggeredGrid(StaggeredGridCells.Fixed(columns), state = state, modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = GallerySpacing.wall, end = GallerySpacing.wall, top = 4.dp, bottom = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(GallerySpacing.gap), verticalItemSpacing = GallerySpacing.gap,
            content = content)
    }
}
