package ai.prompix.android.discover

import android.view.TextureView
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
internal fun WelcomeFilm(resource: Int) {
    val context = LocalContext.current
    val player = remember(context, resource) { ExoPlayer.Builder(context.applicationContext).build() }
    var hasFrame by remember(player) { mutableStateOf(false) }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onRenderedFirstFrame() { hasFrame = true }
            override fun onPlayerError(error: androidx.media3.common.PlaybackException) { hasFrame = false }
        }
        player.addListener(listener)
        player.volume = 0f
        player.repeatMode = Player.REPEAT_MODE_ONE
        player.setMediaItem(MediaItem.fromUri("android.resource://${context.packageName}/$resource"))
        player.prepare()
        player.playWhenReady = true
        onDispose { player.removeListener(listener); player.release() }
    }
    AndroidView(factory = {
        TextureView(it).apply { isOpaque = false; alpha = 0f }.also(player::setVideoTextureView)
    }, update = { view -> view.alpha = if (hasFrame) 1f else 0f }, modifier = Modifier.fillMaxSize())
}
