package ai.prompix.android.letter

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.pager.PagerState
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.CompositingStrategy
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import coil3.Image
import coil3.asImage
import ai.prompix.android.ArtworkPlaces
import ai.prompix.android.data.PaletteColor
import ai.prompix.android.data.Work
import ai.prompix.android.reader.FramedPicture
import ai.prompix.android.reader.WorkFilm
import kotlin.math.abs
import kotlin.math.min
import kotlinx.coroutines.flow.first

/** The ground the catalogue's own colours give, before any pixel has been read. */
internal fun List<PaletteColor>.ground(): Int? =
    mapNotNull { swatch(it.hex, it.weight) }.takeIf { it.isNotEmpty() }?.let(::groundOf)

/** Where the picture and the words of an upright page lie, in pixels. */
internal data class PageMeasure(val width: Float, val height: Float, val strip: Float, val picture: Float, val band: Float) {
    /** How far the page scrolls before only a band of the picture is left. */
    val travel get() = (picture - band).coerceAtLeast(0f)
    val fold get() = strip + picture
    val crease get() = fold + (height - fold) * FOLD_CUT
}

/** The open page of a work on its ground: what it is printed with, and all that its flight and its words need of it. */
internal class LetterPage(val flight: LetterFlight, val wordFlight: WordFlight, override val words: GraphicsLayer, override val ink: PaperInk) : FlightPage, WordStage {
    var measure by mutableStateOf<PageMeasure?>(null)
    var list by mutableStateOf<LazyListState?>(null)
    var pager by mutableStateOf<PagerState?>(null)
    override var root: LayoutCoordinates? = null

    // ---------- colours
    private val grounds = mutableStateMapOf<Int, PictureColours>()
    private var palette by mutableStateOf<Int?>(null)
    private val pictures = HashMap<Int, Pair<Image, FramedPicture>>()
    private val settled = Animatable(1f)
    private var earlier by mutableIntStateOf(PLAIN_GROUND)

    /** The catalogue's palette stands in until the picture itself has been read, so a work has one ground wherever it is opened. */
    fun prepare(work: Work) {
        palette = work.palette.ground()
        Grounds.known(work.previewUrl)?.let { grounds[0] = it }
    }
    /** Reads the colours of a picture that has been decoded for the page. */
    suspend fun read(index: Int, url: String, image: Image) {
        if (index in grounds) return
        val before = ground
        val colours = Grounds.read(url, image) ?: return
        grounds[index] = colours
        // While the sheet still lies folded behind its card nobody has seen another colour.
        if (index == 0 && before != ground && flight.away < .95f) {
            earlier = before
            settled.snapTo(0f)
            settled.animateTo(1f)
        }
    }
    fun show(index: Int, image: Image, framing: FramedPicture) { pictures[index] = image to framing }

    private fun groundAt(index: Int): Int = grounds[index]?.ground ?: palette ?: grounds[0]?.ground ?: PLAIN_GROUND
    /** Follows the finger from one picture to the next. Read it while drawing. */
    override val ground: Int get() {
        val pager = pager?.takeIf { it.pageCount > 1 }
        val here = groundAt(pager?.currentPage ?: 0)
        val offset = pager?.currentPageOffsetFraction ?: 0f
        val shade = if (offset == 0f || pager == null) here else mix(here, groundAt(pager.currentPage + if (offset > 0) 1 else -1), abs(offset))
        return if (settled.value < 1f) mix(earlier, shade, settled.value) else shade
    }
    val deep: Int get() = deepGround(ground)
    override val colours: PictureColours get() = grounds[pager?.currentPage ?: 0] ?: grounds[0] ?: PictureColours.unread(ground)
    /** How light the picture is behind the clock and signal, 0..255, and 0 where they stand on the ground. */
    private val clockLight: Float get() {
        val m = measure?.takeIf { it.strip == 0f } ?: return 0f
        return (grounds[pager?.currentPage ?: 0] ?: grounds[0])?.lightness(scrolled * (1 - PARALLAX) / m.picture) ?: 0f
    }
    /** So light that they need dark ink. */
    val paleTop by derivedStateOf { clockLight > 175 }
    /** How much shade white signs need on the picture. Read it while drawing. */
    val shade: Float get() = if (paleTop) 0f else unit((clockLight - 60) / 90) * .55f

    // ---------- geometry
    /** The picture's travel under the words, at most down to its band. */
    val scrolled: Float get() {
        val travel = measure?.travel ?: return 0f
        val list = list ?: return 0f
        return if (list.firstVisibleItemIndex > 0) travel else min(list.firstVisibleItemScrollOffset.toFloat(), travel)
    }
    override val picture: Image? get() = moving?.takeIf { filmed } ?: pictures[pager?.currentPage ?: 0]?.first
    /** The film on the page, whose last picture goes with a sheet that is picked up. */
    var film: WorkFilm? = null
    private var moving by mutableStateOf<Image?>(null)
    private val filmed: Boolean get() = (pager?.currentPage ?: 0) == 0
    override val fit: PictureFit get() {
        val m = measure ?: return PictureFit(1f, 0f)
        moving?.takeIf { filmed }?.let { return FramedPicture(cover = true).fit(Size(it.width.toFloat(), it.height.toFloat()), Size(m.width, m.picture)) }
        val (image, framing) = pictures[pager?.currentPage ?: 0] ?: flight.poster?.let { it to FramedPicture(cover = true) } ?: return PictureFit(1f, 0f)
        return framing.fit(Size(image.width.toFloat(), image.height.toFloat()), Size(m.width, m.picture))
    }
    override val rest: FoldRest get() {
        val m = measure ?: return FoldRest(1f, 2f, 0f, 1f, 0f)
        val moved = scrolled
        val top = m.strip
        val bottom = m.fold - moved
        val middle = m.strip - moved + moved * PARALLAX + m.picture / 2 + fit.shift
        return FoldRest(m.width, m.height, top, bottom, middle - (top + bottom) / 2)
    }
    override val width: Float get() = measure?.width ?: 0f
    override var aloft = false; private set
    override fun look() { aloft = flight.look() }
    override fun onPicture(u: Float, v: Float, to: FloatArray) {
        if (aloft) { flight.onPicture(u, v, to); return }
        val m = measure ?: return
        to[0] = u * m.width
        to[1] = m.strip + v * m.picture
    }
    override fun onPaper(x: Float, y: Float, to: FloatArray) {
        if (aloft) flight.onPaper(x, y, to) else { to[0] = x; to[1] = y }
    }
    override val edge: Float get() = (measure?.fold ?: 0f) - scrolled
    override var low: Float = 0f

    /** Laid out as a picture over its words. */
    var upright by mutableStateOf(false)
    override val foldable: Boolean get() = upright && measure != null
    override fun lift() {
        wordFlight.finish()
        if (!flight.up) moving = film?.capture()?.asImage()
    }

    // ---------- the sheet itself
    /** The grain moves with the words, and the crease lies where the page was folded. */
    private var shift by mutableFloatStateOf(0f)
    private var creaseAfterHeading = Float.NaN
    val grainScroll = object : NestedScrollConnection {
        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
            shift = (shift + consumed.y) % 100_000f
            return Offset.Zero
        }
    }
    private fun crease(): Float? {
        val m = measure ?: return null
        val items = list?.layoutInfo?.visibleItemsInfo ?: return null
        val heading = items.firstOrNull { it.index == 0 }
        if (heading != null) { creaseAfterHeading = m.crease - heading.size; return heading.offset + m.crease }
        val next = items.firstOrNull { it.index == 1 } ?: return null
        return if (creaseAfterHeading.isNaN()) null else next.offset + creaseAfterHeading
    }

    /** Prints the words' half with its paper, and keeps the print for the sheet that may be lifted from it. */
    fun sheet(): Modifier = Modifier.drawWithContent {
        val folding = flight.folding
        words.compositingStrategy = if (folding) CompositingStrategy.Offscreen else CompositingStrategy.Auto
        words.record {
            val rgb = ground
            drawIntoCanvas { holder ->
                val canvas = holder.nativeCanvas
                ink.colour(canvas, alpha(1f, rgb), 0f, 0f, size.width, size.height)
                ink.grain(canvas, 0f, 0f, size.width, size.height, shift)
                crease()?.let { ink.crease(canvas, size.width, it) }
            }
            this@drawWithContent.drawContent()
        }
        if (!folding) drawLayer(words)
    }
    /** What leaves the page as soon as the sheet is lifted. */
    fun leaving(): Float = unit(1 - flight.away * 3)
}

/** How far the sheet has unfolded when the first letters leave the picture. */
private const val WORDS_LEAVE = .3f

/** The picture moves a little slower than the words that cover it. */
internal const val PARALLAX = .55f

internal fun Modifier.flightOf(page: LetterPage): Modifier = graphicsLayer().drawBehind { with(page.flight) { drawSheet() } }
internal fun Modifier.wordsOf(page: LetterPage): Modifier = graphicsLayer().drawBehind { with(page.wordFlight) { drawLetters() } }

internal val LocalLetterPage = staticCompositionLocalOf<LetterPage?> { null }

@Composable
internal fun rememberLetterPage(work: Work, ready: Boolean): LetterPage {
    val given = LocalLetterFlight.current
    val places = remember { ArtworkPlaces() }
    val flight = given ?: remember { LetterFlight(places) }
    val density = LocalDensity.current
    val direction = LocalLayoutDirection.current
    val layer = rememberGraphicsLayer()
    val ink = rememberPaperInk()
    val words = remember(flight, density) { WordFlight(density, direction).also { if (flight.opening) it.hold() } }
    val page = remember(flight, words, layer, ink) {
        LetterPage(flight, words, layer, ink).also { it.prepare(work); words.stage = it; flight.page = it; flight.density = density.density }
    }
    SideEffect { words.expecting = !ready }
    // The card's picture is decoded already, so its colours are there before the sheet has unfolded.
    LaunchedEffect(page) { flight.poster?.let { image -> work.previewUrl?.let { page.read(0, it, image) } } }
    LaunchedEffect(page) {
        // What the card knows sets out while the paper is still unfolding, and lands as it comes to lie. What comes
        // from the network joins right behind: nothing waits for it.
        if (words.busy) words.run { snapshotFlow { !flight.up || flight.opened > WORDS_LEAVE }.first { it } }
    }
    return page
}

private val White84 = Color.White.copy(alpha = .84f)
private val PageInk = Color(0xFF141414)
private val PageSurface = opaque(PLAIN_GROUND)
/** White words on whatever ground the picture gives. Fills are thin whites, so one scheme serves every colour. */
private val pageColours: ColorScheme = darkColorScheme().copy(
    primary = Color.White, onPrimary = PageInk, primaryContainer = Color.White.copy(alpha = .17f), onPrimaryContainer = Color.White,
    secondary = White84, onSecondary = PageInk, secondaryContainer = Color.White, onSecondaryContainer = PageInk,
    tertiary = Color.White, onTertiary = PageInk, tertiaryContainer = Color.White.copy(alpha = .17f), onTertiaryContainer = Color.White,
    background = PageSurface, onBackground = Color.White, surface = PageSurface, onSurface = Color.White,
    surfaceVariant = Color.White.copy(alpha = .12f), onSurfaceVariant = White84, surfaceTint = Color.White,
    outline = Color.White.copy(alpha = .55f), outlineVariant = Color.White.copy(alpha = .25f),
    surfaceContainerLowest = Color.White.copy(alpha = .06f), surfaceContainerLow = Color.White.copy(alpha = .17f),
    surfaceContainer = Color.White.copy(alpha = .17f), surfaceContainerHigh = Color.White.copy(alpha = .14f), surfaceContainerHighest = Color.White.copy(alpha = .17f),
    inverseSurface = Color.White, inverseOnSurface = PageInk, inversePrimary = PageInk,
)

private val LocalReaderColours = staticCompositionLocalOf<ColorScheme?> { null }

/** The colours of a page on its ground. Menus and sheets over it return to the reader's own theme with [ReaderColours]. */
@Composable
internal fun GroundColours(page: LetterPage?, content: @Composable () -> Unit) {
    if (page == null) { content(); return }
    val own = MaterialTheme.colorScheme
    CompositionLocalProvider(LocalLetterPage provides page, LocalWordFlight provides page.wordFlight, LocalReaderColours provides own) {
        MaterialTheme(colorScheme = pageColours, typography = MaterialTheme.typography, shapes = MaterialTheme.shapes, content = content)
    }
}

@Composable
internal fun ReaderColours(content: @Composable () -> Unit) {
    val own = LocalReaderColours.current
    if (own == null) content()
    else CompositionLocalProvider(LocalWordFlight provides null, LocalLetterPage provides null) {
        MaterialTheme(colorScheme = own, typography = MaterialTheme.typography, shapes = MaterialTheme.shapes, content = content)
    }
}
