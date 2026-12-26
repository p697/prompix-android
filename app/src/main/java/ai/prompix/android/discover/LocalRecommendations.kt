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

private fun InterestSignal.strength(now: Long): Double {
    events[LocalAction.DISMISSED]?.let { return -1.4 * decay(now, it, 14.0) }
    return ln1p(events.entries.sumOf { (action, time) ->
        val value = when (action) {
            LocalAction.LINGER -> .12
            LocalAction.REVISIT -> .35
            LocalAction.READ -> .7
            LocalAction.OPENED -> 1.0
            LocalAction.VERSION -> 1.6
            LocalAction.COPIED -> 2.4
            LocalAction.SAVED -> 3.0
            else -> return@sumOf 0.0
        }
        val days = when {
            value < .7 -> 1.0
            value <= 1 -> 7.0
            else -> 28.0
        }
        value * (.45 * decay(now, time, days) + .55 * decay(now, time, 1.0 / 48))
    })
}

private data class Example(val signal: InterestSignal, val weight: Double) {
    val cover = signal.hints.coverBits()
}

private fun examples(records: Collection<InterestSignal>, now: Long): List<Example> {
    val recent = records.mapNotNull { it.current(now) }.mapNotNull { signal ->
        val weight = signal.strength(now)
        if (kotlin.math.abs(weight) <= .03) null else signal to weight
    }
    // Scrolling past an old favourite cannot advance its position in this timeline.
    val likes = recent.filter { it.second > 0 }.sortedByDescending { (signal, _) ->
        signal.events.filterKeys { it != LocalAction.SEEN }.values.maxOrNull()
    }.mapIndexed { i, (signal, weight) -> signal to weight * (.45 + .55 * .5.pow(i / 4.0)) }
    val dislikes = recent.filter { it.second < 0 }.sortedBy { it.second }
    return (likes.sortedByDescending { it.second }.take(24) + dislikes.take(12)).map { Example(it.first, it.second) }
}

internal fun interestWeights(records: Collection<InterestSignal>, now: Long): Map<String, Double> {
    val result = mutableMapOf<String, Double>()
    for ((signal, weight) in examples(records, now)) {
        for (topic in signal.topics) result[topic] = result.getOrDefault(topic, 0.0) + weight / sqrt(signal.topics.size.toDouble())
    }
    return result
}

private fun WorkHints.coverBits(): ByteArray? = visual?.let {
    runCatching { Base64.getUrlDecoder().decode(it) }.getOrNull()?.takeIf { bytes -> bytes.size == 64 }
}

private fun similarity(a: ByteArray?, b: ByteArray?): Double {
    if (a == null || b == null) return 0.0
    var distance = 0
    for (i in a.indices) distance += Integer.bitCount((a[i].toInt() xor b[i].toInt()) and 255)
    // Ignore weak matches. This feature adds evidence, never a hard filter.
    return ((194 - distance) / 82.0).coerceIn(0.0, 1.0)
}

private fun relevance(work: Work, topics: Set<String>, bits: ByteArray?, example: Example): Double {
    val source = example.signal.hints
    fun word(key: String): Double {
        val factor = when (key) {
            in source.primary -> 1.0
            in source.secondary -> .35
            else -> return 0.0
        }
        return factor * when {
            key == "style:photorealistic" || key == "subject:person" -> .25
            key.startsWith("subject:") -> 1.15
            key.startsWith("useCase:") -> .8
            else -> 1.0
        }
    }
    val direct = work.hints.primary.sumOf(::word) + .35 * work.hints.secondary.sumOf(::word)
    val extra = work.hints.context.sumOf {
        when {
            it !in source.context -> 0.0
            it.startsWith("form:") -> .28
            it.startsWith("visible:") -> .18
            else -> .04
        }
    }
    val topic = if (topics.any(example.signal.topics::contains)) .25 else 0.0
    return direct.coerceAtMost(2.8) + extra.coerceAtMost(.65) + topic + .9 * similarity(bits, example.cover)
}

private data class Candidate(val work: Work, val base: Double, val interest: Double)

/** Rank only a bounded, unseen window. Keep text and media in the slots supplied by the catalogue. */
internal fun rankWorks(candidates: List<Work>, records: Map<String, InterestSignal>, explicit: Set<String>, now: Long,
                       prefix: List<Work> = emptyList()): List<Work> {
    if (candidates.size < 2 || records.isEmpty() && explicit.isEmpty()) return candidates
    val profile = examples(records.values, now)
    val pool = candidates.take(60).mapIndexed { index, work ->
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
                avoid = maxOf(avoid, -example.weight * if (same) 5.0 else (match - .7).coerceAtLeast(0.0))
            }
        }
        val events = records[work.id]?.current(now)?.events
        val last = maxOf(events?.get(LocalAction.SEEN) ?: 0, events?.get(LocalAction.OPENED) ?: 0)
        val repeat = if (last > 0) 2.6 * decay(now, last, 2.0) else 0.0
        val chosen = if (topics.any(explicit::contains)) .8 else 0.0
        val base = .55 / (1 + index / 9.0) - avoid - repeat
        Candidate(work, base, .6 * strongest + .62 * ln1p(support) + chosen)
    }.toMutableList()
    val output = ArrayList<Work>(candidates.size)
    val preceding = prefix.takeLast(8).toMutableList()
    while (pool.isNotEmpty()) {
        val visual = candidates[output.size].imageUrl != null
        val explore = (prefix.size + output.size + 1) % 5 == 0
        val chosen = pool.indices.filter { (pool[it].work.imageUrl != null) == visual }.maxBy { index ->
            val (work, base, boost) = pool[index]
            val family = work.hints.family
            val creator = work.creator?.id
            val templateCost = if (family != null && preceding.any { it.hints.family == family }) 6.0 else 0.0
            val authorCost = if (creator != null && preceding.takeLast(4).any { it.creator?.id == creator }) 3.0 else 0.0
            base - templateCost - authorCost + if (explore) 0.0 else boost
        }
        val next = pool.removeAt(chosen).work
        output.add(next)
        if (preceding.size == 8) preceding.removeAt(0)
        preceding.add(next)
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

    suspend fun ranked(items: List<Work>, explicit: Set<String>, prefix: List<Work> = emptyList()): List<Work> = withContext(worker) {
        val now = System.currentTimeMillis()
        rankWorks(items, if (enabled) memory.snapshot(now) else emptyMap(), explicit, now, prefix)
    }

    suspend fun suggestedTopics(): List<String> = withContext(worker) {
        val now = System.currentTimeMillis()
        if (!enabled) emptyList() else interestWeights(memory.snapshot(now).values, now).entries.filter { it.value >= .75 }
            .sortedWith(compareByDescending<Map.Entry<String, Double>> { it.value }.thenBy { it.key }).map { it.key }
    }

    fun clear() { scope.launch { memory.clear(); revision.value++ } }

    companion object {
        @Volatile private var shared: LocalRecommendations? = null
        fun get(context: Context): LocalRecommendations = shared ?: synchronized(this) {
            shared ?: LocalRecommendations(context.applicationContext).also { shared = it }
        }
    }
}
