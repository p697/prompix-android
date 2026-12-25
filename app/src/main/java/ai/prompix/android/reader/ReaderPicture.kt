package ai.prompix.android.reader

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import ai.prompix.android.data.Work
import ai.prompix.android.letter.LetterPage
import ai.prompix.android.letter.PARALLAX
import ai.prompix.android.letter.PageMeasure
import ai.prompix.android.letter.flightOf
import ai.prompix.android.letter.opaque
import ai.prompix.android.letter.wordsOf
import kotlin.math.roundToInt

/** An upright page: the picture over its words, both on one sheet of paper that can be folded between them. */
@Composable
internal fun ReaderSheet(work: Work, page: LetterPage, state: LazyListState, modifier: Modifier, foot: Dp, title: String,
                         film: WorkFilm?, heading: @Composable () -> Unit, content: LazyListScope.() -> Unit) {
    BoxWithConstraints(modifier) {
        val density = LocalDensity.current
        val clock = WindowInsets.safeDrawing.only(WindowInsetsSides.Top).asPaddingValues().calculateTopPadding()
        val wide = work.mediaRatio > 1.05f
        val strip = if (wide) clock + SheetBar else 0.dp
        val measurer = rememberTextMeasurer()
        val style = readerTitleStyle(title)
        val lines = remember(title, style, density, maxWidth) {
            with(density) { measurer.measure(title, style, constraints = Constraints(maxWidth = (maxWidth - 40.dp).roundToPx().coerceAtLeast(1))).size.height.toDp() }
        }
        // The whole title stands above the buttons when the page opens, and under it the prompt has begun.
        val opening = with(density) { readerPromptStyle(Script.of(title)).lineHeight.toDp() } * 2
        val heading = TITLE_TOP + 48.dp + lines + 14.dp + foot - SHELF_FADE
        val words = if (density.fontScale > 1.3f) heading else heading + 48.dp + 8.dp + opening
        val height = minOf(maxWidth / work.mediaRatio, maxOf(maxHeight - strip - words, minOf(112.dp, maxHeight * .22f)))
        val band = when {
            work.videoUrl != null -> if (wide) height else minOf(height, clock + 190.dp)
            wide -> 84.dp
            else -> clock + 62.dp
        }.coerceAtMost(height)
        val measure = with(density) {
            PageMeasure(maxWidth.toPx(), maxHeight.toPx(), strip.roundToPx().toFloat(), height.roundToPx().toFloat(), band.roundToPx().toFloat())
        }
        SideEffect {
            page.measure = measure
            page.list = state
            page.low = measure.height - with(density) { (foot - SHELF_FADE + 8.dp).toPx() }
        }
        val still = page.flight.folding
        LazyColumn(state = state, userScrollEnabled = !still, modifier = Modifier.fillMaxSize().then(page.sheet()).nestedScroll(page.grainScroll),
            contentPadding = PaddingValues(top = strip + band, bottom = foot + 24.dp)) {
            item("heading") {
                Column {
                    Spacer(Modifier.height(with(density) { measure.travel.toDp() }))
                    heading()
                }
            }
            content()
        }
        ReaderPicture(work, page, state, measure, film)
        Spacer(Modifier.matchParentSize().flightOf(page))
        Spacer(Modifier.matchParentSize().wordsOf(page))
    }
}

/**
 * The picture's half of the page. It lies over the words, which hold its place open in the list, and slides up with them
 * until a band of it is left. Reading positions therefore belong to the words alone.
 */
@Composable
private fun ReaderPicture(work: Work, page: LetterPage, state: LazyListState, measure: PageMeasure, film: WorkFilm?) {
    val density = LocalDensity.current
    val pager = rememberPicturePager(work)
    val height = with(density) { measure.picture.toDp() }
    val sign = with(density) { 46.dp.toPx() }
    val clock = WindowInsets.statusBars.getTop(density) * 1.8f
    val laid by rememberUpdatedState(measure)
    if (film != null) FilmShare(film, pager) { 1 - page.scrolled / laid.picture.coerceAtLeast(1f) }
    Box(Modifier.fillMaxWidth().height(height)
        .offset { IntOffset(0, (measure.strip - page.scrolled).roundToInt()) }
        .drawWithContent {
            if (page.flight.folding) return@drawWithContent
            drawRect(opaque(page.deep))
            drawContent()
            val shade = page.shade
            if (shade > 0f) translate(top = page.scrolled) {
                drawRect(Brush.verticalGradient(0f to Color.Black.copy(alpha = shade), .5f to Color.Black.copy(alpha = shade * .7f), 1f to Color.Transparent,
                    endY = clock), size = Size(size.width, clock))
            }
            drawIntoCanvas { page.ink.overhang(it.nativeCanvas, 1f, 0f, size.width, size.height) }
        }
        .semantics { isTraversalGroup = true; traversalIndex = -1f }
        // A finger that starts on the picture still turns the page under it.
        .scrollable(state, Orientation.Vertical, enabled = !page.flight.folding, reverseDirection = true)) {
        Box(Modifier.fillMaxSize().clipToBounds()) {
            WorkMedia(work, pager, filled = true, film, Modifier.fillMaxSize().graphicsLayer { translationY = (page.scrolled * PARALLAX).roundToInt().toFloat() })
        }
        if (pager.pageCount > 1 || film != null) PictureSigns(pager, film, Modifier.align(Alignment.BottomEnd),
            number = Modifier.graphicsLayer { alpha = if (measure.travel - page.scrolled < sign) 0f else 1f })
    }
    if (measure.strip > 0f) Spacer(Modifier.fillMaxWidth().height(with(density) { measure.strip.toDp() })
        .graphicsLayer { alpha = page.leaving() }.drawBehind { drawRect(opaque(page.ground)) })
}
