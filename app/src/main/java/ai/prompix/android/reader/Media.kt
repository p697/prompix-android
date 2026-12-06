package ai.prompix.android.reader

import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import ai.prompix.android.R
import ai.prompix.android.artworkPlaceholder
import ai.prompix.android.workArtworkDestination
import androidx.compose.ui.graphics.painter.Painter
import ai.prompix.android.data.Work
import coil3.compose.AsyncImage
import coil3.request.CachePolicy
import coil3.request.ImageRequest

internal val Work.hasArtwork: Boolean
    get() = imageUrl != null || images.isNotEmpty() || videoUrl != null

internal val Work.mediaRatio: Float
    get() = aspectRatio.takeIf { it.isFinite() && it > 0f }?.coerceIn(2f / 3f, 2.5f) ?: 1f

@Composable
internal fun WorkMedia(work: Work, heightLimit: Dp, fillPortrait: Boolean = false, modifier: Modifier = Modifier) {
    val images = remember(work.images, work.imageUrl) {
        (listOfNotNull(work.imageUrl) + work.images).filter(String::isNotBlank).distinct()
    }
    if (images.isEmpty() && work.videoUrl.isNullOrBlank()) return
    val pages = images.size.coerceAtLeast(1)
    val pager = rememberPagerState { pages }
    var preview by rememberSaveable(work.id) { mutableStateOf(false) }
    val movie = !work.videoUrl.isNullOrBlank()
    val action = stringResource(if (movie) R.string.reader_play else R.string.reader_enlarge)
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val height = minOf(maxWidth / work.mediaRatio, heightLimit.coerceAtLeast(1.dp))
        Box(Modifier.fillMaxWidth().height(height).background(MaterialTheme.colorScheme.surfaceVariant)) {
            HorizontalPager(pager, modifier = Modifier.fillMaxSize()) { index ->
                Box(Modifier.fillMaxSize().clickable(role = Role.Button, onClickLabel = action) { preview = true },
                    contentAlignment = Alignment.Center) {
                    if (images.isNotEmpty()) {
                        val portrait = fillPortrait && !movie && work.mediaRatio <= .8f
                        ReaderImage(images[index], work.title, if (portrait) ContentScale.Crop else ContentScale.Fit,
                            modifier = if (index == 0 && pager.currentPage == 0) Modifier.workArtworkDestination(work.id) else Modifier,
                            alignment = if (portrait) BiasAlignment(0f, -.35f) else Alignment.Center,
                            thumbnail = work.previewUrl.takeIf { images[index] == work.imageUrl },
                            handoff = if (index == 0) artworkPlaceholder(work.id, source = false) else null)
                    }
                    if (movie) Surface(shape = CircleShape, color = Color.Black.copy(alpha = 0.62f)) {
                        Icon(Icons.Default.PlayArrow, action, Modifier.padding(12.dp).size(32.dp), tint = Color.White)
                    }
                }
            }
            if (fillPortrait && !movie && work.mediaRatio <= .8f) {
                Spacer(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(24.dp)
                    .paperEdge(MaterialTheme.colorScheme.surface))
            }
            if (pages > 1) PageNumber(pager.currentPage, pages, Modifier.align(Alignment.BottomEnd).padding(12.dp))
        }
    }
    if (preview) {
        Dialog(onDismissRequest = { preview = false }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Box(Modifier.fillMaxSize().background(Color.Black)) {
                if (movie) {
                    MoviePlayer(work.videoUrl!!)
                } else {
                    val fullPager = rememberPagerState(initialPage = pager.currentPage) { images.size }
                    var zoomed by remember { mutableStateOf(false) }
                    LaunchedEffect(fullPager.currentPage) { zoomed = false; pager.scrollToPage(fullPager.currentPage) }
                    HorizontalPager(fullPager, modifier = Modifier.fillMaxSize(), userScrollEnabled = !zoomed) { index ->
                        ZoomImage(images[index], work.title, index == fullPager.currentPage) { zoomed = it }
                    }
                    if (pages > 1) PageNumber(fullPager.currentPage, pages, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(16.dp))
                }
                IconButton(onClick = { preview = false }, modifier = Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(8.dp)
                    .background(Color.Black.copy(alpha = .65f), CircleShape)) {
                    Icon(Icons.Default.Close, stringResource(R.string.reader_close), tint = Color.White)
                }
            }
        }
    }
}

@Composable
internal fun ReaderImage(url: String, title: String, scale: ContentScale, modifier: Modifier = Modifier,
                        alignment: Alignment = Alignment.Center, thumbnail: String? = null, handoff: Painter? = null) {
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
                contentScale = scale, alignment = alignment)
        }
        key(attempt) {
            AsyncImage(model = request, contentDescription = title, modifier = Modifier.fillMaxSize(), contentScale = scale,
                alignment = alignment, onError = { failed = true }, onSuccess = { fullReady = true; failed = false })
        }
        if (failed) FilledTonalButton(onClick = { attempt++ },
            modifier = Modifier.align(Alignment.BottomCenter).padding(8.dp)) { Text(stringResource(R.string.reader_retry_image)) }
    }
}

@Composable
private fun ZoomImage(url: String, title: String, current: Boolean, onZoom: (Boolean) -> Unit) {
    var scale by remember(url) { mutableFloatStateOf(1f) }
    var offset by remember(url) { mutableStateOf(Offset.Zero) }
    LaunchedEffect(current) { if (!current) { scale = 1f; offset = Offset.Zero } }
    BoxWithConstraints(Modifier.fillMaxSize().clipToBounds()) {
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        val state = rememberTransformableState { zoom, pan, _ ->
            scale = (scale * zoom).coerceIn(1f, 5f)
            val maxX = width * (scale - 1f) / 2f
            val maxY = height * (scale - 1f) / 2f
            offset = Offset((offset.x + pan.x).coerceIn(-maxX, maxX), (offset.y + pan.y).coerceIn(-maxY, maxY))
            if (current) onZoom(scale > 1.01f)
        }
        val zoomLabel = stringResource(if (scale > 1.01f) R.string.reader_zoom_reset else R.string.reader_zoom_in)
        ReaderImage(url, title, ContentScale.Fit, Modifier.fillMaxSize().semantics {
            customActions = listOf(CustomAccessibilityAction(zoomLabel) {
                scale = if (scale > 1.01f) 1f else 2f
                offset = Offset.Zero
                onZoom(scale > 1f)
                true
            })
        }.transformable(state = state, canPan = { scale > 1.01f })
            .pointerInput(url) { detectTapGestures(onDoubleTap = {
                scale = if (scale > 1f) 1f else 2f
                offset = Offset.Zero
                onZoom(scale > 1f)
            }) }.graphicsLayer { scaleX = scale; scaleY = scale; translationX = offset.x; translationY = offset.y })
    }
}

@Composable
private fun PageNumber(index: Int, count: Int, modifier: Modifier) {
    Surface(modifier, shape = CircleShape, color = Color.Black.copy(alpha = .65f)) {
        Text(stringResource(R.string.reader_page_count, index + 1, count), Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            style = MaterialTheme.typography.labelSmall, color = Color.White)
    }
}

@Composable
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
private fun MoviePlayer(url: String) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    var position by rememberSaveable(url) { mutableLongStateOf(0L) }
    var failure by remember(url) { mutableStateOf(false) }
    val player = remember(url, owner) { ExoPlayer.Builder(context.applicationContext).build() }
    DisposableEffect(player, owner) {
        val events = object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) { failure = true }
        }
        val lifecycle = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) { position = player.currentPosition; player.pause() }
        }
        owner.lifecycle.addObserver(lifecycle)
        player.addListener(events)
        player.setMediaItem(MediaItem.fromUri(url), position)
        player.prepare()
        player.playWhenReady = true
        onDispose {
            owner.lifecycle.removeObserver(lifecycle)
            player.removeListener(events)
            position = player.currentPosition
            player.release()
        }
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        AndroidView(factory = { PlayerView(it).apply { this.player = player; useController = true } }, modifier = Modifier.fillMaxSize())
        if (failure) FilledTonalButton(onClick = { failure = false; player.prepare(); player.play() }) {
            Text(stringResource(R.string.reader_retry_video))
        }
    }
}
