package ai.prompix.android

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Text
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.ui.NavDisplay
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import ai.prompix.android.letter.LetterDesk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class GalleryNavigationTest {
    @get:Rule val compose = createComposeRule()

    @Test fun expandedGalleryRetainsBothDestinations() {
        compose.setContent {
            NavDisplay(
                backStack = listOf("gallery", "work/original"),
                sceneStrategy = GalleryLayout(true, LetterDesk {}),
                entryProvider = { key -> NavEntry(key) { Box { Text(key) } } }
            )
        }
        compose.onNodeWithText("gallery").assertIsDisplayed()
        compose.onNodeWithText("work/original").assertIsDisplayed()
    }

    @Test fun compactGalleryShowsOnlyCurrentDestination() {
        compose.setContent {
            NavDisplay(
                backStack = listOf("gallery", "work/original"),
                sceneStrategy = GalleryLayout(false, LetterDesk {}),
                entryProvider = { key -> NavEntry(key) { Text(key) } }
            )
        }
        compose.onNodeWithText("gallery").assertDoesNotExist()
        compose.onNodeWithText("work/original").assertIsDisplayed()
    }

    @Test fun manifestClaimsOnlyPrompixWorkRoutes() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        fun resolve(url: String): ComponentName? {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
                .addCategory(Intent.CATEGORY_BROWSABLE).setPackage(context.packageName)
            return intent.resolveActivity(context.packageManager)
        }
        val activity = ComponentName(context, MainActivity::class.java)
        assertEquals(activity, resolve("https://prompix.ai/prompts/paper-study"))
        assertEquals(activity, resolve("https://prompix.ai/zh/prompts/paper-study"))
        for (lang in listOf("ja", "zh-hant", "ko", "fr", "de", "es", "pt-br")) {
            assertEquals(activity, resolve("https://prompix.ai/$lang/prompts/fp-sample?via=qr&sample=1"))
        }
        assertEquals(activity, resolve("prompix://work/pc-abcdef?via=qr"))
        assertNull(resolve("prompix://account/pc-abcdef"))
        assertNull(resolve("https://prompix.ai/privacy"))
        assertNull(resolve("https://example.org/prompts/paper-study"))
    }
}
