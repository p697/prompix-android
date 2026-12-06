package ai.prompix.android.reader

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import ai.prompix.android.LocalGalleryMotionEnabled
import ai.prompix.android.R
import kotlin.math.sign

/** Only deliberate vertical drags change the actions. A horizontal rail, fling or remeasure cannot fold them. */
internal class ReaderActionScroll(
    private val state: LazyListState,
    private val foldedOnDrag: MutableState<Boolean>,
    private val depth: Float,
    private val leave: Float,
    private val reveal: Float,
) : NestedScrollConnection {
    // The saved anchor is available before the first layout reports canScrollBackward.
    val compact by derivedStateOf {
        foldedOnDrag.value && (state.firstVisibleItemIndex > 0 || state.firstVisibleItemScrollOffset > 0)
    }
    private var travel = 0f

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        if (source != NestedScrollSource.UserInput || consumed.y == 0f) return Offset.Zero
        val delta = -consumed.y
        if (delta.sign != travel.sign) travel = 0f
        travel += delta
        if (state.firstVisibleItemIndex == 0 && state.firstVisibleItemScrollOffset < depth) {
            foldedOnDrag.value = false
            travel = 0f
        } else if (travel >= leave || travel <= -reveal) {
            foldedOnDrag.value = travel > 0f
            travel = 0f
        }
        return Offset.Zero
    }
}

@Composable
internal fun rememberReaderActionScroll(state: LazyListState): ReaderActionScroll {
    val density = LocalDensity.current
    val foldedOnDrag = rememberSaveable { mutableStateOf(false) }
    return remember(state, density, foldedOnDrag) {
        with(density) { ReaderActionScroll(state, foldedOnDrag, 120.dp.toPx(), 32.dp.toPx(), 22.dp.toPx()) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ReaderActions(editingVersion: Boolean, copied: Boolean, editEnabled: Boolean, copyEnabled: Boolean,
                           compact: Boolean, onEdit: () -> Unit, onCopy: () -> Unit) {
    val paper = MaterialTheme.colorScheme.surface
    val copyLabel = stringResource(R.string.reader_copy)
    val copiedLabel = stringResource(R.string.reader_copied)
    val editLabel = stringResource(if (editingVersion) R.string.reader_edit else R.string.reader_write)
    val label = if (copied) copiedLabel else copyLabel
    val density = LocalDensity.current
    val motion = LocalGalleryMotionEnabled.current
    val style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
    val measure = rememberTextMeasurer()
    Box(Modifier.fillMaxWidth().background(paper).navigationBarsPadding(), contentAlignment = Alignment.Center) {
        BoxWithConstraints(Modifier.widthIn(max = 600.dp).fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
            contentAlignment = Alignment.Center) {
            val diameter = 50.dp
            val gap = 10.dp
            val expandedWidth = (maxWidth - diameter - gap).coerceAtLeast(diameter)
            val textLimit = (expandedWidth - 20.dp - 8.dp - 24.dp).coerceAtLeast(1.dp)
            val metrics = remember(copyLabel, copiedLabel, textLimit, style, density, measure) {
                val limit = with(density) { Constraints(maxWidth = textLimit.roundToPx().coerceAtLeast(1)) }
                listOf(copyLabel, copiedLabel).map { measure.measure(it, style = style, constraints = limit) }
            }
            val current = metrics[if (copied) 1 else 0]
            val textWidth = with(density) { current.size.width.toDp() }
            // Both labels reserve the same height, even when a translation wraps at an accessibility size.
            val height = maxOf(diameter, with(density) { metrics.maxOf { it.size.height }.toDp() } + 12.dp)
            val folded = compact && motion && density.fontScale <= 1.3f && metrics.all { it.lineCount == 1 }
            val expanded by animateFloatAsState(if (folded) 0f else 1f,
                animationSpec = if (motion) tween(220) else snap(), label = "Reader action width")
            Row(horizontalArrangement = Arrangement.spacedBy(gap), verticalAlignment = Alignment.CenterVertically) {
                TooltipBox(positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Above),
                    tooltip = { PlainTooltip { Text(editLabel) } }, state = rememberTooltipState()) {
                    OutlinedIconButton(onClick = onEdit, enabled = editEnabled, modifier = Modifier.size(diameter),
                        shape = CircleShape, colors = IconButtonDefaults.outlinedIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                            contentColor = MaterialTheme.colorScheme.onSurface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
                        Icon(Icons.Outlined.Edit, editLabel, Modifier.size(21.dp))
                    }
                }
                Button(onClick = onCopy, enabled = copyEnabled,
                    modifier = Modifier.width(lerp(diameter, expandedWidth, expanded)).height(height).semantics {
                        if (folded) contentDescription = label
                        if (copied) liveRegion = LiveRegionMode.Polite
                    }, shape = CircleShape, contentPadding = PaddingValues(0.dp)) {
                    Icon(if (copied) Icons.Outlined.Check else Icons.Outlined.ContentCopy, null, Modifier.size(20.dp))
                    if (expanded > 0f) {
                        Spacer(Modifier.width(8.dp * expanded))
                        Box(Modifier.width(textWidth * expanded).clipToBounds()) {
                            Text(label, Modifier.wrapContentWidth(Alignment.Start, unbounded = true)
                                .width(textWidth).graphicsLayer { alpha = expanded }, style = style)
                        }
                    }
                }
            }
        }
    }
}
