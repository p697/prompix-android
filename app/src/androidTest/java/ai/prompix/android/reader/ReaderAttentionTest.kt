package ai.prompix.android.reader

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import ai.prompix.android.data.LocalAction
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class ReaderAttentionTest {
    @get:Rule val compose = createComposeRule()

    @Test fun interruptedGlancesDoNotAccumulateAndAVisitCreditsEachSignalOnlyOnce() {
        var reading by mutableStateOf(true)
        val actions = mutableListOf<LocalAction>()
        val clock = compose.mainClock
        clock.autoAdvance = false
        compose.setContent { ReaderAttention("example", reading) { actions += it } }
        fun change(active: Boolean) {
            compose.runOnUiThread { reading = active }
            clock.advanceTimeBy(64)
        }
        clock.advanceTimeBy(500)
        change(false)
        clock.advanceTimeBy(8_000)
        change(true)
        clock.advanceTimeBy(500)
        assertEquals(emptyList<LocalAction>(), actions)
        clock.advanceTimeBy(400)
        assertEquals(listOf(LocalAction.OPENED), actions)
        change(false)
        change(true)
        clock.advanceTimeBy(5_500)
        assertEquals(listOf(LocalAction.OPENED), actions)
        clock.advanceTimeBy(600)
        change(false)
        change(true)
        clock.advanceTimeBy(7_000)
        assertEquals(listOf(LocalAction.OPENED, LocalAction.READ), actions)
    }
}
