package ai.prompix.android.reader

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import ai.prompix.android.LocalGalleryMotionEnabled
import ai.prompix.android.R
import ai.prompix.android.data.Work
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class FilmTest {
    @get:Rule val compose = createComposeRule()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private fun text(id: Int) = context.getString(id)
    private fun button(id: Int) = compose.onNodeWithContentDescription(text(id), useUnmergedTree = true)
    private lateinit var film: WorkFilm
    private var covered by mutableStateOf(false)

    /** One of the introduction's own silent films. */
    private fun show(motion: Boolean) {
        val work = Work(id = "film", title = "Salt flat", aspectRatio = .8f, videoUrl = "android.resource://${context.packageName}/${R.raw.tour_salt_flat}")
        compose.setContent {
            CompositionLocalProvider(LocalGalleryMotionEnabled provides motion) {
                MaterialTheme {
                    Box(Modifier.size(300.dp, 375.dp)) {
                        film = requireNotNull(rememberWorkFilm(work, covered))
                        PictureFrame(work, 375.dp, film = film)
                    }
                }
            }
        }
        compose.waitForIdle()
    }
    private fun plays() = compose.waitUntil(20_000) { compose.runOnUiThread { film.showing && film.player?.isPlaying == true } }

    @Test fun aFilmPlaysByItselfAndSilently() {
        show(motion = true)
        plays()
        compose.runOnIdle { assertEquals(0f, film.player!!.volume) }
        button(R.string.reader_play).assertDoesNotExist()
        // It has no sound, so there is nothing to turn on.
        button(R.string.reader_sound_on).assertDoesNotExist()
        button(R.string.reader_full_screen).assertIsDisplayed()
    }

    @Test fun theWholeWindowAndThePageShareOnePlayer() {
        show(motion = true)
        plays()
        val player = film.player
        button(R.string.reader_full_screen).performClick()
        compose.waitUntil(5_000) { film.full && film.holder != null }
        compose.runOnIdle { assertSame(player, film.player); assertTrue(player!!.playWhenReady) }
        // A pause made there holds here as well.
        compose.runOnIdle { player!!.pause() }
        button(R.string.reader_close).performClick()
        compose.waitUntil(5_000) { !film.full && film.holder != null }
        button(R.string.reader_play).assertIsDisplayed()
        compose.runOnIdle { assertSame(player, film.player); assertFalse(player!!.playWhenReady) }
    }

    @Test fun withoutMovementAFilmWaitsForTheReader() {
        show(motion = false)
        compose.runOnIdle { assertNull(film.player) }
        button(R.string.reader_play).assertIsDisplayed().performTouchInput { click() }
        plays()
        button(R.string.reader_play).assertDoesNotExist()
    }

    @Test fun aFilmRestsWhileSomethingLiesOverIt() {
        show(motion = true)
        plays()
        compose.runOnIdle { covered = true }
        compose.waitUntil(5_000) { compose.runOnUiThread { film.player?.playWhenReady == false } }
        compose.runOnIdle { covered = false }
        plays()
        compose.runOnIdle { assertNotNull(film.holder) }
    }

    @Test fun theButtonsSayWhatTheyDoAndAreLargeEnough() {
        var sound by mutableStateOf(false)
        var whole = 0
        compose.setContent { MaterialTheme { FilmButtons(hasSound = true, sound, { sound = !sound }, { whole++ }) } }
        for (id in listOf(R.string.reader_sound_on, R.string.reader_full_screen))
            compose.onNodeWithContentDescription(text(id)).assertHasClickAction().assertTouchHeightIsEqualTo(48.dp).assertTouchWidthIsEqualTo(48.dp)
        compose.onNodeWithContentDescription(text(R.string.reader_sound_on)).performClick()
        compose.onNodeWithContentDescription(text(R.string.reader_sound_off)).assertIsDisplayed()
        compose.onNodeWithContentDescription(text(R.string.reader_full_screen)).performClick()
        compose.runOnIdle { assertTrue(sound); assertEquals(1, whole) }
    }
}
