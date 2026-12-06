package ai.prompix.android.widget

import java.time.LocalDate
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetShelfTest {
    @Test fun cachedIssueIsLocalToLanguageAndExpiresAfterTwoDays() {
        val day = LocalDate.parse("2026-04-09")
        val issue = WidgetIssue("2026-04-09", "An example", "ja", 0L, emptyList())
        assertTrue(WidgetShelf.isReadable(issue, "ja", day))
        assertTrue(WidgetShelf.isReadable(issue, "ja", day.plusDays(2)))
        assertFalse(WidgetShelf.isReadable(issue, "ja", day.plusDays(3)))
        assertFalse(WidgetShelf.isReadable(issue, "ja", day.minusDays(1)))
        assertFalse(WidgetShelf.isReadable(issue, "en", day))
        assertFalse(WidgetShelf.isReadable(issue.copy(date = "incomplete"), "ja", day))
    }
}
