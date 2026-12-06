package ai.prompix.android.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.core.graphics.scale
import android.util.AtomicFile
import android.util.Base64
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.time.LocalDate
import org.json.JSONArray
import org.json.JSONObject

internal data class WidgetWork(val id: String, val creator: String?, val label: String, val link: String, val thumbnail: ByteArray?)
internal data class WidgetIssue(val date: String, val title: String, val locale: String, val checkedAt: Long, val works: List<WidgetWork>)

/** A bounded, atomically replaced snapshot. No app database or network runs on the launcher's UI thread. */
internal object WidgetShelf {
    private fun file(context: Context) = AtomicFile(File(context.noBackupFilesDir, "daily-widget.json"))
    private const val maxBytes = 400_000

    @Synchronized fun read(context: Context): WidgetIssue? = try {
        file(context).openRead().use { input ->
            val bytes = ByteArray(maxBytes + 1)
            var count = 0
            while (count < bytes.size) {
                val n = input.read(bytes, count, bytes.size - count)
                if (n < 0) break
                count += n
            }
            if (count > maxBytes) null else {
                val json = JSONObject(String(bytes, 0, count, Charsets.UTF_8))
                val array = json.getJSONArray("works")
                require(array.length() <= 4)
                val works = (0 until array.length()).map { i ->
                    val w = array.getJSONObject(i)
                    val encoded = w.optString("thumbnail", "")
                    WidgetWork(w.getString("id"), w.optString("creator").takeUnless { it.isEmpty() }, w.getString("label"),
                        w.getString("link"), encoded.takeIf { it.isNotEmpty() }?.let { Base64.decode(it, Base64.NO_WRAP) })
                }
                WidgetIssue(json.getString("date"), json.getString("title"), json.getString("locale"), json.getLong("checked"), works)
            }
        }
    } catch (_: Exception) { null }

    @Synchronized fun store(context: Context, issue: WidgetIssue) {
        val array = JSONArray()
        for (work in issue.works) {
            array.put(JSONObject().put("id", work.id).put("creator", work.creator).put("label", work.label).put("link", work.link)
                .put("thumbnail", work.thumbnail?.let { Base64.encodeToString(it, Base64.NO_WRAP) }))
        }
        val bytes = JSONObject().put("date", issue.date).put("title", issue.title).put("locale", issue.locale)
            .put("checked", issue.checkedAt).put("works", array).toString().toByteArray(Charsets.UTF_8)
        require(bytes.size <= maxBytes)
        val target = file(context)
        val stream = target.startWrite()
        try {
            stream.write(bytes)
            target.finishWrite(stream)
        } catch (error: IOException) {
            target.failWrite(stream)
            throw error
        }
    }

    @Synchronized fun clear(context: Context) { file(context).delete() }

    fun isReadable(issue: WidgetIssue, locale: String, today: LocalDate): Boolean {
        val day = runCatching { LocalDate.parse(issue.date) }.getOrNull() ?: return false
        return issue.locale == locale && !day.isAfter(today) && !day.isBefore(today.minusDays(2))
    }

    /** Decode with bounds first and reduce both dimensions before crossing the RemoteViews binder. */
    fun thumbnail(data: ByteArray): ByteArray? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(data, 0, data.size, bounds)
        val longest = maxOf(bounds.outWidth, bounds.outHeight)
        if (longest <= 0) return null
        val sample = Integer.highestOneBit((longest / 200).coerceAtLeast(1))
        val decoded = BitmapFactory.decodeByteArray(data, 0, data.size, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
        val scale = minOf(1f, 200f / maxOf(decoded.width, decoded.height))
        val image = decoded.scale((decoded.width * scale).toInt().coerceAtLeast(1), (decoded.height * scale).toInt().coerceAtLeast(1), true)
        return try {
            ByteArrayOutputStream().use { output ->
                if (!image.compress(Bitmap.CompressFormat.JPEG, 80, output) || output.size() > 60_000) null else output.toByteArray()
            }
        } finally {
            if (image !== decoded) image.recycle()
            decoded.recycle()
        }
    }
}
