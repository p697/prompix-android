package ai.prompix.android.reader

import android.os.Build
import android.view.WindowManager
import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateDecay
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.center
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.util.lerp
import androidx.core.view.WindowCompat
import ai.prompix.android.R
import kotlin.math.abs
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * A page in a window of its own, from edge to edge and under the system's signs. The content keeps clear of them itself.
 *
 * @param still the content comes and goes by itself, and the window adds nothing to that
 */
@Composable
internal fun FullPage(onDismiss: () -> Unit, lightSigns: Boolean, still: Boolean = false, content: @Composable () -> Unit) {
    Dialog(onDismiss, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val view = LocalView.current
        val window = (view.parent as? DialogWindowProvider)?.window
        SideEffect {
            window ?: return@SideEffect
            window.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT)
            if (still) window.setWindowAnimations(0)
            window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            // Without the last of these the system lays its own black behind the clock and the keys.
            window.addFlags(WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_INSET_DECOR or
                WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
            window.attributes = window.attributes.apply {
                if (Build.VERSION.SDK_INT >= 28) layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                // A dialog stays clear of the bars by itself unless it is told not to.
                if (Build.VERSION.SDK_INT >= 30) fitInsetsTypes = 0
            }
            @Suppress("DEPRECATION") run { window.statusBarColor = 0; window.navigationBarColor = 0 }
            if (Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false
            WindowCompat.getInsetsController(window, view).run {
                isAppearanceLightStatusBars = !lightSigns
                isAppearanceLightNavigationBars = !lightSigns
            }
        }
        content()
    }
}

/** Where on the page the picture comes from: its frame there, how it fills it, and how far it has come out, 0..1. */
internal class PictureOrigin(private val frame: LayoutCoordinates?, private val framing: FramedPicture?, val out: () -> Float) {
    val bounds: Rect? get() = frame?.takeIf { it.isAttached }?.let { Rect(it.positionInWindow(), it.size.toSize()) }
    /** The scale and the middle of the whole picture as it lies in its frame. */
    fun rest(picture: Size): Pair<Float, Offset>? {
        val bounds = bounds?.takeIf { it.width > 0 && picture.minDimension > 0 } ?: return null
        val scale = (framing ?: ContentScale.Fit).computeScaleFactor(picture, bounds.size).scaleX
        val spare = bounds.height - picture.height * scale
        val top = bounds.top + spare / 2 * (1 + if (framing == null) 0f else FramedPicture.BIAS)
        return scale to Offset(bounds.center.x, top + picture.height * scale / 2)
    }
}

/** A picture that fills the window, on its way between its frame on the page and where it lies here. */
internal fun Modifier.comingFrom(origin: PictureOrigin?, picture: () -> Size, scale: () -> Float = { 1f }, place: () -> Offset = { Offset.Zero }) =
    drawWithContent {
        val out = origin?.out() ?: 1f
        val from = origin?.bounds
        if (out >= 1f || from == null) drawContent()
        else clipRect(from.left * (1 - out), from.top * (1 - out), lerp(from.right, size.width, out), lerp(from.bottom, size.height, out)) {
            this@drawWithContent.drawContent()
        }
    }.graphicsLayer {
        val out = origin?.out() ?: 1f
        val whole = picture()
        val rest = if (out < 1f) origin?.rest(whole) else null
        val fit = if (whole.minDimension > 0) minOf(size.width / whole.width, size.height / whole.height) else 1f
        val at = if (rest == null) scale() else lerp(rest.first / fit, scale(), out)
        val to = if (rest == null) place() else lerp(rest.second - size.center, place(), out)
        scaleX = at; scaleY = at; translationX = to.x; translationY = to.y
    }

/**
 * One picture to look at closely. It grows around the fingers, stops at its own edges, glides on when it is let go,
 * and at its full size a pull up or down puts it away.
 *
 * @param handoff what the page shows of it, until the whole picture is there
 * @param onPull how far it has been pulled away, 0..1
 */
@Composable
internal fun CloseLook(url: String, title: String, current: Boolean, handoff: Painter?, origin: PictureOrigin, onZoom: (Boolean) -> Unit, onPull: (Float) -> Unit, onDismiss: () -> Unit) {
    var frame by remember(url) { mutableStateOf(Size.Zero) }
    var picture by remember(url) { mutableStateOf(handoff?.intrinsicSize?.takeIf { it.isSpecified } ?: Size.Zero) }
    var scale by remember(url) { mutableFloatStateOf(1f) }
    var place by remember(url) { mutableStateOf(Offset.Zero) }
    var glide by remember(url) { mutableStateOf<Job?>(null) }
    val scope = rememberCoroutineScope()
    val dismiss by rememberUpdatedState(onDismiss)
    val pull by rememberUpdatedState(onPull)
    val zoomed by rememberUpdatedState(onZoom)

    fun reach(at: Float): Offset {
        val fit = if (picture.minDimension > 0) minOf(frame.width / picture.width, frame.height / picture.height) else return Offset.Zero
        return Offset(maxOf(0f, picture.width * fit * at - frame.width) / 2, maxOf(0f, picture.height * fit * at - frame.height) / 2)
    }
    fun held(value: Offset, at: Float): Offset {
        val reach = reach(at)
        return Offset(value.x.coerceIn(-reach.x, reach.x), value.y.coerceIn(-reach.y, reach.y))
    }
    /** Where the picture has to lie so that what is under `point` stays under it. */
    fun around(point: Offset, from: Float, to: Float): Offset = (point - frame.center).let { it - (it - place) * (to / from) }
    fun pulled(): Float = (abs(place.y) / (frame.height * .4f).coerceAtLeast(1f)).coerceIn(0f, 1f)
    fun step(point: Offset) {
        val from = scale
        val start = place
        val filling = if (picture.minDimension > 0) maxOf(frame.width / picture.width, frame.height / picture.height) /
            minOf(frame.width / picture.width, frame.height / picture.height) else 1f
        val to = if (from > 1.01f) 1f else filling.coerceIn(2.5f, 4f)
        val end = if (to == 1f) Offset.Zero else held(around(point, from, to), to)
        zoomed(to > 1f)
        glide?.cancel()
        glide = scope.launch {
            animate(0f, 1f, animationSpec = spring(dampingRatio = .9f, stiffness = 420f)) { part, _ ->
                scale = (from + (to - from) * part).coerceAtLeast(1f)
                place = start + (end - start) * part
            }
        }
    }
    LaunchedEffect(current) { if (!current) { glide?.cancel(); scale = 1f; place = Offset.Zero } }
    val zoomLabel = stringResource(if (scale > 1.01f) R.string.reader_zoom_reset else R.string.reader_zoom_in)
    Box(Modifier.fillMaxSize().clipToBounds().onSizeChanged { frame = it.toSize() }.semantics {
        customActions = listOf(CustomAccessibilityAction(zoomLabel) { step(frame.center); true })
    }.pointerInput(url) { detectTapGestures(onDoubleTap = ::step) }.pointerInput(url) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false)
            val speed = VelocityTracker()
            var travel = Offset.Zero
            var pulling = false
            var turning = false
            var pinched = false
            // A finger stops what glides, but not the two taps that make the picture larger.
            if (scale > 1.01f) glide?.cancel()
            while (true) {
                val event = awaitPointerEvent()
                val fingers = event.changes.count { it.pressed }
                if (fingers == 0) break
                if (event.changes.any { it.isConsumed }) { if (!pulling && !pinched) turning = true }
                val pan = event.calculatePan()
                travel += pan
                if (fingers > 1) {
                    pinched = true
                    val to = (scale * event.calculateZoom()).coerceIn(1f, 5f)
                    val point = event.calculateCentroid(useCurrent = true)
                    place = held(around(point, scale, to) + pan, to)
                    scale = to
                    zoomed(to > 1.01f)
                } else if (scale > 1.01f) {
                    event.changes.first { it.pressed }.let { speed.addPosition(it.uptimeMillis, it.position) }
                    if (travel.getDistance() > viewConfiguration.touchSlop) place = held(place + pan, scale)
                } else if (!turning && !pinched) {
                    event.changes.first { it.pressed }.let { speed.addPosition(it.uptimeMillis, it.position) }
                    if (!pulling && abs(travel.y) > viewConfiguration.touchSlop && abs(travel.y) > abs(travel.x) * 1.3f) pulling = true
                    if (pulling) {
                        place += pan
                        pull(pulled())
                    }
                }
                if (pinched || pulling || scale > 1.01f && travel.getDistance() > viewConfiguration.touchSlop)
                    event.changes.forEach { if (it.positionChanged()) it.consume() }
            }
            val away = speed.calculateVelocity()
            if (pulling) {
                if (abs(place.y) > 96.dp.toPx() || abs(away.y) > 1200.dp.toPx() && away.y * place.y > 0) dismiss()
                else glide = scope.launch {
                    animate(Offset.VectorConverter, place, Offset.Zero, animationSpec = spring(stiffness = 500f)) { value, _ ->
                        place = value
                        pull(pulled())
                    }
                }
            } else if (scale > 1.01f && !pinched && travel.getDistance() > viewConfiguration.touchSlop) glide = scope.launch {
                val start = place
                AnimationState(Offset.VectorConverter, Offset.Zero, Offset(away.x, away.y)).animateDecay(exponentialDecay(1.6f)) {
                    place = held(start + value, scale)
                }
            }
        }
    }) {
        ReaderImage(url, title, ContentScale.Fit, Modifier.comingFrom(if (current) origin else null, { picture }, { scale }, { place }), handoff = handoff, onImage = { picture = Size(it.width.toFloat(), it.height.toFloat()) })
    }
}
