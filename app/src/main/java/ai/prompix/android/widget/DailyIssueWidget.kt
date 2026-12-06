package ai.prompix.android.widget

import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.database.sqlite.SQLiteException
import androidx.core.net.toUri
import java.io.IOException
import android.os.Build
import android.os.Bundle
import android.util.SizeF
import android.view.View
import android.widget.RemoteViews
import ai.prompix.android.MainActivity
import ai.prompix.android.PrompixApplication
import ai.prompix.android.R
import ai.prompix.android.data.contentLocale
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class DailyIssueWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = repaint(context, true)
    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, appWidgetId: Int, newOptions: Bundle) = repaint(context, false)

    private fun repaint(context: Context, refresh: Boolean) {
        val pending = goAsync()
        val app = context.applicationContext
        scope.launch {
            try {
                render(app)
                if (refresh) schedule(app)
            } finally { pending?.finish() }
        }
    }

    override fun onDisabled(context: Context) {
        context.getSystemService(JobScheduler::class.java).cancel(jobId)
        WidgetShelf.clear(context)
    }

    companion object {
        internal const val jobId = 0x5058
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private val rendering = Mutex()

        /** Called immediately after moderation or a local visibility preference changes. */
        fun invalidate(context: Context) {
            val app = context.applicationContext
            scope.launch { render(app) }
        }

        internal fun instances(context: Context): IntArray = AppWidgetManager.getInstance(context)
            .getAppWidgetIds(ComponentName(context, DailyIssueWidget::class.java))

        private fun schedule(context: Context) {
            if (instances(context).isEmpty()) return
            val current = WidgetShelf.read(context)
            if (current != null && current.date == LocalDate.now().toString() && current.locale == contentLocale() &&
                System.currentTimeMillis() - current.checkedAt in 0L..2_400_000L) return
            val scheduler = context.getSystemService(JobScheduler::class.java)
            if (scheduler.getPendingJob(jobId) != null) return
            val info = JobInfo.Builder(jobId, ComponentName(context, DailyIssueJob::class.java))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).build()
            scheduler.schedule(info)
        }

        internal suspend fun render(context: Context, incoming: WidgetIssue? = null) = rendering.withLock {
            val ids = instances(context)
            if (ids.isEmpty()) return@withLock
            val today = LocalDate.now()
            val cache = incoming ?: WidgetShelf.read(context)
            val issue = cache?.takeIf { WidgetShelf.isReadable(it, contentLocale(), today) }?.let { candidate ->
                val allowed = try {
                    (context.applicationContext as PrompixApplication).repository.widgetVisible(
                        candidate.works.associate { it.id to it.creator })
                } catch (_: SQLiteException) {
                    // If moderation cannot be read, the launcher shows an empty edition.
                    emptySet()
                }
                candidate.copy(works = candidate.works.filter { it.id in allowed })
            }
            // Remove stale languages, days, image bytes from newly hidden works and empty issues.
            if (issue == null || issue.works.isEmpty()) {
                WidgetShelf.clear(context)
            } else if (incoming != null || issue.works.size != cache?.works?.size) {
                try {
                    WidgetShelf.store(context, issue)
                } catch (_: IOException) {
                    // A failed replacement must not leave a previous, now hidden image on disk.
                    WidgetShelf.clear(context)
                }
            }
            val manager = AppWidgetManager.getInstance(context)
            val shown = issue?.takeIf { it.works.isNotEmpty() }
            for (id in ids) {
                val views = if (Build.VERSION.SDK_INT >= 31) {
                    RemoteViews(mapOf(SizeF(100f, 64f) to layout(context, shown, false, today),
                        SizeF(240f, 64f) to layout(context, shown, true, today)))
                } else {
                    val width = manager.getAppWidgetOptions(id).getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH)
                    layout(context, shown, width >= 240, today)
                }
                manager.updateAppWidget(id, views)
            }
        }

        private fun intent(context: Context, link: String): PendingIntent {
            val intent = Intent(Intent.ACTION_VIEW, link.toUri(), context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            return PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        }

        internal fun layout(context: Context, issue: WidgetIssue?, wide: Boolean, today: LocalDate): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_daily)
            val day = issue?.date?.let(LocalDate::parse) ?: today
            val locale = context.resources.configuration.locales[0]
            val dayLabel = day.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale))
            val title = issue?.title ?: context.getString(R.string.discover_today)
            views.setTextViewText(R.id.widget_date, dayLabel)
            views.setTextViewText(R.id.widget_title, title)
            val prefix = if (locale.language == "zh") "/zh" else ""
            views.setOnClickPendingIntent(R.id.widget_root, intent(context, "https://prompix.ai" + prefix + "/daily/" + day))
            views.setContentDescription(R.id.widget_footer, title + ", " + dayLabel)
            val works = issue?.works.orEmpty().filter { it.thumbnail != null }
            val slots = listOf(R.id.widget_work_one, R.id.widget_work_two)
            for ((index, slot) in slots.withIndex()) {
                val work = works.getOrNull(index)?.takeIf { index == 0 || wide }
                val data = work?.thumbnail
                val bitmap = data?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
                views.setViewVisibility(slot, if (bitmap == null) View.GONE else View.VISIBLE)
                if (bitmap != null) {
                    views.setImageViewBitmap(slot, bitmap)
                    views.setContentDescription(slot, work.label)
                    views.setOnClickPendingIntent(slot, intent(context, work.link))
                }
            }
            views.setViewVisibility(R.id.widget_brand, if (works.isEmpty()) View.VISIBLE else View.GONE)
            return views
        }
    }
}
