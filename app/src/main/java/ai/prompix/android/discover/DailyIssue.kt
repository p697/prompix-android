package ai.prompix.android.discover

import androidx.compose.foundation.layout.FlowRow
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.staggeredgrid.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.ViewModel
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.interaction.MutableInteractionSource
import ai.prompix.android.letter.PLAIN_GROUND
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ai.prompix.android.R
import ai.prompix.android.LocalGalleryBackEnabled
import ai.prompix.android.data.*
import coil3.compose.AsyncImage
import java.io.IOException
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.CancellationException

internal fun Issue.homeEligible(library: LibraryState, today: LocalDate = LocalDate.now()): Boolean {
    val day = runCatching { LocalDate.parse(date) }.getOrNull() ?: return false
    return day in today.minusDays(2)..today && items.count(library::visible) >= 4
}

private fun displayDate(date: String): String = runCatching {
    LocalDate.parse(date).format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(Locale.getDefault()))
}.getOrDefault(date)

/** "NO.048  12.25", as on the edge of a film. */
private fun editionLine(issue: Issue): String = listOfNotNull(issue.number?.let { String.format(Locale.ROOT, "NO.%03d", it) },
    runCatching { LocalDate.parse(issue.date).format(DateTimeFormatter.ofPattern("MM.dd", Locale.ROOT)) }.getOrDefault(issue.date)).joinToString("  ")

/** An earlier issue: a strip of four of its frames, its number and day, and its title. */
@Composable
private fun Edition(issue: Issue, library: LibraryState, seen: Boolean, open: () -> Unit) {
    val touch = remember { MutableInteractionSource() }
    val unread = stringResource(R.string.discover_unread_issue, displayDate(issue.date))
    Column(Modifier.fillMaxWidth().gives(touch).clickable(touch, null, role = Role.Button, onClick = open), Arrangement.spacedBy(7.dp)) {
        Row(Modifier.fillMaxWidth().aspectRatio(2.6f).paperEdge(), Arrangement.spacedBy(2.dp)) {
            val works = issue.items.filter(library::visible).take(4)
            works.forEach { work ->
                val reveal = rememberReveal(work.previewUrl)
                Box(Modifier.weight(1f).fillMaxHeight().background(waitingColor(work))) {
                    AsyncImage(work.previewUrl, null, Modifier.fillMaxSize().reveals(reveal), contentScale = ContentScale.Crop, onSuccess = reveal::show)
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            if (!seen) Spacer(Modifier.size(6.dp).background(MaterialTheme.colorScheme.onSurface).semantics { contentDescription = unread })
            Small(editionLine(issue))
        }
        Text(issue.title, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/** One open edition and its two-week archive. Screen and scroll state stay with their navigation entry. */
private class IssueVisit(val today: LocalDate) {
    val archive = mutableStateListOf<Issue>()
    var before = today
    var oldestReached by mutableStateOf(false)
    var failed by mutableStateOf(false)
    var request by mutableIntStateOf(0)
    var completed = -1
    var rootIssue: Issue? = null
    var pastIssue: Pair<String, Issue>? = null
}

private data class IssueVisitKey(val entry: String, val date: String, val locale: String, val today: LocalDate)

private class IssueVisits : ViewModel() {
    private val recent = LinkedHashMap<IssueVisitKey, IssueVisit>(2, .75f, true)
    fun get(key: IssueVisitKey): IssueVisit = recent.getOrPut(key) { IssueVisit(key.today) }.also {
        if (recent.size > 2) recent.remove(recent.keys.first())
    }
}

@Composable
fun DailyIssueScreen(repository: PrompixRepository, library: LibraryState, date: String, onBack: () -> Unit, onOpen: (Work) -> Unit,
                     known: Issue? = null) {
    var screen by rememberSaveable(date) { mutableStateOf("issue") }
    var selectedDate by rememberSaveable(date) { mutableStateOf(date) }
    val prefs = LocalContext.current.getSharedPreferences("daily-issues", Context.MODE_PRIVATE)
    var seen by remember { mutableStateOf(prefs.getStringSet("seen", emptySet()).orEmpty().toSet()) }
    val locale = contentLocale(LocalConfiguration.current.locales[0])
    val entry = rememberSaveable(date) { UUID.randomUUID().toString() }
    val key = IssueVisitKey(entry, date, locale, LocalDate.now())
    val visits = viewModel<IssueVisits> { IssueVisits() }
    val visit = remember(visits, key) { visits.get(key) }
    val found = visit.archive
    var loading by remember(visit) { mutableStateOf(false) }
    val holder = rememberSaveableStateHolder()
    fun back() {
        when (screen) {
            "past-issue" -> screen = "archive"
            "archive" -> screen = "issue"
            else -> onBack()
        }
    }
    BackHandler(LocalGalleryBackEnabled.current && screen != "issue", onBack = ::back)
    if (screen == "archive") {
        LaunchedEffect(visit, visit.request) {
            if (visit.completed == visit.request || visit.oldestReached) return@LaunchedEffect
            loading = true
            visit.failed = false
            val oldest = visit.today.minusDays(13)
            try {
                for (i in 0 until 4) {
                    if (visit.oldestReached) break
                    val issue = repository.pack(visit.before.toString(), locale)
                    val day = LocalDate.parse(issue.date)
                    if (day > visit.before) { visit.failed = true; break }
                    if (day < oldest) { visit.oldestReached = true; break }
                    if (found.none { it.date == issue.date }) found.add(issue)
                    visit.before = day.minusDays(1)
                    visit.oldestReached = visit.before < oldest
                }
            } catch (e: CancellationException) { throw e }
            catch (e: ContentUnavailable) { if (e.status == 404) visit.oldestReached = true else visit.failed = true }
            catch (_: Exception) { visit.failed = true }
            finally { loading = false }
            // An interrupted batch resumes from its last accepted date when the archive is visible again.
            visit.completed = visit.request
        }
    }
    holder.SaveableStateProvider(if (screen == "past-issue") "issue/$selectedDate" else screen) {
        if (screen == "archive") {
            Column {
                Heading(stringResource(R.string.discover_past_issues), back = ::back)
                val editions = found.filter { it.items.any(library::visible) }
                LazyVerticalStaggeredGrid(StaggeredGridCells.Adaptive(150.dp), contentPadding = PaddingValues(start = GallerySpacing.wall, end = GallerySpacing.wall,
                    top = 4.dp, bottom = 8.dp + LocalPageFoot.current), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalItemSpacing = 20.dp) {
                    items(editions.size, key = { editions[it].date }) { index ->
                        val entry = editions[index]
                        Edition(entry, library, entry.date in seen) { selectedDate = entry.date; screen = "past-issue" }
                    }
                    if (loading) items(if (found.isEmpty()) 8 else 2) {
                        Spacer(Modifier.fillMaxWidth().aspectRatio(2.6f).background(MaterialTheme.colorScheme.surfaceContainerHigh))
                    }
                    item(span = StaggeredGridItemSpan.FullLine) {
                        when {
                            loading -> Unit
                            visit.failed -> EmptyState(stringResource(R.string.discover_load_error)) { visit.request++ }
                            // Earlier ones come by themselves as the end of the list is reached.
                            !visit.oldestReached -> LaunchedEffect(visit.completed) { visit.request++ }
                            found.isEmpty() -> EmptyState(stringResource(R.string.discover_empty))
                        }
                    }
                }
            }
        } else {
            val target = if (screen == "past-issue") selectedDate else date
            val archived = found.firstOrNull { screen == "past-issue" && it.date == target }
            var retry by remember(visit, target) { mutableIntStateOf(0) }
            var issue by remember(visit, target) { mutableStateOf(archived ?: if (target == date) visit.rootIssue ?: known?.takeIf { it.date == date } else visit.pastIssue?.takeIf { it.first == target }?.second) }
            var failed by remember(visit, target) { mutableStateOf(false) }
            LaunchedEffect(visit, target, retry) {
                failed = false
                try {
                    val loaded = repository.pack(target, locale)
                    if (screen == "past-issue" && loaded.date != target) throw ContentUnavailable(404)
                    if (target == date) visit.rootIssue = loaded else visit.pastIssue = target to loaded
                    val index = found.indexOfFirst { it.date == loaded.date }
                    if (index >= 0) found[index] = loaded
                    issue = loaded
                } catch (e: CancellationException) { throw e }
                catch (e: Exception) {
                    if (e !is IOException || !e.allowsOffline) {
                        val previousDate = issue?.date
                        if (target == date || visit.rootIssue?.date == target) visit.rootIssue = null
                        if (visit.pastIssue?.first == target || visit.pastIssue?.second?.date == previousDate) visit.pastIssue = null
                        found.removeAll { it.date == target || it.date == previousDate }
                        issue = null
                    }
                    failed = true
                }
            }
            val shown = issue
            val place = remember(target) { NamePlace() }
            LaunchedEffect(shown?.date) {
                if (shown != null && shown.date !in seen) {
                    seen = (seen + shown.date).sorted().takeLast(60).toSet()
                    prefs.edit().putStringSet("seen", seen).apply()
                }
            }
            Column {
                WallBar(shown?.title ?: stringResource(R.string.discover_today), ::back, place)
                when {
                    failed && shown == null -> EmptyState(stringResource(R.string.discover_load_error)) { retry++ }
                    shown == null -> LazyVerticalStaggeredGrid(columns = StaggeredGridCells.Adaptive(145.dp), userScrollEnabled = false,
                        contentPadding = PaddingValues(horizontal = GallerySpacing.wall, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(GallerySpacing.gap), verticalItemSpacing = GallerySpacing.gap) {
                        item(span = StaggeredGridItemSpan.FullLine) { NameSheet("", PLAIN_GROUND, note = " ") }
                        items(6) { Spacer(Modifier.fillMaxWidth().aspectRatio(.8f).background(MaterialTheme.colorScheme.surfaceContainerHigh)) }
                    }
                    else -> {
                        val works = shown.items.filter(library::visible)
                        LazyVerticalStaggeredGrid(columns = StaggeredGridCells.Adaptive(145.dp), contentPadding = PaddingValues(start = GallerySpacing.wall, end = GallerySpacing.wall, top = 4.dp, bottom = 8.dp + LocalPageFoot.current),
                            horizontalArrangement = Arrangement.spacedBy(GallerySpacing.gap), verticalItemSpacing = GallerySpacing.gap) {
                            item(span = StaggeredGridItemSpan.FullLine) {
                                CompositionLocalProvider(LocalNamePlace provides place) {
                                    NameSheet(shown.title, groundOf(works.firstOrNull()) ?: PLAIN_GROUND, note = editionLine(shown))
                                }
                            }
                            items(works.size, key = { works[it].id }) { index ->
                                val work = works[index]
                                Column {
                                    ArtworkCard(work, { onOpen(work) })
                                    Text(String.format(Locale.ROOT, "%02d", index + 1) + modelLabel(work.model, work.modelFamily)?.let { "  ·  $it" }.orEmpty(),
                                        Modifier.padding(top = 4.dp, bottom = 10.dp), fontFamily = FontFamily.Monospace,
                                        style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            if (failed) item(span = StaggeredGridItemSpan.FullLine) {
                                EmptyState(stringResource(R.string.discover_load_error)) { retry++ }
                            }
                            if (screen == "issue") item(span = StaggeredGridItemSpan.FullLine) {
                                val next = runCatching {
                                    val tomorrow = LocalDate.parse(shown.date).plusDays(1)
                                    val japan = tomorrow.atTime(7, 0).atZone(ZoneId.of("Asia/Tokyo")).toInstant()
                                    val localMidnight = tomorrow.atStartOfDay(ZoneId.systemDefault()).toInstant()
                                    ZonedDateTime.ofInstant(maxOf(japan, localMidnight), ZoneId.systemDefault())
                                }.getOrNull()
                                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, itemVerticalAlignment = Alignment.CenterVertically) {
                                    if (next != null && next.isAfter(ZonedDateTime.now())) Text(
                                        stringResource(R.string.discover_next_issue, next.format(DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT))),
                                        style = MaterialTheme.typography.bodySmall)
                                    else Spacer(Modifier)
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
