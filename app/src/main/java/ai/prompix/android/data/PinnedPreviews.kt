package ai.prompix.android.data

import android.content.Context
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

/** One durable preview per saved work. Gallery originals and videos remain on demand. */
internal class PinnedPreviews(context: Context) {
    private val directory = File(context.noBackupFilesDir, "saved-previews")
    private val client = OkHttpClient.Builder().callTimeout(15, TimeUnit.SECONDS)
        .followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false).withCatalogueTransport().build()

    private fun file(work: Work): File? {
        val url = work.imageUrl ?: return null
        if (!workIdPattern.matches(work.id)) return null
        val hash = MessageDigest.getInstance("SHA-256").digest(url.toByteArray(Charsets.UTF_8))
            .take(12).joinToString("") { "%02x".format(it) }
        return File(directory, work.id + "." + hash)
    }

    fun local(work: Work): Work {
        val target = file(work)?.takeIf { it.isFile } ?: return work
        val url = target.toURI().toString()
        return work.copy(imageUrl = url, images = listOf(url) + work.images.drop(1))
    }

    fun remove(id: String) {
        directory.listFiles { _, name -> name.startsWith(id + ".") }?.forEach { it.delete() }
    }

    suspend fun download(work: Work): File? = withContext(Dispatchers.IO) {
        val target = file(work) ?: return@withContext null
        if (target.isFile || (!directory.isDirectory && !directory.mkdirs() && !directory.isDirectory)) return@withContext null
        val staging = File.createTempFile("pending-", ".tmp", directory)
        try {
            fetch(work.previewUrl!!, staging)
            staging
        } catch (failure: Throwable) {
            staging.delete()
            throw failure
        }
    }

    fun publish(work: Work, staging: File) {
        val target = file(work) ?: return
        if (!staging.renameTo(target)) throw IOException("Cannot retain the preview")
        directory.listFiles { _, name -> name.startsWith(work.id + ".") && name != target.name }?.forEach { it.delete() }
    }

    private suspend fun fetch(url: String, file: File): Unit = suspendCancellableCoroutine { continuation ->
        val call = client.newCall(Request.Builder().url(url).build())
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) { continuation.resumeWithException(e) }
            override fun onResponse(call: Call, response: Response) {
                continuation.resumeWith(runCatching {
                    response.use {
                        val body = it.body ?: throw IOException("Missing preview")
                        val limit = 8L * 1024 * 1024
                        if (!it.isSuccessful || body.contentLength() > limit || body.contentType()?.type != "image") throw IOException("Unavailable preview")
                        // Bound actual bytes too, including a response without a Content-Length.
                        val source = body.source()
                        if (source.request(limit + 1)) throw IOException("Preview exceeds size limit")
                        if (source.exhausted()) throw IOException("Empty preview")
                        file.outputStream().use { output -> source.inputStream().copyTo(output) }
                    }
                    Unit
                })
            }
        })
    }
}
