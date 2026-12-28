package ai.prompix.android.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import org.json.JSONObject

internal class LibraryDatabase(context: Context, name: String = "prompix-library.db") : SQLiteOpenHelper(context, name, null, 4) {
    private val generation = MutableStateFlow(0L)
    val library: Flow<LibraryState> = generation.map { snapshot() }.flowOn(Dispatchers.IO)

    override fun onConfigure(db: SQLiteDatabase) { db.setForeignKeyConstraintsEnabled(true) }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE works (id TEXT PRIMARY KEY, locale TEXT NOT NULL, data TEXT NOT NULL, saved INTEGER NOT NULL DEFAULT 0, saved_at INTEGER NOT NULL DEFAULT 0)")
        db.execSQL("CREATE TABLE decks (id TEXT PRIMARY KEY, name TEXT NOT NULL)")
        db.execSQL("CREATE TABLE members (deck TEXT REFERENCES decks(id) ON DELETE CASCADE, work TEXT REFERENCES works(id) ON DELETE CASCADE, PRIMARY KEY (deck,work))")
        db.execSQL("CREATE TABLE versions (id TEXT PRIMARY KEY, work TEXT NOT NULL REFERENCES works(id) ON DELETE CASCADE, name TEXT NOT NULL, text TEXT NOT NULL, modified INTEGER NOT NULL, template_data TEXT)")
        db.execSQL("CREATE TABLE creators (id TEXT PRIMARY KEY, data TEXT NOT NULL, saved INTEGER NOT NULL DEFAULT 0, hidden INTEGER NOT NULL DEFAULT 0)")
        db.execSQL("CREATE TABLE dismissed (id TEXT PRIMARY KEY)")
        db.execSQL("CREATE TABLE removed (id TEXT PRIMARY KEY)")
        db.execSQL("CREATE TABLE IF NOT EXISTS withheld (id TEXT PRIMARY KEY)")
        db.execSQL("CREATE TABLE metadata (key TEXT PRIMARY KEY, value TEXT NOT NULL)")
        db.execSQL("CREATE TABLE cache (key TEXT PRIMARY KEY, work TEXT, revision TEXT, locale TEXT, data TEXT NOT NULL, touched INTEGER NOT NULL)")
        createCopies(db)
        db.execSQL("CREATE INDEX cached_details ON cache(work,locale,touched DESC)")
    }

    private fun createCopies(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE copies (
            id TEXT PRIMARY KEY, revision TEXT NOT NULL, kind TEXT NOT NULL, title TEXT NOT NULL,
            model TEXT NOT NULL, image TEXT, ratio REAL NOT NULL, creator TEXT, sample INTEGER,
            version TEXT REFERENCES versions(id) ON DELETE SET NULL)""")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        require(oldVersion in 1 until newVersion && newVersion == 4)
        if (oldVersion < 2) db.execSQL("CREATE TABLE IF NOT EXISTS withheld (id TEXT PRIMARY KEY)")
        if (oldVersion < 3) db.execSQL("ALTER TABLE versions ADD COLUMN template_data TEXT")
        createCopies(db)
    }

    suspend fun <T> read(action: SQLiteDatabase.() -> T): T = withContext(Dispatchers.IO) { readableDatabase.action() }

    suspend fun <T> write(notify: Boolean = true, action: SQLiteDatabase.() -> T): T = withContext(Dispatchers.IO) {
        val db = writableDatabase
        val result = db.atomic(action)
        if (notify) generation.update { it + 1 }
        result
    }

    // Read the joined collections in one transaction so a removal or unsave cannot split the snapshot.
    private fun snapshot(): LibraryState = readableDatabase.atomic {
        val all = rows("SELECT id,locale,data,saved FROM works WHERE id NOT IN (SELECT id FROM withheld) ORDER BY saved_at DESC,rowid DESC") {
            val work = decodeDetail(JSONObject(getString(2)), getString(1))
            work to (getInt(3) != 0)
        }
        val byId = all.associate { it.first.id to it.first }
        val members = rows("SELECT deck,work FROM members WHERE work NOT IN (SELECT id FROM withheld) ORDER BY rowid DESC") { getString(0) to getString(1) }.groupBy({ it.first }, { it.second })
        val decks = rows("SELECT id,name FROM decks ORDER BY rowid") { Deck(getString(0), getString(1), members[getString(0)].orEmpty()) }
        val versions = rows("SELECT id,work,name,text,modified,template_data FROM versions WHERE work NOT IN (SELECT id FROM withheld) ORDER BY modified DESC,rowid DESC") {
            Version(getString(0), getString(1), getString(2), getString(3), getLong(4), byId.getValue(getString(1)), FilledTemplate.decode(getString(5)))
        }
        val excluded = strings("SELECT id FROM removed UNION SELECT id FROM withheld").toSet()
        fun creators(column: String) = rows("SELECT data FROM creators WHERE " + column + "=1 ORDER BY rowid DESC") {
            val creator = JSONObject(getString(0)).let { it.asCreator(it.optInt("count")) }
            if (creator.previewWorkId in excluded) creator.copy(previewUrl = null, previewWorkId = null) else creator
        }
        val unavailable = missingStudioRevisions()
        val missingSaved = byId.filter { (id, work) -> unavailable[id] == work.revision }.keys
        // All copies are public cards. Only an optional foreign key refers to a private version.
        val copied = rows("""SELECT id, revision, kind, title, model, image, ratio, sample, version FROM copies
            WHERE id NOT IN (SELECT id FROM dismissed)
            AND (creator IS NULL OR creator NOT IN (SELECT id FROM creators WHERE hidden=1))
            ORDER BY rowid DESC""") {
            val work = Work(id = getString(0), revision = getString(1), kind = getString(2), title = getString(3),
                model = getString(4), imageUrl = getString(5), aspectRatio = getFloat(6),
                sample = if (isNull(7)) null else getInt(7), general = true)
            CopiedWork(work, getString(8))
        }.filterNot { it.work.id in excluded || unavailable[it.work.id] == it.work.revision }
        LibraryState(all.filter { it.second && it.first.id !in missingSaved }.map { it.first },
            decks.map { it.copy(workIds = it.workIds - missingSaved) }, versions.filter { it.workId !in missingSaved },
            creators("saved"), creators("hidden"), strings("SELECT id FROM dismissed").toSet(), excluded, unavailable, copied)
    }
}

internal fun <T> SQLiteDatabase.atomic(action: SQLiteDatabase.() -> T): T {
    beginTransaction()
    try {
        val result = action()
        setTransactionSuccessful()
        return result
    } finally {
        endTransaction()
    }
}

internal fun <T> SQLiteDatabase.rows(sql: String, vararg args: String, map: Cursor.() -> T): List<T> =
    rawQuery(sql, args).use { cursor -> buildList { while (cursor.moveToNext()) add(cursor.map()) } }

internal fun SQLiteDatabase.strings(sql: String, vararg args: String): List<String> = rows(sql, *args) { getString(0) }
internal fun SQLiteDatabase.one(sql: String, vararg args: String): String? = rawQuery(sql, args).use {
    if (it.moveToFirst()) it.getString(0) else null
}

internal fun SQLiteDatabase.missingStudioRevisions(): Map<String, String> =
    rows("SELECT key,value FROM metadata WHERE key GLOB 'studio-missing/*'") {
        getString(0).substringAfter('/') to getString(1)
    }.toMap()

internal fun SQLiteDatabase.requireAvailable(id: String, revision: String? = null) {
    if (one("SELECT id FROM removed WHERE id=?", id) != null) throw ContentUnavailable(410)
    if (one("SELECT id FROM withheld WHERE id=?", id) != null) throw ContentUnavailable(404)
    if (revision != null && one("SELECT value FROM metadata WHERE key=?", "studio-missing/$id") == revision)
        throw ContentUnavailable(404)
}

internal fun SQLiteDatabase.putWork(work: Work) {
    require(work.raw.isNotEmpty() && work.originalPrompt.isNotEmpty())
    requireAvailable(work.id, work.revision)
    val values = ContentValues().apply { put("locale", work.locale); put("data", work.payload()) }
    if (update("works", values, "id=?", arrayOf(work.id)) == 0) {
        values.put("id", work.id)
        insertOrThrow("works", null, values)
    }
}

internal fun SQLiteDatabase.forgetWork(id: String) {
    execSQL("INSERT OR IGNORE INTO removed(id) VALUES(?)", arrayOf(id))
    delete("copies", "id=?", arrayOf(id))
    delete("works", "id=?", arrayOf(id))
    delete("withheld", "id=?", arrayOf(id))
    delete("dismissed", "id=?", arrayOf(id))
    delete("cache", "work=?", arrayOf(id))
    // Cached pages can contain the removed card, preview, or its author.
    delete("cache", "work IS NULL", null)
}

internal fun SQLiteDatabase.keepResponse(key: String, data: String, id: String? = null, revision: String? = null, locale: String? = null) {
    val values = ContentValues().apply {
        put("key", key); put("data", data); put("work", id); put("revision", revision); put("locale", locale); put("touched", System.currentTimeMillis())
    }
    insertWithOnConflict("cache", null, values, SQLiteDatabase.CONFLICT_REPLACE)
    // Counted apart, so that a long read does not push out the lists the gallery opens with.
    val kind = if (id == null) "work IS NULL" else "work IS NOT NULL"
    execSQL("DELETE FROM cache WHERE key IN (SELECT key FROM cache WHERE $kind ORDER BY touched DESC,rowid DESC LIMIT -1 OFFSET ${if (id == null) 40 else 80})")
}

internal fun SQLiteDatabase.visibleWorks(works: List<Work>, hideCreators: Boolean = true, hideDismissed: Boolean = true): List<Work> {
    val removed = strings("SELECT id FROM removed UNION SELECT id FROM withheld").toSet()
    val dismissed = if (hideDismissed) strings("SELECT id FROM dismissed").toSet() else emptySet()
    val hidden = if (hideCreators) strings("SELECT id FROM creators WHERE hidden=1").toSet() else emptySet()
    val missing = missingStudioRevisions()
    return works.filter { it.id !in removed && it.id !in dismissed && it.creator?.id !in hidden && missing[it.id] != it.revision }
}
