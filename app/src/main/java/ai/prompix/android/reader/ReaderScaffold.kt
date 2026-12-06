package ai.prompix.android.reader

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonColors
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ai.prompix.android.LocalGalleryTwoPane
import ai.prompix.android.R

/** The list keeps the same viewport as the paper toolbar replaces the artwork beneath it. */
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
        // Measure the action row (including its real system-bar insets) before the reader viewport.
        // Copying Scaffold's mutable padding in composition can leave the first viewport a frame behind.
        Column(Modifier.fillMaxSize()) {
            Scaffold(
                modifier = Modifier.fillMaxWidth().weight(1f),
                contentWindowInsets = WindowInsets(0, 0, 0, 0),
                topBar = { ReaderToolbar(state, coverHeight, overlay, title, onBack, actions) },
                snackbarHost = { SnackbarHost(snackbar) }
            ) { insets ->
                content(if (overlay) PaddingValues(0.dp) else insets)
            }
            bottomBar()
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReaderToolbar(
    state: LazyListState, coverHeight: Int, overlay: Boolean, title: String, onBack: () -> Unit,
    actions: @Composable RowScope.(IconButtonColors) -> Unit,
) {
    val density = LocalDensity.current
    val bar = with(density) { 56.dp.roundToPx() }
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
    val paper = MaterialTheme.colorScheme.surface
    val buttonSurface = if (overlay) paper.copy(alpha = .94f + .06f * coverage) else Color.Transparent
    val buttons = IconButtonDefaults.iconButtonColors(containerColor = buttonSurface,
        disabledContainerColor = buttonSurface, contentColor = MaterialTheme.colorScheme.onSurface)
    val showTitle by remember(state, overlay, bar) {
        derivedStateOf {
            state.firstVisibleItemIndex > 0 || (overlay && state.layoutInfo.visibleItemsInfo.firstOrNull()?.let {
                it.key == "heading" && it.offset + it.size <= bar
            } == true)
        }
    }
    TopAppBar(
        expandedHeight = if (overlay) 56.dp else TopAppBarDefaults.TopAppBarExpandedHeight,
        windowInsets = WindowInsets(0, 0, 0, 0),
        title = { if (showTitle) Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        navigationIcon = { IconButton(onClick = onBack, colors = buttons) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.reader_back))
        } },
        actions = { actions(buttons) },
        colors = TopAppBarDefaults.topAppBarColors(containerColor = paper.copy(alpha = coverage))
    )
}
