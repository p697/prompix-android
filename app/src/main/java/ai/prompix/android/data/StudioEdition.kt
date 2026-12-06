package ai.prompix.android.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import ai.prompix.android.R
import org.json.JSONArray
import org.json.JSONObject

/** Four first-party, fixed revisions. No URL from a server can select an arbitrary packaged resource. */
internal class StudioEdition(private val context: Context) {
    private val images = linkedMapOf(
        "fp-dawn-sea-swimmer" to R.drawable.studio_swimmer,
        "fp-two-ink-riso-city-poster" to R.drawable.studio_riso,
        "fp-humble-material-couture" to R.drawable.studio_couture,
        "fp-drummer-between-sets" to R.drawable.studio_drummer,
    )
    private val documents by lazy {
        val text = context.resources.openRawResource(R.raw.studio_edition).bufferedReader().use { it.readText() }
        JSONArray(text).objects().associateBy { it.getJSONObject("item").getString("id") }
    }

    fun eligible(query: FeedQuery) =
        (query.kind == null || query.kind == "image") && query.sort == "recommended" &&
            query.q.isBlank() && listOf(query.creator, query.facet, query.modelFamily, query.like,
                query.collection, query.mode, query.tag, query.model).all { it == null }

    fun home(db: SQLiteDatabase, locale: String): List<Work> =
        db.visibleWorks(images.keys.mapNotNull { id -> detail(db, id, null, locale) })

    fun detail(db: SQLiteDatabase, id: String, revision: String?, locale: String): Work? {
        if (id !in images) return null
        val document = documents.getValue(id)
        val included = document.getString("revision")
        if (revision != null && revision != included) return null
        if (db.one("SELECT value FROM metadata WHERE key IN (?,?) AND value=? LIMIT 1",
                "studio-superseded/$id", "studio-missing/$id", included) != null) return null
        if (revision == null) {
            // An installation upgraded from a version without studio metadata may already know a different edition.
            if (db.one("SELECT revision FROM cache WHERE work=? AND revision<>? LIMIT 1", id, included) != null) return null
            val saved = db.one("SELECT data FROM works WHERE id=?", id)
            if (saved != null && JSONObject(saved).string("revision") != included) return null
        }
        return localImage(decodeDetail(document, locale))
    }

    fun includes(id: String, revision: String?): Boolean =
        id in images && (revision == null || documents.getValue(id).getString("revision") == revision)

    /** A different live revision retires the package copy, even when the phone next opens offline. */
    fun observe(db: SQLiteDatabase, work: Work, current: Boolean) {
        if (!current || work.id !in images) return
        val revision = documents.getValue(work.id).getString("revision")
        val key = "studio-superseded/" + work.id
        if (work.revision != revision) {
            db.execSQL("INSERT OR REPLACE INTO metadata(key,value) VALUES(?,?)", arrayOf(key, revision))
        } else {
            db.delete("metadata", "key IN (?,?)", arrayOf(key, "studio-missing/" + work.id))
        }
    }

    fun localImage(work: Work): Work {
        val resource = images[work.id] ?: return work
        val document = documents.getValue(work.id)
        if (document.getString("revision") != work.revision) return work
        val original = document.getJSONObject("item").getJSONObject("media").getString("imageURL")
        if (work.imageUrl != original) return work
        val uri = "android.resource://${context.packageName}/$resource"
        return work.copy(imageUrl = uri, images = listOf(uri) + work.images.drop(1))
    }
}
