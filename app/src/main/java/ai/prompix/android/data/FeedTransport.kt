package ai.prompix.android.data

import android.os.SystemClock
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.json.JSONObject

internal class FeedTransport(private val client: OkHttpClient = OkHttpClient.Builder()
        .callTimeout(25, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .retryOnConnectionFailure(false)
        .withCatalogueTransport()
        .build()) {
    private val blockedUntil = AtomicLong()

    fun url(path: String, params: Map<String, String?>): HttpUrl {
        val endpoint = HttpUrl.Builder().scheme("https").host("api.prompix.ai").addPathSegment("v3")
        path.split('/').forEach { endpoint.addPathSegment(it) }
        params.forEach { (name, value) -> if (value != null) endpoint.addQueryParameter(name, value) }
        return endpoint.build().also { require(it.toString().length <= 4096) }
    }

    suspend fun fetch(url: HttpUrl, limit: Long = 1_000_000L): JSONObject = suspendCancellableCoroutine { continuation ->
        val remaining = blockedUntil.get() - SystemClock.elapsedRealtime()
        if (remaining > 0) {
            continuation.resumeWithException(ContentUnavailable(429, (remaining / 1000 + 1).toInt()))
            return@suspendCancellableCoroutine
        }
        val call = client.newCall(Request.Builder().url(url).header("Accept", "application/json").build())
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) { continuation.resumeWithException(e) }
            override fun onResponse(call: Call, response: Response) {
                val result = runCatching {
                    response.use {
                        if (it.code != 200) {
                            val retry = it.header("Retry-After")?.toIntOrNull()?.coerceIn(1, 300)
                            if (it.code == 429) blockedUntil.updateAndGet { time -> maxOf(time, SystemClock.elapsedRealtime() + 1000L * (retry ?: 60)) }
                            throw ContentUnavailable(it.code, retry)
                        }
                        val body = it.body ?: throw InvalidResponse()
                        if (body.contentType()?.subtype != "json" || body.contentLength() > limit) throw InvalidResponse()
                        val source = body.source()
                        if (source.request(limit + 1)) throw InvalidResponse()
                        val result = try { JSONObject(source.readUtf8()) } catch (_: org.json.JSONException) { throw InvalidResponse() }
                        if (result.optInt("schemaVersion") != 3) throw InvalidResponse()
                        result
                    }
                }
                continuation.resumeWith(result)
            }
        })
    }
}
