package ai.prompix.android.discover

import android.content.Context
import android.content.SharedPreferences
import ai.prompix.android.data.Work
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import kotlin.math.pow

enum class LocalAction { SEEN, OPENED, SAVED, UNSAVED, COPIED, DISMISSED }

internal data class InterestSignal(
    val updated: Long,
    val seen: Long,
    val topics: Set<String>,
    val opened: Boolean = false,
    val saved: Boolean = false,
    val copied: Boolean = false,
    val dismissed: Boolean = false
)

private val topicAliases = mapOf(
    "portrait" to setOf("portrait", "portraits", "person", "character", "characters"),
    "fashion" to setOf("fashion", "apparel", "outfits"),
    "illustration" to setOf("illustration", "posters", "anime", "comics", "hand-drawn"),
    "product" to setOf("product", "product-ads", "packaging", "brand"),
    "cinema" to setOf("cinema", "video", "short-films", "storyboards"),
    "lifestyle" to setOf("lifestyle", "travel", "landscape", "architecture", "nature")
)
private val day = TimeUnit.DAYS.toMillis(1)

internal fun Work.interestTopics(): Set<String> {
    val assigned = topics.intersect(topicAliases.keys)
    if (assigned.isNotEmpty()) return assigned
    val clues = tags.toSet() + kind
    return topicAliases.filterValues { aliases -> aliases.any { it in clues } }.keys
}

internal fun interestWeights(records: Collection<InterestSignal>, now: Long): Map<String, Double> {
    val weights = mutableMapOf<String, Double>()
    for (record in records) {
        if (record.topics.isEmpty() || now - record.updated > 90 * day) continue
        val engagement = (if (record.opened) 1 else 0) + (if (record.copied) 2 else 0) + (if (record.saved) 4 else 0)
        val strength = when {
            record.dismissed -> -5.0
            engagement > 0 -> engagement.toDouble()
            record.seen > 0 -> -.15
            else -> 0.0
        }
        val weight = strength * .5.pow((now - record.updated).coerceAtLeast(0).toDouble() / (21 * day)) / record.topics.size
        record.topics.forEach { weights[it] = weights.getOrDefault(it, 0.0) + weight }
    }
    return weights
}

/** Keep the server's mix of illustrated and text slots while diversifying each incoming page. */
internal fun rankWorks(candidates: List<Work>, records: Map<String, InterestSignal>, explicit: Set<String>, now: Long): List<Work> {
    if (candidates.size < 2 || records.isEmpty() && explicit.isEmpty()) return candidates
    val learned = interestWeights(records.values, now)
    val scores = candidates.mapIndexed { index, work ->
        val topics = work.interestTopics()
        val affinity = topics.sumOf { (learned[it] ?: 0.0).coerceIn(-6.0, 6.0) + if (it in explicit) 3.0 else 0.0 }
        val seen = records[work.id]?.seen ?: 0L
        val penalty = when {
            seen <= 0 -> 0.0
            now - seen < day -> 9.0
            now - seen < 7 * day -> 4.0
            else -> 0.0
        }
        affinity / topics.size.coerceAtLeast(1) - penalty - index.toDouble() / candidates.size
    }
    val remaining = candidates.indices.toMutableList()
    val ranked = ArrayList<Work>(candidates.size)
    for ((slot, original) in candidates.withIndex()) {
        val eligible = remaining.filter { (candidates[it].imageUrl != null) == (original.imageUrl != null) }
        val exploration = slot % 5 == 4
        val previousCreators = ranked.takeLast(3).mapNotNull { it.creator?.id }
        val choice = eligible.maxByOrNull { index ->
            val creator = candidates[index].creator?.id
            val crowding = if (creator == null) 0 else previousCreators.count { it == creator } * 3
            val freshness = records[candidates[index].id]?.seen?.takeIf { it > 0 && now - it < day }
            val score = if (exploration) -index.toDouble() / candidates.size - if (freshness != null) 9 else 0 else scores[index]
            score - crowding
        } ?: remaining.first()
        remaining.remove(choice)
        ranked.add(candidates[choice])
    }
    return ranked
}

/** Only public work IDs, topic IDs and local actions are retained. This class has no network transport. */
class LocalRecommendations private constructor(context: Context) {
    private val preferences = context.getSharedPreferences("explore", Context.MODE_PRIVATE)
    private val storage = context.getSharedPreferences("local-recommendations", Context.MODE_PRIVATE)
    private val worker = Dispatchers.IO.limitedParallelism(1)
    private val scope = CoroutineScope(SupervisorJob() + worker)
    private val records: MutableMap<String, InterestSignal> by lazy { readRecords() }
    private var prunedAt = 0L

    fun record(work: Work, action: LocalAction) = record(listOf(work), action)

    fun record(works: List<Work>, action: LocalAction) {
        if (works.isEmpty()) return
        scope.launch {
            if (!preferences.getBoolean("learning", true)) return@launch
            val now = System.currentTimeMillis()
            val changes = storage.edit()
            for (work in works) {
                val old = records[work.id] ?: InterestSignal(now, 0L, work.interestTopics())
                if (action == LocalAction.SEEN && now - old.seen < 60_000) continue
                val next = when (action) {
                    LocalAction.SEEN -> old.copy(updated = now, seen = now)
                    LocalAction.OPENED -> old.copy(updated = now, opened = true)
                    LocalAction.COPIED -> old.copy(updated = now, copied = true)
                    LocalAction.SAVED -> old.copy(updated = now, saved = true)
                    LocalAction.UNSAVED -> old.copy(updated = now, saved = false)
                    LocalAction.DISMISSED -> old.copy(updated = now, dismissed = true)
                }
                records[work.id] = next
                changes.putString(work.id, encode(next))
            }
            prune(now, changes)
            changes.apply()
        }
    }

    suspend fun ranked(items: List<Work>, explicit: Set<String>): List<Work> = withContext(worker) {
        rankWorks(items, if (preferences.getBoolean("learning", true)) records else emptyMap(), explicit, System.currentTimeMillis())
    }

    suspend fun suggestedTopics(): List<String> = withContext(worker) {
        if (!preferences.getBoolean("learning", true)) emptyList() else
            interestWeights(records.values, System.currentTimeMillis()).entries.filter { it.value > 0 }
                .sortedWith(compareByDescending<Map.Entry<String,Double>> { it.value }.thenBy { it.key }).map { it.key }
    }

    fun clear() { scope.launch { records.clear(); storage.edit().clear().apply() } }

    private fun prune(now: Long, changes: SharedPreferences.Editor) {
        if (now - prunedAt >= TimeUnit.HOURS.toMillis(1)) {
            records.entries.removeAll { (id, signal) ->
                (now - signal.updated > 90 * day).also { expired -> if (expired) changes.remove(id) }
            }
            prunedAt = now
        }
        while (records.size > 3_000) {
            val oldest = records.minByOrNull { it.value.updated }?.key ?: break
            records.remove(oldest); changes.remove(oldest)
        }
    }

    private fun readRecords(): MutableMap<String, InterestSignal> {
        val result = mutableMapOf<String, InterestSignal>()
        for ((id, raw) in storage.all) {
            val json = (raw as? String)?.let { runCatching { JSONObject(it) }.getOrNull() } ?: continue
            val array = json.optJSONArray("topics") ?: continue
            val topics = (0 until array.length()).mapNotNull { i -> array.optString(i).takeIf(topicAliases::containsKey) }.toSet()
            result[id] = InterestSignal(json.optLong("updated"), json.optLong("seen"), topics,
                json.optBoolean("opened"), json.optBoolean("saved"), json.optBoolean("copied"), json.optBoolean("dismissed"))
        }
        return result
    }

    private fun encode(signal: InterestSignal): String = JSONObject().put("updated", signal.updated).put("seen", signal.seen)
        .put("topics", JSONArray(signal.topics.toList())).put("opened", signal.opened).put("saved", signal.saved)
        .put("copied", signal.copied).put("dismissed", signal.dismissed).toString()

    companion object {
        @Volatile private var shared: LocalRecommendations? = null
        fun get(context: Context): LocalRecommendations = shared ?: synchronized(this) {
            shared ?: LocalRecommendations(context.applicationContext).also { shared = it }
        }
    }
}
