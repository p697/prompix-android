package ai.prompix.android.reader

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import ai.prompix.android.R
import ai.prompix.android.data.Work
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ReaderFeedbackTest {
    @get:Rule val compose = createComposeRule()
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun contentFeedbackRetainsMessageAndValidatesEmailBeforeSending() {
        val example = Work(id = "test-example", title = "Study in charcoal")
        compose.setContent { MaterialTheme { FeedbackSheet(example) {} } }
        compose.onNodeWithText(example.title).assertIsDisplayed()
        val send = compose.onNodeWithText(context.getString(R.string.reader_send))
        send.assertIsNotEnabled()
        compose.onNodeWithText(context.getString(R.string.reader_takedown)).performClick()
        val fields = compose.onAllNodes(hasSetTextAction())
        fields[0].performTextInput("I own this drawing.")
        fields[1].performTextInput("invalid")
        send.assertIsEnabled().performScrollTo().performClick()
        compose.onNodeWithText(context.getString(R.string.reader_bad_email)).assertExists()
        compose.onNodeWithText("I own this drawing.").assertExists()
        compose.onNodeWithText(context.getString(R.string.reader_feedback_received)).assertDoesNotExist()
    }
}
