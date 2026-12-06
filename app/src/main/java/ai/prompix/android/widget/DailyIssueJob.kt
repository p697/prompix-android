package ai.prompix.android.widget

import android.app.job.JobParameters
import android.app.job.JobService
import android.database.sqlite.SQLiteException
import ai.prompix.android.PrompixApplication
import ai.prompix.android.data.ContentUnavailable
import ai.prompix.android.data.Work
import ai.prompix.android.data.contentLocale
import java.io.IOException
import java.time.LocalDate
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

class DailyIssueJob : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var running: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        running = scope.launch {
            try {
                val app = application as PrompixApplication
                if (DailyIssueWidget.instances(app).isNotEmpty()) {
                    app.repository.syncRemovals()
                    val today = LocalDate.now()
                    val issue = app.repository.pack(today.toString())
                    val old = WidgetShelf.read(app)?.takeIf { it.date == issue.date && it.locale == contentLocale() }
                    val client = OkHttpClient.Builder().followRedirects(false).retryOnConnectionFailure(false)
                        .callTimeout(8, TimeUnit.SECONDS).build()
                    val works = issue.items.take(4).map { work ->
                        ensureActive()
                        val thumbnail = old?.works?.firstOrNull { it.id == work.id }?.thumbnail ?: fetch(client, work)
                        WidgetWork(work.id, work.creator?.id, work.title, work.shareUrl, thumbnail)
                    }
                    ensureActive()
                    DailyIssueWidget.render(app, WidgetIssue(issue.date, issue.title, contentLocale(), System.currentTimeMillis(), works))
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: ContentUnavailable) {
                // The service has withdrawn today's edition. Never keep its old cover indefinitely.
                if (error.status == 404 && WidgetShelf.read(application)?.date == LocalDate.now().toString()) WidgetShelf.clear(application)
                DailyIssueWidget.render(application)
            } catch (_: SQLiteException) {
                DailyIssueWidget.render(application)
            } catch (_: IOException) {
                DailyIssueWidget.render(application)
            } finally {
                withContext(Dispatchers.Main.immediate) { jobFinished(params, false) }
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        running?.cancel()
        running = null
        return false
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun fetch(client: OkHttpClient, work: Work): ByteArray? {
        val url = work.previewUrl ?: return null
        if (!url.startsWith("https://")) return null
        return try {
            client.newCall(Request.Builder().url(url).build()).execute().use { response ->
                val body = response.body ?: return null
                if (!response.isSuccessful || body.contentType()?.type != "image" || body.source().request(1_500_001)) return null
                WidgetShelf.thumbnail(body.bytes())
            }
        } catch (_: IOException) { null }
    }
}
