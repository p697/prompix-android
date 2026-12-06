package ai.prompix.android.reader

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import ai.prompix.android.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class ReaderActionsTest {
    @get:Rule val compose = createComposeRule()
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test fun primaryAndEditorStayReachableWhenCompacted() {
        var compact by mutableStateOf(false)
        var copied by mutableStateOf(false)
        var edits = 0
        compose.setContent {
            MaterialTheme {
                Box(Modifier.width(320.dp)) {
                    ReaderActions(false, copied, editEnabled = true, copyEnabled = true, compact = compact,
                        onEdit = { edits++ }, onCopy = { copied = true })
                }
            }
        }
        val edit = compose.onNodeWithContentDescription(context.getString(R.string.reader_write))
        val copy = compose.onNodeWithText(context.getString(R.string.reader_copy))
        val expanded = copy.getUnclippedBoundsInRoot()
        val editor = edit.getUnclippedBoundsInRoot()
        val editorWidth = editor.right - editor.left
        val expandedWidth = expanded.right - expanded.left
        assertTrue(editorWidth >= 48.dp && editor.bottom - editor.top >= 48.dp && expandedWidth > editorWidth * 3)
        compose.runOnIdle { compact = true }
        val foldedCopy = compose.onNodeWithContentDescription(context.getString(R.string.reader_copy))
        val folded = foldedCopy.getUnclippedBoundsInRoot()
        val foldedWidth = folded.right - folded.left
        assertTrue(foldedWidth >= 48.dp && foldedWidth < expandedWidth)
        assertEquals(expanded.top, folded.top)
        assertEquals(expanded.bottom, folded.bottom)
        foldedCopy.performClick()
        compose.onNodeWithContentDescription(context.getString(R.string.reader_copied)).assertIsEnabled()
        edit.performClick()
        compose.runOnIdle { assertEquals(1, edits) }
    }

    @Test fun onlyVerticalReadingDragsFoldAndRevealThePrimaryLabel() {
        compose.setContent {
            MaterialTheme {
                val list = rememberLazyListState()
                val scroll = rememberReaderActionScroll(list)
                Column(Modifier.size(320.dp, 440.dp).nestedScroll(scroll)) {
                    LazyRow(Modifier.fillMaxWidth().height(52.dp).testTag("rail")) {
                        items(12) { Spacer(Modifier.size(82.dp, 52.dp)) }
                    }
                    LazyColumn(state = list, modifier = Modifier.fillMaxWidth().weight(1f).testTag("reading")) {
                        items(60) { Spacer(Modifier.fillMaxWidth().height(64.dp)) }
                    }
                    ReaderActions(false, false, editEnabled = true, copyEnabled = true, compact = scroll.compact,
                        onEdit = {}, onCopy = {})
                }
            }
        }
        val label = context.getString(R.string.reader_copy)
        compose.onNodeWithTag("rail").performTouchInput { swipeLeft(durationMillis = 350) }
        compose.onNodeWithText(label).assertIsEnabled()
        compose.onNodeWithTag("reading").performTouchInput { swipeUp(durationMillis = 450) }
        compose.onNodeWithContentDescription(label).assertIsEnabled()
        compose.onNodeWithTag("rail").performTouchInput { swipeLeft(durationMillis = 350) }
        compose.onNodeWithContentDescription(label).assertIsEnabled()
        compose.onNodeWithTag("reading").performTouchInput { swipeDown(durationMillis = 450) }
        compose.onNodeWithText(label).assertIsEnabled()
    }

    @Test fun aDeepReaderRestoresTheLastActionWidthInBothDirections() {
        val restore = StateRestorationTester(compose)
        val appearances = mutableListOf<Boolean>()
        restore.setContent {
            MaterialTheme {
                val list = rememberLazyListState()
                val scroll = rememberReaderActionScroll(list)
                // Record the first composition as well as the measured result on re-entry.
                androidx.compose.runtime.SideEffect { appearances.add(scroll.compact) }
                Column(Modifier.size(320.dp, 440.dp).nestedScroll(scroll)) {
                    LazyColumn(state = list, modifier = Modifier.fillMaxWidth().weight(1f).testTag("reading")) {
                        items(100) { Spacer(Modifier.fillMaxWidth().height(60.dp)) }
                    }
                    ReaderActions(false, false, true, true, scroll.compact, {}, {})
                }
            }
        }
        val label = context.getString(R.string.reader_copy)
        val reading = compose.onNodeWithTag("reading")
        repeat(3) { reading.performTouchInput { swipeUp(durationMillis = 480) } }
        val folded = compose.onNodeWithContentDescription(label).getUnclippedBoundsInRoot()
        compose.runOnIdle { appearances.clear() }
        restore.emulateSavedInstanceStateRestore()
        assertEquals(folded, compose.onNodeWithContentDescription(label).getUnclippedBoundsInRoot())
        compose.runOnIdle { assertTrue(appearances.isNotEmpty() && appearances.all { it }) }

        // A short upward reading reversal reveals the action while the deep list still has an anchor.
        reading.performTouchInput { swipeDown(endY = centerY, durationMillis = 480) }
        val expanded = compose.onNodeWithText(label).getUnclippedBoundsInRoot()
        assertTrue(expanded.right - expanded.left > folded.right - folded.left)
        compose.runOnIdle { appearances.clear() }
        restore.emulateSavedInstanceStateRestore()
        assertEquals(expanded, compose.onNodeWithText(label).getUnclippedBoundsInRoot())
        compose.runOnIdle { assertTrue(appearances.isNotEmpty() && appearances.none { it }) }
    }

    @Test fun largeTextKeepsTheLabelAndStableConfirmationGeometry() {
        var copied by mutableStateOf(false)
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale = 2f)) {
                Box(Modifier.width(276.dp)) {
                    MaterialTheme {
                        ReaderActions(true, copied, editEnabled = true, copyEnabled = true, compact = true,
                            onEdit = {}, onCopy = { copied = true })
                    }
                }
            }
        }
        compose.onNodeWithContentDescription(context.getString(R.string.reader_edit)).assertIsEnabled()
        val copy = compose.onNodeWithText(context.getString(R.string.reader_copy))
        val bounds = copy.getUnclippedBoundsInRoot()
        copy.performClick()
        val done = compose.onNodeWithText(context.getString(R.string.reader_copied))
        assertEquals(bounds, done.getUnclippedBoundsInRoot())
    }
}
