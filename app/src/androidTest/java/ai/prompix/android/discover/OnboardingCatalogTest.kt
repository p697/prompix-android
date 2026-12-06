package ai.prompix.android.discover

import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.os.Build
import android.media.MediaExtractor
import android.media.MediaFormat
import androidx.test.platform.app.InstrumentationRegistry
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import java.util.Locale
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OnboardingCatalogTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun androidEightCanDrawTheWelcomePosterOnASoftwareCanvas() = runBlocking {
        assumeTrue(Build.VERSION.SDK_INT < 28)
        val request = ImageRequest.Builder(context).data(OnboardingCatalog.works.first().poster).size(200, 250).build()
        val result = SingletonImageLoader.get(context).execute(request) as SuccessResult
        val target = Bitmap.createBitmap(200, 250, Bitmap.Config.ARGB_8888)
        result.image.draw(Canvas(target))
        assertTrue(target.getPixel(target.width / 2, target.height / 2) ushr 24 > 0)
    }

    @Test fun allSixFilmsHaveLocalPostersAndOneSilentAvcTrack() {
        val works = OnboardingCatalog.works
        assertEquals(6, works.map { it.id }.distinct().size)
        for (work in works) {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.resources.openRawResource(work.poster).use { BitmapFactory.decodeStream(it, null, bounds) }
            val extractor = MediaExtractor()
            try {
                context.resources.openRawResourceFd(work.video).use { file ->
                    extractor.setDataSource(file.fileDescriptor, file.startOffset, file.length)
                    assertEquals(work.id, 1, extractor.trackCount)
                    val format = extractor.getTrackFormat(0)
                    assertEquals(work.id, MediaFormat.MIMETYPE_VIDEO_AVC, format.getString(MediaFormat.KEY_MIME))
                    assertEquals(bounds.outWidth, format.getInteger(MediaFormat.KEY_WIDTH))
                    assertEquals(bounds.outHeight, format.getInteger(MediaFormat.KEY_HEIGHT))
                }
            } finally {
                extractor.release()
            }
        }
    }

    @Test fun allLanguagesHaveTheirOwnCompletePromptAndInterestsHaveDistinctCovers() {
        val tags = listOf("en", "de", "es", "fr", "ja", "ko", "pt-BR", "zh-CN", "zh-TW")
        for (work in OnboardingCatalog.works) {
            val prompts = tags.map { tag ->
                val config = Configuration(context.resources.configuration).apply { setLocale(Locale.forLanguageTag(tag)) }
                val localized = context.createConfigurationContext(config)
                assertTrue(localized.getString(work.title).isNotBlank())
                localized.getString(work.prompt)
            }
            assertEquals(work.id, tags.size, prompts.distinct().size)
            assertTrue(work.id, prompts.all { it.length >= 100 })
        }
        val covers = OnboardingCatalog.interestCovers
        assertEquals(setOf("portrait", "fashion", "illustration", "product", "cinema", "lifestyle"), covers.keys)
        assertEquals(6, covers.values.toSet().size)
        covers.values.forEach { id ->
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.resources.openRawResource(id).use { BitmapFactory.decodeStream(it, null, bounds) }
            assertTrue(bounds.outWidth > 0 && bounds.outHeight > 0)
        }
    }
}
