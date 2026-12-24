package ai.prompix.android.letter

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import ai.prompix.android.R
import kotlin.math.exp
import kotlin.math.roundToInt

private const val INK = 0xFF000000.toInt()
private const val WHITE = 0xFFFFFFFF.toInt()

internal fun alpha(value: Float, rgb: Int = 0): Int = (unit(value) * 255).roundToInt() shl 24 or (rgb and 0xFFFFFF)

/** The paper itself: its grain, the mark of the second fold, and the light and shade on a sheet that is being folded. */
internal class PaperInk(grain: Bitmap, crease: Bitmap, private val density: Float) {
    private val grainTile = BitmapShader(grain, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
    private val grainPaint = Paint(Paint.FILTER_BITMAP_FLAG).apply { shader = grainTile }
    private val grainScale = 128 * density / grain.width
    private val creaseTile = BitmapShader(crease, Shader.TileMode.REPEAT, Shader.TileMode.CLAMP)
    private val creasePaint = Paint(Paint.FILTER_BITMAP_FLAG).apply { shader = creaseTile }
    private val creaseScale = 512 * density / crease.width
    private val matrix = Matrix()
    private val fill = Paint()
    private val shade = Paint(Paint.FILTER_BITMAP_FLAG)
    private val area = RectF()

    // Every gradient runs over one unit and is stretched to the panel it falls on.
    private fun ramp(colours: IntArray, stops: FloatArray) = LinearGradient(0f, 0f, 0f, 1f, colours, stops, Shader.TileMode.CLAMP)
    private val dark = ramp(intArrayOf(INK, alpha(.82f), alpha(.66f), alpha(.74f)), floatArrayOf(0f, .12f, .6f, 1f))
    private val lit = ramp(intArrayOf(alpha(.55f, WHITE), WHITE, alpha(.7f, WHITE)), floatArrayOf(0f, .4f, 1f))
    private val cast = ramp(intArrayOf(0, alpha(.34f), alpha(.8f)), floatArrayOf(0f, .55f, 1f))
    private val sheen = ramp(intArrayOf(alpha(.17f, WHITE), alpha(.04f, WHITE), alpha(.03f), alpha(.13f), alpha(.4f, WHITE)),
        floatArrayOf(0f, .5f, .8f, .99f, 1f))
    private val fold = ramp(intArrayOf(0, alpha(.05f), alpha(.2f), alpha(.12f, WHITE), alpha(.03f, WHITE), alpha(0f, WHITE)),
        floatArrayOf(0f, .3f, .49f, .51f, .62f, 1f))
    private val overhang = ramp(intArrayOf(alpha(.3f), alpha(.1f), 0), floatArrayOf(0f, .3f, 1f))

    private val fall: Bitmap by lazy(LazyThreadSafetyMode.NONE) { softBox() }

    private fun gradient(canvas: Canvas, shader: Shader, strength: Float, left: Float, top: Float, right: Float, bottom: Float) {
        if (strength <= .004f || bottom <= top) return
        matrix.setScale(1f, bottom - top); matrix.postTranslate(0f, top)
        shader.setLocalMatrix(matrix)
        shade.shader = shader
        shade.alpha = (unit(strength) * 255).roundToInt()
        canvas.drawRect(left, top, right, bottom, shade)
        shade.shader = null
        shade.alpha = 255
    }

    /** `shift` moves the grain with the page. */
    fun grain(canvas: Canvas, left: Float, top: Float, right: Float, bottom: Float, shift: Float) {
        matrix.setScale(grainScale, grainScale); matrix.postTranslate(0f, shift)
        grainTile.setLocalMatrix(matrix)
        canvas.drawRect(left, top, right, bottom, grainPaint)
    }

    fun crease(canvas: Canvas, width: Float, middle: Float) {
        gradient(canvas, fold, 1f, 0f, middle - 22 * density, width, middle + 22 * density)
        val half = 4 * density
        matrix.setScale(creaseScale, creaseScale); matrix.postTranslate(0f, middle - half)
        creaseTile.setLocalMatrix(matrix)
        canvas.drawRect(0f, middle - half, width, middle + half, creasePaint)
    }

    /** The picture lies on the words' half and throws a narrow shadow on it. */
    fun overhang(canvas: Canvas, strength: Float, left: Float, right: Float, top: Float) =
        gradient(canvas, overhang, strength, left, top, right, top + 30 * density)

    fun dark(canvas: Canvas, strength: Float, left: Float, top: Float, right: Float, bottom: Float) =
        gradient(canvas, dark, strength, left, top, right, bottom)
    fun lit(canvas: Canvas, strength: Float, left: Float, top: Float, right: Float, bottom: Float) =
        gradient(canvas, lit, strength, left, top, right, bottom)
    fun cast(canvas: Canvas, strength: Float, left: Float, top: Float, right: Float, bottom: Float) =
        gradient(canvas, cast, strength, left, top, right, bottom)
    fun sheen(canvas: Canvas, strength: Float, left: Float, top: Float, right: Float, bottom: Float) =
        gradient(canvas, sheen, strength, left, top, right, bottom)

    /** The cut edges of the paper catch the light; `end` is the free edge. */
    fun rims(canvas: Canvas, strength: Float, left: Float, top: Float, right: Float, bottom: Float, end: Boolean, back: Boolean) {
        if (strength <= .004f) return
        val side = 1.5f * density
        fill.color = alpha(.3f * strength, WHITE)
        canvas.drawRect(left, top, left + side, bottom, fill)
        canvas.drawRect(right - side, top, right, bottom, fill)
        if (end) {
            fill.color = alpha((if (back) 1f else .62f) * strength, WHITE)
            canvas.drawRect(left, bottom - 2 * density, right, bottom, fill)
        }
    }

    fun colour(canvas: Canvas, argb: Int, left: Float, top: Float, right: Float, bottom: Float) {
        fill.color = argb
        canvas.drawRect(left, top, right, bottom, fill)
    }

    /** A soft shadow under the whole picture. */
    fun fall(canvas: Canvas, strength: Float, left: Float, top: Float, width: Float, height: Float, scale: Float) {
        if (strength <= .004f) return
        val reach = 90 * density * scale
        val down = 30 * density * scale
        area.set(left - reach, top - reach + down, left + width + reach, top + height + reach + down)
        shade.alpha = (unit(strength) * 255).roundToInt()
        canvas.drawBitmap(fall, null, area, shade)
        shade.alpha = 255
    }

    /** A blurred box, printed once and stretched. Its solid middle is two thirds of the side. */
    private fun softBox(): Bitmap {
        val side = 96
        val edge = side / 6f
        fun step(x: Float) = 1 / (1 + exp(-x / (edge * .34f)))
        val line = FloatArray(side) { step(it + .5f - edge) * step(side - edge - it - .5f) }
        val pixels = IntArray(side * side) { alpha(.5f * line[it % side] * line[it / side]) }
        return Bitmap.createBitmap(pixels, side, side, Bitmap.Config.ARGB_8888)
    }
}

@Composable
internal fun rememberPaperInk(): PaperInk {
    val resources = LocalContext.current.resources
    val density = LocalDensity.current.density
    return remember(resources, density) {
        val options = BitmapFactory.Options().apply { inScaled = false }
        PaperInk(requireNotNull(BitmapFactory.decodeResource(resources, R.drawable.paper_grain, options)),
            requireNotNull(BitmapFactory.decodeResource(resources, R.drawable.fold_mark, options)), density)
    }
}
