package ai.prompix.android.discover

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ai.prompix.android.R
import ai.prompix.android.LocalGalleryBackEnabled
import ai.prompix.android.data.*
import coil3.compose.AsyncImage
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import kotlinx.coroutines.CancellationException

internal fun Issue.homeEligible(library: LibraryState, today: LocalDate = LocalDate.now()): Boolean {
    val day = runCatching { LocalDate.parse(date) }.getOrNull() ?: return false
    return day in today.minusDays(2)..today && items.count(library::visible) >= 4
}

private fun displayDate(date: String): String = runCatching {
    LocalDate.parse(date).format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(Locale.getDefault()))
}.getOrDefault(date)

@Composable
fun DailyIssueScreen(repository: PrompixRepository, date: String, onBack: () -> Unit, onOpen: (Work) -> Unit) {
    val library by repository.library.collectAsStateWithLifecycle(initialValue = LibraryState())
    var screen by rememberSaveable(date) { mutableStateOf("issue") }
    var selectedDate by rememberSaveable(date) { mutableStateOf(date) }
    val prefs = LocalContext.current.getSharedPreferences("daily-issues", Context.MODE_PRIVATE)
    var seen by remember { mutableStateOf(prefs.getStringSet("seen", emptySet()).orEmpty().toSet()) }
    val found = remember(date) { mutableStateListOf<Issue>() }
    var before by remember(date) { mutableStateOf(LocalDate.now()) }
    var oldestReached by remember(date) { mutableStateOf(false) }
    var failed by remember(date) { mutableStateOf(false) }
    var loading by remember(date) { mutableStateOf(false) }
    var request by remember(date) { mutableIntStateOf(0) }
    val holder = rememberSaveableStateHolder()
    fun back() {
        when (screen) {
            "past-issue" -> screen = "archive"
            "archive" -> screen = "issue"
            else -> onBack()
        }
    }
    BackHandler(LocalGalleryBackEnabled.current && screen != "issue", onBack = ::back)
    var lastRequest by remember(date) { mutableIntStateOf(-1) }
    if (screen == "archive") {
        LaunchedEffect(request) {
            if (lastRequest == request || oldestReached) return@LaunchedEffect
            lastRequest = request
            loading = true
            failed = false
            val oldest = LocalDate.now().minusDays(13)
            try {
                for (i in 0 until 4) {
                    if (oldestReached) break
                    val issue = repository.pack(before.toString())
                    val day = LocalDate.parse(issue.date)
                    if (day > before) { failed = true; break }
                    if (day < oldest) { oldestReached = true; break }
                    if (found.none { it.date == issue.date }) found.add(issue)
                    before = day.minusDays(1)
                    oldestReached = before < oldest
                }
            } catch (e: CancellationException) { throw e }
            catch (e: ContentUnavailable) { if (e.status == 404) oldestReached = true else failed = true }
            catch (_: Exception) { failed = true }
            finally { loading = false }
        }
    }
    holder.SaveableStateProvider(if (screen == "past-issue") "issue/$selectedDate" else screen) {
        if (screen == "archive") {
            Column {
                Heading(stringResource(R.string.discover_past_issues), back = ::back)
                LazyColumn {
                    items(found.filter { it.items.any(library::visible) }, key = Issue::date) { entry ->
                        ListItem(headlineContent = { Text(entry.title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                            overlineContent = {
                                val day = displayDate(entry.date)
                                Text(if (entry.date in seen) day else stringResource(R.string.discover_unread_issue, day))
                            }, trailingContent = {
                                Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                    entry.items.filter(library::visible).take(3).forEach {
                                        AsyncImage(it.previewUrl, null, Modifier.size(30.dp, 40.dp).clip(RoundedCornerShape(3.dp)),
                                            contentScale = ContentScale.Crop)
                                    }
                                }
                            }, modifier = Modifier.clickable { selectedDate = entry.date; screen = "past-issue" })
                    }
                    item {
                        when {
                            loading -> LinearProgressIndicator(Modifier.fillMaxWidth())
                            failed -> EmptyState(stringResource(R.string.discover_load_error)) { request++ }
                            !oldestReached -> TextButton(onClick = { request++ }) { Text(stringResource(R.string.discover_more)) }
                            found.isEmpty() -> EmptyState(stringResource(R.string.discover_empty))
                        }
                    }
                }
            }
        } else {
            val target = if (screen == "past-issue") selectedDate else date
            var retry by remember { mutableIntStateOf(0) }
            val cached = found.firstOrNull { it.date == target }
            val result = if (cached == null) resource(repository, target, retry) { repository.pack(date = target) } else Resource(cached)
            val issue = result.value
            LaunchedEffect(issue?.date) {
                if (issue != null && issue.date !in seen) {
                    seen = (seen + issue.date).sorted().takeLast(60).toSet()
                    prefs.edit().putStringSet("seen", seen).apply()
                }
            }
            Column {
                Heading(stringResource(R.string.discover_today), back = ::back) {
                    issue?.number?.let {
                        Text(String.format(Locale.ROOT, "NO.%03d", it), Modifier.padding(end = 12.dp),
                            fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.labelMedium)
                    }
                }
                when {
                    result.failed -> EmptyState(stringResource(R.string.discover_load_error)) { retry++ }
                    issue == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                    else -> {
                        val works = issue.items.filter(library::visible)
                        LazyVerticalGrid(columns = GridCells.Adaptive(145.dp), contentPadding = PaddingValues(horizontal = GallerySpacing.page, vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(GallerySpacing.gap), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                            item(span = { GridItemSpan(maxLineSpan) }) {
                                Column {
                                    Text(displayDate(issue.date), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text(issue.title, Modifier.padding(top = 4.dp).semantics { heading() }, style = MaterialTheme.typography.headlineMedium)
                                }
                            }
                            items(works.size, key = { works[it].id }) { index ->
                                val work = works[index]
                                Column {
                                    ArtworkCard(work, { onOpen(work) })
                                    Text(String.format(Locale.ROOT, "%02d", index + 1) + modelLabel(work.model, work.modelFamily)?.let { "  ·  $it" }.orEmpty(),
                                        Modifier.padding(top = 4.dp), fontFamily = FontFamily.Monospace,
                                        style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            if (screen == "issue") item(span = { GridItemSpan(maxLineSpan) }) {
                                val next = runCatching {
                                    val tomorrow = LocalDate.parse(issue.date).plusDays(1)
                                    val japan = tomorrow.atTime(7, 0).atZone(ZoneId.of("Asia/Tokyo")).toInstant()
                                    val localMidnight = tomorrow.atStartOfDay(ZoneId.systemDefault()).toInstant()
                                    ZonedDateTime.ofInstant(maxOf(japan, localMidnight), ZoneId.systemDefault())
                                }.getOrNull()
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (next != null && next.isAfter(ZonedDateTime.now())) Text(
                                        stringResource(R.string.discover_next_issue, next.format(DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT))),
                                        Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                                    else Spacer(Modifier.weight(1f))
                                    TextButton(onClick = { screen = "archive" }) { Text(stringResource(R.string.discover_past_issues)) }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
