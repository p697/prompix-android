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
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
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
import androidx.compose.ui.unit.LayoutDirection
import androidx.core.graphics.createBitmap
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/*
 * How the words of a work come onto its page: all of them, the title too. Every letter keeps the place Compose gave it.
 * The page is set first, unseen; its texts are printed once into one picture of the page, and each letter is a piece of
 * that print until it has landed, so handing over to the real text changes no pixel. The texts themselves never leave
 * the page: accessibility, selection and tests see them whole from the first frame.
 */

internal const val WORD_RATE = 1.45f
private const val MOST_LETTERS = 1500
/** How long a letter takes to its new place when its line is set anew. */
private const val GLIDE = 360f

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
    /** Counts what has happened to its text or its place since; its letters follow once `planned` has caught up. */
    var version = 0
    var seen = 0
    var origin = Offset.Zero
}

/**
 * Where each letter of the words shown first is found in the words that replace them, or -1. A card carries the opening
 * of a prompt on one line and without its marks, so spaces do not count and a few signs may have come in between.
 */
internal fun follow(old: CharSequence, new: CharSequence): IntArray {
    val found = IntArray(old.length) { -1 }
    val from = old.indices.filter { !old[it].isWhitespace() }
    val to = new.indices.asSequence().filter { !new[it].isWhitespace() }.take(from.size + 400).toList()
    fun mark(at: Int) = new[to[at]] in "*_`#>-•"
    fun near(start: Int, at: Int): Boolean {
        var i = start
        var j = at
        val end = min(from.size, start + 6)
        while (i < end && j < to.size) if (old[from[i]] == new[to[j]]) { i++; j++ } else if (mark(j)) j++ else return false
        return i == end
    }
    var i = 0
    var j = 0
    while (i < from.size && j < to.size) {
        if (old[from[i]] == new[to[j]]) { found[from[i]] = to[j]; i++; j++; continue }
        if (mark(j)) { j++; continue }
        j = (j + 1 until min(j + 60, to.size)).firstOrNull { near(i, it) } ?: break
    }
    return found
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
    /** What is seen of the picture's lower edge when the page lies open. */
    val edge: Float
    /** Letters fade above the buttons. */
    val low: Float
    val colours: PictureColours
    /** Where the picture and the paper are in this frame. Asked for while drawing, before either of the two below. */
    fun look()
    /** The paper is still unfolding. */
    val aloft: Boolean
    /** A point of the picture, given as shares of its size, wherever the picture is now. */
    fun onPicture(u: Float, v: Float, to: FloatArray)
    /** A point of the open page, wherever the paper it lies on is now. */
    fun onPaper(x: Float, y: Float, to: FloatArray)
}

/** One letter as the page has set it. */
private class SetLetter(val char: Int, val left: Float, val top: Float, val right: Float, val bottom: Float, val row: Float)

internal class WordFlight(private val density: Density, private val direction: LayoutDirection) {
    private class Letters(
        val seats: List<WordSeat>, val texts: Array<CharSequence>, val seatOf: IntArray, val chars: IntArray, val count: Int, val whole: Boolean,
        val first: Float, val boxes: FloatArray, val plans: Array<LetterPlan>, val colours: IntArray, val print: android.graphics.Bitmap, val printTop: Float,
    ) {
        val places = FloatArray(count * 8)
        val cuts = FloatArray(count * 8)
        val tints = IntArray(count * 4)
        val corners = ShortArray(count * 6)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG).apply { shader = BitmapShader(print, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP) }
        val used = Rect(); val put = RectF()
        /** How far a letter now belongs from where it was printed, how far it was when that changed, and when it did. */
        val moved = FloatArray(count * 2)
        val before = FloatArray(count * 2)
        val since = FloatArray(count) { Float.NEGATIVE_INFINITY }
        /** When a letter that is no longer in the text began to fade. */
        val lost = FloatArray(count) { Float.NaN }
        fun glide(i: Int, now: Float): Float = soft(unit((now - since[i]) / GLIDE))
        fun shift(i: Int, axis: Int, now: Float): Float = before[i * 2 + axis] + (moved[i * 2 + axis] - before[i * 2 + axis]) * glide(i, now)
    }
    private val spot = FloatArray(2)
    private val side = FloatArray(2)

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
    private var released = false
    val busy: Boolean get() = hiding

    /** Before the page is first seen. */
    fun hold() { hiding = true }
    fun hides(seat: WordSeat): Boolean = hiding && !seat.set

    fun add(seat: WordSeat) { seats.add(seat); news() }
    fun remove(seat: WordSeat) { seats.remove(seat) }
    fun add(piece: WordPiece) { pieces.add(piece); news() }
    fun remove(piece: WordPiece) { pieces.remove(piece) }
    fun laid(seat: WordSeat, layout: TextLayoutResult) {
        val same = seat.layout?.let { it.layoutInput.text == layout.layoutInput.text && it.size == layout.size } == true
        seat.layout = layout
        if (hiding && seat.planned && !same) {
            // Other words, or the same ones set anew: the letters that are out or lie already go on from where they are.
            seat.version++
            seat.set = false
        }
        if (!same) news()
    }
    /** The page has been laid out again and the text may have found another place. */
    fun placed(seat: WordSeat, at: LayoutCoordinates) {
        seat.coordinates = at
        if (!hiding || !seat.planned) return
        val root = stage?.root?.takeIf { it.isAttached } ?: return
        if ((root.localPositionOf(at, Offset.Zero) - seat.origin).getDistanceSquared() > 1f) { seat.version++; seat.set = false; news() }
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

    /** Prints the words at once and lets them go after `release`. Returns when all have landed and none is expected. */
    suspend fun run(release: suspend () -> Unit = {}) {
        if (!hiding) return
        val scale = currentCoroutineContext()[MotionDurationScale]?.scaleFactor ?: 1f
        if (scale == 0f) { finish(); return }
        flying = true
        changed = true
        released = false
        coroutineScope {
            val gate = launch { release(); released = true; news.trySend(Unit) }
            var setting = false
            var last = 0L
            while (hiding) {
                if (changed && !setting) {
                    changed = false
                    setting = true
                    launch { try { plan() } finally { setting = false; news.trySend(Unit) } }
                }
                val moving = released && (clock < end || pieces.any { !it.at.isNaN() && clock < it.at + 260 })
                if (moving) withFrameNanos { now ->
                    if (last != 0L) clock += min(50f, (now - last) / 1e6f) * WORD_RATE / scale
                    last = now
                    settle()
                } else {
                    last = 0L
                    if (released && !setting && !changed && !expecting) finish() else news.receive()
                }
            }
            gate.cancel()
        }
    }
    private fun settle() {
        for (batch in batches) for (seat in batch.seats) if (!seat.set && seat.version == seat.seen && clock >= seat.landsAt) seat.set = true
    }
    private val end: Float get() = batches.maxOfOrNull { it.seats.maxOf(WordSeat::landsAt) } ?: 0f

    /** What has to be known of a text before its letters can be found away from the main thread. */
    private class Setting(val seat: WordSeat, val layout: TextLayoutResult, val at: Offset, val version: Int, val fresh: Boolean)

    /** Prints the texts that have come, and gives each of their letters its way. */
    private suspend fun plan() {
        // Let the texts that have just been composed be laid out.
        withFrameNanos { }
        val stage = stage ?: return
        val root = stage.root?.takeIf { it.isAttached } ?: return
        val low = stage.low
        val edge = stage.edge
        val settings = ArrayList<Setting>()
        for (seat in seats) {
            if (seat.planned && seat.version == seat.seen) continue
            val layout = seat.layout ?: continue
            val at = root.localPositionOf(seat.coordinates?.takeIf { it.isAttached } ?: continue, Offset.Zero)
            // Words below the buttons or above the page are not seen to come.
            val out = at.y >= low || at.y + layout.size.height <= edge
            if (out) seat.set = true
            else settings += Setting(seat, layout, at, seat.version, !seat.planned)
            seat.planned = true
            seat.origin = at
            if (out) seat.seen = seat.version
        }
        settings.sortWith(compareBy({ it.at.y }, { it.at.x }))
        if (settings.isNotEmpty()) letters(settings, edge, low, stage.width, stage.colours)
        // Signs come with the letters nearest to them.
        val batch = batches.lastOrNull()
        for (piece in pieces) {
            if (!piece.at.isNaN()) continue
            val place = piece.coordinates?.takeIf { it.isAttached && root.isAttached } ?: continue
            val middle = root.localPositionOf(place, Offset(place.size.width / 2f, place.size.height / 2f))
            piece.at = batch?.nearest(middle) ?: clock
        }
    }

    private fun Setting.letters(edge: Float, low: Float, width: Float): List<SetLetter> = buildList {
        for (row in 0 until layout.lineCount) {
            val top = at.y + layout.getLineTop(row)
            val bottom = at.y + layout.getLineBottom(row)
            if (top >= low) break
            if (bottom <= edge) continue
            val from = layout.getLineStart(row)
            val to = layout.getLineEnd(row, visibleEnd = true)
            if (to <= from) continue
            val found = layout.multiParagraph.fillBoundingBoxes(TextRange(from, to), FloatArray((to - from) * 4), 0)
            for (i in from until to) {
                if (layout.layoutInput.text[i].isWhitespace()) continue
                val k = (i - from) * 4
                val left = at.x + min(found[k], found[k + 2])
                // The mark that stands for cut words belongs to the last letter before it.
                val right = at.x + if (i == to - 1) max(max(found[k], found[k + 2]), layout.getLineRight(row)) else max(found[k], found[k + 2])
                if (right - left < .5f || right <= 0 || left >= width) continue
                add(SetLetter(i, left, top, right, bottom, top))
            }
        }
    }

    /** Where the letters of a text that is out already belong now. */
    private class Move(val batch: Letters, val letters: IntArray, val chars: IntArray, val places: FloatArray, val seat: Int, val text: CharSequence)

    private suspend fun letters(settings: List<Setting>, edge: Float, low: Float, width: Float, picture: PictureColours) {
        val out = batches
        val moves = ArrayList<Move>()
        val whole = out.isEmpty() && tail == 0f
        val starts = if (whole || clock > tail) clock else tail
        val fresh = withContext(Dispatchers.Default) {
            val new = ArrayList<Pair<Int, SetLetter>>()
            for ((index, setting) in settings.withIndex()) {
                val all = setting.letters(edge, low, width)
                if (setting.fresh) { all.mapTo(new) { index to it }; continue }
                val open = all.associateByTo(HashMap()) { it.char }
                for (batch in out) {
                    val seat = batch.seats.indexOf(setting.seat)
                    if (seat < 0) continue
                    val text = setting.layout.layoutInput.text
                    val found = follow(batch.texts[seat], text)
                    val own = (0 until batch.count).filter { batch.seatOf[it] == seat && batch.lost[it].isNaN() }
                    val places = FloatArray(own.size * 2)
                    val chars = IntArray(own.size) { n ->
                        val i = own[n]
                        val char = found[batch.chars[i]]
                        val letter = open.remove(char)
                        if (letter == null) -1 else {
                            places[n * 2] = letter.left - batch.boxes[i * 4]
                            places[n * 2 + 1] = letter.top - batch.boxes[i * 4 + 1]
                            char
                        }
                    }
                    moves += Move(batch, own.toIntArray(), chars, places, seat, text)
                }
                all.filter { it.char in open }.mapTo(new) { index to it }
            }
            if (new.isEmpty()) null else print(settings, new.take(MOST_LETTERS), whole, starts, edge, low, width, picture)
        }
        if (!hiding) return
        val now = clock
        for (move in moves) {
            val batch = move.batch
            batch.texts[move.seat] = move.text
            for ((n, i) in move.letters.withIndex()) {
                if (move.chars[n] < 0) { batch.lost[i] = now; continue }
                batch.chars[i] = move.chars[n]
                val x = move.places[n * 2]; val y = move.places[n * 2 + 1]
                if (abs(x - batch.moved[i * 2]) + abs(y - batch.moved[i * 2 + 1]) < .5f) continue
                val fromX = batch.shift(i, 0, now); val fromY = batch.shift(i, 1, now)
                batch.before[i * 2] = fromX; batch.before[i * 2 + 1] = fromY
                batch.moved[i * 2] = x; batch.moved[i * 2 + 1] = y
                batch.since[i] = now
                batch.seats[move.seat].landsAt = max(batch.seats[move.seat].landsAt, now + GLIDE)
            }
        }
        if (fresh != null) {
            for (i in 0 until fresh.count) {
                val seat = fresh.seats[fresh.seatOf[i]]
                seat.landsAt = max(seat.landsAt, fresh.plans[i].at + fresh.plans[i].lasts)
                tail = max(tail, fresh.plans[i].at)
            }
            batches = batches + fresh
        }
        for (setting in settings) {
            val seat = setting.seat
            if (seat.version == setting.version) seat.seen = setting.version
            if (batches.none { seat in it.seats }) seat.set = true
        }
        settle()
    }

    /** Off the main thread: the page has other things to do while its paper unfolds. Nothing draws these texts until they have landed. */
    private fun print(settings: List<Setting>, letters: List<Pair<Int, SetLetter>>, whole: Boolean, starts: Float, edge: Float, low: Float, width: Float,
                      picture: PictureColours): Letters {
        val tall = max(1, (low - edge).roundToInt())
        val bitmap = createBitmap(max(1, width.roundToInt()), tall)
        val printed = letters.mapTo(HashSet()) { it.first }
        CanvasDrawScope().draw(density, direction, androidx.compose.ui.graphics.Canvas(bitmap.asImageBitmap()), Size(width, tall.toFloat())) {
            for (index in printed) settings[index].let { drawText(it.layout, topLeft = Offset(it.at.x, it.at.y - edge)) }
        }
        bitmap.prepareToDraw()
        val count = letters.size
        val boxes = FloatArray(count * 4)
        val lines = IntArray(count)
        val step = 9 * density.density
        var line = -1
        var last = Float.NEGATIVE_INFINITY
        for ((i, value) in letters.withIndex()) {
            val letter = value.second
            if (abs(letter.row - last) > step) { line++; last = letter.row }
            lines[i] = line
            boxes[i * 4] = letter.left; boxes[i * 4 + 1] = letter.top; boxes[i * 4 + 2] = letter.right; boxes[i * 4 + 3] = letter.bottom
        }
        val left = letters.minOf { it.second.left }
        val wide = max(1f, letters.maxOf { it.second.right } - left)
        val large = 34 * density.density
        val colours = IntArray(count)
        val plans = Array(count) { i ->
            val plan = planLetter(++order, (boxes[i * 4] - left) / wide, lines[i], max(0, line), whole, boxes[i * 4 + 3] - boxes[i * 4 + 1] > large)
            colours[i] = departure(picture.at(plan.reachU, plan.reachV))
            plan.copy(at = plan.at + starts)
        }
        return Letters(settings.map { it.seat }, Array(settings.size) { settings[it].layout.layoutInput.text }, IntArray(count) { letters[it].first },
            IntArray(count) { letters[it].second.char }, count, whole, boxes[1], boxes, plans, colours, bitmap, edge)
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
        stage.look()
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
            val cutX = (left + right) / 2; val cutY = (top + bottom) / 2
            val restX = cutX + shift(i, 0, now); val restY = cutY + shift(i, 1, now)
            val halfW = (right - left) / 2; val halfH = (bottom - top) / 2
            // Picture and paper may both still be moving: a letter heads for where its place on the paper is in this frame.
            stage.onPaper(restX, restY, spot)
            val toX = spot[0]; val toY = spot[1]
            var wide = 1f; var tall = 1f
            if (stage.aloft) {
                stage.onPaper(restX + halfW, restY, side); wide += ((side[0] - toX) / halfW - 1) * e
                stage.onPaper(restX, restY + halfH, side); tall += ((side[1] - toY) / halfH - 1) * e
            }
            stage.onPicture(plan.reachU, plan.reachV, spot)
            val x = spot[0] + (toX - spot[0]) * e
            val y = spot[1] + (toY - spot[1]) * e + sin(PI.toFloat() * e) * plan.bend * unit
            var strength = unit(p * 5) * (1 + (unit((stage.low - restY) / (36 * unit)) - 1) * e)
            // Later words pass over the ones being read as hardly more than a breath.
            if (!whole && abs(y - toY) > 26 * unit && y > stage.edge && y < first + 8 * unit) strength *= .1f
            if (!lost[i].isNaN()) strength *= 1 - unit((now - lost[i]) / 260)
            if (strength <= .004f) continue
            val grow = plan.swell + (1 - plan.swell) * e
            val turn = plan.turn * (1 - e)
            val c = cos(turn) * grow; val s = sin(turn) * grow
            // The print is tinted: from the picture's colour to its own.
            val tint = mix(colours[i], 0xFFFFFF, unit(e * 1.6f - .52f)) or ((unit(strength) * 255).roundToInt() shl 24)
            if (!meshes) { single(canvas, i, x, y, turn, grow, tint); continue }
            val v = n * 8
            for (corner in 0..3) {
                val dx = if (corner == 0 || corner == 3) -halfW else halfW
                val dy = if (corner < 2) -halfH else halfH
                places[v + corner * 2] = x + (dx * c - dy * s) * wide
                places[v + corner * 2 + 1] = y + (dx * s + dy * c) * tall
                cuts[v + corner * 2] = cutX + dx
                cuts[v + corner * 2 + 1] = cutY + dy - printTop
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
    Text(text, modifier.onGloballyPositioned { words.placed(seat, it) }.drawWithContent { if (!words.hides(seat)) drawContent() },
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
