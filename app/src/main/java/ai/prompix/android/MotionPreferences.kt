package ai.prompix.android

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
import android.view.accessibility.AccessibilityManager
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

/** Read the activity or screen lifecycle and the motion settings that can change while it is open. */
@Composable
internal fun rememberMotionEnabled(): Boolean {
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
