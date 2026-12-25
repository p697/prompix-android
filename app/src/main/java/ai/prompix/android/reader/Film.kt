package ai.prompix.android.reader

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.net.ConnectivityManager
import android.os.Handler
import android.os.Looper
import android.view.Surface
import android.view.TextureView
import androidx.activity.compose.LocalActivity
import androidx.annotation.OptIn
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import ai.prompix.android.LocalGalleryBackEnabled
import ai.prompix.android.R
import ai.prompix.android.data.Work
import ai.prompix.android.letter.LocalLetterFlight
import ai.prompix.android.rememberMotionEnabled
import java.io.File
import kotlin.math.ceil
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

/** Films start silent. Once the reader has turned the sound on, the next work has it too, until it is turned off or the app has gone. */
internal object FilmSound { var on by mutableStateOf(false) }

/** What decides whether a film moves. The reader's own word counts for more than what the phone would do by itself. */
internal object FilmRules {
    fun wished(reader: Boolean?, auto: Boolean): Boolean = reader ?: auto
    /** Enough of the picture is left on show. A film near the line neither stops nor starts with every small movement. */
    fun inSight(share: Float, already: Boolean): Boolean = share >= if (already) .5f else .58f
    fun heard(sound: Boolean, hasSound: Boolean): Boolean = sound && hasSound
}

/**
 * The film of one open work: a single player for the page and for the whole window, so that its place, its sound and its
 * pause go with it from one to the other. What it shows lies in a texture of its own, which one view hands to the next.
 */
@Stable
@OptIn(UnstableApi::class)
internal class WorkFilm(private val context: Context, val id: String, private var url: String) {
    private var place = 0L
    private var present = false
    private var asked = false
    private var reader by mutableStateOf<Boolean?>(null)

    var player by mutableStateOf<ExoPlayer?>(null); private set
    var texture by mutableStateOf<SurfaceTexture?>(null); private set
    private var surface: Surface? = null
    /** The view that has the texture now. Another one waits until it is free. */
    var holder by mutableStateOf<FilmView?>(null)

    /** A picture of the film is on its texture. */
    var showing by mutableStateOf(false); private set
    var size by mutableStateOf(Size.Unspecified); private set
    var failed by mutableStateOf(false); private set
    var waits by mutableStateOf(false); private set
    var hasSound by mutableStateOf(false); private set
    /** The last picture seen, for the moments in which no view has the film. */
    var still by mutableStateOf<Bitmap?>(null); private set

    /** The phone may start films without being asked. */
    var auto by mutableStateOf(false)
    /** It has the whole window. */
    var full by mutableStateOf(false); private set
    /** How much of its picture the page leaves on show, as long as the page has it at all. */
    var share by mutableStateOf<(() -> Float)?>(null)
    val wished: Boolean get() = FilmRules.wished(reader, auto)

    private val events = object : Player.Listener {
        override fun onRenderedFirstFrame() { showing = true }
        override fun onVideoSizeChanged(video: VideoSize) {
            if (video.width > 0 && video.height > 0) size = Size(video.width * video.pixelWidthHeightRatio, video.height.toFloat())
        }
        override fun onTracksChanged(tracks: Tracks) {
            if (tracks.isEmpty) return
            hasSound = tracks.isTypeSupported(C.TRACK_TYPE_AUDIO)
            hear()
        }
        override fun onPlaybackStateChanged(state: Int) {
            waits = state == Player.STATE_BUFFERING
            if (state == Player.STATE_BUFFERING || state == Player.STATE_READY) failed = false
        }
        override fun onPlayerError(error: PlaybackException) { failed = true; waits = false }
        override fun onPlayWhenReadyChanged(plays: Boolean, reason: Int) {
            if (plays == asked) return
            if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS || reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY) {
                // Something else is to be heard, or the headphones have gone. The film goes on without a sound.
                FilmSound.on = false
                hear()
                player?.playWhenReady = asked
            } else { asked = plays; reader = plays }
        }
    }

    /** Whether the film can be seen where it is now. */
    fun move(present: Boolean) {
        this.present = present
        asked = present && wished
        if (asked && player == null && !failed) make()
        player?.playWhenReady = asked
    }
    fun start() { reader = true }
    fun again(url: String?) {
        if (url != null && url != this.url) { rest(); this.url = url }
        failed = false
        reader = true
        if (player == null) move(present) else player?.prepare()
    }
    fun fill() { if (!full) { capture(); if (!wished && player == null) reader = true; full = true } }
    fun unfill() { capture(); full = false }

    /** Sound takes the phone's audio from others only while there is some to be heard. */
    fun hear() {
        val player = player ?: return
        val heard = FilmRules.heard(FilmSound.on, hasSound)
        player.setAudioAttributes(VOICE, heard)
        player.setHandleAudioBecomingNoisy(heard)
        player.volume = if (heard) 1f else 0f
    }

    private fun make() {
        val texture = SurfaceTexture(false)
        val surface = Surface(texture)
        this.texture = texture
        this.surface = surface
        waits = true
        player = ExoPlayer.Builder(context).setMediaSourceFactory(DefaultMediaSourceFactory(FilmStore.source(context))).build().apply {
            repeatMode = Player.REPEAT_MODE_ONE
            volume = 0f
            addListener(events)
            setVideoSurface(surface)
            setMediaItem(MediaItem.fromUri(url), place)
            prepare()
        }
    }

    /** Keeps what is on show. The view answers from what it last drew, so the film itself does not wait. */
    fun capture(): Bitmap? {
        val view = holder?.takeIf { showing && it.isAttachedToWindow && it.width > 0 && it.height > 0 } ?: return still
        val scale = min(1f, 1080f / min(view.width, view.height))
        (view.getBitmap((view.width * scale).roundToInt(), (view.height * scale).roundToInt()))?.let { still = it }
        return still
    }

    /** The sheet is folding away: nothing of the film is needed any more but its last picture. */
    fun stop() { asked = false; player?.run { playWhenReady = false; stop() } }

    /** Gives the decoder back and stays on its last picture, if there is still anyone to see it. */
    fun rest(seen: Boolean = true) {
        val player = player ?: return
        if (seen) capture()
        place = player.currentPosition
        player.removeListener(events)
        player.release()
        this.player = null
        showing = false
        waits = false
        surface?.release()
        surface = null
        val freed = texture
        texture = null
        // A view that still has the texture lets go of it itself.
        if (holder == null) freed?.release()
    }

    private companion object {
        val VOICE: AudioAttributes = AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build()
    }
}

/** A film that repeats, or is opened again, comes from the network once. */
@OptIn(UnstableApi::class)
private object FilmStore {
    private const val ROOM = 128L * 1024 * 1024
    @SuppressLint("StaticFieldLeak") private var cache: SimpleCache? = null

    fun source(context: Context): CacheDataSource.Factory {
        val cache = cache ?: SimpleCache(File(context.cacheDir, "films"), LeastRecentlyUsedCacheEvictor(ROOM), StandaloneDatabaseProvider(context)).also { cache = it }
        return CacheDataSource.Factory().setCache(cache).setUpstreamDataSourceFactory(DefaultDataSource.Factory(context))
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
    }
}

/** Holds a film while its activity is made anew, so that turning the phone does not begin it again. */
private object FilmShelf {
    private val films = ArrayList<WorkFilm>()
    private val later = Handler(Looper.getMainLooper())
    fun put(film: WorkFilm) {
        films += film
        later.postDelayed({ if (films.remove(film)) film.rest(seen = false) }, 4000)
    }
    fun take(id: String): WorkFilm? = films.firstOrNull { it.id == id }?.also { films.remove(it) }
}

/** Says whether films may start by themselves in place of the phone's own settings. */
internal val LocalFilmsStart = staticCompositionLocalOf<Boolean?> { null }

/** The film of a work's page, or null for a work without one. @param covered something lies over the whole page */
@Composable
internal fun rememberWorkFilm(work: Work, covered: Boolean): WorkFilm? {
    // The card and the detail may name the same film differently. It is not begun again for that.
    val named = remember(work.id) { arrayOfNulls<String>(1) }
    val url = named[0] ?: work.videoUrl?.takeIf(String::isNotBlank)?.also { named[0] = it } ?: return null
    val context = LocalContext.current.applicationContext
    val activity: Activity? = LocalActivity.current
    val film = remember(work.id) { FilmShelf.take(work.id) ?: WorkFilm(context, work.id, url) }
    // Asked here and not of the page, which keeps the answer it was opened with.
    val motion = LocalFilmsStart.current ?: rememberMotionEnabled()
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val resumed = lifecycle.isAtLeast(Lifecycle.State.RESUMED)
    val top = LocalGalleryBackEnabled.current
    val flight = LocalLetterFlight.current
    val saver = remember { savesData(context) }
    // An app that is not in front has no movement either, which says nothing about its films.
    if (resumed) SideEffect { film.auto = motion && !saver }
    LaunchedEffect(film, resumed, top, covered) {
        // Coming back to a page finds its film as it was left.
        var seen = true
        snapshotFlow {
            val lies = film.full || flight?.up != true && FilmRules.inSight(film.share?.invoke() ?: 0f, seen)
            Pair(lies, film.wished)
        }.collect { (lies, _) ->
            seen = lies
            film.move(lies && resumed && top && !covered)
        }
    }
    LaunchedEffect(film) { snapshotFlow { FilmSound.on }.collect { film.hear() } }
    LaunchedEffect(film, flight) { snapshotFlow { flight?.closing == true }.collect { if (it) film.stop() } }
    LaunchedEffect(film, resumed, top) {
        if (resumed && top) return@LaunchedEffect
        // Not in the middle of what is taking its place, nor for a short look at another app.
        delay(if (top) 10_000 else 1_500)
        film.rest()
    }
    DisposableEffect(film) {
        onDispose { if (activity?.isChangingConfigurations == true && film.player != null) FilmShelf.put(film) else film.rest(seen = false) }
    }
    return film
}

/** The reader asked the phone to spare the data of a network that is paid for. */
private fun savesData(context: Context): Boolean = context.getSystemService(ConnectivityManager::class.java)?.run {
    isActiveNetworkMetered && restrictBackgroundStatus == ConnectivityManager.RESTRICT_BACKGROUND_STATUS_ENABLED
} ?: false

/** Shows a film's texture and gives it back when it leaves the window. */
@SuppressLint("ViewConstructor")
internal class FilmView(context: Context, private val film: WorkFilm, private val shown: SurfaceTexture) : TextureView(context), TextureView.SurfaceTextureListener {
    init { isOpaque = false; surfaceTextureListener = this; film.holder = this }
    override fun onAttachedToWindow() { super.onAttachedToWindow(); take() }
    override fun onDetachedFromWindow() { super.onDetachedFromWindow(); if (film.holder === this) film.holder = null }
    private fun take() { if (surfaceTexture !== shown && film.texture === shown) setSurfaceTexture(shown) }
    override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) = take()
    override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) = Unit
    override fun onSurfaceTextureUpdated(surface: SurfaceTexture) = Unit
    // True releases it: only what the film itself no longer has.
    override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean = film.texture !== surface
}

/**
 * The film as it lies in one of its two places, over its poster until it moves.
 *
 * @param scale how the picture lies in its frame, the same as its poster
 */
@Composable
internal fun FilmPicture(film: WorkFilm, full: Boolean, scale: ContentScale, alignment: Alignment, modifier: Modifier = Modifier, poster: @Composable () -> Unit) {
    val visible by animateFloatAsState(if (film.showing) 1f else 0f, tween(240), label = "film")
    Box(modifier) {
        val still = film.still
        if (still == null) poster()
        else Image(remember(still) { still.asImageBitmap() }, null, Modifier.fillMaxSize(), alignment = alignment, contentScale = scale)
        val texture = film.texture
        var mine by remember { mutableStateOf<FilmView?>(null) }
        if (texture != null && film.full == full && (film.holder == null || film.holder === mine)) key(texture) {
            AndroidView({ FilmView(it, film, texture).also { view -> mine = view } },
                Modifier.lying(film.size, scale, alignment).graphicsLayer { alpha = visible },
                update = { it.keepScreenOn = full && film.wished })
        }
    }
}

/** As large as the whole picture is at this scale, which may be more than its frame. */
private fun Modifier.lying(picture: Size, scale: ContentScale, alignment: Alignment) = layout { measurable, constraints ->
    val frame = IntSize(constraints.maxWidth, constraints.maxHeight)
    val size = if (!picture.isSpecified || picture.minDimension <= 0 || frame.width == 0 || frame.height == 0) frame else {
        val factor = scale.computeScaleFactor(picture, frame.toSize())
        // An edge that falls between two pixels must not let the ground through.
        fun whole(length: Float, room: Int) = if (length >= room - 1) ceil(length - .01f).toInt() else length.roundToInt()
        IntSize(whole(picture.width * factor.scaleX, frame.width), whole(picture.height * factor.scaleY, frame.height))
    }
    val placeable = measurable.measure(Constraints.fixed(size.width, size.height))
    layout(frame.width, frame.height) { placeable.place(alignment.align(size, frame, layoutDirection)) }
}

/** The two buttons on a film's picture: its sound, where it has any, and the whole window. */
@Composable
internal fun FilmButtons(hasSound: Boolean, sound: Boolean, onSound: () -> Unit, onFull: () -> Unit, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        if (hasSound) SoundButton(sound, onSound)
        PictureButton(Icons.Default.Fullscreen, stringResource(R.string.reader_full_screen), onFull)
    }
}

@Composable
internal fun SoundButton(sound: Boolean, onSound: () -> Unit) = PictureButton(
    if (sound) Icons.AutoMirrored.Default.VolumeUp else Icons.AutoMirrored.Default.VolumeOff,
    stringResource(if (sound) R.string.reader_sound_off else R.string.reader_sound_on), onSound)

/** A small dark disc that a finger finds on all of 48 dp. */
@Composable
internal fun PictureButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    IconButton(onClick, Modifier.size(48.dp)) {
        Box(Modifier.size(36.dp).background(Color.Black.copy(alpha = .65f), CircleShape), contentAlignment = Alignment.Center) {
            Icon(icon, label, Modifier.size(20.dp), tint = Color.White)
        }
    }
}
