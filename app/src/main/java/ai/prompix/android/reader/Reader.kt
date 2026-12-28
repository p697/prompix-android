package ai.prompix.android.reader

import androidx.compose.ui.graphics.RectangleShape
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import androidx.browser.customtabs.CustomTabsIntent
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import ai.prompix.android.LocalGalleryBackEnabled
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
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.core.net.toUri
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import ai.prompix.android.discover.facetName
import ai.prompix.android.discover.LocalRecommendations
import ai.prompix.android.discover.activePage
import ai.prompix.android.data.LocalAction
import ai.prompix.android.review.PlayReview
import ai.prompix.android.LocalGalleryTwoPane
import ai.prompix.android.R
import ai.prompix.android.letter.GroundColours
import ai.prompix.android.letter.LetterPage
import ai.prompix.android.letter.LocalLetterFlight
import ai.prompix.android.letter.PageText
import ai.prompix.android.letter.ReaderColours
import ai.prompix.android.letter.pagePiece
import ai.prompix.android.letter.rememberLetterPage
import ai.prompix.android.data.*
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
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

data class ReaderSnapshot(val requestedLocale: String, val work: Work)

/** A work's detail, asked for by the tap that opened it, so that its words are there when the page has landed. */
internal class EarlyDetail(val revision: String?, val locale: String, val answer: Deferred<Result<Work>>, val asked: Long = SystemClock.elapsedRealtime())

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun Reader(work: Work, repository: PrompixRepository, library: LibraryState, onBack: () -> Unit, onOpen: (Work) -> Unit,
           initialVersionId: String? = null, initialDetail: ReaderSnapshot? = null, onResolved: (ReaderSnapshot?) -> Unit = {},
           fromHome: Boolean = false, early: () -> EarlyDetail? = { null }) {
    key(work.id) { WorkReader(work, repository, library, onBack, onOpen, initialVersionId, initialDetail, onResolved, fromHome, early) }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun WorkReader(work: Work, repo: PrompixRepository, library: LibraryState, onBack: () -> Unit, onOpen: (Work) -> Unit, initialVersionId: String?,
                       initialDetail: ReaderSnapshot?, onResolved: (ReaderSnapshot?) -> Unit, fromHome: Boolean, early: () -> EarlyDetail?) {
    val context = LocalContext.current
    val activity = LocalActivity.current as? ComponentActivity
    val scope = rememberCoroutineScope()
    val appLocale = LocalConfiguration.current.locales[0]
    var languageOverride by rememberSaveable { mutableStateOf<String?>(null) }
    val locale = languageOverride ?: contentLocale(appLocale)
    var attempt by remember { mutableIntStateOf(0) }
    val report by rememberUpdatedState(onResolved)
    val flight = LocalLetterFlight.current
    val versions = library.versions.filter { it.workId == work.id }
    var selectedId by rememberSaveable { mutableStateOf(initialVersionId) }
    val selected = versions.firstOrNull { it.id == selectedId }
    // A recreated entry has only its route. Restore public layout scalars and fetch that exact revision.
    var openingRevision by rememberSaveable { mutableStateOf(work.revision) }
    val revision = remember(work.id, work.revision) {
        work.revision.ifBlank { openingRevision }.ifBlank { selected?.work?.revision.orEmpty() }.takeIf(String::isNotBlank)
    }
    var openingRatio by rememberSaveable { mutableStateOf(work.takeIf { it.hasArtwork }?.mediaRatio) }
    var openingTitle by rememberSaveable { mutableStateOf(work.takeIf { it.hasArtwork }?.title?.take(512)) }
    val openingSnapshot = remember {
        initialDetail?.takeIf { it.requestedLocale == locale && it.work.id == work.id &&
            (revision == null || it.work.revision == revision) }
    }
    val localOpening = remember {
        (selected?.work ?: library.works.firstOrNull { it.id == work.id })?.takeIf {
            it.sample == work.sample && it.prompt.isNotBlank() && (it.revision == revision || (revision == null && selected != null)) &&
                (it.locale == locale || it.locale == "original")
        }
    }
    var detail by remember { mutableStateOf(openingSnapshot?.work ?: work.takeIf { it.prompt.isNotBlank() } ?: localOpening) }
    var openingMedia by remember {
        mutableStateOf(listOfNotNull(work, openingSnapshot?.work, localOpening).firstOrNull { it.hasArtwork })
    }
    var requestedDetailLocale by remember { mutableStateOf(openingSnapshot?.requestedLocale ?: detail?.locale) }
    var loadedLocale by remember { mutableStateOf(detail?.locale) }
    var loadFailure by remember { mutableStateOf(false) }
    var gone by remember { mutableStateOf(false) }
    val displayedRevision = detail?.revision ?: revision.orEmpty()
    val removed = work.id in library.removed || library.missingRevisions[work.id] == displayedRevision || gone
    LaunchedEffect(work.id, locale, revision, attempt, removed) {
        if (removed) {
            report(null)
        } else {
            loadFailure = false
            fun resolve(value: Work) {
                if (revision == null) openingRevision = value.revision
                if (openingMedia?.sample != value.sample || openingMedia?.revision?.takeIf(String::isNotBlank)?.let { it != value.revision } == true) openingMedia = null
                if (openingMedia == null && value.hasArtwork) openingMedia = value
                detail = value
                loadedLocale = value.locale
                requestedDetailLocale = locale
                report(ReaderSnapshot(locale, value))
            }
            // What the card knew is on its way already. The rest is set as the sheet comes to lie, not while it unfolds.
            suspend fun landed() { flight?.let { snapshotFlow { !it.up || it.opened > .96f }.first { lies -> lies } } }
            val asked = early()?.takeIf { it.locale == locale && it.revision == revision }
            try {
                if (detail == null || requestedDetailLocale != locale) {
                    repo.cachedDetail(work.id, revision, locale, work.sample)?.let { landed(); resolve(it) }
                }
                val latest = work.sample?.let { repo.sampleDetail(work.id, it, locale) }
                    ?: asked?.answer?.await()?.getOrThrow() ?: repo.detail(work.id, revision, locale)
                landed()
                resolve(latest)
            } catch (e: CancellationException) { throw e }
              catch (e: ContentUnavailable) {
                if (e.status in listOf(404, 410)) { gone = true; detail = null; report(null) } else loadFailure = true
            } catch (_: Exception) { loadFailure = true }
        }
    }
    val media = detail ?: work
    // Feed and detail may describe the same poster at different proportions. Keep the opening frame.
    val entrance = openingMedia ?: media
    SideEffect {
        if (openingRevision.isBlank() && media.revision.isNotBlank()) openingRevision = media.revision
        if (openingRatio == null && entrance.hasArtwork) {
            openingRatio = entrance.mediaRatio
            openingTitle = entrance.title.take(512)
        }
    }
    val frameRatio = openingRatio ?: entrance.mediaRatio
    val artwork = remember(media, entrance, frameRatio) {
        media.copy(aspectRatio = frameRatio, imageUrl = media.imageUrl ?: entrance.imageUrl,
            images = media.images.ifEmpty { entrance.images })
    }
    val metadata = remember(media, appLocale) { readingMetadata(media, appLocale) }
    val ready = detail != null && !removed
    val prompt = selected?.text ?: detail?.prompt.orEmpty()
    // The card brings the opening of the prompt, which stands until the whole of it has come.
    val opening = if (ready || selected != null) "" else work.excerpt
    val template = remember(selected, media, prompt) {
        selected?.template ?: if (selected == null) {
            val variables = media.variables.filter { it.key.isNotEmpty() && prompt.contains(it.key) }
                .distinctBy(Variable::key).sortedBy { prompt.indexOf(it.key) }.take(16)
            val fields = variables.ifEmpty { media.guide.edits }
            if (fields.isEmpty()) null else FilledTemplate(prompt, fields, emptyMap())
        } else null
    }
    val script = remember(prompt, opening) { Script.of(prompt.ifEmpty { opening }) }
    val saved = library.works.any { it.id == work.id }
    var sheet by rememberSaveable { mutableStateOf<String?>(null) }
    // All related works lie over the page.
    var relatedOver by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var languagesOpen by remember { mutableStateOf(false) }
    var expanded by rememberSaveable(selectedId, loadedLocale) { mutableStateOf(false) }
    var folded by remember(selectedId, loadedLocale, prompt) { mutableStateOf(false) }
    var info by rememberSaveable { mutableStateOf(false) }
    var receipt by remember(selectedId, prompt, loadedLocale) { mutableStateOf<CopyReceipt?>(null) }
    var copyAcknowledgement by remember(selectedId, prompt) { mutableIntStateOf(0) }
    val haptics = LocalHapticFeedback.current
    var writeToken by rememberSaveable { mutableStateOf("") }
    var editorId by rememberSaveable { mutableStateOf<String?>(null) }
    var filterType by rememberSaveable { mutableStateOf("tag") }
    var filterValue by rememberSaveable { mutableStateOf("") }
    var filterTitle by rememberSaveable { mutableStateOf("") }
    fun filter(type: String, value: String, title: String) {
        filterType = type; filterValue = value; filterTitle = title; sheet = "wall"
    }
    var writingNew by rememberSaveable { mutableStateOf(false) }
    var quickField by rememberSaveable { mutableIntStateOf(-1) }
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
    fun editor(new: Boolean, field: Int = -1) {
        quickField = field
        writingNew = new
        editorId = if (new) null else selected?.id
        writeToken = UUID.randomUUID().toString()
        sheet = "editor"
    }
    val reading = fromHome && selectedId == null && activePage() && ready && !loadFailure && sheet == null && !menu && !languagesOpen && !relatedOver
    ReaderAttention(work.id, reading) { action ->
        LocalRecommendations.get(context).record(if (action == LocalAction.OPENED) work else media, action)
    }
    // The buttons look and answer the same from the first frame. What needs the whole work is done as soon as it is here.
    var queued by remember { mutableStateOf<String?>(null) }
    fun act(what: String) {
        if (!ready) { queued = what; return }
        when (what) {
            "save" -> if (saved) sheet = "decks" else change { detail?.let { repo.save(it); LocalRecommendations.get(context).record(it, LocalAction.SAVED) } }
            "edit" -> if (prompt.isNotBlank() || selected != null) editor(false)
            "copy" -> if (prompt.isNotBlank() && copyPrompt(context, prompt, selected != null)) {
                scope.launch {
                    val stored = repo.rememberCopy(media, selected?.id)
                    receipt = CopyReceipt(stored && library.copied.isEmpty())
                }
                copyAcknowledgement++
                haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                LocalRecommendations.get(context).record(media, LocalAction.COPIED)
                activity?.let { scope.launch { PlayReview.afterDetailCopy(it) } }
            }
        }
    }
    LaunchedEffect(ready, loadFailure) {
        if (ready) queued?.let(::act)
        if (ready || loadFailure) queued = null
    }
    LaunchedEffect(copyAcknowledgement) {
        if (copyAcknowledgement > 0) {
            delay(1600)
            copyAcknowledgement = 0
        }
    }
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    if (!removed && sheet == null && !relatedOver && LocalGalleryBackEnabled.current && lifecycle == Lifecycle.State.RESUMED) {
        receipt?.let { AfterCopy(it, prompt, snackbar, deviceChatApp(media.kind)) }
    } else if (receipt != null) {
        LaunchedEffect(Unit) { receipt = null }
    }
    val state = rememberLazyListState()
    val actionScroll = rememberReaderActionScroll(state)
    val creator = media.creator
    // Beside the gallery a work keeps the app's own paper. Alone, it lies on a colour of its picture.
    val page = if (LocalGalleryTwoPane.current) null else rememberLetterPage(work, ready)
    GroundColours(page) { ReaderScaffold(
        state = state, page = page, hasArtwork = !removed && (!artwork.imageUrl.isNullOrBlank() || artwork.images.any(String::isNotBlank)),
        title = media.title, onBack = onBack, snackbar = snackbar,
        actions = { buttons ->
            if (!removed) {
                IconButton(colors = buttons, onClick = { act("save") }) { Icon(if (saved) Icons.Filled.Bookmark else Icons.Filled.BookmarkBorder,
                    stringResource(if (saved) R.string.reader_collections else R.string.reader_save)) }
                IconButton(colors = buttons, onClick = {
                    val share = media.shareUrl.takeIf { safeWeb(it) != null } ?: media.title
                    val intent = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, share)
                    context.startActivity(Intent.createChooser(intent, null))
                }) { Icon(Icons.Filled.Share, stringResource(R.string.reader_share)) }
                Box {
                    IconButton(colors = buttons, onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, stringResource(R.string.reader_options)) }
                    ReaderColours { DropdownMenu(menu, { menu = false }) {
                        DropdownMenuItem({ Text(stringResource(R.string.reader_report)) }, onClick = { menu = false; sheet = "feedback" })
                        if (ready) DropdownMenuItem({ Text(stringResource(R.string.reader_collections)) }, onClick = { menu = false; sheet = "decks" })
                        if (creator != null) DropdownMenuItem({ Text(stringResource(R.string.reader_hide_creator)) },
                            onClick = { menu = false; sheet = "hide" })
                    } }
                }
            }
        },
        bottomBar = {
            if (!removed) ReaderActions(
                editingVersion = selected != null, copied = copyAcknowledgement > 0,
                editEnabled = !ready || prompt.isNotBlank() || selected != null,
                copyEnabled = !ready || prompt.isNotBlank(), compact = actionScroll.compact,
                onEdit = { act("edit") },
                onCopy = { act("copy") }
            )
        }
    ) { insets, letter ->
        if (removed) {
            Box(Modifier.fillMaxSize().padding(insets), contentAlignment = Alignment.Center) {
                Text(stringResource(R.string.reader_unavailable), Modifier.padding(24.dp), style = MaterialTheme.typography.titleLarge)
            }
        } else if (!ready && !work.hasArtwork) {
            // A cold link or a card without a poster cannot tell us where the heading will be yet.
            Box(Modifier.fillMaxSize().padding(insets), contentAlignment = Alignment.Center) {
                if (loadFailure) TextButton(onClick = { attempt++ }) { Text(stringResource(R.string.reader_retry_load)) }
                else CircularProgressIndicator()
            }
        } else ReaderLayout(artwork, state, Modifier.fillMaxSize().then(if (letter) Modifier else Modifier.padding(insets)).nestedScroll(actionScroll), ready,
            onRetry = if (loadFailure) ({ attempt++ }) else null, page = page.takeIf { letter }, foot = insets.calculateBottomPadding(), hasVersionRow = versions.isNotEmpty(), entranceTitle = openingTitle ?: entrance.title.take(512),
            covered = relatedOver || sheet == "wall" || sheet == "editor", title = {
            Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = TITLE_TOP)) {
                val model = modelLabel(media.model, media.modelFamily)
                val generic = if (model == null) genericModelLabel(media.model) else null
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (model != null) PageText(model, modifier = Modifier.clickable(role = androidx.compose.ui.semantics.Role.Button) {
                        if (modelLabel(media.model, null) != null) filter("model", media.model, model)
                        else media.modelFamily?.let { filter("modelFamily", it, model) }
                    }.heightIn(min = 48.dp).wrapContentHeight(), style = MaterialTheme.typography.labelMedium,
                        fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                    if (generic != null) PageText(stringResource(generic), modifier = Modifier.align(Alignment.CenterVertically),
                        style = MaterialTheme.typography.labelMedium, fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (metadata.parameters.isNotEmpty()) PageText(metadata.parameters.joinToString(" · "),
                        modifier = Modifier.align(Alignment.CenterVertically), style = MaterialTheme.typography.labelMedium,
                        fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (model == null && generic == null && metadata.parameters.isEmpty()) {
                        val kind = when (media.kind) {
                            "image" -> R.string.discover_image
                            "video" -> R.string.discover_video
                            "game" -> R.string.discover_game
                            else -> R.string.reader_information
                        }
                        PageText(stringResource(kind), style = MaterialTheme.typography.labelMedium,
                            fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                PageText(media.title, modifier = Modifier.semantics { heading() }, style = readerTitleStyle(media.title))
            }
        }) {
            item("prompt") {
                Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        PageText(stringResource(R.string.reader_prompt), Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, fontFamily = FontFamily.Monospace)
                        if (selected == null) Box {
                            TextButton(onClick = { if (ready) languagesOpen = true }) {
                                ReaderLanguageLabel(loadedLocale ?: locale, locale)
                                Icon(Icons.Filled.ArrowDropDown, null, Modifier.pagePiece())
                            }
                            ReaderColours { DropdownMenu(languagesOpen, { languagesOpen = false }) {
                                (listOf("original") + media.languages + (loadedLocale ?: locale)).distinct().forEach { code ->
                                    DropdownMenuItem({ Text(languageName(code)) }, onClick = { languageOverride = code; languagesOpen = false; attempt++ })
                                }
                            } }
                        } else TextButton(onClick = { sheet = "version-actions" }) { PageText(stringResource(R.string.reader_manage)) }
                    }
                    if (ready) MaterialRequirement(media.guide)
                    if (versions.isNotEmpty()) LazyRow(Modifier.pagePiece(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        item { FilterChip(selected == null, { selectedId = null }, { Text(stringResource(R.string.reader_original)) }) }
                        items(versions, key = { it.id }) { version ->
                            FilterChip(selected?.id == version.id, { selectedId = version.id }, { Text(version.name.ifBlank { stringResource(R.string.reader_version) }) })
                        }
                        item { AssistChip({ if (ready) editor(true) }, { Text(stringResource(R.string.reader_new_version)) }) }
                    }
                    if (ready || prompt.isNotEmpty() || opening.isNotEmpty()) {
                        if (ready && selected == null && media.shots.isNotEmpty() && media.variables.isEmpty() && (loadedLocale == "original" || prompt == media.originalPrompt)) {
                            media.shots.forEach { shot ->
                                PageText(shot.time, style = MaterialTheme.typography.labelMedium, fontFamily = FontFamily.Monospace)
                                SelectionContainer { PageText(shot.text, style = readerPromptStyle(script)) }
                            }
                        } else {
                            SelectionContainer {
                                // One text for the opening and the whole, so that its first letters stay where they are.
                                PageText(remember(prompt, opening) { promptText(prompt.ifEmpty { opening }) }, style = readerPromptStyle(script),
                                    maxLines = if (expanded) Int.MAX_VALUE else 8, overflow = TextOverflow.Ellipsis,
                                    onTextLayout = { if (!expanded) folded = it.hasVisualOverflow })
                            }
                            if (ready && (folded || expanded)) TextButton(onClick = { expanded = !expanded },
                                contentPadding = PaddingValues(vertical = 8.dp)) {
                                PageText(stringResource(if (expanded) R.string.reader_less else R.string.reader_read_more))
                            }
                        }
                    }
                    if (!ready) {
                        if (loadFailure) TextButton(onClick = { attempt++ }) { PageText(stringResource(R.string.reader_retry_load)) }
                        else if (prompt.isEmpty() && opening.isEmpty())
                            ReaderPromptPlaceholder(if (contentLocale(appLocale).substringBefore('-') in listOf("zh", "ja", "ko")) Script.Han else Script.Latin)
                    } else {
                        if (template != null && template.variables.all { it.role != null }) {
                            if (selected != null || requestedDetailLocale == locale) EditPoints(template) { editor(false, it) }
                        } else if (template != null)
                            OutlinedButton(onClick = { sheet = "blank" }, shape = RectangleShape, modifier = Modifier.pagePiece(grows = true)) { Text(stringResource(R.string.reader_fill)) }
                        val taggedFacets = metadata.facets.isNotEmpty()
                        val tags = if (taggedFacets) metadata.facets else media.tags.filter(String::isNotBlank).distinct().take(4)
                        if (tags.isNotEmpty()) LazyRow(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                            items(tags, key = { it }) { tag ->
                                val name = facetName(tag, tag)
                                PageText(name, modifier = Modifier.heightIn(min = 48.dp)
                                    .clickable(role = androidx.compose.ui.semantics.Role.Button) { filter(if (taggedFacets) "facet" else "tag", tag, name) }
                                    .wrapContentHeight(),
                                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        val playUrl = media.demoUrl
                        if (playUrl != null && safeWeb(playUrl) != null) TextButton(onClick = { openWeb(context, playUrl) }) {
                            PageText(stringResource(R.string.reader_open_demo)); Icon(Icons.Filled.OpenInNew, null, Modifier.pagePiece())
                        }
                    }
                }
            }
            if (ready) {
                if (loadFailure) item("retry") { TextButton(onClick = { attempt++ }, modifier = Modifier.padding(horizontal = 12.dp)) {
                    PageText(stringResource(R.string.reader_retry_load))
                } }
                item("attribution") {
                    HorizontalDivider(Modifier.padding(start = 20.dp, end = 20.dp, top = 18.dp).pagePiece())
                    ReaderDisclosure(metadata.credit, info) { info = !info }
                    if (info) Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        media.license?.let { license ->
                            PageText(if (license == "Source-author-rights" || license == "X-API-Terms")
                                stringResource(R.string.reader_creator_rights) else license,
                                style = MaterialTheme.typography.bodySmall)
                        }
                        metadata.published?.let { date ->
                            PageText(stringResource(R.string.reader_published, date), style = MaterialTheme.typography.bodySmall)
                        }
                        PageText(stringResource(if (loadedLocale == "original") R.string.reader_original_text else R.string.reader_translation),
                            style = MaterialTheme.typography.bodySmall)
                        val source = metadata.source
                        if (source != null && safeWeb(source) != null) TextButton(onClick = { openWeb(context, source) }) { PageText(stringResource(R.string.reader_source)) }
                        if (creator != null) {
                            TextButton(onClick = { filter("creator", creator.id, creator.name) }) { PageText(creator.name) }
                            val following = library.creators.any { it.id == creator.id }
                            TextButton(enabled = !busy, onClick = { change { repo.saveCreator(creator, !following) } }) {
                                PageText(stringResource(if (following) R.string.reader_unsave_creator else R.string.reader_save_creator))
                            }
                        }
                        TextButton(onClick = { sheet = "feedback" }) { PageText(stringResource(R.string.reader_report)) }
                    }
                }
                item("related") {
                    RelatedWorks(media.id, relatedFeedQuery(media, metadata.facets, contentLocale(appLocale)), repo, library, { relatedOver = it }, media, onOpen)
                }
            }
        }
    } }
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
            Writer(actual, repo, editorId, name, if (writingNew) prompt else target?.text ?: prompt, writeToken,
                fields = template?.takeIf { quickField in it.variables.indices && it.variables.all { v -> v.role != null } },
                focus = quickField) { id ->
                if (id != null) selectedId = id
                sheet = null
            }
        }
        "blank" -> if (actual != null && template != null) FillSheet(template, selected != null, busy, { sheet = null }) { next, name ->
            change {
                selectedId = repo.saveFilledVersion(actual, selected?.id, name, next)
                if (selected == null) LocalRecommendations.get(context).record(actual, LocalAction.VERSION)
                sheet = null
            }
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

/** Room between a picture and the line of facts, whose touch target adds its own. */
internal val TITLE_TOP = 8.dp

@Composable
internal fun ReaderLayout(work: Work, state: LazyListState, modifier: Modifier, detailReady: Boolean,
                          onRetry: (() -> Unit)?, page: LetterPage? = null, foot: Dp = 0.dp, hasVersionRow: Boolean = false, entranceTitle: String = work.title, covered: Boolean = false, title: @Composable () -> Unit, content: LazyListScope.() -> Unit) {
    val hasMedia = work.hasArtwork
    val film = rememberWorkFilm(work, covered)
    SideEffect { page?.film = film }
    val restoringPosition = remember(state) { state.firstVisibleItemIndex != 0 || state.firstVisibleItemScrollOffset != 0 }
    // A one-row loading list would clamp a restored position before the real rows exist.
    if (!detailReady && (restoringPosition || (work.title.isBlank() && !hasMedia))) {
        Box(modifier, contentAlignment = Alignment.Center) {
            if (onRetry == null) CircularProgressIndicator()
            else TextButton(onClick = onRetry) { Text(stringResource(R.string.reader_retry_load)) }
        }
        return
    }
    if (page != null) {
        ReaderSheet(work, page, state, modifier, foot, entranceTitle, film, title, content)
        return
    }
    BoxWithConstraints(modifier) {
        val besideText = hasMedia && maxWidth >= 540.dp && maxWidth >= maxHeight * 0.8f
        val viewportHeight = maxHeight
        if (besideText) {
            val width = minOf(maxWidth * .4f, viewportHeight * work.mediaRatio)
            Row(Modifier.fillMaxSize()) {
                Box(Modifier.width(width).padding(start = 16.dp, top = 12.dp, bottom = 12.dp)) {
                    PictureFrame(work, viewportHeight - 24.dp, film = film)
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
            val bodyLine = with(LocalDensity.current) { readerPromptStyle().lineHeight.toDp() }
            // Prompt section top inset, language control, row gap and two body lines.
            val promptSpace = 14.dp + 48.dp + 8.dp + bodyLine * 2 + if (hasVersionRow) 56.dp else 0.dp
            val measure = rememberTextMeasurer()
            val density = LocalDensity.current
            val headingWidth = with(density) { (maxWidth - 40.dp).roundToPx().coerceAtLeast(1) }
            val style = readerTitleStyle(entranceTitle)
            val titleHeight = with(density) {
                measure.measure(entranceTitle, style, constraints = Constraints(maxWidth = headingWidth)).size.height.toDp()
            }
            val minimum = minOf(112.dp, viewportHeight * .22f)
            val portraitLimit = (viewportHeight - promptSpace - TITLE_TOP - 48.dp - titleHeight)
                .coerceIn(minimum, coverHeight)
            LazyColumn(state = state, modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
                // The first key is stable when a card gains artwork from its detail response.
                item("heading") {
                    Column {
                        if (hasMedia) PictureFrame(work, if (compactPortrait) portraitLimit else coverHeight, fillPortrait = compactPortrait, film = film)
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

/** A locale request can return original text. Reserve the two possible labels before the response. */
@Composable
private fun ReaderLanguageLabel(applied: String, requested: String) {
    val text = languageName(applied)
    val requestedName = languageName(requested)
    val original = stringResource(R.string.reader_original)
    val style = LocalTextStyle.current
    val measure = rememberTextMeasurer()
    val width = with(LocalDensity.current) {
        maxOf(measure.measure(requestedName, style).size.width,
            measure.measure(original, style).size.width, measure.measure(text, style).size.width).toDp()
    }
    PageText(text, Modifier.widthIn(min = width), maxLines = 1, overflow = TextOverflow.Ellipsis,
        textAlign = androidx.compose.ui.text.style.TextAlign.End)
}

@Composable
private fun languageName(code: String): String {
    if (code == "original") return stringResource(R.string.reader_original)
    val locale = Locale.forLanguageTag(code)
    return locale.getDisplayName(locale).ifBlank { code }
}


/** Interruption cancels elapsed time. A visit can credit each signal at most once. */
@Composable
internal fun ReaderAttention(id: String, reading: Boolean, onAction: (LocalAction) -> Unit) {
    val record by rememberUpdatedState(onAction)
    var opened by rememberSaveable(id) { mutableStateOf(false) }
    var read by rememberSaveable(id) { mutableStateOf(false) }
    LaunchedEffect(id, reading) {
        if (!reading || read) return@LaunchedEffect
        if (opened) delay(6_000) else {
            delay(800)
            opened = true
            record(LocalAction.OPENED)
            delay(5_200)
        }
        read = true
        record(LocalAction.READ)
    }
}
