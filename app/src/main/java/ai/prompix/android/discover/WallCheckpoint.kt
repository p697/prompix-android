package ai.prompix.android.discover

import android.os.Bundle
import android.util.Base64
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState
import ai.prompix.android.data.FeedQuery
import ai.prompix.android.data.Work
import ai.prompix.android.data.Page
import ai.prompix.android.data.SnapshotExpired
import ai.prompix.android.data.allowsOffline
import kotlinx.coroutines.CancellationException
import java.io.IOException
import java.security.MessageDigest
import kotlin.math.abs

/** One small Activity-state record. No pictures, prompt bodies, query text, or server cursors. */
internal class WallCheckpoint(
    val queryKey: String, val release: String?, val order: List<String>, val neighbours: List<String>,
    val gridIndex: Int, val offset: Int, val pageLimit: Int, val issue: Boolean, val shortcuts: Boolean,
    val leadingNotice: Boolean, val creatorRow: Boolean,
) {
    fun matches(query: FeedQuery) = queryKey == fingerprint(query)
    fun complete(items: List<Work>): Boolean {
        val ids = items.mapTo(hashSetOf(), Work::id)
        return neighbours.all { it in ids }
    }

    suspend fun restorePages(opening: Page<Work>, nextPage: suspend (String, String) -> Page<Work>): Page<Work> {
        if (opening.offline || opening.release != release) return opening
        var page = opening
        val collected = opening.items.toMutableList()
        val used = hashSetOf<String>()
        while (!complete(collected) && used.size + 1 < pageLimit) {
            val cursor = page.nextCursor ?: break
            if (!used.add(cursor)) { page = page.copy(nextCursor = null); break }
            val next = try { nextPage(cursor, opening.release) }
                catch (cancelled: CancellationException) { throw cancelled }
                catch (_: SnapshotExpired) { page = page.copy(nextCursor = null); break }
                catch (error: IOException) {
                    if (!error.allowsOffline) throw error
                    break
                }
            if (next.release != opening.release) { page = page.copy(nextCursor = null); break }
            collected.addAll(next.items)
            page = next
        }
        return page.copy(items = collected.distinctBy(Work::id))
    }

    /** Preserve the visible session's order; unrelated works outside the retained window stay in server order. */
    fun ordered(items: List<Work>): List<Work> {
        val byId = items.associateBy(Work::id)
        val window = order.mapNotNull(byId::get)
        if (window.isEmpty()) return items
        val known = order.toHashSet()
        val start = items.indexOfFirst { it.id in known }
        return items.take(start) + window + items.drop(start).filterNot { it.id in known }
    }

    fun bundle() = Bundle().apply {
        putString("q", queryKey); putString("release", release)
        putStringArrayList("order", ArrayList(order)); putStringArrayList("near", ArrayList(neighbours))
        putInt("index", gridIndex); putInt("offset", offset); putInt("pages", pageLimit)
        putBoolean("issue", issue); putBoolean("uses", shortcuts); putBoolean("notice", leadingNotice)
        putBoolean("creators", creatorRow)
    }

    companion object {
        private fun fingerprint(query: FeedQuery): String = Base64.encodeToString(
            MessageDigest.getInstance("SHA-256").digest(query.toString().toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)

        fun capture(query: FeedQuery, wall: Wall, visible: List<Work>, grid: LazyStaggeredGridState, extras: WallExtras?): WallCheckpoint? {
            val layout = grid.layoutInfo
            val measured = layout.visibleItemsInfo.filter { item ->
                (item.key as? String)?.startsWith("work-") == true && item.offset.y < layout.viewportEndOffset &&
                    item.offset.y + item.size.height > layout.viewportStartOffset
            }
            val anchor = measured.minByOrNull { it.index } ?: return null
            val id = (anchor.key as String).removePrefix("work-")
            val index = visible.indexOfFirst { it.id == id }.takeIf { it >= 0 } ?: return null
            val start = (index - 64).coerceAtLeast(0)
            return WallCheckpoint(fingerprint(query), wall.release, visible.subList(start, minOf(start + 128, visible.size)).map(Work::id),
                measured.sortedBy { abs(it.index - anchor.index) }.take(24).map { (it.key as String).removePrefix("work-") },
                anchor.index, -anchor.offset.y, ((index + measured.size) / 30 + 2).coerceIn(1, 8),
                (extras as? WallExtras.Home)?.issue != null, (extras as? WallExtras.Home)?.tools == true,
                wall.offline || wall.bundled, (extras as? WallExtras.Search)?.creators?.isNotEmpty() == true)
        }

        fun restore(bundle: Bundle): WallCheckpoint? {
            val query = bundle.getString("q") ?: return null
            val order = bundle.getStringArrayList("order")?.takeIf { it.size in 1..128 } ?: return null
            val near = bundle.getStringArrayList("near")?.takeIf { it.size in 1..24 } ?: return null
            return WallCheckpoint(query, bundle.getString("release"), order, near, bundle.getInt("index"), bundle.getInt("offset"),
                bundle.getInt("pages").coerceIn(1, 8), bundle.getBoolean("issue"), bundle.getBoolean("uses"),
                bundle.getBoolean("notice"), bundle.getBoolean("creators"))
        }
    }
}
