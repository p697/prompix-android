package ai.prompix.android.letter

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/*
 * The work as a folded letter in the hand. Nothing here is a prepared animation: every part follows a spring,
 * so a finger can take the sheet at any moment, hold it half folded, and let go in either direction.
 * Distances are in pixels of the window, turns in degrees. No Android type appears, so all of it is tested on the JVM.
 */

/** Where the words' half is folded a second time, as a share of its height. */
internal const val FOLD_CUT = .62f

internal fun unit(value: Float): Float = value.coerceIn(0f, 1f)

/** One value on a spring: stiffness `w` (1/s), damping `z`, and a moment before it sets out. */
internal class FoldSpring(var x: Float = 0f) {
    var v = 0f
    var to = x
    private var w = 14f
    private var z = 1f
    private var late = 0f

    fun aim(to: Float, w: Float = 14f, z: Float = 1f, late: Float = 0f) { this.to = to; this.w = w; this.z = z; this.late = late }
    fun rest(at: Float) { x = at; to = at; v = 0f; late = 0f }

    /** True while there is movement a person could still see. `length` is one unit of the screen in this value's measure. */
    fun step(dt: Float, length: Float): Boolean {
        if (late > 0f) { late -= dt; return true }
        v += ((to - x) * w * w - 2 * z * w * v) * dt
        x += v * dt
        return abs(to - x) > .4f * length || abs(v) > 14f * length
    }
}

/** The window of the picture and what is seen of the page when it lies open, before or after any scrolling. */
internal data class FoldRest(
    val width: Float,
    val height: Float,
    /** The visible part of the picture. */
    val top: Float,
    val bottom: Float,
    /** The picture's middle below the middle of its visible part. */
    val shift: Float,
) {
    val tall get() = bottom - top
    val words get() = height - bottom
    val cut get() = words * FOLD_CUT
}

/** A picture's place on the wall. */
internal data class FoldPlace(val left: Float, val top: Float, val width: Float, val height: Float)

internal class FoldSheet(private val density: Float) {
    var rest = FoldRest(1f, 1f, 0f, 1f, 0f); private set
    /** Middle and bottom edge of the picture, its size, how far each half is folded (0 open, 1 folded), and its crop. */
    val x = FoldSpring(); val y = FoldSpring(); val w = FoldSpring(); val h = FoldSpring()
    val a = FoldSpring(); val b = FoldSpring(); val s = FoldSpring()
    private val lengths = listOf(x, y, w, h, s)
    private val turns = listOf(a, b)

    fun lie(rest: FoldRest) {
        this.rest = rest
        x.rest(rest.width / 2); y.rest(rest.bottom); w.rest(rest.width); h.rest(rest.tall)
        a.rest(0f); b.rest(0f); s.rest(rest.shift)
    }

    /** From the wall: the picture flies to its place and the words fold down from its edge. */
    fun open(from: FoldPlace) {
        x.x = from.left + from.width / 2; y.x = from.top + from.height; w.x = from.width; h.x = from.height
        s.x = 0f; a.x = 1f; b.x = 1f
        settle(first = true)
    }

    /** Back to where the page lies open. */
    fun settle(first: Boolean = false) {
        x.aim(rest.width / 2); y.aim(rest.bottom); w.aim(rest.width); h.aim(rest.tall); s.aim(rest.shift)
        a.aim(0f, 12.4f, 1f, if (first) .03f else 0f)
        b.aim(0f, 9.8f, .8f, if (first) .1f else 0f)
    }

    /** The page has been laid out anew while its sheet is in the air. */
    fun fit(page: FoldRest) {
        if (page == rest) return
        rest = page
        settle()
    }

    /** Folded onto its card; off the lower edge where there is none. With `search`, it stays a moment while its card is looked for. */
    fun close(to: FoldPlace?, search: Boolean = false) {
        s.aim(0f, 15f)
        a.aim(1f, 15f, 1f, if (a.x > .2f) 0f else .05f)
        b.aim(1f, 15.5f)
        if (to != null || !search) head(to)
    }

    /** The card may be found, or move, while the sheet is on its way. */
    fun head(to: FoldPlace?) {
        if (to == null) y.aim(rest.height + h.x + 40 * density, 12f)
        else { x.aim(to.left + to.width / 2, 15f); y.aim(to.top + to.height, 15f); w.aim(to.width, 15f); h.aim(to.height, 15f) }
    }

    /** Android's back gesture: the sheet draws in a little and shows how it is going to fold. `side` is 1 from the left. */
    fun peek(progress: Float, side: Int, drift: Float) {
        val p = unit(progress)
        val k = 1 - .12f * p
        w.aim(rest.width * k, 60f); h.aim(rest.tall * k, 60f); x.aim(rest.width / 2 + side * 22 * density * p, 60f)
        y.aim(rest.bottom * k + rest.height * (1 - k) * .42f + drift * .05f, 60f)
        b.aim(.52f * p.pow(.8f), 60f); a.aim(.2f * p, 60f)
    }

    /** One frame. False when everything lies still. */
    fun step(seconds: Float): Boolean {
        val dt = min(.034f, max(0f, seconds)) / 5
        var going = false
        repeat(5) {
            going = false
            for (length in lengths) going = length.step(dt, density) || going
            for (turn in turns) going = turn.step(dt, .004f) || going
        }
        return going
    }

    val folded: Float get() = unit((a.x + b.x) / 2)
    /** How far the buttons around the page have left it. */
    val away: Float get() = unit(b.x * 1.5f + a.x)
}

/**
 * A flat sheet turned about a horizontal line and seen from `depth` in front of the screen, as the nine numbers of a
 * projective matrix (row by row). Points are given from the middle of the hinge; the result is in window pixels.
 */
internal class Turned {
    val m = FloatArray(9)
    /** The side facing the eye is the printed one. */
    var front = true; private set

    /**
     * @param along position of the sheet's own zero line down from the first hinge and into the screen
     * @param turn degrees from lying flat; positive turns the lower edge away from the eye
     */
    fun set(centre: Float, top: Float, scale: Float, depth: Float, alongY: Float, alongZ: Float, turn: Float, from: Float, length: Float) {
        val q = turn * PI.toFloat() / 180
        val c = cos(q); val s = sin(q)
        // The sheet's coordinate d = y - from; y' = alongY + d*c, z' = -(alongZ + d*s), w = 1 - z'/depth.
        val y0 = alongY - from * c
        val z0 = alongZ - from * s
        val persp1 = s / depth
        val persp2 = 1 + z0 / depth
        m[0] = scale; m[1] = centre * persp1; m[2] = centre * persp2
        m[3] = 0f; m[4] = scale * c + top * persp1; m[5] = scale * y0 + top * persp2
        m[6] = 0f; m[7] = persp1; m[8] = persp2
        front = edge(from + length) >= edge(from)
    }

    /** Where a line of the sheet lies in the window. */
    fun edge(y: Float): Float = (m[4] * y + m[5]) / (m[7] * y + m[8])
    fun across(x: Float, y: Float): Float = (m[0] * x + m[1] * y + m[2]) / (m[7] * y + m[8])
}

/** Light on one panel of the paper. */
internal class PanelLight(sum: Float, turn: Float) {
    private val q = sum * PI.toFloat() / 180
    private val light = -.5f * sin(q) + .78f * cos(q)
    val dark = (-(light - .78f) * .82f).coerceIn(0f, .78f)
    val lit = ((light - .78f) * 1.25f).coerceIn(0f, .2f)
    val dim = ((.78f + light) * .36f).coerceIn(0f, .44f)
    val rim = min(1f, abs(sum) / 40 + abs(turn) / 90)
}

/** Shade the second panel throws on the first. */
internal fun foldCast(b: Float): Float = (sin(unit(b) * PI.toFloat() / 2) * .75f).coerceIn(0f, .75f)
/** The picture leans back a little in the middle of the way. */
internal fun foldLean(a: Float, b: Float): Float = 13 * sin(PI.toFloat() * unit((a + b) / 2))
