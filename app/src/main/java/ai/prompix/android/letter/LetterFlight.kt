package ai.prompix.android.letter

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.nativeCanvas
import coil3.BitmapImage
import coil3.Image
import ai.prompix.android.ArtworkKey
import ai.prompix.android.ArtworkPlaces
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.first
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** How a picture lies in a frame: its scale against one that just covers the frame, and its middle below the frame's. */
internal data class PictureFit(val share: Float, val shift: Float)

/** What the open page hands to a sheet that leaves it. */
internal interface FlightPage {
    val rest: FoldRest
    val ground: Int
    val ink: PaperInk
    /** The words' half as it was last seen, drawn at the page's own coordinates. */
    val words: GraphicsLayer
    /** The picture on show and how it lies in its frame. */
    val picture: Image?
    val fit: PictureFit
    /** The page is laid out as a picture over words, so it can be folded between them. */
    val foldable: Boolean
    /** The sheet is being picked up: nothing on it may still be on its way. */
    fun lift()
}

/** One work between its card and its page. All of its movement is read while drawing; no frame recomposes anything. */
internal class LetterFlight(private val places: ArtworkPlaces) {
    private enum class Stage { Lying, Fading, Drawn, Opening, Held, Returning, Closing, Leaving, Gone }

    private var stage by mutableStateOf(Stage.Lying)
    private var frame by mutableIntStateOf(0)
    /** Counts the finger's movements, so that a sheet held still draws no frames. */
    private var pulls by mutableIntStateOf(0)
    /** A page that is no letter comes and goes by fading; a back gesture draws it a little to its side. */
    var alpha by mutableFloatStateOf(1f); private set
    var side = 0; private set
    /** The page is on its way and the one below can be seen. */
    val up: Boolean get() = stage != Stage.Lying
    /** The sheet is folded, so it is drawn here and not by the page. */
    val folding: Boolean get() = stage == Stage.Opening || stage == Stage.Held || stage == Stage.Returning || stage == Stage.Closing || stage == Stage.Gone
    /** The page covers most of the window, so the system's signs stand on it. */
    var covers by mutableStateOf(true); private set
    /** True from a tap on a card until its page lies open: its words are still in the picture. */
    var opening by mutableStateOf(false); private set
    val closing: Boolean get() = stage == Stage.Closing || stage == Stage.Leaving || stage == Stage.Gone

    var from: ArtworkKey? = null
    var page by mutableStateOf<FlightPage?>(null)
    private var start: FoldPlace? = null
    /** The card's picture, already decoded. */
    var poster: Image? = null; private set
    private var sheet: FoldSheet? = null
    private var gone: () -> Unit = {}
    private var firstTouch = Float.NaN

    fun takeOff(from: ArtworkKey, place: Rect, poster: Image) {
        this.from = from
        start = place.toPlace()
        this.poster = poster
        opening = true
        covers = false
        stage = Stage.Opening
    }

    fun fadeIn() { alpha = 0f; side = 0; covers = false; stage = Stage.Fading }

    /** Everything lies where it belongs at once. */
    fun end() {
        from?.let(places::putBack)
        opening = false
        alpha = 1f
        covers = true
        stage = Stage.Lying
    }

    /** A finger has come down on the open page: what is left of the way is no longer worth waiting for. */
    fun hurry() { if (stage == Stage.Opening && opened > .94f) end() }

    /** A finger has come down while the sheet is on its way out. It means the page below, once that is mostly in view. */
    fun giveWay(): Boolean {
        if (!closing) return false
        if (stage == Stage.Leaving && alpha > .5f || stage == Stage.Closing && away < .6f) return false
        if (stage != Stage.Gone) arrive()
        return true
    }

    /** The sheet as it is in the air, or picked up from where the page lies now. */
    private fun lifted(): FoldSheet? {
        if (stage != Stage.Lying) return sheet
        val page = page ?: return null
        return FoldSheet(density).also { it.lie(page.rest); sheet = it }
    }
    /** Pixels in a unit of the design, set by the page before it is first drawn. */
    var density = 1f

    fun close(folds: Boolean, gone: () -> Unit) {
        // Going back again while the sheet is still on its way: it is there at once.
        if (closing) { if (stage != Stage.Gone) arrive(); return }
        this.gone = gone
        page?.lift()
        if (stage == Stage.Opening && sheet == null) { opening = false; stage = Stage.Closing; arrive(); return }
        val sheet = if (folds && page?.foldable == true && stage != Stage.Fading && stage != Stage.Drawn) lifted() else null
        opening = false
        if (sheet == null) { stage = Stage.Leaving; return }
        from?.let(places::take)
        stage = Stage.Closing
        looked = 0
        sheet.close(card(), search = from != null)
    }

    fun peek(progress: Float, side: Int, touchY: Float, folds: Boolean) {
        if (closing) return
        pulls++
        if (!folds || page?.foldable != true || stage == Stage.Fading || stage == Stage.Drawn) {
            stage = Stage.Drawn
            this.side = side
            alpha = 1 - .5f * unit(progress)
            return
        }
        page?.lift()
        val sheet = lifted() ?: return
        if (stage != Stage.Held) { firstTouch = touchY; from?.let(places::take); opening = false; stage = Stage.Held }
        // The system reports the way across the whole window; the sheet has shown its fold well before that.
        sheet.peek(progress / .7f, side, touchY - firstTouch)
    }

    fun letGo() {
        if (stage == Stage.Drawn) stage = Stage.Fading
        if (stage != Stage.Held) return
        page?.let { sheet?.fit(it.rest) }
        sheet?.settle()
        stage = Stage.Returning
    }

    private fun card(): FoldPlace? = from?.let(places::find)?.toPlace()
    private var looked = 0

    /** Runs for as long as the page is composed. */
    suspend fun run() {
        val scale = currentCoroutineContext()[MotionDurationScale]?.scaleFactor ?: 1f
        while (true) {
            snapshotFlow { stage }.first { it != Stage.Lying && it != Stage.Gone }
            var last = 0L
            while (stage != Stage.Lying && stage != Stage.Gone) {
                var seen = 0
                val moving = withFrameNanos { now ->
                    seen = pulls
                    val dt = if (last == 0L) 0f else (now - last) / 1e9f
                    last = now
                    move(if (scale > 0) dt / scale else dt, scale == 0f)
                }
                if (!moving) {
                    snapshotFlow { pulls != seen || stage != Stage.Held && stage != Stage.Drawn }.first { it }
                    last = 0L
                }
            }
        }
    }

    /** One frame. False when nothing more will move until the finger does. */
    private fun move(dt: Float, atOnce: Boolean): Boolean {
        if (stage == Stage.Fading || stage == Stage.Leaving) {
            val step = min(dt, .034f) / .18f
            alpha = unit(if (stage == Stage.Fading) alpha + step else alpha - step)
            covers = alpha > .5f
            if (stage == Stage.Fading && alpha == 1f || stage == Stage.Leaving && alpha == 0f) arrive()
            return true
        }
        if (stage == Stage.Drawn) return false
        val sheet = sheet
        if (sheet == null) {
            // The first frame has not been laid out yet. A page that turns out to be no letter simply appears.
            if (page?.foldable == false && ++looked > 12) end()
            return true
        }
        // The window was turned or unfolded on the way. The sheet goes to where the page lies now, or there is no letter any more.
        val page = page
        if (page?.foldable != true) { arrive(); return true }
        if (stage == Stage.Opening || stage == Stage.Returning) sheet.fit(page.rest)
        // The card may still be finding its place on a page that has only just been laid out again, or be scrolled away.
        if (stage == Stage.Closing) {
            val place = card()
            if (place != null) { looked = -1; sheet.head(place) } else if (looked >= 0 && from != null && looked++ == 6) sheet.head(null)
        }
        val going = sheet.step(dt)
        covers = sheet.folded < .5f
        frame++
        if (stage == Stage.Held) return going
        if (atOnce || !going) arrive()
        return true
    }

    private fun arrive() {
        val leaving = closing
        if (leaving) {
            stage = Stage.Gone
            from?.let(places::putBack)
            gone()
        } else end()
    }

    /** How far the sheet of an opening page has unfolded, 0..1. */
    val opened: Float get() { frame; return if (stage == Stage.Opening) 1 - (sheet?.folded ?: 1f) else 1f }

    /** How far the things around the page have left it. Read this while drawing. */
    val away: Float get() { frame; return if (folding) sheet?.away ?: if (stage == Stage.Opening) 1f else 0f else 0f }

    // ---------- drawing

    private val turned = Turned()
    private val upper = Turned()
    private val lower = Turned()
    private val hold = Matrix()
    private val outline = Path()
    private val area = RectF()
    private val print = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)

    /** The sheet in the air over the page below. */
    fun DrawScope.drawSheet() {
        frame
        if (!folding || stage == Stage.Gone) return
        val page = page?.takeIf { it.foldable } ?: return
        val first = start
        if (stage == Stage.Opening && first != null) {
            val sheet = FoldSheet(this@LetterFlight.density).also { sheet = it }
            sheet.lie(page.rest)
            sheet.open(first)
            start = null
            // The card gives its picture away once the sheet shows it, however long the page took to lay itself out.
            from?.let(places::take)
        }
        val sheet = sheet ?: return
        val rest = sheet.rest
        val w = sheet.w.x; val h = sheet.h.x; val a = sheet.a.x; val b = sheet.b.x
        val left = sheet.x.x - w / 2; val low = sheet.y.x; val scale = w / rest.width
        val ink = page.ink
        drawIntoCanvas { holder ->
            val canvas = holder.nativeCanvas
            ink.colour(canvas, alpha(.72f * unit(1 - (a + b) / 2 - .12f), 0x0c0c0d), 0f, 0f, size.width, size.height)
            // Above a wide picture lies the page's own paper. It belongs to the page, so the shade under the sheet does not reach it.
            if (rest.top > 0f) ink.colour(canvas, alpha(unit(1 - sheet.away * 3), page.ground), 0f, 0f, size.width, rest.top)
            ink.fall(canvas, unit(a * 2.2f) * unit((w / this@LetterFlight.density - 60) / 200), left, low - h, w, h, scale)
            if (a <= .995f || b <= .97f) {
                lay(sheet)
                val upper = 90 * a; val lower = -179.2f * b
                drawPanel(canvas, page, rest, this@LetterFlight.upper, PanelLight(upper, upper), 0f, rest.cut, foldCast(b), false)
                drawPanel(canvas, page, rest, this@LetterFlight.lower, PanelLight(upper + lower, lower), rest.cut, rest.words, 0f, true)
            }
            drawPicture(canvas, page, sheet, scale)
        }
    }

    /** Puts both halves of the words where the sheet has them now. */
    private fun lay(sheet: FoldSheet) {
        val rest = sheet.rest
        val a = sheet.a.x
        val top = sheet.y.x - min(.5f, a * 3)
        val scale = sheet.w.x / rest.width
        val first = 90 * a
        val turn = first * Math.PI.toFloat() / 180
        val depth = 1500 * density
        upper.set(sheet.x.x, top, scale, depth, 0f, 0f, first, 0f, rest.cut)
        lower.set(sheet.x.x, top, scale, depth, rest.cut * kotlin.math.cos(turn), rest.cut * kotlin.math.sin(turn),
            first - 179.2f * sheet.b.x, rest.cut, rest.words - rest.cut)
    }

    /** For the letters that fly while the sheet does. False when the page lies and nothing has to be asked. */
    fun look(): Boolean {
        frame
        val sheet = sheet
        if (!folding || sheet == null) return false
        lay(sheet)
        return true
    }
    fun onPaper(x: Float, y: Float, to: FloatArray) {
        val rest = sheet?.rest ?: return
        val down = y - rest.bottom
        val panel = if (down < rest.cut) upper else lower
        to[0] = panel.across(x - rest.width / 2, down)
        to[1] = panel.edge(down)
    }
    fun onPicture(u: Float, v: Float, to: FloatArray) {
        val sheet = sheet ?: return
        to[0] = sheet.x.x + (u - .5f) * sheet.w.x
        to[1] = sheet.y.x + (v - 1) * sheet.h.x
    }

    private fun Canvas.under(turned: Turned, draw: () -> Unit) {
        val count = save()
        hold.setValues(turned.m)
        concat(hold)
        draw()
        restoreToCount(count)
    }

    private fun DrawScope.drawPanel(canvas: Canvas, page: FlightPage, rest: FoldRest, turned: Turned, light: PanelLight, from: Float, to: Float, cast: Float, end: Boolean) {
        if (abs(turned.edge(to) - turned.edge(from)) < .3f) return
        canvas.under(turned) {
            val half = rest.width / 2
            val ink = page.ink
            canvas.clipRect(-half, from, half, to)
            canvas.save()
            canvas.translate(-half, -rest.bottom)
            drawLayer(page.words)
            canvas.restore()
            if (turned.front) {
                ink.dark(canvas, light.dark, -half, from, half, to)
                ink.lit(canvas, light.lit, -half, from, half, to)
                ink.cast(canvas, cast, -half, from, half, to)
                if (!end) ink.overhang(canvas, 1 - light.rim, -half, half, from)
                ink.rims(canvas, light.rim, -half, from, half, to, end, back = false)
            } else {
                // Paper is not quite opaque: the print shows through its back.
                ink.colour(canvas, alpha(.87f, mix(page.ground, 0xf6f1e6, .9f)), -half, from, half, to)
                ink.grain(canvas, -half, from, half, to, 0f)
                ink.dark(canvas, light.dim, -half, from, half, to)
                ink.rims(canvas, light.rim, -half, from, half, to, end, back = true)
            }
        }
    }

    private fun drawPicture(canvas: Canvas, page: FlightPage, sheet: FoldSheet, scale: Float) {
        val w = sheet.w.x; val h = sheet.h.x; val a = sheet.a.x; val b = sheet.b.x
        val lean = foldLean(a, b)
        turned.set(sheet.x.x, sheet.y.x, 1f, 1500 * density * scale, 0f, 0f, -lean, 0f, -h)
        canvas.under(turned) {
            val radius = 6 * density * min(1f, a * 1.4f)
            area.set(-w / 2, -h, w / 2, 0f)
            if (radius < .5f) canvas.clipRect(area) else {
                outline.rewind(); outline.addRoundRect(area, radius, radius, Path.Direction.CW)
                canvas.clipPath(outline)
            }
            page.ink.colour(canvas, alpha(1f, deepGround(page.ground)), area.left, area.top, area.right, area.bottom)
            val folded = sheet.folded
            val share = 1 + (page.fit.share - 1) * (1 - folded)
            val card = from?.let(places::image)
            val shown = if (opening) poster ?: page.picture else page.picture ?: poster
            shown?.paint(canvas, w, h, share, sheet.s.x * scale, 1f)
            // The card's own print takes over on the way, so nothing changes when the sheet has become the card.
            if (closing && card != null && card !== shown) card.paint(canvas, w, h, 1f, sheet.s.x * scale, unit((folded - .3f) / .5f))
            page.ink.sheen(canvas, min(1f, lean / 12) * .9f, area.left, area.top, area.right, area.bottom)
        }
    }

    private fun Image.paint(canvas: Canvas, w: Float, h: Float, share: Float, shift: Float, strength: Float) {
        if (width <= 0 || height <= 0 || strength <= .004f) return
        val zoom = max(w / width, h / height) * share
        val room = abs(height * zoom - h) / 2
        val middle = -h / 2 + shift.coerceIn(-room, room)
        val box = RectF(-width * zoom / 2, middle - height * zoom / 2, width * zoom / 2, middle + height * zoom / 2)
        val bitmap: Bitmap? = (this as? BitmapImage)?.bitmap
        if (bitmap != null) {
            print.alpha = (strength * 255).roundToInt()
            canvas.drawBitmap(bitmap, null, box, print)
        } else if (strength > .5f) {
            canvas.save()
            canvas.translate(box.left, box.top)
            canvas.scale(zoom, zoom)
            draw(canvas)
            canvas.restore()
        }
    }

    private fun Rect.toPlace() = FoldPlace(left, top, width, height)
}
