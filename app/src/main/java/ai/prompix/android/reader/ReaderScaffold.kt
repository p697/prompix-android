package ai.prompix.android.reader

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ai.prompix.android.R
import ai.prompix.android.letter.LetterPage
import ai.prompix.android.letter.opaque
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

/**
 * The page's frame: a picture page leaves the whole window to the sheet and lays its buttons over it; any other page
 * has a titled bar. The buttons for the prompt lie over the lower edge of the words.
 */
@Composable
internal fun ReaderScaffold(
    state: LazyListState,
    page: LetterPage?,
    hasArtwork: Boolean,
    title: String,
    onBack: () -> Unit,
    snackbar: SnackbarHostState,
    actions: @Composable RowScope.(IconButtonColors) -> Unit,
    bottomBar: @Composable () -> Unit,
    content: @Composable (insets: PaddingValues, sheet: Boolean) -> Unit,
) {
    // Its buttons come in without a change of layout, of which nobody would be told. So the page says that it is there, and
    // only when all is quiet: whoever asks in the frames of landing is still told that they are out of the window.
    var there by remember { mutableStateOf(page?.flight?.up != true) }
    LaunchedEffect(page) {
        snapshotFlow { page?.flight?.up != true }.collectLatest { lies ->
            if (lies) delay(250)
            there = lies
        }
    }
    val named = Modifier.semantics { if (there && title.isNotEmpty()) paneTitle = title }
    BoxWithConstraints(Modifier.fillMaxSize().then(named).then(if (page != null) Modifier.pageRoot(page) else Modifier)) {
        val sheet = page != null && hasArtwork && maxWidth < 600.dp && maxWidth < maxHeight
        page?.upright = sheet
        val ground = if (page == null || sheet) Modifier else Modifier.drawBehind {
            drawRect(opaque(page.ground))
            drawIntoCanvas { page.ink.grain(it.nativeCanvas, 0f, 0f, size.width, size.height, 0f) }
        }
        Scaffold(
            modifier = Modifier.fillMaxSize().then(ground),
            containerColor = if (page == null) MaterialTheme.colorScheme.surface else Color.Transparent,
            contentColor = MaterialTheme.colorScheme.onSurface,
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            topBar = { if (page != null && sheet) SheetButtons(page, onBack, actions) else TitledBar(state, title, onBack, actions) },
            bottomBar = bottomBar,
            snackbarHost = { SnackbarHost(snackbar) },
        ) { insets ->
            content(if (sheet) PaddingValues(bottom = insets.calculateBottomPadding()) else insets, sheet)
        }
    }
}

/** Any touch or key puts all words in their places at once. The page is also where nothing below it can be touched. */
private fun Modifier.pageRoot(page: LetterPage): Modifier = onGloballyPositioned { page.root = it }
    .onPreviewKeyEvent { page.wordFlight.finish(); false }
    .pointerInput(page) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            page.flight.hurry()
            page.wordFlight.finish()
        }
    }

/** Room above a wide picture for the clock and the buttons. */
internal val SheetBar = 56.dp

@Composable
private fun SheetButtons(page: LetterPage, onBack: () -> Unit, actions: @Composable RowScope.(IconButtonColors) -> Unit) {
    val ink = MaterialTheme.colorScheme.onSurface
    val buttons = IconButtonDefaults.iconButtonColors(contentColor = ink, disabledContentColor = ink.copy(alpha = .5f))
    val capsule = Modifier.drawBehind {
        val inset = 2.dp.toPx()
        val bounds = Size(size.width - 2 * inset, size.height - 2 * inset)
        drawRoundRect(opaque(page.deep), Offset(inset, inset), bounds, CornerRadius(bounds.height / 2))
    }
    // Never quite nothing: a layer without any opacity is taken out of the accessibility tree, and coming back through its
    // opacity alone does not put it there again.
    Row(Modifier.fillMaxWidth().graphicsLayer { alpha = page.leaving().coerceAtLeast(.002f) }
        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
        .padding(start = 6.dp, end = 6.dp, top = 4.dp, bottom = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        Box(capsule) {
            IconButton(onClick = onBack, colors = buttons) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.reader_back), Modifier.size(22.dp))
            }
        }
        Row(capsule, verticalAlignment = Alignment.CenterVertically) { actions(buttons) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TitledBar(state: LazyListState, title: String, onBack: () -> Unit, actions: @Composable RowScope.(IconButtonColors) -> Unit) {
    val blend = with(LocalDensity.current) { 40.dp.roundToPx() }
    val titleAlpha by remember(state, blend) {
        derivedStateOf {
            if (state.firstVisibleItemIndex > 0) 1f
            else {
                val heading = state.layoutInfo.visibleItemsInfo.firstOrNull { it.key == "heading" }
                if (heading == null) 0f else ((-heading.offset - heading.size) / blend.toFloat() + 1f).coerceIn(0f, 1f)
            }
        }
    }
    val ink = MaterialTheme.colorScheme.onSurface
    val buttons = IconButtonDefaults.iconButtonColors(contentColor = ink, disabledContentColor = ink.copy(alpha = .38f))
    CenterAlignedTopAppBar(
        windowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
        title = {
            if (titleAlpha > 0f) Text(title, Modifier.graphicsLayer { alpha = titleAlpha },
                style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        },
        navigationIcon = {
            IconButton(onClick = onBack, colors = buttons) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.reader_back), Modifier.size(22.dp))
            }
        },
        actions = { actions(buttons) },
        colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent, scrolledContainerColor = Color.Transparent),
    )
}
