package ai.prompix.android.data

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

enum class LocalAction { SEEN, LINGER, OPENED, REVISIT, READ, SAVED, UNSAVED, COPIED, VERSION, DISMISSED, RESTORED }
internal val signalDay = TimeUnit.DAYS.toMillis(1)
internal val interestTopicIds = setOf("portrait", "fashion", "illustration", "product", "cinema", "lifestyle", "writing", "learning", "coding", "business")
internal val visualParents = mapOf("anime" to "illustration", "cartoon" to "illustration", "landscape" to "lifestyle")
private val legacyTopics = mapOf(
    "portrait" to setOf("portrait", "portraits"),
    "fashion" to setOf("fashion", "apparel", "outfits"),
    "illustration" to setOf("illustration", "posters", "anime", "comics", "hand-drawn", "characters"),
    "product" to setOf("product", "product-ads", "packaging", "brand"),
    "cinema" to setOf("cinema", "video", "short-films", "storyboards"),
    "lifestyle" to setOf("lifestyle", "travel", "landscape", "architecture", "nature")
)

internal fun Work.interestTopics(): Set<String> {
    val assigned = topics.intersect(interestTopicIds)
    if (assigned.isNotEmpty() || hints.fromCard) return assigned
    val clues = tags.toSet() + kind
    return legacyTopics.filterValues { aliases -> aliases.any { it in clues } }.keys
}

internal data class InterestSignal(
    val events: Map<LocalAction, Long>,
    val topics: Set<String>,
    val hints: WorkHints = WorkHints()
) {
    val updated get() = events.values.maxOrNull() ?: 0L

    fun current(now: Long): InterestSignal? {
        val live = events.filterValues { it > 0L && now - it in -signalDay until 90 * signalDay }
        return when {
            live.isEmpty() -> null
            live.size == events.size -> this
            else -> copy(events = live)
        }
    }

    fun withAction(work: Work, action: LocalAction, now: Long): InterestSignal {
        val changes = events.toMutableMap()
        when (action) {
            LocalAction.UNSAVED -> changes.remove(LocalAction.SAVED)
            LocalAction.RESTORED -> changes.remove(LocalAction.DISMISSED)
            else -> {
                val last = events[action]
                if (last != null && now - last < 60_000L) return this
                if (last != null && action == LocalAction.OPENED) changes[LocalAction.REVISIT] = now
                changes[action] = now
            }
        }
        // A successful detail action must not replace richer card evidence with a sparse detail response.
        val useCard = work.hints.fromCard || !hints.fromCard && work.hints.primary.isNotEmpty()
        return InterestSignal(changes, if (work.hints.fromCard || topics.isEmpty()) work.interestTopics() else topics,
            if (useCard) work.hints else hints)
    }

    fun encode(): String = JSONObject().put("events", JSONObject().apply {
        events.forEach { (action, time) -> put(action.name, time) }
    }).put("topics", JSONArray(topics.toList())).put("primary", JSONArray(hints.primary.toList()))
        .put("secondary", JSONArray(hints.secondary.toList())).put("context", JSONArray(hints.context.toList()))
        .put("cues", JSONArray(hints.cues.toList()))
        .put("family", hints.family).put("visual", hints.visual).put("card", hints.fromCard).toString()

    companion object {
        fun decode(raw: String): InterestSignal? {
            val data = runCatching { JSONObject(raw) }.getOrNull() ?: return null
            val saved = data.optJSONObject("events")
            val times = mutableMapOf<LocalAction, Long>()
            if (saved != null) {
                for (action in LocalAction.entries) {
                    if (action == LocalAction.UNSAVED || action == LocalAction.RESTORED) continue
                    saved.optLong(action.name).takeIf { it > 0 }?.let { times[action] = it }
                }
            } else {
                // Older versions kept one update time for all positive actions. Use that
                // estimate once. Future impressions will only update their own clock.
                val updated = data.optLong("updated")
                times[LocalAction.SEEN] = data.optLong("seen")
                for (action in listOf(LocalAction.OPENED, LocalAction.SAVED, LocalAction.COPIED, LocalAction.DISMISSED))
                    if (data.optBoolean(action.name.lowercase())) times[action] = updated
            }
            return InterestSignal(times, data.strings("topics").intersect(interestTopicIds), readHints(data, stored = true))
        }
    }
}

/** Accessed only by the recommendation worker. Never persist artwork, text, scroll coordinates or drafts. */
internal class RecommendationMemory(context: Context) {
    private val storage = context.getSharedPreferences("local-recommendations", Context.MODE_PRIVATE)
    private val records = mutableMapOf<String, InterestSignal>()
    private var lastPrune = 0L

    init {
        val changes = storage.edit()
        val now = System.currentTimeMillis()
        for ((id, value) in storage.all) {
            val decoded = (value as? String)?.let(InterestSignal::decode)
            val row = decoded?.current(now)
            if (!workIdPattern.matches(id) || row == null) changes.remove(id) else {
                records[id] = row
                if (decoded !== row) changes.putString(id, row.encode())
            }
        }
        prune(now, changes)
        changes.apply()
    }

    fun snapshot(now: Long): Map<String, InterestSignal> {
        if (now - lastPrune >= signalDay / 24) storage.edit().also { prune(now, it) }.apply()
        return records
    }

    fun apply(works: List<Work>, action: LocalAction, now: Long): Boolean {
        val changes = storage.edit()
        var changed = false
        for (work in works) {
            if (!workIdPattern.matches(work.id)) continue
            val old = records[work.id]?.current(now)
            val next = (old ?: InterestSignal(emptyMap(), work.interestTopics(), work.hints)).withAction(work, action, now).current(now)
            if (next == old) continue
            changed = true
            if (next == null) {
                records.remove(work.id)
                changes.remove(work.id)
            } else {
                records[work.id] = next
                changes.putString(work.id, next.encode())
            }
        }
        if (!changed) return false
        prune(now, changes)
        changes.apply()
        return true
    }

    fun clear() {
        records.clear()
        storage.edit().clear().apply()
    }

    private fun prune(now: Long, changes: SharedPreferences.Editor) {
        if (now - lastPrune >= signalDay / 24) {
            val it = records.iterator()
            while (it.hasNext()) {
                val entry = it.next()
                val live = entry.value.current(now)
                if (live == null) {
                    changes.remove(entry.key)
                    it.remove()
                } else if (live !== entry.value) {
                    entry.setValue(live)
                    changes.putString(entry.key, live.encode())
                }
            }
            lastPrune = now
        }
        if (records.size > 1_000) {
            // Evict passive impressions first, in a batch to amortize a long scrolling session.
            val oldest = records.entries.sortedWith(compareBy({ entry -> entry.value.events.keys.any {
                it != LocalAction.SEEN && it != LocalAction.LINGER
            } }, { it.value.updated }))
            for (entry in oldest.take(records.size - 950)) {
                records.remove(entry.key)
                changes.remove(entry.key)
            }
        }
    }
}
