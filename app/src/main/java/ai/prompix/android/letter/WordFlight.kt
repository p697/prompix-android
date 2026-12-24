package ai.prompix.android.letter

import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.LightingColorFilter
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.os.Build
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsContext
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.launch

/*
 * How the words of a work come onto its page: all of them, the title too. Every letter keeps the place Compose gave it.
 * The page is set first, unseen; its texts are printed once into one picture of the page, and each letter is a piece of
 * that print until it has landed, so handing over to the real text changes no pixel. The texts themselves never leave
 * the page: accessibility, selection and tests see them whole from the first frame.
 */

internal const val WORD_RATE = 1.45f
private const val MOST_LETTERS = 1500

/** Always the same scatter for the same letter. */
internal fun scatter(n: Float): Float {
    val x = sin(n * 127.1 + 11.7) * 43758.5453
    return (x - floor(x)).toFloat()
}
private fun soft(p: Float): Float = if (p < .5f) 4 * p * p * p else 1 - (-2 * p + 2).pow(3) / 2
private fun landing(p: Float): Float = 1 - (1 - p).pow(3)
internal fun wordEase(p: Float): Float = soft(p) * .55f + landing(p) * .45f

/** One letter's way from the picture to its place, in milliseconds of the flight's own clock. */
internal data class LetterPlan(val reachU: Float, val reachV: Float, val at: Float, val lasts: Float, val swell: Float, val bend: Float, val turn: Float)

/**
 * @param order position of the letter in reading order
 * @param across 0..1 along its line
 * @param row its line counted from the first of these letters, `rows` the last line's number
 * @param whole the page's first words: the lowest lines go first, so that none flies over words that already lie
 */
internal fun planLetter(order: Int, across: Float, row: Int, rows: Int, whole: Boolean, large: Boolean): LetterPlan {
    val n = scatter(order.toFloat())
    val m = scatter(order * 3.7f)
    // A long prompt takes no longer than a short one: its lines only follow closer.
    val pace = min(1f, 9f / max(1, rows))
    val line = (if (whole) rows - row else row) * pace
    return LetterPlan(
        reachU = (across + (n - .5f) * .16f).coerceIn(.02f, .98f), reachV = .62f + .36f * m,
        at = line * 36 + across * 110 + n * 70, lasts = 500 + 90 * m, swell = if (large) .7f else 1.45f,
        bend = if (whole) ((m - .5f) * 34 - 10) * .4f else 0f, turn = (m - .5f) * .9f,
    )
}

/** The colour a letter leaves in: near the picture's own, but never lost against the ground. */
internal fun departure(rgb: Int): Int {
    val brightest = max(rgb shr 16 and 255, max(rgb shr 8 and 255, rgb and 255))
    return when {
        brightest < 120 -> mix(rgb, 0xFFFFFF, (160 - brightest) / 200f)
        brightest > 185 -> mix(rgb, 0, .5f)
        else -> rgb
    }
}

internal class WordSeat {
    var layout: TextLayoutResult? = null
    var coordinates: LayoutCoordinates? = null
    /** Its letters all lie: the real text is drawn again. */
    var set by mutableStateOf(false)
    var planned = false
    var landsAt = 0f
}

/** A sign or button among the words. It comes when the words around it land. */
internal class WordPiece {
    var coordinates: LayoutCoordinates? = null
    var at by mutableFloatStateOf(Float.NaN)
}

/** What the page tells the letters about itself, in pixels of the page. */
internal interface WordStage {
    val root: LayoutCoordinates?
    val width: Float
    /** Where the open picture lies, though it may still be on its way, and what is seen of its lower edge. */
    val pictureTop: Float
    val pictureHeight: Float
    val edge: Float
    /** Letters fade above the buttons. */
    val low: Float
    val colours: PictureColours
}

internal class WordFlight(private val graphics: GraphicsContext, private val density: Density, private val direction: LayoutDirection) {
    private class Letters(
        val seats: List<WordSeat>, val seatOf: IntArray, val count: Int, val whole: Boolean, val first: Float,
        val boxes: FloatArray, val plans: Array<LetterPlan>, val leaves: FloatArray, val colours: IntArray, val print: android.graphics.Bitmap, val printTop: Float,
    ) {
        val places = FloatArray(count * 8)
        val cuts = FloatArray(count * 8)
        val tints = IntArray(count * 4)
        val corners = ShortArray(count * 6)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG).apply { shader = BitmapShader(print, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP) }
        val used = Rect(); val put = RectF()
    }

    var stage: WordStage? = null
    private val seats = ArrayList<WordSeat>()
    private val pieces = ArrayList<WordPiece>()
    private var batches = emptyList<Letters>()
    private var clock by mutableFloatStateOf(0f)
    private var tail = 0f
    private var order = 0
    /** Words that are not set yet are unseen. */
    private var hiding by mutableStateOf(false)
    private var flying = false
    private var changed = false
    private val news = Channel<Unit>(Channel.CONFLATED)
    /** More words are on their way from the network. */
    var expecting = false
        set(value) { if (field != value) { field = value; news.trySend(Unit) } }
    val busy: Boolean get() = hiding

    /** Before the page is first seen. */
    fun hold() { hiding = true }
    fun hides(seat: WordSeat): Boolean = hiding && !seat.set

    fun add(seat: WordSeat) { seats.add(seat); news() }
    fun remove(seat: WordSeat) { seats.remove(seat) }
    fun add(piece: WordPiece) { pieces.add(piece); news() }
    fun remove(piece: WordPiece) { pieces.remove(piece) }
    fun laid(seat: WordSeat, layout: TextLayoutResult) {
        // A line that breaks elsewhere while its letters are on the way takes its place at once.
        if (seat.planned && !seat.set && seat.layout != null && seat.layout?.layoutInput?.text != layout.layoutInput.text) seat.set = true
        seat.layout = layout
        news()
    }
    private fun news() { if (hiding) { changed = true; news.trySend(Unit) } }

    /** Everything stands in its place: for a touch, a key, or a page that is being taken away. */
    fun finish() {
        if (!hiding) return
        hiding = false
        flying = false
        batches = emptyList()
        news.trySend(Unit)
    }

    fun opacity(piece: WordPiece): Float = if (!hiding) 1f else if (piece.at.isNaN()) 0f else unit((clock - piece.at) / 260)

    /** Lets the words go. Returns when all have landed and none is expected. */
    suspend fun run() {
        if (!hiding) return
        val scale = currentCoroutineContext()[MotionDurationScale]?.scaleFactor ?: 1f
        if (scale == 0f) { finish(); return }
        flying = true
        changed = true
        coroutineScope {
            var setting = false
            var last = 0L
            while (hiding) {
                if (changed && !setting) {
                    changed = false
                    setting = true
                    launch { try { plan() } finally { setting = false; news.trySend(Unit) } }
                }
                val moving = clock < end || pieces.any { !it.at.isNaN() && clock < it.at + 260 }
                if (moving) withFrameNanos { now ->
                    if (last != 0L) clock += min(160f, (now - last) / 1e6f) * WORD_RATE / scale
                    last = now
                    for (batch in batches) for (seat in batch.seats) if (!seat.set && clock >= seat.landsAt) seat.set = true
                    if (batches.isNotEmpty() && clock >= end) batches = emptyList()
                } else {
                    last = 0L
                    if (!setting && !changed && !expecting) finish() else news.receive()
                }
            }
        }
    }
    private val end: Float get() = batches.maxOfOrNull { it.seats.maxOf(WordSeat::landsAt) } ?: 0f

    /** Prints the texts that have come, and gives each of their letters its way. */
    private suspend fun plan() {
        // Let the texts that have just been composed be laid out.
        withFrameNanos { }
        val stage = stage ?: return
        val root = stage.root?.takeIf { it.isAttached } ?: return
        val fresh = seats.filter { !it.planned && it.layout != null && it.coordinates?.isAttached == true }
            .map { it to root.localPositionOf(it.coordinates!!, Offset.Zero) }.sortedWith(compareBy({ it.second.y }, { it.second.x }))
        for ((seat, at) in fresh) {
            seat.planned = true
            // Words below the buttons or above the page are not seen to come.
            if (at.y >= stage.low || at.y + seat.layout!!.size.height <= stage.edge) seat.set = true
        }
        val seen = fresh.filter { !it.first.set }
        if (seen.isNotEmpty()) letters(seen, stage)
        // Signs come with the letters nearest to them.
        val batch = batches.lastOrNull()
        for (piece in pieces) {
            if (!piece.at.isNaN()) continue
            val place = piece.coordinates?.takeIf { it.isAttached } ?: continue
            val middle = root.localPositionOf(place, Offset(place.size.width / 2f, place.size.height / 2f))
            piece.at = batch?.nearest(middle) ?: clock
        }
    }

    private suspend fun letters(seen: List<Pair<WordSeat, Offset>>, stage: WordStage) {
        val top = stage.edge
        val tall = (stage.low - top).roundToInt()
        if (tall <= 0) { seen.forEach { it.first.set = true }; return }
        val layer = graphics.createGraphicsLayer()
        val print = try {
            layer.record(density, direction, IntSize(stage.width.roundToInt(), tall)) {
                for ((seat, at) in seen) drawText(seat.layout!!, topLeft = Offset(at.x, at.y - top))
            }
            layer.toImageBitmap().asAndroidBitmap()
        } finally { graphics.releaseGraphicsLayer(layer) }
        if (!hiding) return

        val whole = batches.isEmpty() && tail == 0f
        val boxes = ArrayList<Float>(); val lines = ArrayList<Int>(); val seatOf = ArrayList<Int>()
        var line = -1
        var last = Float.NEGATIVE_INFINITY
        val step = with(density) { 9 * density }
        seats@ for ((index, value) in seen.withIndex()) {
            val (seat, at) = value
            val layout = seat.layout!!
            for (row in 0 until layout.lineCount) {
                val rowTop = at.y + layout.getLineTop(row)
                if (rowTop >= stage.low) break
                if (at.y + layout.getLineBottom(row) <= top) continue
                if (abs(rowTop - last) > step) { line++; last = rowTop }
                val from = layout.getLineStart(row)
                val to = layout.getLineEnd(row, visibleEnd = true)
                if (to <= from) continue
                val found = layout.multiParagraph.fillBoundingBoxes(TextRange(from, to), FloatArray((to - from) * 4), 0)
                for (i in from until to) {
                    if (layout.layoutInput.text[i].isWhitespace()) continue
                    val k = (i - from) * 4
                    val left = min(found[k], found[k + 2])
                    // The mark that stands for cut words belongs to the last letter before it.
                    val right = if (i == to - 1) max(max(found[k], found[k + 2]), layout.getLineRight(row)) else max(found[k], found[k + 2])
                    if (right - left < .5f || at.x + right <= 0 || at.x + left >= stage.width) continue
                    boxes += at.x + left; boxes += rowTop; boxes += at.x + right; boxes += at.y + layout.getLineBottom(row)
                    lines += line; seatOf += index
                    if (lines.size == MOST_LETTERS) break@seats
                }
            }
        }
        val count = lines.size
        val left = (0 until count).minOfOrNull { boxes[it * 4] } ?: 0f
        val wide = max(1f, ((0 until count).maxOfOrNull { boxes[it * 4 + 2] } ?: 1f) - left)
        val large = 34 * density.density
        val rows = lines.lastOrNull() ?: 0
        val starts = if (whole) clock else max(clock, tail)
        val leaves = FloatArray(count * 2)
        val colours = IntArray(count)
        val plans = Array(count) { i ->
            val plan = planLetter(++order, (boxes[i * 4] - left) / wide, lines[i], rows, whole, boxes[i * 4 + 3] - boxes[i * 4 + 1] > large)
            leaves[i * 2] = plan.reachU * stage.width
            leaves[i * 2 + 1] = stage.pictureTop + plan.reachV * stage.pictureHeight
            colours[i] = departure(stage.colours.at(plan.reachU, plan.reachV))
            plan.copy(at = plan.at + starts)
        }
        seen.forEach { it.first.landsAt = starts }
        for (i in 0 until count) {
            val seat = seen[seatOf[i]].first
            seat.landsAt = max(seat.landsAt, plans[i].at + plans[i].lasts)
            tail = max(tail, plans[i].at)
        }
        batches = batches + Letters(seen.map { it.first }, seatOf.toIntArray(), count, whole, boxes.getOrElse(1) { top }, boxes.toFloatArray(), plans, leaves, colours, print, top)
    }

    private fun Letters.nearest(point: Offset): Float {
        var best = Float.MAX_VALUE
        var at = clock
        for (i in 0 until count) {
            val far = abs((boxes[i * 4 + 1] + boxes[i * 4 + 3]) / 2 - point.y) * 6 + abs(boxes[i * 4] - point.x)
            if (far < best) { best = far; at = plans[i].at + plans[i].lasts * .7f }
        }
        return at
    }

    fun DrawScope.drawLetters() {
        val now = clock
        if (!hiding || !flying) return
        val stage = stage ?: return
        drawIntoCanvas { holder -> for (batch in batches) batch.draw(holder.nativeCanvas, now, stage) }
    }

    private fun Letters.draw(canvas: Canvas, now: Float, stage: WordStage) {
        val unit = density.density
        var n = 0
        val meshes = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
        for (i in 0 until count) {
            if (seats[seatOf[i]].set) continue
            val plan = plans[i]
            val p = unit((now - plan.at) / plan.lasts)
            if (p <= 0f) continue
            val left = boxes[i * 4]; val top = boxes[i * 4 + 1]; val right = boxes[i * 4 + 2]; val bottom = boxes[i * 4 + 3]
            val e = wordEase(p)
            val restX = (left + right) / 2; val restY = (top + bottom) / 2
            val x = leaves[i * 2] + (restX - leaves[i * 2]) * e
            val y = leaves[i * 2 + 1] + (restY - leaves[i * 2 + 1]) * e + sin(PI.toFloat() * e) * plan.bend * unit
            var strength = unit(p * 5) * (1 + (unit((stage.low - restY) / (36 * unit)) - 1) * e)
            // Later words pass over the ones being read as hardly more than a breath.
            if (!whole && abs(y - restY) > 26 * unit && y > stage.edge && y < first + 8 * unit) strength *= .1f
            if (strength <= .004f) continue
            val grow = plan.swell + (1 - plan.swell) * e
            val turn = plan.turn * (1 - e)
            val c = cos(turn) * grow; val s = sin(turn) * grow
            val halfW = (right - left) / 2; val halfH = (bottom - top) / 2
            // The print is tinted: from the picture's colour to its own.
            val tint = mix(colours[i], 0xFFFFFF, unit(e * 1.6f - .52f)) or ((unit(strength) * 255).roundToInt() shl 24)
            if (!meshes) { single(canvas, i, x, y, turn, grow, tint); continue }
            val v = n * 8
            for (corner in 0..3) {
                val dx = if (corner == 0 || corner == 3) -halfW else halfW
                val dy = if (corner < 2) -halfH else halfH
                places[v + corner * 2] = x + dx * c - dy * s
                places[v + corner * 2 + 1] = y + dx * s + dy * c
                cuts[v + corner * 2] = restX + dx
                cuts[v + corner * 2 + 1] = restY + dy - printTop
                tints[n * 4 + corner] = tint
            }
            val k = (n * 4).toShort()
            val o = n * 6
            corners[o] = k; corners[o + 1] = (k + 1).toShort(); corners[o + 2] = (k + 2).toShort()
            corners[o + 3] = k; corners[o + 4] = (k + 2).toShort(); corners[o + 5] = (k + 3).toShort()
            n++
        }
        if (n > 0) canvas.drawVertices(Canvas.VertexMode.TRIANGLES, n * 8, places, 0, cuts, 0, tints, 0, corners, 0, n * 6, paint)
    }

    /** Before Android 10 a window cannot draw many tinted pieces at once. */
    private fun Letters.single(canvas: Canvas, i: Int, x: Float, y: Float, turn: Float, grow: Float, tint: Int) {
        used.set(boxes[i * 4].toInt(), (boxes[i * 4 + 1] - printTop).toInt(), boxes[i * 4 + 2].roundToInt(), (boxes[i * 4 + 3] - printTop).roundToInt())
        put.set(-used.width() / 2f, -used.height() / 2f, used.width() / 2f, used.height() / 2f)
        val count = canvas.save()
        canvas.translate(x, y); canvas.rotate(turn * 180 / PI.toFloat()); canvas.scale(grow, grow)
        paint.shader = null
        paint.colorFilter = LightingColorFilter(tint and 0xFFFFFF, 0)
        paint.alpha = tint ushr 24
        canvas.drawBitmap(print, used, put, paint)
        canvas.restoreToCount(count)
    }
}

internal val LocalWordFlight = staticCompositionLocalOf<WordFlight?> { null }

/** Text of a work's page. It is laid out, read aloud and selected as any text; only its first appearance is the flight's. */
@Composable
internal fun PageText(text: AnnotatedString, modifier: Modifier = Modifier, color: Color = Color.Unspecified, style: TextStyle = LocalTextStyle.current,
                      fontFamily: FontFamily? = null, fontWeight: FontWeight? = null, textAlign: TextAlign? = null,
                      maxLines: Int = Int.MAX_VALUE, overflow: TextOverflow = TextOverflow.Clip, onTextLayout: (TextLayoutResult) -> Unit = {}) {
    val words = LocalWordFlight.current
    if (words == null) {
        Text(text, modifier, color = color, style = style, fontFamily = fontFamily, fontWeight = fontWeight, textAlign = textAlign,
            maxLines = maxLines, overflow = overflow, onTextLayout = onTextLayout)
        return
    }
    val seat = remember(words) { WordSeat() }
    DisposableEffect(words, seat) { words.add(seat); onDispose { words.remove(seat) } }
    // Innermost, so that the seat is the text's own box and no padding around it.
    Text(text, modifier.onGloballyPositioned { seat.coordinates = it }.drawWithContent { if (!words.hides(seat)) drawContent() },
        color = color, style = style, fontFamily = fontFamily, fontWeight = fontWeight, textAlign = textAlign,
        maxLines = maxLines, overflow = overflow, onTextLayout = { words.laid(seat, it); onTextLayout(it) })
}

@Composable
internal fun PageText(text: String, modifier: Modifier = Modifier, color: Color = Color.Unspecified, style: TextStyle = LocalTextStyle.current,
                      fontFamily: FontFamily? = null, fontWeight: FontWeight? = null, textAlign: TextAlign? = null,
                      maxLines: Int = Int.MAX_VALUE, overflow: TextOverflow = TextOverflow.Clip) =
    PageText(AnnotatedString(text), modifier, color, style, fontFamily, fontWeight, textAlign, maxLines, overflow)

/** A sign, button or bar among the words of a page. */
@Composable
internal fun Modifier.pagePiece(grows: Boolean = false): Modifier {
    val words = LocalWordFlight.current ?: return this
    val piece = remember(words) { WordPiece() }
    DisposableEffect(words, piece) { words.add(piece); onDispose { words.remove(piece) } }
    return onGloballyPositioned { piece.coordinates = it }.graphicsLayer {
        val p = words.opacity(piece)
        alpha = p
        if (grows && p < 1f) { val s = .72f + .28f * wordEase(p); scaleX = s; scaleY = s }
    }
}
