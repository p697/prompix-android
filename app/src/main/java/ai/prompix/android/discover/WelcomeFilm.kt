package ai.prompix.android.discover

import android.view.TextureView
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer

/** One player for all the films of the introduction: making a new one for each costs frames just as the fan comes to rest. */
@Stable
internal class FilmReel(val player: ExoPlayer, private val address: (Int) -> String) {
    /** The film that has a picture on its surface. */
    var showing by mutableIntStateOf(0); private set
    private var loaded = 0

    fun load(resource: Int) {
        if (loaded == resource) return
        loaded = resource
        showing = 0
        player.setMediaItem(MediaItem.fromUri(address(resource)))
        player.prepare()
    }

    val listener = object : Player.Listener {
        override fun onRenderedFirstFrame() { showing = loaded }
        override fun onPlayerError(error: androidx.media3.common.PlaybackException) { showing = 0; loaded = 0 }
    }
}

@Composable
internal fun rememberFilmReel(): FilmReel {
    val context = LocalContext.current.applicationContext
    val reel = remember(context) {
        FilmReel(ExoPlayer.Builder(context).build().apply { volume = 0f; repeatMode = Player.REPEAT_MODE_ONE }) {
            "android.resource://${context.packageName}/$it"
        }
    }
    DisposableEffect(reel) {
        reel.player.addListener(reel.listener)
        onDispose { reel.player.removeListener(reel.listener); reel.player.release() }
    }
    return reel
}

/** A film on its own card. It comes up over the card's still, and goes back into it when another card's film starts. */
@Composable
internal fun WelcomeFilm(reel: FilmReel, resource: Int, on: Boolean) {
    val shown = animateFloatAsState(if (on && reel.showing == resource) 1f else 0f, tween(220), label = "Film")
    val visible by remember { derivedStateOf { shown.value > 0f } }
    if (on || visible) AndroidView(factory = { TextureView(it).apply { isOpaque = false } },
        modifier = Modifier.fillMaxSize().graphicsLayer { alpha = shown.value },
        update = { view -> if (on) { reel.player.setVideoTextureView(view); reel.load(resource) } },
        onRelease = { view -> reel.player.clearVideoTextureView(view) })
}
