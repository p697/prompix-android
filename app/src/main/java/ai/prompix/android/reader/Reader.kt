package ai.prompix.android.reader

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.core.net.toUri
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ai.prompix.android.discover.facetName
import ai.prompix.android.discover.LocalRecommendations
import ai.prompix.android.discover.LocalAction
import ai.prompix.android.review.PlayReview
import ai.prompix.android.R
import ai.prompix.android.data.*
import coil3.compose.AsyncImage
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal fun copyPrompt(context: Context, text: String, personal: Boolean = false): Boolean {
    val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return false
    val clip = ClipData.newPlainText("Prompt", text)
    if (personal) clip.description.extras = android.os.PersistableBundle().apply {
        putBoolean("android.content.extra.IS_SENSITIVE", true)
    }
    return try { clipboard.setPrimaryClip(clip); true }
    catch (_: SecurityException) { false }
}

private fun safeWeb(url: String): Uri? = url.toUri().takeIf {
    it.scheme == "https" && !it.host.isNullOrBlank() && it.userInfo == null
}

private fun openWeb(context: Context, url: String): Boolean {
    val uri = safeWeb(url) ?: return false
    return try { CustomTabsIntent.Builder().build().launchUrl(context, uri); true }
    catch (_: android.content.ActivityNotFoundException) { false }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Reader(work: Work, repository: PrompixRepository, onBack: () -> Unit, onOpen: (Work) -> Unit,
           initialVersionId: String? = null) {
    key(work.id) { WorkReader(work, repository, onBack, onOpen, initialVersionId) }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun WorkReader(work: Work, repo: PrompixRepository, onBack: () -> Unit, onOpen: (Work) -> Unit, initialVersionId: String?) {
    val context = LocalContext.current
    val activity = LocalActivity.current as? ComponentActivity
    val scope = rememberCoroutineScope()
    val library by repo.library.collectAsStateWithLifecycle(initialValue = LibraryState())
    val appLocale = LocalConfiguration.current.locales[0]
    var languageOverride by rememberSaveable { mutableStateOf<String?>(null) }
    val locale = languageOverride ?: contentLocale(appLocale)
    var attempt by remember { mutableIntStateOf(0) }
    var detail by remember { mutableStateOf(work.takeIf { it.prompt.isNotBlank() }) }
    var loadedLocale by remember { mutableStateOf(detail?.locale) }
    var loading by remember { mutableStateOf(false) }
    var loadFailure by remember { mutableStateOf(false) }
    var gone by remember { mutableStateOf(false) }
    val displayedRevision = detail?.revision ?: work.revision
    val removed = work.id in library.removed || library.missingRevisions[work.id] == displayedRevision || gone
    LaunchedEffect(work.id, locale, work.revision, attempt, removed) {
        if (!removed) {
            loadFailure = false
            loading = true
            try {
                if (detail == null || loadedLocale != locale) {
                    repo.cachedDetail(work.id, work.revision.takeIf(String::isNotBlank), locale)?.let {
                        detail = it
                        loadedLocale = it.locale
                    }
                }
                detail = repo.detail(work.id, work.revision.takeIf { it.isNotBlank() }, locale)
                loadedLocale = detail?.locale
            } catch (e: CancellationException) { throw e }
              catch (e: ContentUnavailable) {
                if (e.status in listOf(404, 410)) { gone = true; detail = null } else loadFailure = true
            } catch (_: Exception) { loadFailure = true }
              finally { loading = false }
        }
    }
    val media = detail ?: work
    val metadata = remember(media, appLocale) { readingMetadata(media, appLocale) }
    val ready = detail != null && !removed
    val versions = library.versions.filter { it.workId == work.id }
    var selectedId by rememberSaveable { mutableStateOf(initialVersionId) }
    val selected = versions.firstOrNull { it.id == selectedId }
    val prompt = selected?.text ?: detail?.prompt.orEmpty()
    val template = remember(selected, media, prompt) {
        selected?.template ?: if (selected == null) {
            val variables = media.variables.filter { it.key.isNotEmpty() && prompt.contains(it.key) }
                .distinctBy(Variable::key).sortedBy { prompt.indexOf(it.key) }.take(16)
            if (variables.isEmpty()) null else FilledTemplate(prompt, variables, emptyMap())
        } else null
    }
    val saved = library.works.any { it.id == work.id }
    var sheet by rememberSaveable { mutableStateOf<String?>(null) }
    var menu by remember { mutableStateOf(false) }
    var languagesOpen by remember { mutableStateOf(false) }
    var expanded by rememberSaveable(selectedId, loadedLocale) { mutableStateOf(false) }
    var folded by remember(selectedId, loadedLocale, prompt) { mutableStateOf(false) }
    var info by rememberSaveable { mutableStateOf(false) }
    var copied by remember { mutableStateOf(false) }
    var writeToken by rememberSaveable { mutableStateOf("") }
    var editorId by rememberSaveable { mutableStateOf<String?>(null) }
    var filterType by rememberSaveable { mutableStateOf("tag") }
    var filterValue by rememberSaveable { mutableStateOf("") }
    var filterTitle by rememberSaveable { mutableStateOf("") }
    fun filter(type: String, value: String, title: String) {
        filterType = type; filterValue = value; filterTitle = title; sheet = "wall"
    }
    var writingNew by rememberSaveable { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    val failedMessage = stringResource(R.string.reader_save_failed)
    fun change(block: suspend () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            try { block() }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { launch { snackbar.showSnackbar(failedMessage) } }
            finally { busy = false }
        }
    }
    fun editor(new: Boolean) {
        writingNew = new
        editorId = if (new) null else selected?.id
        writeToken = UUID.randomUUID().toString()
        sheet = "editor"
    }
    LaunchedEffect(copied) { if (copied) { delay(1600); copied = false } }
    val state = rememberLazyListState()
    var coverHeight by remember(work.id) { mutableIntStateOf(0) }
    val creator = media.creator
    ReaderScaffold(
        state = state, coverHeight = coverHeight, hasArtwork = !removed && (!media.imageUrl.isNullOrBlank() || media.images.any(String::isNotBlank)),
        title = media.title, onBack = onBack, snackbar = snackbar,
        actions = { buttons ->
            if (!removed) {
                IconButton(colors = buttons, enabled = ready && !busy, onClick = {
                    if (saved) sheet = "decks" else change { detail?.let { repo.save(it); LocalRecommendations.get(context).record(it, LocalAction.SAVED) } }
                }) { Icon(if (saved) Icons.Filled.Bookmark else Icons.Filled.BookmarkBorder,
                    stringResource(if (saved) R.string.reader_collections else R.string.reader_save)) }
                IconButton(colors = buttons, onClick = {
                    val share = media.shareUrl.takeIf { safeWeb(it) != null } ?: media.title
                    val intent = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, share)
                    context.startActivity(Intent.createChooser(intent, null))
                }) { Icon(Icons.Filled.Share, stringResource(R.string.reader_share)) }
                Box {
                    IconButton(colors = buttons, onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, stringResource(R.string.reader_options)) }
                    DropdownMenu(menu, { menu = false }) {
                        DropdownMenuItem({ Text(stringResource(R.string.reader_report)) }, onClick = { menu = false; sheet = "feedback" })
                        if (ready) DropdownMenuItem({ Text(stringResource(R.string.reader_collections)) }, onClick = { menu = false; sheet = "decks" })
                        if (creator != null) DropdownMenuItem({ Text(stringResource(R.string.reader_hide_creator)) },
                            onClick = { menu = false; sheet = "hide" })
                    }
                }
            }
        },
        bottomBar = { if (ready) Surface(tonalElevation = 2.dp) {
            Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(enabled = prompt.isNotBlank() || selected != null, onClick = { editor(false) }, modifier = Modifier.weight(1f)) {
                    Text(stringResource(if (selected == null) R.string.reader_write else R.string.reader_edit))
                }
                Button(enabled = prompt.isNotBlank(), onClick = { copied = copyPrompt(context, prompt, selected != null)
                    if (copied) {
                        LocalRecommendations.get(context).record(media, LocalAction.COPIED)
                        activity?.let { scope.launch { PlayReview.afterDetailCopy(it) } }
                    }
                }, modifier = Modifier.weight(1f)) {
                    Text(stringResource(if (copied) R.string.reader_copied else R.string.reader_copy))
                }
            }
        } }
    ) { insets ->
        if (removed) {
            Box(Modifier.fillMaxSize().padding(insets), contentAlignment = Alignment.Center) {
                Text(stringResource(R.string.reader_unavailable), Modifier.padding(24.dp), style = MaterialTheme.typography.titleLarge)
            }
        } else ReaderLayout(media, state, Modifier.fillMaxSize().padding(insets), ready,
            onRetry = if (loadFailure) ({ attempt++ }) else null, onCoverMeasured = { coverHeight = it }, hasVersionRow = versions.isNotEmpty(), title = {
            Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val model = modelLabel(media.model, media.modelFamily)
                val generic = if (model == null) genericModelLabel(media.model) else null
                if (model != null || generic != null || metadata.parameters.isNotEmpty()) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.Center) {
                        if (model != null) Text(model, modifier = Modifier.clickable(role = androidx.compose.ui.semantics.Role.Button) {
                            if (modelLabel(media.model, null) != null) filter("model", media.model, model)
                            else media.modelFamily?.let { filter("modelFamily", it, model) }
                        }.heightIn(min = 48.dp).wrapContentHeight(), style = MaterialTheme.typography.labelMedium,
                            fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (generic != null) Text(stringResource(generic), modifier = Modifier.align(Alignment.CenterVertically),
                            style = MaterialTheme.typography.labelMedium, fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (metadata.parameters.isNotEmpty()) Text(metadata.parameters.joinToString(" · "),
                            modifier = Modifier.align(Alignment.CenterVertically), style = MaterialTheme.typography.labelMedium,
                            fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Text(media.title, modifier = Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.SemiBold)
            }
        }) {
            if (loadFailure) item("retry") { TextButton(onClick = { attempt++ }, modifier = Modifier.padding(horizontal = 12.dp)) {
                Text(stringResource(R.string.reader_retry_load))
            } } else if (loading) item("loading") { LinearProgressIndicator(Modifier.fillMaxWidth().padding(20.dp)) }
            if (ready) {
                item("prompt") {
                    Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(stringResource(R.string.reader_prompt), Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, fontFamily = FontFamily.Monospace)
                            if (selected == null) Box {
                                TextButton(onClick = { languagesOpen = true }) {
                                    Text(languageName(loadedLocale ?: locale)); Icon(Icons.Filled.ArrowDropDown, null)
                                }
                                DropdownMenu(languagesOpen, { languagesOpen = false }) {
                                    (listOf("original") + media.languages + (loadedLocale ?: locale)).distinct().forEach { code ->
                                        DropdownMenuItem({ Text(languageName(code)) }, onClick = { languageOverride = code; languagesOpen = false; attempt++ })
                                    }
                                }
                            } else TextButton(onClick = { sheet = "version-actions" }) { Text(stringResource(R.string.reader_manage)) }
                        }
                        if (versions.isNotEmpty()) LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            item { FilterChip(selected == null, { selectedId = null }, { Text(stringResource(R.string.reader_original)) }) }
                            items(versions, key = { it.id }) { version ->
                                FilterChip(selected?.id == version.id, { selectedId = version.id }, { Text(version.name.ifBlank { stringResource(R.string.reader_version) }) })
                            }
                            item { AssistChip({ editor(true) }, { Text(stringResource(R.string.reader_new_version)) }) }
                        }
                        if (selected == null && media.shots.isNotEmpty() && media.variables.isEmpty() && (loadedLocale == "original" || prompt == media.originalPrompt)) {
                            media.shots.forEach { shot ->
                                Text(shot.time, style = MaterialTheme.typography.labelMedium, fontFamily = FontFamily.Monospace)
                                SelectionContainer { Text(shot.text, fontFamily = FontFamily.Serif, style = MaterialTheme.typography.bodyLarge) }
                            }
                        } else {
                            SelectionContainer {
                                Text(remember(prompt) { promptText(prompt) }, style = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Serif),
                                    maxLines = if (expanded) Int.MAX_VALUE else 8, overflow = TextOverflow.Ellipsis,
                                    onTextLayout = { if (!expanded) folded = it.hasVisualOverflow })
                            }
                            if (folded || expanded) TextButton(onClick = { expanded = !expanded }) {
                                Text(stringResource(if (expanded) R.string.reader_less else R.string.reader_read_more))
                            }
                        }
                        if (template != null)
                            OutlinedButton(onClick = { sheet = "blank" }) { Text(stringResource(R.string.reader_fill)) }
                        val taggedFacets = metadata.facets.isNotEmpty()
                        val tags = if (taggedFacets) metadata.facets else media.tags.filter(String::isNotBlank).distinct().take(4)
                        if (tags.isNotEmpty()) LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(tags, key = { it }) { tag ->
                                val name = facetName(tag, tag)
                                AssistChip(onClick = { filter(if (taggedFacets) "facet" else "tag", tag, name) }, label = { Text(name) })
                            }
                        }
                        val playUrl = media.demoUrl
                        if (playUrl != null && safeWeb(playUrl) != null) TextButton(onClick = { openWeb(context, playUrl) }) {
                            Text(stringResource(R.string.reader_open_demo)); Icon(Icons.Filled.OpenInNew, null)
                        }
                    }
                }
                item("attribution") {
                    HorizontalDivider(Modifier.padding(start = 20.dp, end = 20.dp, top = 18.dp))
                    ListItem(headlineContent = { Text(metadata.credit ?: stringResource(R.string.reader_information)) },
                        supportingContent = media.license?.let { license -> { Text(if (license == "Source-author-rights" || license == "X-API-Terms")
                            stringResource(R.string.reader_creator_rights) else license) } }, trailingContent = {
                            Icon(if (info) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, stringResource(R.string.reader_information))
                        }, modifier = Modifier.clickable { info = !info })
                    if (info) Column(Modifier.padding(horizontal = 20.dp)) {
                        metadata.published?.let { date ->
                            Text(stringResource(R.string.reader_published, date), style = MaterialTheme.typography.bodySmall)
                        }
                        Text(stringResource(if (loadedLocale == "original") R.string.reader_original_text else R.string.reader_translation),
                            style = MaterialTheme.typography.bodySmall)
                        val source = metadata.source
                        if (source != null && safeWeb(source) != null) TextButton(onClick = { openWeb(context, source) }) { Text(stringResource(R.string.reader_source)) }
                        if (creator != null) {
                            TextButton(onClick = { filter("creator", creator.id, creator.name) }) { Text(creator.name) }
                            val following = library.creators.any { it.id == creator.id }
                            TextButton(enabled = !busy, onClick = { change { repo.saveCreator(creator, !following) } }) {
                                Text(stringResource(if (following) R.string.reader_unsave_creator else R.string.reader_save_creator))
                            }
                        }
                        TextButton(onClick = { sheet = "feedback" }) { Text(stringResource(R.string.reader_report)) }
                    }
                }
                item("related") {
                    RelatedWorks(media.id, relatedFeedQuery(media, metadata.facets, contentLocale(appLocale)), repo, library, onOpen)
                }
            }
        }
    }
    if (removed) return
    val actual = detail
    when (sheet) {
        "wall" -> FilteredWorks(filterTitle, when (filterType) {
            "creator" -> FeedQuery(creator = filterValue)
            "model" -> FeedQuery(model = filterValue)
            "modelFamily" -> FeedQuery(modelFamily = filterValue)
            "facet" -> FeedQuery(kind = media.kind, facet = filterValue)
            else -> FeedQuery(tag = filterValue)
        }, repo, library, { sheet = null }, { next -> sheet = null; onOpen(next) })
        "feedback" -> FeedbackSheet(work = media) { sheet = null }
        "editor" -> if (actual != null) {
            val target = versions.firstOrNull { it.id == editorId }
            val name = target?.name ?: stringResource(R.string.reader_version_number, versions.size + 1)
            Writer(actual, repo, editorId, name, if (writingNew) prompt else target?.text ?: prompt, writeToken) { id ->
                if (id != null) selectedId = id
                sheet = null
            }
        }
        "blank" -> if (actual != null && template != null) FillSheet(template, selected != null, busy, { sheet = null }) { next, name ->
            change { selectedId = repo.saveFilledVersion(actual, selected?.id, name, next); sheet = null }
        }
        "decks" -> if (actual != null) DeckSheet(actual, library, saved, busy, { sheet = null }, { change(it) }, repo)
        "version-actions" -> if (selected != null) ModalBottomSheet(onDismissRequest = { sheet = null }) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp)) {
                Text(selected.name, style = MaterialTheme.typography.titleLarge)
                TextButton(onClick = { sheet = "rename" }) { Text(stringResource(R.string.reader_rename)) }
                TextButton(onClick = { sheet = "delete" }) { Text(stringResource(R.string.reader_delete)) }
            }
        }
        "rename" -> if (selected != null) NameDialog(R.string.reader_rename, selected.name, busy, { sheet = null }) { name ->
            change { repo.renameVersion(selected.id, name); sheet = null }
        }
        "delete", "hide" -> {
            val hiding = sheet == "hide"
            AlertDialog(onDismissRequest = { sheet = null },
                title = { Text(stringResource(if (hiding) R.string.reader_hide_creator else R.string.reader_delete_confirm)) },
                text = { Text(if (hiding) creator?.name.orEmpty() else selected?.name.orEmpty()) },
                confirmButton = { TextButton(enabled = !busy, onClick = { change {
                    if (hiding && creator != null) { repo.hideCreator(creator, true); sheet = null; onBack() }
                    else if (selected != null) { repo.deleteVersion(selected.id); selectedId = null; sheet = null }
                } }) { Text(stringResource(if (hiding) R.string.reader_hide else R.string.reader_delete)) } },
                dismissButton = { TextButton(onClick = { sheet = null }) { Text(stringResource(R.string.reader_cancel)) } })
        }
    }
}

@Composable
internal fun ReaderLayout(work: Work, state: LazyListState, modifier: Modifier, detailReady: Boolean,
                          onRetry: (() -> Unit)?, onCoverMeasured: (Int) -> Unit = {}, hasVersionRow: Boolean = false, title: @Composable () -> Unit, content: LazyListScope.() -> Unit) {
    val hasMedia = work.hasArtwork
    val restoringPosition = remember(state) { state.firstVisibleItemIndex != 0 || state.firstVisibleItemScrollOffset != 0 }
    // A one-row loading list would clamp a restored position before the real rows exist.
    if (!detailReady && (restoringPosition || (work.title.isBlank() && !hasMedia))) {
        Box(modifier, contentAlignment = Alignment.Center) {
            if (onRetry == null) CircularProgressIndicator()
            else TextButton(onClick = onRetry) { Text(stringResource(R.string.reader_retry_load)) }
        }
        return
    }
    BoxWithConstraints(modifier) {
        val besideText = hasMedia && maxWidth >= 540.dp && maxWidth >= maxHeight * 0.8f
        val viewportHeight = maxHeight
        if (besideText) {
            val width = minOf(maxWidth * .4f, viewportHeight * work.mediaRatio)
            Row(Modifier.fillMaxSize()) {
                Box(Modifier.width(width).padding(start = 16.dp, top = 12.dp, bottom = 12.dp)) {
                    WorkMedia(work, viewportHeight - 24.dp)
                }
                LazyColumn(state = state, modifier = Modifier.weight(1f), contentPadding = PaddingValues(bottom = 24.dp)) {
                    item("heading") { title() }
                    content()
                }
            }
        } else {
            // Leave space for the work's title and prompt even when a portrait cover opens in a short split pane.
            val compactPortrait = maxWidth < maxHeight
            val fraction = .48f + .12f * ((viewportHeight.value - 520f) / 160f).coerceIn(0f, 1f)
            val coverHeight = viewportHeight * if (compactPortrait) fraction else .47f
            val bodyLine = with(LocalDensity.current) { MaterialTheme.typography.bodyLarge.lineHeight.toDp() }
            // Prompt section top inset, language control, row gap and two body lines.
            val promptSpace = 14.dp + 48.dp + 8.dp + bodyLine * 2 + if (hasVersionRow) 56.dp else 0.dp
            LazyColumn(state = state, modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
                // The first key is stable when a card gains artwork from its detail response.
                item("heading") {
                    if (compactPortrait && hasMedia) {
                        // Measure the real localized heading before sizing the cover in the same layout pass.
                        Layout(content = {
                            Box {
                                WorkMedia(work, coverHeight, fillPortrait = true,
                                    modifier = Modifier.onSizeChanged { onCoverMeasured(it.height) })
                            }
                            Box { title() }
                        }) { children, limits ->
                            val heading = children[1].measure(limits)
                            val room = (viewportHeight - promptSpace).roundToPx() - heading.height
                            val minimum = minOf(112.dp, viewportHeight * .22f).roundToPx()
                            val cover = children[0].measure(limits.copy(maxHeight = room.coerceIn(minimum, coverHeight.roundToPx())))
                            layout(limits.maxWidth, cover.height + heading.height) {
                                cover.placeRelative(0, 0)
                                heading.placeRelative(0, cover.height)
                            }
                        }
                    } else Column {
                        if (hasMedia) WorkMedia(work, coverHeight)
                        title()
                    }
                }
                content()
            }
        }
    }
}

private fun genericModelLabel(rawName: String): Int? = when (rawName.trim().lowercase(Locale.ROOT)) {
    "图像模型", "image model" -> R.string.reader_image_model
    "通用对话模型", "language model" -> R.string.reader_chat_model
    "通用文本模型", "text model" -> R.string.reader_text_model
    "通用代码模型", "code model" -> R.string.reader_code_model
    else -> null
}

@Composable
private fun languageName(code: String): String {
    if (code == "original") return stringResource(R.string.reader_original)
    val locale = Locale.forLanguageTag(code)
    return locale.getDisplayName(locale).ifBlank { code }
}
