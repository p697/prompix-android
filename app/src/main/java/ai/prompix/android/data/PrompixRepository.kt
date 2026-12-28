package ai.prompix.android.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import java.io.IOException
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.json.JSONArray
import org.json.JSONObject

/** A page that has waited longer than this has missed too many new works. */
private const val ASIDE_LIFE = 3 * 24 * 60 * 60 * 1000L

class PrompixRepository internal constructor(
    context: Context,
    private val database: LibraryDatabase,
    private val transport: FeedTransport,
    private val onVisibilityChanged: () -> Unit = {},
) {
    constructor(context: Context, onVisibilityChanged: () -> Unit = {}) :
        this(context, LibraryDatabase(context.applicationContext), FeedTransport(), onVisibilityChanged)
    private val removals = Mutex()
    private val copyChanges = Mutex()
    private val synced = MutableStateFlow(false)
    internal val removalsReady = synced.asStateFlow()
    private val previews = PinnedPreviews(context.applicationContext)
    private val previewLock = Mutex()
    private val studio = StudioEdition(context.applicationContext)
    private fun localImage(work: Work) = previews.local(studio.localImage(work))
    val library: Flow<LibraryState> = database.library.map { state ->
        state.copy(works = state.works.map(::localImage), versions = state.versions.map { it.copy(work = localImage(it.work)) },
            copied = state.copied.map { it.copy(work = localImage(it.work)) })
    }.flowOn(Dispatchers.IO)

    suspend fun feed(query: FeedQuery = FeedQuery(), cursor: String? = null, release: String? = null): Page<Work> = readContent {
        val parameters = query.forPage(cursor, null).parameters()
        val url = transport.url("feed", parameters + ("cursor" to cursor))
        // Persist only the opening page. Seeds are private to one browsing session.
        val cacheKey = transport.url("feed", parameters - "seed").toString()
        val (body, offline) = fetchPage("feed", url, cacheKey, cursor, query.pageFallback())
        val page = readPage(body, release, cursor, { decodeCard(it, query.locale) }, Work::id)
        // A fresh public list can restore a work whose presentation changed back to general.
        if (!offline && cursor == null) {
            val restored = database.read { strings("SELECT id FROM withheld").toSet().intersect(page.items.filter(Work::general).map(Work::id).toSet()) }
            if (restored.isNotEmpty()) {
                database.write { restored.forEach { delete("withheld", "id=?", arrayOf(it)) } }
                onVisibilityChanged()
            }
        }
        val visible = database.write(notify = false) {
            if (!offline) {
                page.items.forEach { studio.observe(this, it, current = cursor == null) }
                if (cursor == null) keepResponse(cacheKey, body.toString())
            }
            visibleWorks(page.items, hideCreators = query.creator == null, hideDismissed = query.sort == "recommended" || query.like != null).map(studio::localImage)
        }
        page.copy(items = visible, matchedTopic = if (cursor == null && query.recoverTopic) body.recoveredTopic() else null,
            nextCursor = if (offline) null else page.nextCursor, offline = offline)
    }

    /** Draw the last completed opening page before the live refresh finishes. A stored cursor is never reused. */
    suspend fun cachedFeed(query: FeedQuery): Page<Work>? = readContent {
        val key = transport.url("feed", query.parameters() - "seed").toString()
        database.read {
            val body = cachedPage(key, query.pageFallback())?.let(::JSONObject) ?: return@read null
            val page = readPage(body, null, null, { decodeCard(it, query.locale) }, Work::id)
            page.copy(matchedTopic = if (query.recoverTopic) body.recoveredTopic() else null,
                items = visibleWorks(page.items, hideCreators = query.creator == null, hideDismissed = query.sort == "recommended" || query.like != null).map(studio::localImage), nextCursor = null, offline = true)
        }
    }

    /** Asks for a page of the next visit during this one. It has a seed, a cursor and a release of its own. */
    suspend fun setAside(query: FeedQuery, generation: Long = 0L, pictures: suspend (List<Work>) -> Unit) = readContent {
        val body = transport.fetch(transport.url("feed", query.parameters()))
        val page = readPage(body, null, null, { decodeCard(it, query.locale) }, Work::id)
        // The page of before stays until this one has all it needs.
        pictures(page.items)
        val kept = JSONObject().put("generation", generation).put("page", body).put("seed", query.seed).put("interests", JSONArray(query.interests)).put("at", System.currentTimeMillis())
        database.write(notify = false) { keepResponse(asideKey(query.locale), kept.toString()) }
    }

    /** The page set aside for this visit. After a visit too short to fetch another, the next one gets it once more. */
    suspend fun aside(locale: String = contentLocale(), youngerThan: Long = ASIDE_LIFE, generation: Long = 0L): Pair<FeedQuery, Page<Work>>? = readContent {
        database.write(notify = false) {
            val kept = one("SELECT data FROM cache WHERE key=?", asideKey(locale))?.let(::JSONObject) ?: return@write null
            if (kept.optLong("generation") != generation) return@write null
            if (System.currentTimeMillis() - kept.getLong("at") !in 0..youngerThan) return@write null
            val topics = kept.getJSONArray("interests")
            val query = FeedQuery(sort = "recommended", seed = kept.getString("seed"), locale = locale, interests = List(topics.length(), topics::getString))
            val body = kept.getJSONObject("page")
            val page = readPage(body, null, null, { decodeCard(it, locale) }, Work::id)
            keepResponse(transport.url("feed", query.parameters() - "seed").toString(), body.toString())
            query to page.copy(items = visibleWorks(page.items).map(studio::localImage))
        }
    }

    private fun asideKey(locale: String) = "aside/$locale"

    /** A separate offline edition, never a ranked feed page or a pagination source. */
    suspend fun bundledHome(query: FeedQuery): List<Work> = if (!studio.eligible(query)) emptyList()
        else readContent { database.read { studio.home(this, query.locale) } }

    // Reuse a previously cached parent page if a new direction is unavailable offline.
    // The fallback never supplies a cursor or triggers another network request.
    private fun FeedQuery.pageFallback(): String? = when {
        recoverTopic -> transport.url("feed", parameters() - "seed" - "recover").toString()
        sort == "recommended" && q.isBlank() && interests.any(visualParents::containsKey) -> {
            val broad = copy(interests = interests.map { visualParents[it] ?: it })
            transport.url("feed", broad.parameters() - "seed").toString()
        }
        else -> null
    }

    private fun SQLiteDatabase.cachedPage(key: String, fallback: String?) =
        one("SELECT data FROM cache WHERE key=?", key) ?: fallback?.let { one("SELECT data FROM cache WHERE key=?", it) }

    private suspend fun fetchPage(path: String, url: okhttp3.HttpUrl, key: String, cursor: String?,
                                  fallback: String? = null): Pair<JSONObject, Boolean> {
        try {
            return transport.fetch(url) to false
        } catch (error: IOException) {
            if (cursor != null && (path == "feed" || path == "creators") && error is ContentUnavailable && error.status in setOf(400, 410)) throw SnapshotExpired()
            if (!error.allowsOffline || cursor != null) throw error
            val cached = database.read { cachedPage(key, fallback) } ?: throw error
            return JSONObject(cached) to true
        }
    }

    suspend fun detail(id: String, revision: String? = null, locale: String = contentLocale()): Work = readContent {
        require(workIdPattern.matches(id))
        database.read { requireAvailable(id) }
        val url = transport.url("contents/" + id, mapOf("revision" to revision, "locale" to locale))
        val body = try {
            transport.fetch(url, 2_000_000L)
        } catch (error: IOException) {
            if (error is ContentUnavailable && error.status == 410) {
                database.write { forgetWork(id); previews.remove(id) }
                onVisibilityChanged()
            }
            if (error is ContentUnavailable && error.status == 404 && studio.includes(id, revision)) {
                database.write {
                    if (revision == null) {
                        execSQL("INSERT OR IGNORE INTO withheld(id) VALUES(?)", arrayOf(id))
                        delete("cache", "work=? OR work IS NULL", arrayOf(id))
                    } else {
                        // Historical revisions have their own detail URL. Other saved revisions remain valid.
                        execSQL("INSERT OR REPLACE INTO metadata(key,value) VALUES(?,?)", arrayOf("studio-missing/$id", revision))
                        delete("cache", "work=? AND revision=?", arrayOf(id, revision))
                    }
                }
                onVisibilityChanged()
            }
            if (!error.allowsOffline) throw error
            return@readContent cachedDetail(id, revision, locale) ?: throw error
        }
        val item = body.getJSONObject("item")
        if (item.string("id") != id) throw InvalidResponse()
        if (item.string("presentation") != "general") {
            database.write {
                // A reversible audience change hides cached copies without erasing authored versions.
                execSQL("INSERT OR IGNORE INTO withheld(id) VALUES(?)", arrayOf(id))
                delete("cache", "work=? OR work IS NULL", arrayOf(id))
                previews.remove(id)
            }
            onVisibilityChanged()
            throw ContentUnavailable(404)
        }
        val work = decodeDetail(body, locale)
        if (work.id != id || (revision != null && revision != work.revision) || work.originalPrompt.isBlank()) throw InvalidResponse()
        database.write(notify = false) {
            requireAvailable(id)
            if (studio.includes(id, work.revision)) {
                delete("metadata", "key=? AND value=?", arrayOf("studio-missing/$id", work.revision))
            }
            studio.observe(this, work, current = revision == null)
            keepResponse("detail/" + id + "/" + work.revision + "/" + locale, body.toString(), id, work.revision, locale)
        }
        studio.localImage(work)
    }

    /** A public Studio selection shares the work ID, never a cache entry, with the original. */
    internal suspend fun sampleDetail(id: String, index: Int, locale: String): Work {
        require(index in 0..3 && id.startsWith("fp-") && workIdPattern.matches(id))
        database.read { requireAvailable(id) }
        val url = "https://prompix.ai/api/sample/$id/$index".toHttpUrl().newBuilder().addQueryParameter("locale", locale).build()
        try {
            return readContent {
                val body = transport.fetch(url, 2_000_000L)
                val work = decodeDetail(body, locale)
                if (work.id != id || work.sample != index || !work.general || work.prompt.isBlank() || work.imageUrl == null)
                    throw InvalidResponse()
                database.write(notify = false) {
                    requireAvailable(id, work.revision)
                    keepResponse("sample/$id/$index/$locale", body.toString(), id, work.revision, locale)
                }
                localImage(work)
            }
        } catch (error: IOException) {
            if (error is ContentUnavailable && error.status == 410) {
                database.write { forgetWork(id); previews.remove(id) }
                onVisibilityChanged()
                throw error
            }
            if (error.allowsOffline) cachedDetail(id, locale = locale, sample = index)?.let { return it }
            else database.write(notify = false) { delete("cache", "key=?", arrayOf("sample/$id/$index/$locale")) }
            return detail(id, locale = locale)
        }
    }

    suspend fun cachedDetail(id: String, revision: String? = null, locale: String = contentLocale(), sample: Int? = null): Work? = readContent {
        database.read {
            requireAvailable(id, revision)
            val missing = one("SELECT value FROM metadata WHERE key=?", "studio-missing/$id")
            val query = "SELECT data FROM cache WHERE work=? AND locale=? AND key GLOB ?" +
                (if (revision == null) "" else " AND revision=?") + " ORDER BY touched DESC,rowid DESC LIMIT 1"
            val pattern = if (sample == null) "detail/*" else "sample/$id/$sample/*"
            val args = listOfNotNull(id, locale, pattern, revision).toTypedArray()
            val cached = one(query, *args)
            if (cached != null) return@read localImage(decodeDetail(JSONObject(cached), locale))
            val kept = one("SELECT data FROM works WHERE id=?", id)?.let(::JSONObject)
            if (kept != null && kept.string("revision") != missing && (revision == null || revision == kept.string("revision"))) {
                val saved = localImage(decodeDetail(kept, locale))
                if (saved.sample != sample) return@read if (sample == null) studio.detail(this, id, revision, locale) else null
                if (sample == null && locale != "original" && saved.locale != locale) {
                    studio.detail(this, id, saved.revision, locale)?.let { return@read it }
                }
                return@read saved
            }
            if (sample == null) studio.detail(this, id, revision, locale) else null
        }
    }

    suspend fun creators(q: String = "", cursor: String? = null, release: String? = null, sort: String? = null, kind: String? = null): Page<Creator> = readContent {
        // The service accepts a kind filter only on its sorted creator directory.
        val order = sort ?: kind?.let { "recommended" }
        val url = transport.url("creators", mapOf("q" to q.trim(), "cursor" to cursor, "supports" to "game", "limit" to "30", "sort" to order, "kind" to kind))
        val (body, offline) = fetchPage("creators", url, url.toString(), cursor)
        val page = readPage(body, release, cursor, { row ->
            val creator = row.getJSONObject("creator").asCreator(row.getInt("count"))
            val preview = row.optJSONObject("preview")?.let { decodeCard(it, "original") }?.takeIf { it.creator?.id == creator.id }
            creator.copy(previewUrl = preview?.previewUrl, previewWorkId = preview?.id)
        }, Creator::id)
        val (hidden, excluded) = database.write(notify = false) {
            if (cursor == null && !offline) keepResponse(url.toString(), body.toString())
            strings("SELECT id FROM creators WHERE hidden=1").toSet() to strings("SELECT id FROM removed UNION SELECT id FROM withheld").toSet()
        }
        val visible = page.items.filter { it.id !in hidden }.map { creator ->
            if (creator.previewWorkId in excluded) creator.copy(previewWorkId = null, previewUrl = null) else creator
        }
        page.copy(items = visible, nextCursor = if (offline) null else page.nextCursor, offline = offline)
    }

    suspend fun pack(date: String = LocalDate.now().toString(), locale: String = contentLocale()): Issue = readContent {
        val url = transport.url("pack", mapOf("date" to date, "locale" to locale))
        val (body, offline) = fetchPage("pack", url, url.toString(), null)
        readIssue(url, body, offline, locale)
    }

    /** The issue as it was last read. The network may still have a newer answer. */
    suspend fun keptPack(date: String, locale: String = contentLocale()): Issue? = readContent {
        val url = transport.url("pack", mapOf("date" to date, "locale" to locale))
        kept(url)?.let { readIssue(url, it, kept = true, locale) }
    }

    private suspend fun kept(url: okhttp3.HttpUrl): JSONObject? =
        database.read { one("SELECT data FROM cache WHERE key=?", url.toString()) }?.let(::JSONObject)

    private suspend fun readIssue(url: okhttp3.HttpUrl, body: JSONObject, kept: Boolean, locale: String): Issue {
        val theme = body.getJSONObject("theme")
        val cards = body.getJSONArray("items").objects().map { decodeCard(it, locale) }
        val title = body.string("title") ?: theme.getString(if (locale.startsWith("zh")) "zh" else "en")
        val items = database.write(notify = false) {
            if (!kept) keepResponse(url.toString(), body.toString())
            visibleWorks(cards, hideDismissed = false)
        }
        return Issue(body.getString("date"), title, items, body.optInt("number").takeIf { it > 0 })
    }

    suspend fun browse(kind: String? = null, facet: String? = null, locale: String = contentLocale()): Browse = readContent {
        val url = browseUrl(kind, facet, locale)
        val (body, offline) = fetchPage("browse", url, url.toString(), null)
        readBrowse(url, body, offline, locale)
    }

    /** The directory as it was last read. The network may still have a newer answer. */
    suspend fun keptBrowse(kind: String? = null, locale: String = contentLocale()): Browse? = readContent {
        val url = browseUrl(kind, null, locale)
        kept(url)?.let { readBrowse(url, it, kept = true, locale) }
    }

    /** What every other choice beside these would leave on a wall. Never kept: an old number would dim a word that leads somewhere. */
    suspend fun filterCounts(wall: WallCount): FilterCounts = readContent {
        val body = transport.fetch(transport.url("filters", mapOf("kind" to wall.kind, "facet" to wall.facet, "modelFamily" to wall.modelFamily, "creator" to wall.creator)))
        val hidden = database.read { strings("SELECT id FROM creators WHERE hidden=1").toSet() }
        body.asFilterCounts().let { counts -> counts.copy(creators = counts.creators.filter { it.id !in hidden }) }
    }

    private fun browseUrl(kind: String?, facet: String?, locale: String) =
        transport.url("browse", mapOf("kind" to kind, "facet" to facet, "locale" to locale, "supports" to "game"))

    private suspend fun readBrowse(url: okhttp3.HttpUrl, body: JSONObject, kept: Boolean, locale: String): Browse {
        val covers = body.objects("useCovers").map { it.getString("id") to decodeCard(it.getJSONObject("cover"), locale) }
        val allowed = database.write(notify = false) {
            if (!kept) keepResponse(url.toString(), body.toString())
            visibleWorks(covers.map { it.second }).mapTo(mutableSetOf()) { it.id }
        }
        val images = covers.filter { it.second.id in allowed }.associate { it.first to (it.second.previewUrl ?: it.second.imageUrl) }
        fun facets(list: List<JSONObject>) = list.filter { it.optInt("count") > 0 }.map { entry ->
            val id = entry.getString("id")
            Facet(id, entry.string("name") ?: id.replace('-', ' '), entry.getInt("count"), images[id])
        }
        val groups = body.optJSONObject("facets") ?: JSONObject()
        return Browse(facets(groups.objects("useCase")), facets(groups.objects("style")), facets(groups.objects("subject")), facets(body.objects("modelFamilies")))
    }

    suspend fun syncRemovals() = removals.withLock {
        synced.value = false
        readContent { synchronizeRemovedPages() }
        synced.value = true
    }

    private suspend fun synchronizeRemovedPages() {
        var after = database.read { one("SELECT value FROM metadata WHERE key='removedThrough'") ?: "0" }
        do {
            val body = transport.fetch(transport.url("removals", mapOf("after" to after)), 150_000)
            val entries = body.getJSONArray("items").objects()
            var previous = after.toLong()
            if (entries.size > 500) throw InvalidResponse()
            for (entry in entries) {
                val sequence = entry.getString("sequence").toLongOrNull() ?: throw InvalidResponse()
                if (sequence <= previous || !workIdPattern.matches(entry.getString("id"))) throw InvalidResponse()
                previous = sequence
            }
            val next = body.getString("nextAfter")
            val more = body.getBoolean("hasMore")
            if (next != previous.toString() || (entries.isEmpty() && more)) throw InvalidResponse()
            if (entries.isNotEmpty()) database.write {
                entries.forEach {
                    val id = it.getString("id")
                    forgetWork(id)
                    previews.remove(id)
                }
                execSQL("INSERT OR REPLACE INTO metadata(key,value) VALUES('removedThrough',?)", arrayOf(next))
            }
            if (entries.isNotEmpty()) onVisibilityChanged()
            after = next
        } while (more)
    }

    /** Called only after the clipboard accepts the text. No text or clipboard content is read back. */
    internal suspend fun rememberCopy(work: Work, version: String? = null): Boolean {
        if (!work.general) return false
        // Once the clipboard has accepted a copy, finish the short transaction even if the reader closes.
        return try {
            withContext(NonCancellable) { storeCopy(work, version) }
            true
        } catch (_: ContentUnavailable) {
            false // A concurrent removal wins.
        } catch (_: android.database.sqlite.SQLiteException) {
            false // Clipboard success is independent of available disk space.
        }
    }

    private suspend fun storeCopy(work: Work, version: String?) = copyChanges.withLock {
        database.write {
            requireAvailable(work.id, work.revision)
            val values = android.content.ContentValues().apply {
                put("id", work.id)
                put("revision", work.revision)
                put("kind", work.kind)
                put("title", work.title.take(512))
                put("model", work.model.take(160))
                put("image", work.publicCover())
                put("ratio", work.aspectRatio)
                put("creator", work.creator?.id)
                put("sample", work.sample)
                if (version != null) put("version", one("SELECT id FROM versions WHERE id=? AND work=?", version, work.id))
            }
            // Replace the row to move this work to the front even when the clock changes.
            delete("copies", "id=?", arrayOf(work.id))
            insertOrThrow("copies", null, values)
            execSQL("DELETE FROM copies WHERE rowid IN (SELECT rowid FROM copies ORDER BY rowid DESC LIMIT -1 OFFSET 60)")
        }
    }

    internal suspend fun removeCopy(id: String) = copyChanges.withLock {
        database.write { delete("copies", "id=?", arrayOf(id)); Unit }
    }

    internal suspend fun clearCopies() = copyChanges.withLock {
        database.write { delete("copies", null, null); Unit }
    }

    suspend fun save(work: Work) {
        database.write {
            putWork(work)
            execSQL("UPDATE works SET saved=1,saved_at=? WHERE id=? AND saved=0", arrayOf<Any>(System.currentTimeMillis(), work.id))
        }
        pinPreview(work)
    }

    /** Run after synchronizing moderation when connectivity returns. Saves made offline keep their text immediately. */
    suspend fun refreshSavedPreviews() {
        val works = database.read {
            rows("SELECT data,locale FROM works WHERE saved=1 AND id NOT IN (SELECT id FROM withheld) ORDER BY saved_at DESC") {
                decodeDetail(JSONObject(getString(0)), getString(1))
            }
        }
        works.forEach { pinPreview(it) }
    }

    private suspend fun pinPreview(work: Work) = previewLock.withLock {
        val canonical = decodeDetail(JSONObject(work.payload()), work.locale)
        if (studio.localImage(canonical).imageUrl != canonical.imageUrl) return@withLock
        val staging = try { previews.download(canonical) } catch (_: IOException) { null } ?: return@withLock
        try {
            database.write {
                val kept = one("SELECT data FROM works WHERE id=? AND saved=1 AND id NOT IN (SELECT id FROM withheld)", work.id)
                if (kept != null && decodeDetail(JSONObject(kept), work.locale).imageUrl == canonical.imageUrl) {
                    previews.publish(canonical, staging)
                }
            }
        } finally {
            staging.delete()
        }
    }

    suspend fun unsave(id: String) = database.write {
        previews.remove(id)
        execSQL("UPDATE works SET saved=0 WHERE id=?", arrayOf(id))
        delete("members", "work=?", arrayOf(id))
        execSQL("DELETE FROM works WHERE id=? AND saved=0 AND NOT EXISTS(SELECT 1 FROM versions WHERE work=?)", arrayOf(id, id))
    }

    suspend fun createDeck(name: String, firstWork: Work? = null): String {
        val id = UUID.randomUUID().toString()
        database.write {
            execSQL("INSERT INTO decks(id,name) VALUES(?,?)", arrayOf(id, name.cleanName()))
            if (firstWork != null) addMember(id, firstWork)
        }
        if (firstWork != null) pinPreview(firstWork)
        return id
    }

    suspend fun renameDeck(id: String, name: String) = database.write {
        execSQL("UPDATE decks SET name=? WHERE id=?", arrayOf(name.cleanName(), id))
    }

    suspend fun deleteDeck(id: String) = database.write { delete("decks", "id=?", arrayOf(id)); Unit }

    suspend fun setDeckMember(deckId: String, work: Work, present: Boolean) {
        database.write {
            if (present) addMember(deckId, work)
            else delete("members", "deck=? AND work=?", arrayOf(deckId, work.id))
        }
        if (present) pinPreview(work)
    }

    private fun SQLiteDatabase.addMember(deckId: String, work: Work) {
        putWork(work)
        execSQL("UPDATE works SET saved=1,saved_at=? WHERE id=? AND saved=0", arrayOf<Any>(System.currentTimeMillis(), work.id))
        execSQL("INSERT OR IGNORE INTO members(deck,work) VALUES(?,?)", arrayOf(deckId, work.id))
    }

    suspend fun saveCreator(creator: Creator, saved: Boolean) = setCreatorFlag(creator, "saved", saved)
    suspend fun hideCreator(creator: Creator, hidden: Boolean) {
        setCreatorFlag(creator, "hidden", hidden)
        onVisibilityChanged()
    }

    private suspend fun setCreatorFlag(creator: Creator, column: String, enabled: Boolean) = database.write {
        execSQL("INSERT OR IGNORE INTO creators(id,data) VALUES(?,?)", arrayOf(creator.id, creator.payload()))
        execSQL("UPDATE creators SET data=?, " + column + "=? WHERE id=?", arrayOf<Any>(creator.payload(), if (enabled) 1 else 0, creator.id))
        delete("creators", "id=? AND saved=0 AND hidden=0", arrayOf(creator.id))
        Unit
    }

    suspend fun dismiss(id: String, dismissed: Boolean) {
        database.write {
            if (dismissed) execSQL("INSERT OR IGNORE INTO dismissed(id) VALUES(?)", arrayOf(id))
            else delete("dismissed", "id=?", arrayOf(id))
        }
        onVisibilityChanged()
    }

    /** Apply the same privacy rules to remotely hosted widget views without reading personal drafts. */
    internal suspend fun widgetVisible(works: Map<String, String?>): Set<String> = database.read {
        val hidden = strings("SELECT id FROM creators WHERE hidden=1").toSet()
        val omitted = strings("SELECT id FROM removed UNION SELECT id FROM withheld UNION SELECT id FROM dismissed").toSet()
        works.filter { (id, creator) -> id !in omitted && creator !in hidden }.keys
    }

    suspend fun createVersion(work: Work, name: String, text: String): String = database.write {
        val id = UUID.randomUUID().toString()
        putWork(work)
        execSQL("INSERT INTO versions(id,work,name,text,modified) VALUES(?,?,?,?,?)", arrayOf<Any>(id, work.id, name.cleanName(), text, System.currentTimeMillis()))
        id
    }

    suspend fun saveFilledVersion(work: Work, existingId: String?, name: String, template: FilledTemplate): String = database.write {
        requireAvailable(work.id)
        val values = android.content.ContentValues().apply {
            put("text", template.render())
            put("template_data", template.encode())
            put("modified", System.currentTimeMillis())
        }
        if (existingId == null) {
            putWork(work)
            val id = UUID.randomUUID().toString()
            values.put("id", id)
            values.put("work", work.id)
            values.put("name", name.cleanName())
            insertOrThrow("versions", null, values)
            id
        } else {
            if (update("versions", values, "id=? AND work=? AND template_data IS NOT NULL", arrayOf(existingId, work.id)) == 0) {
                throw IOException("This template version is no longer available")
            }
            existingId
        }
    }

    suspend fun updateVersion(id: String, text: String) = database.write {
        val values = android.content.ContentValues().apply {
            put("text", text)
            put("modified", System.currentTimeMillis())
            putNull("template_data")
        }
        if (update("versions", values, "id=? AND work NOT IN (SELECT id FROM withheld)", arrayOf(id)) == 0) {
            throw IOException("This version is no longer available")
        }
    }

    suspend fun renameVersion(id: String, name: String) = database.write {
        execSQL("UPDATE versions SET name=?,modified=? WHERE id=?", arrayOf<Any>(name.cleanName(), System.currentTimeMillis(), id))
    }

    suspend fun deleteVersion(id: String) = database.write {
        val work = one("SELECT work FROM versions WHERE id=?", id)
        delete("versions", "id=?", arrayOf(id))
        if (work != null) execSQL("DELETE FROM works WHERE id=? AND saved=0 AND NOT EXISTS(SELECT 1 FROM versions WHERE work=?)", arrayOf(work, work))
    }
}

private suspend fun <T> readContent(action: suspend () -> T): T = withContext(Dispatchers.IO) {
    try { action() } catch (_: org.json.JSONException) { throw InvalidResponse() }
}

internal val IOException.allowsOffline: Boolean
    get() = when (this) {
        is ContentUnavailable -> status == 429 || status in 500..599
        is InvalidResponse, is SnapshotExpired -> false
        else -> true
    }

private fun String.cleanName() = trim().also { require(it.isNotEmpty() && it.length <= 160) }
