package ai.prompix.android.letter

import android.graphics.Bitmap
import androidx.compose.ui.graphics.Color
import coil3.Image
import coil3.toBitmap
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cbrt
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/*
 * The ground a work's page is printed on: a real colour of its picture, made dark enough for white words.
 * Yellows and oranges turn to mud when darkened, so they count for less and lean towards red when nothing
 * else is there. The website computes the same colours, so a work keeps its ground everywhere.
 */

/** One colour of a picture, 0..255 per channel, and the share of the picture it takes. */
internal data class Swatch(val red: Double, val green: Double, val blue: Double, val share: Double)

internal const val PLAIN_GROUND = 0x3a3a3d

private class Oklch(val l: Double, val c: Double, val h: Double)

private fun linear(value: Double): Double =
    if (value <= .04045) value / 12.92 else ((value + .055) / 1.055).pow(2.4)

private fun oklch(red: Double, green: Double, blue: Double): Oklch {
    val r = linear(red / 255); val g = linear(green / 255); val b = linear(blue / 255)
    val l = cbrt(.4122214708 * r + .5363325363 * g + .0514459929 * b)
    val m = cbrt(.2119034982 * r + .6806995451 * g + .1073969566 * b)
    val s = cbrt(.0883024619 * r + .2817188376 * g + .6299787005 * b)
    val x = 1.9779984951 * l - 2.428592205 * m + .4505937099 * s
    val y = .0259040371 * l + .7827717662 * m - .808675766 * s
    return Oklch(.2104542553 * l + .793617785 * m - .0040720468 * s, hypot(x, y), (atan2(y, x) * 180 / PI + 360) % 360)
}

private fun toLinear(l: Double, c: Double, h: Double): DoubleArray {
    val a = c * cos(h * PI / 180); val b = c * sin(h * PI / 180)
    val x = (l + .3963377774 * a + .2158037573 * b).pow(3)
    val y = (l - .1055613458 * a - .0638541728 * b).pow(3)
    val z = (l - .0894841775 * a - 1.291485548 * b).pow(3)
    return doubleArrayOf(4.0767416621 * x - 3.3077115913 * y + .2309699292 * z,
        -1.2684380046 * x + 2.6097574011 * y - .3413193965 * z,
        -.0041960863 * x - .7034186147 * y + 1.707614701 * z)
}

/** The colour inside sRGB, never lighter than white words can stand on (7:1). */
private fun print(lightness: Double, chroma: Double, hue: Double): Int {
    var l = lightness
    var c = chroma
    while (true) {
        var rgb = toLinear(l, c, hue)
        while (c > 0 && rgb.any { it < -.0005 || it > 1.0005 }) { c -= .004; rgb = toLinear(l, max(0.0, c), hue) }
        if (1.05 / (.2126 * rgb[0] + .7152 * rgb[1] + .0722 * rgb[2] + .05) >= 7 || l < .2) {
            return rgb.fold(0) { packed, v ->
                val encoded = min(1.0, if (v <= .0031308) max(0.0, 12.92 * v) else 1.055 * v.pow(1 / 2.4) - .055)
                packed shl 8 or (255 * encoded).roundToInt()
            }
        }
        l -= .01
    }
}

/** Packed RGB of the ground for a picture with these colours. */
internal fun groundOf(colours: List<Swatch>): Int {
    var best: Oklch? = null
    var highest = 0.0
    for (swatch in colours) {
        val tone = oklch(swatch.red, swatch.green, swatch.blue)
        if (swatch.share < .012 || tone.l < .16) continue
        val h = tone.h
        val mud = 1 - .72 * exp(-((h - 82) / 30).pow(2))
        val skin = if (h > 35 && h < 70 && tone.l > .6 && tone.c < .11) .55 else 1.0
        val dun = if (h > 25 && h < 118 && tone.c < .105) .4 else 1.0
        val score = swatch.share.pow(.38) * min(tone.c, .19) * mud * skin * dun * if (tone.l > .3 && tone.l < .72) 1.15 else 1.0
        if (best == null || score > highest) { best = tone; highest = score }
    }
    val tone = best ?: return PLAIN_GROUND
    var c = tone.c
    var h = tone.h
    if (c < .028) return print(.33, .008, h)
    if (h > 25 && h < 118 && c < .105) return print(.335, .012, h)
    if (h > 40 && h < 100) { h = 40 + (h - 40) * .35; c *= .95 }
    return print((tone.l * .9).coerceIn(.36, .46), (c * 1.05).coerceIn(.05, .135), h)
}

private val hexColour = Regex("#[0-9a-fA-F]{6}")

/** One colour the catalogue keeps for a work. */
internal fun swatch(hex: String?, weight: Double): Swatch? {
    if (hex == null || !hexColour.matches(hex)) return null
    val rgb = hex.drop(1).toInt(16)
    return Swatch((rgb shr 16).toDouble(), (rgb shr 8 and 255).toDouble(), (rgb and 255).toDouble(),
        weight.takeIf { it > 0 && it.isFinite() } ?: .3)
}

/** What a page takes from its picture: the ground, and 16 by 16 colours its words leave the picture in. */
internal class PictureColours(val ground: Int, private val cells: IntArray) {
    /** Packed RGB at a place in the picture, both 0..1. */
    fun at(u: Float, v: Float): Int = cells[(v * 16).toInt().coerceIn(0, 15) * 16 + (u * 16).toInt().coerceIn(0, 15)]

    /** How light the picture is on both sides of a strip that starts at `v`, 0..255: where the clock and the signal stand. */
    fun lightness(v: Float): Float {
        val row = (v * 16).toInt().coerceIn(0, 14)
        var sum = 0.0
        for (y in row..row + 1) for (x in 0 until 16) if (x < 5 || x > 10) {
            val c = cells[y * 16 + x]
            sum += .3 * (c shr 16 and 255) + .59 * (c shr 8 and 255) + .11 * (c and 255)
        }
        return (sum / 20).toFloat()
    }

    companion object {
        /** A picture nobody has read yet: a lighter shade of its ground. */
        fun unread(ground: Int): PictureColours {
            fun lift(channel: Int) = (channel * .6 + 102).roundToInt()
            val shade = lift(ground shr 16 and 255) shl 16 or (lift(ground shr 8 and 255) shl 8) or lift(ground and 255)
            return PictureColours(ground, IntArray(256) { shade })
        }

        /** From the picture's own pixels, a square of packed ARGB: the 28 fullest of 512 even steps of colour. */
        fun of(pixels: IntArray, side: Int): PictureColours {
            val sums = Array(512) { LongArray(4) }
            for (pixel in pixels) {
                val r = pixel shr 16 and 255; val g = pixel shr 8 and 255; val b = pixel and 255
                val bin = sums[(r shr 5 shl 6) or (g shr 5 shl 3) or (b shr 5)]
                bin[0] += r.toLong(); bin[1] += g.toLong(); bin[2] += b.toLong(); bin[3]++
            }
            val fullest = sums.filter { it[3] > 0 }.sortedByDescending { it[3] }.take(28).map { bin ->
                val n = bin[3].toDouble()
                Swatch(bin[0] / n, bin[1] / n, bin[2] / n, n / pixels.size)
            }
            val cells = IntArray(256) { cell ->
                val x = ((cell % 16 + .5) / 16 * side).toInt()
                val y = ((cell / 16 + .5) / 16 * side).toInt()
                var r = 0; var g = 0; var b = 0
                for (dy in -1..1) for (dx in -1..1) {
                    val p = pixels[(y + dy).coerceIn(0, side - 1) * side + (x + dx).coerceIn(0, side - 1)]
                    r += p shr 16 and 255; g += p shr 8 and 255; b += p and 255
                }
                ((r / 9.0).roundToInt() shl 16) or ((g / 9.0).roundToInt() shl 8) or (b / 9.0).roundToInt()
            }
            return PictureColours(groundOf(fullest), cells)
        }
    }
}

/** Colours read before, by picture address. A page reopened later starts on its ground at once. */
internal object Grounds {
    private const val SIDE = 72
    private val known = object : LinkedHashMap<String, PictureColours>(64, .75f, true) {
        override fun removeEldestEntry(eldest: Map.Entry<String, PictureColours>) = size > 200
    }

    @Synchronized fun known(url: String?): PictureColours? = url?.let { known[it] }
    @Synchronized private fun keep(url: String, colours: PictureColours) { known[url] = colours }

    /** Reads an already decoded picture away from the main thread. Null when its pixels cannot be read. */
    suspend fun read(url: String, image: Image): PictureColours? = known(url) ?: withContext(Dispatchers.Default) {
        try {
            val source = image.toBitmap()
            // Pixels of a hardware bitmap stay on the graphics chip; scaling needs a copy in memory.
            val soft = if (source.config == Bitmap.Config.HARDWARE) source.copy(Bitmap.Config.ARGB_8888, false) else source
            val small = soft?.let { Bitmap.createScaledBitmap(it, SIDE, SIDE, true) }
            val pixels = small?.let { bitmap -> IntArray(SIDE * SIDE).also { bitmap.getPixels(it, 0, SIDE, 0, 0, SIDE, SIDE) } }
            if (soft !== source) soft?.recycle()
            if (small !== soft && small !== source) small?.recycle()
            pixels?.let { PictureColours.of(it, SIDE) }?.also { keep(url, it) }
        } catch (_: IllegalArgumentException) { null
        } catch (_: IllegalStateException) { null }
    }
}

internal fun opaque(rgb: Int): Color = Color(rgb or (0xFF shl 24))

/** The darker mix that small controls stand on. */
internal fun deepGround(ground: Int): Int = mix(ground, 0x0b0b0c, .58f)

/** A blend of two packed colours, `share` of the way from the first to the second. */
internal fun mix(from: Int, to: Int, share: Float): Int {
    fun channel(shift: Int): Int {
        val a = from shr shift and 255; val b = to shr shift and 255
        return (a + (b - a) * share).roundToInt().coerceIn(0, 255) shl shift
    }
    return channel(16) or channel(8) or channel(0)
}
