package ai.prompix.android.reader

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ai.prompix.android.LocalGalleryTwoPane
import ai.prompix.android.R

@Composable
internal fun ReaderScaffold(
    state: LazyListState,
    coverHeight: Int,
    hasArtwork: Boolean,
    title: String,
    onBack: () -> Unit,
    snackbar: SnackbarHostState,
    actions: @Composable RowScope.(IconButtonColors) -> Unit,
    bottomBar: @Composable () -> Unit,
    content: @Composable (PaddingValues) -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val overlay = hasArtwork && !LocalGalleryTwoPane.current && maxWidth < 600.dp &&
            maxWidth < maxHeight && LocalDensity.current.fontScale <= 1.3f
        val paper = MaterialTheme.colorScheme.surface
        // Measure the real action shelf before allocating the remaining reading viewport.
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxWidth().weight(1f)) {
                Scaffold(
                    modifier = Modifier.fillMaxSize(),
                    contentWindowInsets = WindowInsets(0, 0, 0, 0),
                    topBar = { ReaderToolbar(state, coverHeight, overlay, title, onBack, actions) },
                    snackbarHost = { SnackbarHost(snackbar) }
                ) { insets ->
                    content(if (overlay) PaddingValues(0.dp) else insets)
                }
                Spacer(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(14.dp).paperEdge(paper))
            }
            bottomBar()
        }
    }
}

/** Draw the visual control inside the larger, native touch target. */
private fun Modifier.toolbarCapsule(fill: Color, rim: Color) = drawWithCache {
    val inset = 4.dp.toPx()
    val origin = Offset(inset, inset)
    val bounds = Size((size.width - 2 * inset).coerceAtLeast(0f), (size.height - 2 * inset).coerceAtLeast(0f))
    val radius = CornerRadius(bounds.height / 2)
    onDrawBehind {
        drawRoundRect(fill, origin, bounds, radius)
        drawRoundRect(rim, origin, bounds, radius, style = Stroke(1f))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReaderToolbar(
    state: LazyListState, coverHeight: Int, overlay: Boolean, title: String, onBack: () -> Unit,
    actions: @Composable RowScope.(IconButtonColors) -> Unit,
) {
    val density = LocalDensity.current
    val topInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Top)
    val safeTop = topInsets.asPaddingValues().calculateTopPadding()
    val height = if (overlay) 56.dp else TopAppBarDefaults.TopAppBarExpandedHeight
    val bar = with(density) { (height + safeTop).roundToPx() }
    val blend = with(density) { 40.dp.roundToPx() }
    val coverage by remember(state, coverHeight, bar, blend, overlay) {
        derivedStateOf {
            when {
                !overlay || state.firstVisibleItemIndex > 0 -> 1f
                coverHeight == 0 -> 0f
                else -> ((state.firstVisibleItemScrollOffset - (coverHeight - bar - blend).coerceAtLeast(0)) /
                    blend.toFloat()).coerceIn(0f, 1f)
            }
        }
    }
    val titleAlpha by remember(state, bar, blend, overlay) {
        derivedStateOf {
            if (state.firstVisibleItemIndex > 0) 1f
            else {
                val heading = state.layoutInfo.visibleItemsInfo.firstOrNull { it.key == "heading" }
                if (heading == null) 0f
                else (((if (overlay) bar else 0) - heading.offset - heading.size) / blend.toFloat() + 1f).coerceIn(0f, 1f)
            }
        }
    }
    val paper = MaterialTheme.colorScheme.surface
    val ink = MaterialTheme.colorScheme.onSurface
    val capsule = paper.copy(alpha = .88f * (1f - coverage))
    val rim = ink.copy(alpha = .1f * (1f - coverage))
    val buttons = IconButtonDefaults.iconButtonColors(contentColor = ink, disabledContentColor = ink.copy(alpha = .38f),
        containerColor = Color.Transparent, disabledContainerColor = Color.Transparent)
    Box(Modifier.fillMaxWidth().drawWithCache {
        // Keep clock and signal legible on white, black and busy photographs with the app's system-icon appearance.
        val stop = if (size.height > 0) (safeTop.toPx() / size.height).coerceIn(.01f, .8f) else .3f
        val wash = Brush.verticalGradient(0f to paper.copy(alpha = .93f + .07f * coverage),
            stop to paper.copy(alpha = .77f + .23f * coverage), 1f to paper.copy(alpha = coverage))
        onDrawBehind { drawRect(wash) }
    }) {
        CenterAlignedTopAppBar(
            expandedHeight = height,
            windowInsets = topInsets,
            title = {
                if (titleAlpha > 0f) Text(title, Modifier.graphicsLayer { alpha = titleAlpha },
                    style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            },
            navigationIcon = {
                Box(Modifier.toolbarCapsule(capsule, rim)) {
                    IconButton(onClick = onBack, colors = buttons) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.reader_back), Modifier.size(22.dp))
                    }
                }
            },
            actions = { Row(Modifier.toolbarCapsule(capsule, rim), verticalAlignment = Alignment.CenterVertically) { actions(buttons) } },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent)
        )
    }
}
