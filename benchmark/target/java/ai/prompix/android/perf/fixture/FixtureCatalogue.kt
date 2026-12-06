package ai.prompix.android.perf.fixture

import android.content.res.AssetManager
import java.io.IOException
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONArray
import org.json.JSONObject

/** Application interceptor: every catalogue and media response is produced locally. */
internal object FixtureCatalogue : Interceptor {
    lateinit var assets: AssetManager
    private const val count = 90
    private val edition = "feed-" + "a".repeat(64)
    private val ratios = listOf(.8, 1.5, 1.0, .67, 1.777, 1.25)
    private val jsonType = "application/json".toMediaType()
    private val pngType = "image/png".toMediaType()

    private fun code(index: Int) = index.toString().padStart(3, '0')
    private fun hash(index: Int) = index.toString(16).padStart(64, '0')

    private fun work(index: Int, detail: Boolean): JSONObject {
        val title = "Color study " + code(index)
        val brief = "Compose a quiet study of two intersecting shapes. Balance their spacing, scale and contrast."
        return JSONObject().put("id", "study-" + code(index)).put("revision", hash(index))
            .put("kind", "image").put("title", title).put("model", "Studio")
            .put("presentation", "general").put("summary", brief).put("excerpt", brief)
            .put("path", "/prompts/study-" + code(index)).put("tags", JSONArray().put("art"))
            .put("media", JSONObject().put("imageURL", "https://api.prompix.ai/media/" + hash(index) + ".png")
                .put("aspectRatio", ratios[(index - 1) % ratios.size]))
            .put("source", JSONObject().put("license", "Apache-2.0"))
            .also { if (detail) it.put("prompt", brief + "\n\nUse a low horizon and a generous margin. Keep the edges sharp.") }
    }

    override fun intercept(chain: Interceptor.Chain): Response {
        val req = chain.request()
        val url = req.url
        val path = url.encodedPath
        if (req.method != "GET" || url.host != "api.prompix.ai") throw IOException("Unexpected fixture route")
        var status = 200
        val body = if (path.startsWith("/media/")) {
            val index = path.substringAfterLast('/').substringBefore('.').toIntOrNull(16)
                ?.takeIf { it in 1..count } ?: throw IOException("Unknown fixture image")
            val size = if (path.startsWith("/media/w480/")) "thumb" else "full"
            assets.open("performance/" + size + "-" + ((index - 1) % ratios.size) + ".png").use {
                it.readBytes().toResponseBody(pngType)
            }
        } else {
            val result = JSONObject().put("schemaVersion", 3)
            when {
                path == "/v3/feed" -> {
                    val start = url.queryParameter("cursor")?.toIntOrNull() ?: 0
                    val end = (start + 30).coerceAtMost(count)
                    val items = JSONArray()
                    for (index in (start + 1)..end) items.put(work(index, false))
                    result.put("items", items).put("release", edition)
                    if (end < count) result.put("nextCursor", end.toString())
                }
                path.startsWith("/v3/contents/study-") -> {
                    val index = path.substringAfterLast('-').toIntOrNull()
                    if (index != null && index in 1..count) result.put("revision", hash(index)).put("item", work(index, true))
                        .put("availableLanguages", JSONArray())
                    else status = 404
                }
                path == "/v3/removals" -> result.put("items", JSONArray()).put("nextAfter", "0").put("hasMore", false)
                path == "/v3/pack" -> result.put("date", url.queryParameter("date")).put("number", 1)
                    .put("theme", JSONObject().put("en", "Print studies").put("zh", "印样"))
                    .put("items", JSONArray((1..6).map { work(it, false) }))
                path == "/v3/browse" -> result.put("facets", JSONObject()).put("modelFamilies", JSONArray())
                path == "/v3/creators" -> result.put("release", edition).put("items", JSONArray())
                else -> status = 404
            }
            result.toString().toResponseBody(jsonType)
        }
        return Response.Builder().protocol(Protocol.HTTP_1_1).request(req).code(status)
            .message(if (status == 200) "OK" else "Not found").header("Content-Type", body.contentType().toString())
            .header("Cache-Control", "public, max-age=86400").body(body).build()
    }
}
