package ai.prompix.android.letter

import kotlin.math.pow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GroundTest {
    private fun ground(vararg colours: Pair<Int, Double>) = groundOf(colours.map { Swatch((it.first shr 16 and 255).toDouble(), (it.first shr 8 and 255).toDouble(), (it.first and 255).toDouble(), it.second) })
    private fun hex(rgb: Int) = "%06x".format(rgb and 0xFFFFFF)

    // The same colours give the same grounds on the website and in the other app.
    @Test fun agreesWithTheOtherReaders() {
        val expected = mapOf(0x1e3cc8 to "253f8f", 0xe6b478 to "3b3630", 0xc8281e to "953228", 0x141416 to "353539", 0xfafafa to "373531",
            0x5aa05a to "18671e", 0xf0c828 to "834605", 0x808080 to "373531", 0x466e8c to "335d7b", 0xff00ff to "7f377d", 0x00ffff to "076262",
            0xb4785a to "3c3531")
        for ((colour, answer) in expected) assertEquals(hex(colour), answer, hex(ground(colour to 1.0)))
        assertEquals("253f8f", hex(ground(0xc8281e to .1, 0x1e3cc8 to .3, 0x808080 to .6)))
    }

    @Test fun whiteWordsCanBeReadOnEveryGround() {
        fun light(rgb: Int, shift: Int): Double {
            val c = (rgb shr shift and 255) / 255.0
            return if (c <= .04045) c / 12.92 else ((c + .055) / 1.055).pow(2.4)
        }
        fun contrast(rgb: Int): Double = 1.05 / (.2126 * light(rgb, 16) + .7152 * light(rgb, 8) + .0722 * light(rgb, 0) + .05)
        for (r in 0..255 step 51) for (g in 0..255 step 51) for (b in 0..255 step 51)
            assertTrue(contrast(ground((r shl 16 or (g shl 8) or b) to 1.0)) >= 6.9)
        assertTrue(contrast(PLAIN_GROUND) >= 6.9)
        assertTrue(contrast(deepGround(PLAIN_GROUND)) > contrast(PLAIN_GROUND))
    }

    @Test fun aPictureOfManyWeakColoursKeepsThePlainGround() {
        val pixels = IntArray(72 * 72) { val x = it % 72; val y = it / 72; (0xFF shl 24) or (x * 3 shl 16) or (y * 3 shl 8) or (x * y % 256) }
        val colours = PictureColours.of(pixels, 72)
        assertEquals(PLAIN_GROUND, colours.ground)
        // Letters leave in the colour of the place they come from.
        val left = colours.at(.02f, .5f) shr 16 and 255
        val right = colours.at(.98f, .5f) shr 16 and 255
        assertTrue(right - left > 100)
    }

    @Test fun aPictureThatIsNotReadYetLendsAPaleShadeOfItsGround() {
        val shade = PictureColours.unread(0x336699).at(.4f, .7f)
        assertEquals(listOf(133, 163, 194), listOf(shade shr 16 and 255, shade shr 8 and 255, shade and 255))
    }

    @Test fun paletteColoursFromTheCatalogueAreChecked() {
        assertNull(swatch("#12345", 1.0))
        assertNull(swatch("url(x)", 1.0))
        val red = requireNotNull(swatch("#C8281E", .4))
        assertEquals("953228", hex(groundOf(listOf(red))))
        assertEquals(PLAIN_GROUND, groundOf(emptyList()))
        assertEquals(0x808080, mix(0x000000, 0xFFFFFF, .5f))
    }

    @Test fun theClockIsReadAgainstTheStripItStandsOn() {
        // White above, black below, with a black column in the middle that no sign touches.
        val picture = PictureColours(PLAIN_GROUND, IntArray(256) { if (it / 16 < 8 && it % 16 !in 5..10) 0xFFFFFF else 0 })
        assertEquals(255f, picture.lightness(0f), .5f)
        assertEquals(0f, picture.lightness(.6f), .5f)
    }
}
