package ai.prompix.android.discover

import androidx.compose.ui.text.TextStyle
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.staggeredgrid.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import ai.prompix.android.LocalGalleryMotionEnabled
import androidx.compose.ui.graphics.lerp
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.animation.core.snap
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.clipRect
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
    /** Prints are cut straight. */
    val corner = 0.dp
}

/** A single long word at a large font is set smaller where it does not fit, never broken in the middle. */
internal fun fitting(text: String, style: TextStyle): TextAutoSize? =
    if (' ' in text) null else TextAutoSize.StepBased(minFontSize = style.fontSize * .6f, maxFontSize = style.fontSize, stepSize = .5.sp)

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
        Text(text, Modifier.weight(1f).semantics { heading() }, maxLines = if (brand || ' ' !in text) 1 else 2,
            autoSize = fitting(text, type), overflow = TextOverflow.Ellipsis, style = type.copy(
                shadow = if (brand) Shadow(Color(0xFFF44E2C), Offset(1.5f, 2f), 0f) else null,
                letterSpacing = if (brand) (-1.1).sp else (-.4).sp,
                fontWeight = if (brand) FontWeight.Bold else FontWeight.SemiBold))
        actions()
    }
}

/**
 * One word that can be tapped, the same wherever it stands: grey paper, and a solid block once it is chosen. A `quiet` one
 * has no paper of its own until then. It is drawn lower than the 48dp it answers to, so rows of them need no space between
 * them. `selected` is null where nothing can be chosen. One that is not `enabled` is dimmed, and a `removable` one says it can be taken off.
 */
@Composable
internal fun WordChip(text: String, selected: Boolean? = null, modifier: Modifier = Modifier, enabled: Boolean = true, quiet: Boolean = false,
                      removable: Boolean = false, lead: (@Composable () -> Unit)? = null, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val touch = remember { MutableInteractionSource() }
    val on by animateFloatAsState(if (selected == true) 1f else 0f, if (LocalGalleryMotionEnabled.current) tween(160) else snap(), label = "Chosen")
    val answers = if (selected == null) Modifier.clickable(touch, null, enabled, role = Role.Button, onClick = onClick)
        else Modifier.selectable(selected, touch, null, enabled, Role.Checkbox, onClick)
    Box(modifier.then(answers).padding(vertical = 5.dp).gives(touch)
        .background(if (quiet) colors.onSurface.copy(alpha = on) else lerp(colors.surfaceContainerHigh, colors.onSurface, on))
        .heightIn(min = 38.dp).padding(horizontal = 12.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
        val ink = lerp(colors.onSurface, colors.surface, on).copy(alpha = if (enabled) 1f else .28f)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            lead?.invoke()
            // No weight here: a row that scrolls has no width to share out, and the word would get none.
            Text(text, style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold), color = ink,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (removable) Icon(Icons.Outlined.Close, null, Modifier.size(14.dp), tint = ink)
        }
    }
}

/** A section's name and, on the same line, what can be done with the section. */
@Composable
internal fun SectionTitle(text: String, inset: Dp = GallerySpacing.page, action: String? = null, onAction: () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(start = inset, end = inset, top = if (action == null) 16.dp else 6.dp,
        bottom = if (action == null) 8.dp else 0.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
            maxLines = if (' ' in text) 3 else 1, autoSize = fitting(text, MaterialTheme.typography.titleMedium))
        if (action != null) Box(Modifier.heightIn(min = 48.dp).clickable(role = Role.Button, onClick = onAction)
            .padding(start = 16.dp), contentAlignment = Alignment.CenterEnd) {
            Text(action, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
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
                val blockHeight = with(density) { type.lineHeight.toDp() } + 16.dp
                Spacer(Modifier.offset { IntOffset((cell.toPx() * position.value).roundToInt(), 0) }
                    .width(cell).height(blockHeight).background(MaterialTheme.colorScheme.onSurface))
                Row(Modifier.selectableGroup()) {
                    ids.forEachIndexed { index, id ->
                        val selected = id == selection
                        Box(Modifier.width(cell).heightIn(min = maxOf(48.dp, blockHeight)).testTag("gallery-tab-$id")
                            .selectable(selected, role = Role.Tab, onClick = { onSelect(id) }),
                            contentAlignment = Alignment.Center) {
                            Text(labels[index], style = type, maxLines = 1, color = MaterialTheme.colorScheme.onSurface)
                            // Repaint only the glyphs under the moving block.
                            Box(Modifier.matchParentSize().clearAndSetSemantics {}.drawWithContent {
                                val direction = if (layoutDirection == LayoutDirection.Ltr) 1f else -1f
                                val left = (position.value - index) * size.width * direction
                                if (left < size.width && left + size.width > 0f) {
                                    clipRect(left, 0f, left + size.width, size.height) { this@drawWithContent.drawContent() }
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

/** The room above the first row of a wall. An item scrolled to stands this far down. */
internal val GRID_TOP = 4.dp

@Composable
internal fun ArtworkGrid(state: LazyStaggeredGridState = rememberLazyStaggeredGridState(),
                         content: LazyStaggeredGridScope.() -> Unit) {
    BackToTop { state.animateScrollToItem(0) }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wideText = LocalDensity.current.fontScale >= 1.5f
        val columns = when {
            maxWidth < 280.dp || (wideText && maxWidth < 480.dp) -> 1
            maxWidth < 600.dp -> 2
            else -> ((maxWidth - GallerySpacing.wall * 2 + GallerySpacing.gap) /
                ((if (wideText) 240.dp else 180.dp) + GallerySpacing.gap)).toInt().coerceAtLeast(2)
        }
        LazyVerticalStaggeredGrid(StaggeredGridCells.Fixed(columns), state = state, modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = GallerySpacing.wall, end = GallerySpacing.wall, top = GRID_TOP, bottom = 12.dp + LocalPageFoot.current),
            horizontalArrangement = Arrangement.spacedBy(GallerySpacing.gap), verticalItemSpacing = GallerySpacing.gap,
            content = content)
    }
}

/** Does what a second tap on the page's own place in the bar asks for. */
@Composable
internal fun BackToTop(scroll: suspend () -> Unit) {
    val again = LocalPageAgain.current
    var seen by remember { mutableIntStateOf(again) }
    LaunchedEffect(again) { if (again > seen) { seen = again; scroll() } else seen = again }
}
