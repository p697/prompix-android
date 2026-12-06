package ai.prompix.android.reader

import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import ai.prompix.android.ArtworkNavigation
import ai.prompix.android.ArtworkPosters
import ai.prompix.android.LocalArtworkNavigation
import ai.prompix.android.artworkPlaceholder
import ai.prompix.android.R
import coil3.SingletonImageLoader
import coil3.asImage
import coil3.memory.MemoryCache
import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class ReaderImageTest {
    @get:Rule val compose = createComposeRule()

    @OptIn(ExperimentalSharedTransitionApi::class)
    @Test fun firstFrameUsesTappedPosterEvenWhenTheTwoLocalUrisAreIdentical() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val uri = "android.resource://${context.packageName}/0"
        val pixels = Bitmap.createBitmap(20, 20, Bitmap.Config.ARGB_8888)
        pixels.eraseColor(Color.RED)
        val posters = ArtworkPosters().apply { keep("gallery", "work", pixels.asImage()) }
        compose.mainClock.autoAdvance = false
        compose.setContent {
            SharedTransitionLayout {
                CompositionLocalProvider(LocalArtworkNavigation provides ArtworkNavigation(this, "reader", "gallery", posters) { _, open -> open() }) {
                    ReaderImage(uri, "Work", ContentScale.Crop, Modifier.size(160.dp).testTag("art"),
                        thumbnail = uri, handoff = artworkPlaceholder("work", source = false))
                }
            }
        }
        compose.mainClock.advanceTimeByFrame()
        val frame = compose.onNodeWithTag("art").captureToImage()
        val pixel = frame.toPixelMap()[frame.width / 5, frame.height / 5]
        assertTrue(pixel.red > .95f && pixel.green < .05f)
    }

    @Test fun cachedPreviewSurvivesFullImageFailureAndIsReplacedOnRetry() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val full = File.createTempFile("reader-test", ".png", context.cacheDir)
        val thumbnail = "https://invalid.example/" + full.name
        val cache = requireNotNull(SingletonImageLoader.get(context).memoryCache)
        val key = MemoryCache.Key(thumbnail)
        val pixels = Bitmap.createBitmap(600, 600, Bitmap.Config.ARGB_8888)
        pixels.eraseColor(Color.RED)
        cache[key] = MemoryCache.Value(pixels.asImage())
        try {
            compose.setContent {
                MaterialTheme {
                    ReaderImage(Uri.fromFile(full).toString(), "Work", ContentScale.Crop,
                        modifier = Modifier.size(160.dp).testTag("art"), thumbnail = thumbnail)
                }
            }
            val label = context.getString(R.string.reader_retry_image)
            val retry = compose.onNodeWithText(label)
            compose.waitUntil(5_000) { compose.onAllNodesWithText(label).fetchSemanticsNodes().isNotEmpty() }
            fun sample() = compose.onNodeWithTag("art").captureToImage().let {
                it.toPixelMap()[it.width / 5, it.height / 5]
            }
            compose.waitUntil(5_000) { sample().let { it.red > .95f && it.green < .05f } }
            compose.onAllNodesWithContentDescription("Work").assertCountEquals(1)
            val original = Bitmap.createBitmap(20, 20, Bitmap.Config.ARGB_8888)
            original.eraseColor(Color.GREEN)
            full.outputStream().use { original.compress(Bitmap.CompressFormat.PNG, 100, it) }
            retry.performClick()
            compose.waitUntil(5_000) { sample().let { it.green > .95f && it.red < .05f } }
            retry.assertDoesNotExist()
        } finally {
            cache.remove(key)
            full.delete()
        }
    }
}
