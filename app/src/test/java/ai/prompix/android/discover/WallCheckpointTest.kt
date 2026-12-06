package ai.prompix.android.discover

import ai.prompix.android.data.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class WallCheckpointTest {
    private val origin = WallCheckpoint("q", "r", listOf("b", "a", "y", "x"), listOf("y", "x"),
        43, 21, 3, issue = false, shortcuts = false, leadingNotice = false, creatorRow = false)
    private fun page(ids: String, next: String? = null, release: String = "r", offline: Boolean = false) =
        Page(ids.map { Work(it.toString()) }, next, release, offline)

    @Test fun sameReleaseReplaysUntilTheVisibleIdsThenRestoresTheSessionOrder() = runBlocking {
        val cursors = mutableListOf<String>()
        val result = origin.restorePages(page("ab", "second")) { cursor, release ->
            assertEquals("r", release)
            cursors += cursor
            if (cursor == "second") page("cx", "third") else page("yd", "fourth")
        }
        assertEquals(listOf("second", "third"), cursors)
        assertEquals("fourth", result.nextCursor)
        assertEquals(listOf("b", "a", "y", "x", "c", "d"), origin.ordered(result.items).map(Work::id))
    }

    @Test fun stopsOnExpiryChangedReleaseOfflinePagesAndBudget() = runBlocking {
        val first = page("ab", "second")
        assertNull(origin.restorePages(first) { _, _ -> throw SnapshotExpired() }.nextCursor)
        assertEquals(first.items, origin.restorePages(first) { _, _ -> page("z", release = "new") }.items)
        for (skip in listOf(first.copy(offline = true), first.copy(release = "new"))) {
            assertEquals(skip, origin.restorePages(skip) { _, _ -> error("Should not request another page") })
        }
        var calls = 0
        origin.restorePages(first) { _, _ -> calls++; page("c", "page-$calls") }
        assertEquals(2, calls)
    }

    @Test fun cancellationAndAuthoritativeFailuresPropagate() {
        val failure = ContentUnavailable(403)
        for (error in listOf(CancellationException("cancelled"), failure)) {
            try {
                runBlocking { origin.restorePages(page("ab", "second")) { _, _ -> throw error } }
                fail("Expected original exception")
            } catch (actual: Exception) { assertSame(error, actual) }
        }
    }
}
