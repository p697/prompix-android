package ai.prompix.android.reader

import androidx.compose.ui.graphics.RectangleShape
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.WindowInsets
import android.view.LayoutInflater
import android.view.View
import android.widget.FrameLayout
import ai.prompix.android.LocalGalleryMotionEnabled
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.ScaleFactor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.ui.PlayerView
import ai.prompix.android.R
import ai.prompix.android.artworkPlaceholder
import androidx.compose.ui.graphics.painter.Painter
import ai.prompix.android.data.Work
import ai.prompix.android.letter.LocalLetterPage
import ai.prompix.android.letter.PictureFit
import coil3.Image
import coil3.compose.AsyncImage
import coil3.compose.asPainter
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

internal val Work.hasArtwork: Boolean
    get() = imageUrl != null || images.isNotEmpty() || videoUrl != null

internal val Work.mediaRatio: Float
    get() = aspectRatio.takeIf { it.isFinite() && it > 0f }?.coerceIn(2f / 3f, 2.5f) ?: 1f

/** The addresses of a work's pictures, the cover first. */
internal val Work.pictures: List<String>
    get() = (listOfNotNull(imageUrl) + images).filter(String::isNotBlank).distinct()

/**
 * A picture fills its frame. One of a set that has quite another shape than the cover is shown whole instead.
 * Upright pictures keep a little more of their top, where the subject usually is.
 */
internal class FramedPicture(private val cover: Boolean) : ContentScale {
    private fun fills(src: Size, dst: Size) = cover || src.width / src.height / (dst.width / dst.height) in .62f..1.6f
    override fun computeScaleFactor(srcSize: Size, dstSize: Size): ScaleFactor =
        (if (fills(srcSize, dstSize)) ContentScale.Crop else ContentScale.Fit).computeScaleFactor(srcSize, dstSize)

    /** The same placing in numbers, for the sheet that carries the picture away. */
    fun fit(src: Size, dst: Size): PictureFit {
        if (src.width <= 0 || src.height <= 0 || dst.width <= 0 || dst.height <= 0) return PictureFit(1f, 0f)
        val covering = maxOf(dst.width / src.width, dst.height / src.height)
        val scale = computeScaleFactor(src, dst).scaleY
        return PictureFit(scale / covering, (src.height * scale - dst.height) / 2 * -BIAS)
    }
    companion object { const val BIAS = -.35f }
}

@Composable
internal fun rememberPicturePager(work: Work): PagerState {
    val pages by rememberUpdatedState(work.pictures.size.coerceAtLeast(1))
    val pager = rememberPagerState { pages }
    val page = LocalLetterPage.current
    SideEffect { page?.pager = pager }
    return pager
}

/** The pictures above or beside the words, in the work's own proportion as far as `heightLimit` allows. */
@Composable
internal fun PictureFrame(work: Work, heightLimit: Dp, fillPortrait: Boolean = false, film: WorkFilm? = null) {
    if (work.pictures.isEmpty() && work.videoUrl.isNullOrBlank()) return
    val pager = rememberPicturePager(work)
    var share by remember { mutableFloatStateOf(0f) }
    if (film != null) FilmShare(film, pager) { share }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val height = minOf(maxWidth / work.mediaRatio, heightLimit.coerceAtLeast(1.dp))
        Box(Modifier.fillMaxWidth().height(height).background(MaterialTheme.colorScheme.surfaceVariant)
            .onGloballyPositioned { if (it.size.height > 0) share = it.boundsInWindow().height / it.size.height }) {
            WorkMedia(work, pager, filled = fillPortrait && work.videoUrl.isNullOrBlank() && work.mediaRatio <= .8f, film, Modifier.fillMaxSize())
            PictureSigns(pager, film, Modifier.align(Alignment.BottomEnd))
        }
    }
}

/** Tells the film how much of its picture is left on show, for as long as this place shows it. */
@Composable
internal fun FilmShare(film: WorkFilm, pager: PagerState, share: () -> Float) {
    DisposableEffect(film, pager) {
        // It lies on the first of several pictures.
        val here = { if (pager.currentPage == 0) share() else 0f }
        film.share = here
        onDispose { if (film.share === here) film.share = null }
    }
}

/** What stands in the lower corner of a picture: which of several it is, and the buttons of a film. */
@Composable
internal fun PictureSigns(pager: PagerState, film: WorkFilm?, modifier: Modifier, number: Modifier = Modifier) {
    Row(modifier.padding(6.dp), verticalAlignment = Alignment.CenterVertically) {
        if (pager.pageCount > 1) PictureNumber(pager.currentPage, pager.pageCount, number.padding(6.dp))
        if (film != null && pager.currentPage == 0)
            FilmButtons(film.hasSound, FilmSound.on, { FilmSound.on = !FilmSound.on }, film::fill)
    }
}

/** @param filled the pictures fill the frame given by `modifier`; otherwise they are shown whole in it */
@Composable
internal fun WorkMedia(work: Work, pager: PagerState, filled: Boolean, film: WorkFilm?, modifier: Modifier = Modifier) {
    val images = remember(work.images, work.imageUrl) { work.pictures }
    val pages = pager.pageCount
    val page = LocalLetterPage.current
    var preview by rememberSaveable(work.id) { mutableStateOf(false) }
    val shown = remember(work.id) { mutableStateMapOf<Int, Image>() }
    val poster = artworkPlaceholder(work.id, source = false)
    var frame by remember { mutableStateOf<LayoutCoordinates?>(null) }
    // How far the picture has come out of its frame here to be looked at closely. A film stays out when the phone is turned.
    val out = remember { Animatable(if (film?.full == true) 1f else 0f) }
    val scope = rememberCoroutineScope()
    HorizontalPager(pager, modifier = modifier.onGloballyPositioned { frame = it }
        // The one that has come out is not here as well. In the first moments both lie on each other, whichever window is drawn first.
        .drawWithContent { if (out.value < .06f) drawContent() }) { index ->
        val moves = film?.takeIf { index == 0 }
        val label = stringResource(if (moves == null) R.string.reader_enlarge else if (moves.failed) R.string.reader_retry_video
            else if (moves.wished) R.string.reader_full_screen else R.string.reader_play)
        Box(Modifier.fillMaxSize().clickable(role = Role.Button, onClickLabel = label) {
            if (moves == null) preview = true
            else if (moves.failed) moves.again(work.videoUrl)
            else if (moves.wished) moves.fill()
            else moves.start()
        }, contentAlignment = Alignment.Center) {
            val framing = remember(index) { FramedPicture(cover = index == 0) }
            val scale = if (filled) framing else ContentScale.Fit
            val alignment = if (filled) BiasAlignment(0f, FramedPicture.BIAS) else Alignment.Center
            val picture = @Composable {
                if (images.isNotEmpty()) ReaderImage(images[index], work.title, scale, alignment = alignment,
                    thumbnail = work.previewUrl.takeIf { images[index] == work.imageUrl },
                    handoff = if (index == 0) poster else null,
                    // The film has a button of its own for that.
                    retries = moves == null,
                    onImage = { image ->
                        shown[index] = image
                        if (page != null) {
                            page.show(index, image, framing)
                            scope.launch { page.read(index, (if (index == 0) work.previewUrl else null) ?: images[index], image) }
                        }
                    })
            }
            if (moves == null) picture()
            else {
                FilmPicture(moves, full = false, scale, alignment, Modifier.fillMaxSize(), picture)
                if (!moves.full) FilmState(moves, work.videoUrl, patience = 1500)
                if (!moves.wished && !moves.failed) Surface(color = Color.Black.copy(alpha = 0.62f)) {
                    Icon(Icons.Default.PlayArrow, label, Modifier.padding(12.dp).size(32.dp), tint = Color.White)
                }
            }
        }
    }
    if (preview || film?.full == true) {
        val motion = LocalGalleryMotionEnabled.current
        val context = LocalContext.current
        // What the window opened with stays in it until the window has gone.
        val moves = remember { film?.takeIf { it.full } }
        var pull by remember { mutableFloatStateOf(0f) }
        var going by remember { mutableStateOf(false) }
        fun close() {
            if (going) return
            going = true
            scope.launch {
                if (motion) out.animateTo(0f, spring(dampingRatio = 1f, stiffness = 700f, visibilityThreshold = .002f))
                out.snapTo(0f)
                if (film?.full == true) {
                    // The page has the film again before this window goes, and nobody sees which of them shows it.
                    preview = true
                    val here = film.holder
                    film.unfill()
                    withTimeoutOrNull(400) { snapshotFlow { film.texture == null || film.holder.let { it != null && it !== here } }.first { it } }
                    delay(50)
                }
                preview = false
            }
        }
        LaunchedEffect(Unit) { if (!motion) out.snapTo(1f) else out.animateTo(1f, spring(dampingRatio = 1f, stiffness = 420f, visibilityThreshold = .001f)) }
        FullPage(::close, lightSigns = true, still = true) {
            Box(Modifier.fillMaxSize().drawBehind { drawRect(Color.Black, alpha = out.value * (1 - pull * .8f)) }) {
                val framing = if (filled) remember { FramedPicture(cover = true) } else null
                if (moves != null) {
                    FilmStage(moves, work, images.firstOrNull(), remember(shown[0], poster) { shown[0]?.asPainter(context) ?: poster },
                        PictureOrigin(frame, framing) { out.value }, going)
                } else {
                    val fullPager = rememberPagerState(initialPage = pager.currentPage) { images.size }
                    var zoomed by remember { mutableStateOf(false) }
                    LaunchedEffect(fullPager.currentPage) { zoomed = false; pager.scrollToPage(fullPager.currentPage) }
                    HorizontalPager(fullPager, modifier = Modifier.fillMaxSize(), userScrollEnabled = !zoomed) { index ->
                        val origin = PictureOrigin(frame, if (index == 0) framing else if (filled) remember(index) { FramedPicture(cover = false) } else null) { out.value }
                        val handoff = remember(shown[index], poster) { shown[index]?.asPainter(context) ?: poster?.takeIf { index == 0 } }
                        CloseLook(images[index], work.title, index == fullPager.currentPage, handoff, origin, { zoomed = it }, { pull = it }, ::close)
                    }
                    if (pages > 1) PictureNumber(fullPager.currentPage, pages, Modifier.align(Alignment.BottomCenter).navigationBarsPadding()
                        .padding(16.dp).graphicsLayer { alpha = out.value * (1 - pull) })
                }
                Row(Modifier.align(Alignment.TopEnd).safeDrawingPadding().padding(8.dp)
                    .graphicsLayer { alpha = (out.value * (1 - pull)).coerceAtLeast(.002f) }) {
                    if (moves?.hasSound == true) SoundButton(FilmSound.on) { FilmSound.on = !FilmSound.on }
                    PictureButton(Icons.Default.Close, stringResource(R.string.reader_close), ::close)
                }
            }
        }
    }
}

/** What the reader has to know of a film that does not move: that it is on its way, or that it has to be asked for again. */
@Composable
private fun BoxScope.FilmState(film: WorkFilm, url: String?, patience: Long) {
    if (film.failed) {
        FilledTonalButton(onClick = { film.again(url) }, Modifier.align(Alignment.Center), shape = RectangleShape) { Text(stringResource(R.string.reader_retry_video)) }
        return
    }
    val waits = film.wished && film.player != null && (film.waits || !film.showing)
    var late by remember { mutableStateOf(false) }
    LaunchedEffect(waits) { late = false; if (waits) { delay(patience); late = true } }
    if (waits && late) CircularProgressIndicator(Modifier.align(Alignment.Center).size(32.dp), color = Color.White, strokeWidth = 2.dp)
}

@Composable
internal fun ReaderImage(url: String, title: String, scale: ContentScale, modifier: Modifier = Modifier,
                        alignment: Alignment = Alignment.Center, thumbnail: String? = null, handoff: Painter? = null, retries: Boolean = true, onImage: (Image) -> Unit = {}) {
    var attempt by rememberSaveable(url) { mutableIntStateOf(0) }
    var failed by remember(url, attempt) { mutableStateOf(false) }
    var fullReady by remember(url, attempt) { mutableStateOf(false) }
    val context = LocalContext.current
    val preview = remember(context, thumbnail, url) {
        thumbnail?.takeUnless { it == url }?.let {
            ImageRequest.Builder(context).data(it).networkCachePolicy(CachePolicy.DISABLED).build()
        }
    }
    val request = remember(url, thumbnail, context) {
        ImageRequest.Builder(context).data(url).apply {
            if (thumbnail != null && thumbnail != url) placeholderMemoryCacheKey(thumbnail)
        }.build()
    }
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        if (!fullReady && handoff != null) {
            androidx.compose.foundation.Image(handoff, null, Modifier.fillMaxSize(), alignment = alignment, contentScale = scale)
        } else if (!fullReady && preview != null) {
            // A network failure replaces Coil's placeholder. Keep the gallery preview until the full image succeeds.
            AsyncImage(model = preview, contentDescription = null, modifier = Modifier.fillMaxSize(),
                contentScale = scale, alignment = alignment, onSuccess = { if (!fullReady) onImage(it.result.image) })
        }
        key(attempt) {
            AsyncImage(model = request, contentDescription = title, modifier = Modifier.fillMaxSize(), contentScale = scale,
                alignment = alignment, onError = { failed = true }, onSuccess = { fullReady = true; failed = false; onImage(it.result.image) })
        }
        if (failed && retries) FilledTonalButton(onClick = { attempt++ }, shape = RectangleShape,
            modifier = Modifier.align(Alignment.BottomCenter).padding(8.dp)) { Text(stringResource(R.string.reader_retry_image)) }
    }
}

@Composable
internal fun PictureNumber(index: Int, count: Int, modifier: Modifier) {
    Surface(modifier, color = Color.Black.copy(alpha = .65f)) {
        Text(stringResource(R.string.reader_page_count, index + 1, count), Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            style = MaterialTheme.typography.labelSmall, color = Color.White)
    }
}

/** The film in the whole window. It grows out of its place on the page while it plays, and its controls come when it is there. */
@Composable
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
private fun FilmStage(film: WorkFilm, work: Work, cover: String?, handoff: Painter?, origin: PictureOrigin, going: Boolean) {
    var picture by remember { mutableStateOf(handoff?.intrinsicSize?.takeIf { it.isSpecified } ?: Size.Zero) }
    val clear = WindowInsets.safeDrawing
    val density = LocalDensity.current
    val direction = LocalLayoutDirection.current
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        FilmPicture(film, full = true, ContentScale.Fit, Alignment.Center,
            Modifier.fillMaxSize().comingFrom(origin, { if (film.size.isSpecified) film.size else picture })) {
            if (cover != null) ReaderImage(cover, work.title, ContentScale.Fit, handoff = handoff, retries = false,
                onImage = { picture = Size(it.width.toFloat(), it.height.toFloat()) })
        }
        val player = film.player
        if (player != null && !going && !film.failed) AndroidView(factory = { context ->
            // Controls without a picture: the film keeps the one it has.
            (LayoutInflater.from(context).inflate(R.layout.film_controls, FrameLayout(context), false) as PlayerView).apply {
                controllerAutoShow = false
                setShutterBackgroundColor(android.graphics.Color.TRANSPARENT)
            }
        }, modifier = Modifier.fillMaxSize(), update = { view ->
            if (view.player !== player) {
                view.player = player
                if (!film.wished) view.showController()
            }
            // The film has the whole window, the controls keep clear of the system's signs.
            view.findViewById<View>(androidx.media3.ui.R.id.exo_controller)?.setPadding(
                clear.getLeft(density, direction), clear.getTop(density), clear.getRight(density, direction), clear.getBottom(density))
        }, onRelease = { it.player = null })
        if (!going) FilmState(film, work.videoUrl, patience = 800)
    }
}
