package ai.prompix.android.discover

import android.graphics.Color as Rgb
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.FocusInteraction
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import ai.prompix.android.LocalGalleryMotionEnabled
import ai.prompix.android.data.Work
import coil3.compose.AsyncImagePainter
import coil3.decode.DataSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * A picture gives a little under the finger and comes back by itself. Nothing is laid over it: a ripple on a photograph
 * reads as a stain. With a keyboard, a line around it says where the focus is.
 */
@Composable
internal fun Modifier.gives(touch: InteractionSource, corner: Dp = GallerySpacing.corner, onPress: () -> Unit = {}): Modifier {
    val motion = LocalGalleryMotionEnabled.current
    val press by rememberUpdatedState(onPress)
    val size = remember { Animatable(1f) }
    var focused by remember { mutableStateOf(false) }
    LaunchedEffect(touch, motion) {
        var down = 0
        // Asked here, not of the animation: a quick tap lets go before the first one has begun, and the picture would stay small.
        var held = 1f
        touch.interactions.collect { change ->
            when (change) {
                is PressInteraction.Press -> { down++; press() }
                is PressInteraction.Release, is PressInteraction.Cancel -> down--
                is FocusInteraction.Focus -> focused = true
                is FocusInteraction.Unfocus -> focused = false
                else -> return@collect
            }
            val to = if (down > 0 && motion) .97f else 1f
            if (held != to) { held = to; launch { size.animateTo(to, spring(dampingRatio = .78f, stiffness = 816f)) } }
        }
    }
    val line = MaterialTheme.colorScheme.onSurface
    return graphicsLayer { scaleX = size.value; scaleY = size.value }.drawWithContent {
        drawContent()
        if (focused) {
            val width = 2.5.dp.toPx()
            drawRoundRect(line, Offset(width / 2, width / 2), Size(this.size.width - width, this.size.height - width),
                CornerRadius(corner.toPx()), Stroke(width))
        }
    }
}

/** How far a picture has come up, 0..1. One that is still in memory is there at once; any other rises out of its colour. */
@Stable
internal class Reveal(private val scope: CoroutineScope, private val motion: Boolean) {
    var shown by mutableFloatStateOf(0f); private set
    private var rising: Job? = null
    fun show(state: AsyncImagePainter.State.Success) {
        if (shown > 0f) return
        if (!motion || state.result.dataSource == DataSource.MEMORY_CACHE) { shown = 1f; return }
        if (rising == null) rising = scope.launch { animate(0f, 1f, animationSpec = tween(280, easing = LinearOutSlowInEasing)) { value, _ -> shown = value } }
    }
    fun lost() { rising?.cancel(); rising = null; shown = 0f }
}

@Composable
internal fun rememberReveal(vararg of: Any?): Reveal {
    val scope = rememberCoroutineScope()
    val motion = LocalGalleryMotionEnabled.current
    return remember(*of) { Reveal(scope, motion) }
}
internal fun Modifier.reveals(reveal: Reveal): Modifier = graphicsLayer { alpha = reveal.shown }

/** The colour a cell waits in: the work's own hue, held close to the paper so that no cell stands out before its picture. */
@Composable
internal fun waitingColor(work: Work): Color {
    val soft = MaterialTheme.colorScheme.surfaceContainerHigh
    val hex = work.palette.firstOrNull()?.hex
    return remember(hex, soft) {
        val rgb = hex?.removePrefix("#")?.takeIf { it.length == 6 }?.toIntOrNull(16) ?: return@remember soft
        val hsv = FloatArray(3)
        Rgb.colorToHSV(rgb, hsv)
        hsv[1] = minOf(hsv[1] * .5f, .24f)
        val light = soft.luminance()
        hsv[2] = if (light > .5f) hsv[2].coerceIn(.80f, .93f) else if (light > .025f) hsv[2].coerceIn(.22f, .38f) else hsv[2].coerceIn(.14f, .30f)
        Color(Rgb.HSVToColor(hsv))
    }
}
