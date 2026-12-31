package ai.prompix.android.discover

import android.content.Context
import ai.prompix.android.data.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Base64
import kotlin.math.ln1p
import kotlin.math.pow
import kotlin.math.sqrt

private fun decay(now: Long, time: Long, days: Double) =
    .5.pow((now - time).coerceAtLeast(0).toDouble() / signalDay / days)

// At most one woman, photographed or drawn, in any four neighbouring works, and five works that
// show anyone in any eight. Neither chosen interests nor past opens lift it.
private const val WOMAN_EVERY = 4
private const val CAST_SPAN = 8
private const val ANYONE = 5
private val peopleSubjects = listOf("person", "group", "character", "woman", "man", "couple", "family", "child")
    .mapTo(mutableSetOf()) { "subject:$it" }

private data class Example(val signal: InterestSignal, val weight: Double, val active: Double = 0.0, val last: Long = 0L) {
    val cover by lazy(LazyThreadSafetyMode.NONE) { signal.hints.coverBits() }
}

private fun examples(records: Collection<InterestSignal>, now: Long): List<Example> {
    val likes = mutableListOf<Example>()
    val dislikes = mutableListOf<Example>()
    for (row in records) {
        val signal = row.current(now) ?: continue
        val dismissal = signal.events[LocalAction.DISMISSED]
        if (dismissal != null) {
            dislikes.add(Example(signal, -decay(now, dismissal, 14.0)))
            continue
        }
        var value = 0.0
        var active = 0.0
        var last = 0L
        for ((action, time) in signal.events) {
            val gain = when (action) {
                LocalAction.LINGER -> .14
                LocalAction.REVISIT -> .32
                LocalAction.READ -> .7
                // Opening is curiosity. Copying and saving say what someone wants.
                LocalAction.OPENED -> .5
                LocalAction.VERSION -> 1.5
                LocalAction.COPIED -> 2.4
                LocalAction.SAVED -> 3.0
                else -> continue
            }
            val days = when {
                gain < .5 -> 1.0
                gain <= 1 -> 7.0
                else -> 28.0
            }
            val score = gain * (.45 * decay(now, time, days) + .55 * decay(now, time, 1.0 / 48))
            last = maxOf(last, time)
            value += score
            if (action != LocalAction.LINGER && action != LocalAction.REVISIT) active += score
        }
        if (value > .03) likes.add(Example(signal, ln1p(value), ln1p(active), last))
    }
    // Scrolling past an old favourite cannot advance its position in this timeline.
    val weighted = likes.sortedByDescending { it.last }.mapIndexed { i, example ->
        val position = .46 + .54 * .5.pow(i / 4.0)
        example.copy(weight = example.weight * position, active = example.active * position)
    }
    return weighted.sortedByDescending { it.weight }.take(24) + dislikes.sortedBy { it.weight }.take(12)
}

private class Direction {
    var score = 0.0
    var works = 0
    var deliberate = false
    val eligible get() = score >= .78 && (works >= 2 || deliberate)
}

/** Compute the request once per session. Independent works count, not actions on one work. */
internal class SessionTopics(records: Collection<InterestSignal>, now: Long) {
    private val broad = mutableMapOf<String, Double>()
    private val directions = mutableMapOf<String, Direction>()
    val weights: Map<String, Double> get() = broad

    init {
        for ((signal, weight, active) in examples(records, now)) {
            for (topic in signal.topics) if (topic in interestTopicIds) {
                broad[topic] = broad.getOrDefault(topic, 0.0) + weight / sqrt(signal.topics.size.toDouble())
            }
            if (active == 0.0 && weight > 0) continue
            for (cue in signal.hints.cues) {
                if (!cue.startsWith("direction:")) continue
                val topic = cue.removePrefix("direction:")
                if (topic !in visualParents) continue
                val direction = directions.getOrPut(topic, ::Direction)
                if (weight < 0) direction.score += 1.4 * weight else {
                    direction.score += active
                    direction.works++
                    if (signal.events.keys.any { it == LocalAction.COPIED || it == LocalAction.VERSION || it == LocalAction.SAVED })
                        direction.deliberate = true
                }
            }
        }
    }

    fun select(chosen: Set<String>): List<String> {
        val picks = chosen.intersect(interestTopicIds).sorted().take(3).toMutableSet()
        val refined = mutableSetOf<String>()
        for ((topic, evidence) in directions.entries.sortedByDescending { it.value.score }) {
            if (!evidence.eligible) continue
            val parent = visualParents.getValue(topic)
            if (parent in refined || picks.size >= 3 && parent !in picks) continue
            picks.remove(parent)
            picks.add(topic)
            refined.add(parent)
        }
        for ((topic, score) in broad.entries.sortedByDescending { it.value }) {
            if (picks.size >= 3 || score < .75) break
            if (topic !in refined) picks.add(topic)
        }
        return picks.sorted()
    }
}

private fun WorkHints.coverBits(): ByteArray? = visual?.let {
    runCatching { Base64.getUrlDecoder().decode(it) }.getOrNull()?.takeIf { bytes -> bytes.size == 64 }
}

private fun similarity(a: ByteArray?, b: ByteArray?): Double {
    if (a == null || b == null) return 0.0
    var distance = 0
    for (i in a.indices) distance += Integer.bitCount((a[i].toInt() xor b[i].toInt()) and 255)
    // Ignore weak matches. This feature adds evidence, never a hard filter.
    return ((.38 - distance / 512.0) / .16).coerceIn(0.0, 1.0)
}

private fun visualAffinity(cues: Set<String>, source: Set<String>): Double {
    var focus = 0.0
    var extra = 0.0
    for (key in cues) {
        if (key !in source) continue
        if (key.startsWith("direction:")) {
            focus = maxOf(focus, when (key) {
                "direction:illustration" -> if ("direction:anime" in source || "direction:cartoon" in source) .24 else .84
                "direction:landscape" -> 1.1
                else -> 1.55
            })
        } else extra += when {
            key.startsWith("palette:") -> .1
            key.startsWith("light:") -> .22
            key.startsWith("layout:") -> .26
            else -> .36
        }
    }
    return focus + extra.coerceAtMost(.86)
}

// Remove the strongest example from each label before rewarding corroborating choices.
private fun corroboration(profile: List<Example>): Map<String, Double> {
    val totals = mutableMapOf<String, Double>()
    val peaks = mutableMapOf<String, Double>()
    for ((signal, weight, active) in profile) {
        if (active == 0.0) continue
        for (key in signal.hints.primary) {
            if (key in peopleSubjects || key == "style:photorealistic") continue
            totals[key] = totals.getOrDefault(key, 0.0) + weight
            peaks[key] = maxOf(weight, peaks.getOrDefault(key, 0.0))
        }
    }
    return totals.mapValues { (key, total) ->
        val gain = when {
            key.startsWith("useCase:") -> .45
            key.startsWith("subject:") -> 1.4
            else -> .9
        }
        ((total - peaks.getValue(key)) * gain).coerceAtMost(1.15)
    }
}

private fun relevance(work: Work, topics: Set<String>, bits: ByteArray?, example: Example): Double {
    val source = example.signal.hints
    fun word(key: String): Double {
        val factor = when (key) {
            in source.primary -> 1.0
            in source.secondary -> .36
            else -> return 0.0
        }
        return factor * when {
            key == "style:photorealistic" -> .28
            // Who is pictured says little about what a reader came for. Style and use say more.
            key in peopleSubjects -> .2
            key.startsWith("subject:") -> 1.1
            key.startsWith("useCase:") -> .84
            else -> 1.0
        }
    }
    val direct = work.hints.primary.sumOf(::word) + .36 * work.hints.secondary.sumOf(::word)
    val extra = work.hints.context.sumOf {
        when {
            it !in source.context -> 0.0
            it.startsWith("form:") -> .28
            it.startsWith("visible:") -> .18
            else -> .045
        }
    }
    val topic = if (topics.any(example.signal.topics::contains)) .24 else 0.0
    return direct.coerceAtMost(2.7) + extra.coerceAtMost(.65) + topic + .9 * similarity(bits, example.cover) +
        visualAffinity(work.hints.cues, source.cues)
}

private data class Candidate(val work: Work, val base: Double, val interest: Double)

/** Rank only a bounded, unseen window. Keep text and media in the slots supplied by the catalogue. */
internal fun rankWorks(candidates: List<Work>, records: Map<String, InterestSignal>, explicit: Set<String>, now: Long,
                       prefix: List<Work> = emptyList(), varied: Boolean = true): List<Work> {
    if (candidates.size < 2 || !varied && records.isEmpty() && explicit.isEmpty()) return candidates
    val profile = examples(records.values, now)
    val corroborated = corroboration(profile)
    val pool = candidates.take(144).mapIndexed { index, work ->
        val topics = work.interestTopics()
        val bits = work.hints.coverBits()
        var strongest = 0.0
        var support = 0.0
        var avoid = 0.0
        for (example in profile) {
            val match = relevance(work, topics, bits, example)
            if (example.weight > 0) {
                val evidence = match * example.weight
                strongest = maxOf(strongest, evidence)
                support += evidence
            } else {
                val same = work.hints.family != null && work.hints.family == example.signal.hints.family
                avoid = maxOf(avoid, -example.weight * if (same) 5.0 else (match - .72).coerceAtLeast(0.0))
            }
        }
        val events = records[work.id]?.current(now)?.events
        val last = maxOf(events?.get(LocalAction.SEEN) ?: 0, events?.get(LocalAction.OPENED) ?: 0)
        val repeat = if (last > 0) 2.6 * decay(now, last, 2.0) + 2 * decay(now, last, .5) else 0.0
        val chosen = if (topics.any(explicit::contains)) .45 else 0.0
        val recurring = work.hints.primary.maxOfOrNull { corroborated[it] ?: 0.0 } ?: 0.0
        val base = .52 / (1 + index / 9.0) - 1.4 * avoid - repeat
        Candidate(work, base, .6 * strongest + .62 * ln1p(support) + chosen + recurring)
    }.toMutableList()
    val output = ArrayList<Work>(candidates.size)
    val preceding = prefix.takeLast(8).toMutableList()
    while (pool.isNotEmpty() && output.size < 60) {
        val visual = candidates[output.size].imageUrl != null
        val explore = (prefix.size + output.size + 1) % 5 == 0
        val recentAuthors = preceding.takeLast(4).mapNotNull { it.creator?.id }
        val near = if (varied) preceding.takeLast(CAST_SPAN - 1).map { it.hints.figure } else emptyList()
        val again = "woman" in near.takeLast(WOMAN_EVERY - 1)
        val crowded = near.count { it != null } >= ANYONE
        var best = Double.NEGATIVE_INFINITY
        var chosen = -1
        for (index in pool.indices) {
            if ((pool[index].work.imageUrl != null) != visual) continue
            val (work, base, boost) = pool[index]
            val family = work.hints.family
            val creator = work.creator?.id
            val templateCost = if (family != null && preceding.any { it.hints.family == family }) 6.0 else 0.0
            val authorCost = if (creator != null && creator in recentAuthors) 3.0 else 0.0
            val figure = work.hints.figure
            val castCost = (if (again && figure == "woman") 30.0 else 0.0) + if (crowded && figure != null) 12.0 else 0.0
            val score = base - templateCost - authorCost - castCost + if (explore) 0.0 else boost
            if (score > best) {
                best = score
                chosen = index
            }
        }
        val next = pool.removeAt(chosen).work
        output.add(next)
        if (preceding.size == 8) preceding.removeAt(0)
        preceding.add(next)
    }
    // Keep the remaining candidates in server order inside each media lane.
    while (pool.isNotEmpty()) {
        val visual = candidates[output.size].imageUrl != null
        output.add(pool.removeAt(pool.indexOfFirst { (it.work.imageUrl != null) == visual }).work)
    }
    return output + candidates.drop(output.size)
}

class LocalRecommendations internal constructor(context: Context) {
    private val preferences = context.getSharedPreferences("explore", Context.MODE_PRIVATE)
    private val worker = Dispatchers.IO.limitedParallelism(1)
    private val scope = CoroutineScope(SupervisorJob() + worker)
    private val memory by lazy { RecommendationMemory(context) }
    private val enabled get() = preferences.getBoolean("learning", true)
    private val revision = MutableStateFlow(0L)
    internal val changes = revision.asStateFlow()

    fun record(work: Work, action: LocalAction) = record(listOf(work), action)

    fun record(works: List<Work>, action: LocalAction) {
        if (works.isEmpty()) return
        val removal = action == LocalAction.UNSAVED || action == LocalAction.RESTORED
        if (!enabled && !removal) return
        scope.launch {
            if (!enabled && !removal) return@launch
            if (memory.apply(works, action, System.currentTimeMillis()) && action != LocalAction.SEEN) revision.value++
        }
    }

    suspend fun ranked(items: List<Work>, explicit: Set<String>, prefix: List<Work> = emptyList(),
                       varied: Boolean = true): List<Work> = withContext(worker) {
        val now = System.currentTimeMillis()
        rankWorks(items, if (enabled) memory.snapshot(now) else emptyMap(), explicit, now, prefix, varied)
    }

    suspend fun suggestedTopics(chosen: Set<String> = emptySet()): List<String> = withContext(worker) {
        val now = System.currentTimeMillis()
        val records = if (enabled) memory.snapshot(now).values else emptyList()
        SessionTopics(records, now).select(chosen)
    }

    fun clear() { scope.launch { memory.clear(); revision.value++ } }

    companion object {
        @Volatile private var shared: LocalRecommendations? = null
        fun get(context: Context): LocalRecommendations = shared ?: synchronized(this) {
            shared ?: LocalRecommendations(context.applicationContext).also { shared = it }
        }
    }
}
