package ai.prompix.android.discover

import android.animation.ValueAnimator
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.view.TextureView
import android.view.accessibility.AccessibilityManager
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer

/** A poster remains available when motion is disabled, the screen is covered, or a decoder is unavailable. */
@Composable
internal fun welcomeMotionEnabled(): Boolean {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val accessibility = remember(context) { requireNotNull(context.getSystemService(AccessibilityManager::class.java)) }
    val power = remember(context) { requireNotNull(context.getSystemService(PowerManager::class.java)) }
    fun enabled() = lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) && ValueAnimator.areAnimatorsEnabled() &&
        !power.isPowerSaveMode && !accessibility.isTouchExplorationEnabled
    var moving by remember(context, lifecycle) { mutableStateOf(enabled()) }
    DisposableEffect(context, lifecycle) {
        val lifecycleListener = LifecycleEventObserver { _, _ -> moving = enabled() }
        val accessibilityListener = AccessibilityManager.TouchExplorationStateChangeListener { moving = enabled() }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) { moving = enabled() }
        }
        val duration = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) { moving = enabled() }
        }
        lifecycle.addObserver(lifecycleListener)
        accessibility.addTouchExplorationStateChangeListener(accessibilityListener)
        ContextCompat.registerReceiver(context, receiver, IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED),
            ContextCompat.RECEIVER_NOT_EXPORTED)
        context.contentResolver.registerContentObserver(Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE), false, duration)
        onDispose {
            lifecycle.removeObserver(lifecycleListener)
            accessibility.removeTouchExplorationStateChangeListener(accessibilityListener)
            context.unregisterReceiver(receiver)
            context.contentResolver.unregisterContentObserver(duration)
        }
    }
    return moving
}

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
    // TextureView moves and clips with the card. A SurfaceView would pierce the paper and adjacent leaves.
    AndroidView(factory = { TextureView(it).also(player::setVideoTextureView) },
        modifier = Modifier.fillMaxSize().graphicsLayer { alpha = if (hasFrame) 1f else 0f })
}
