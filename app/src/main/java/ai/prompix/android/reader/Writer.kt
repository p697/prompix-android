package ai.prompix.android.reader

import androidx.compose.ui.graphics.RectangleShape
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.Job
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.createSavedStateHandle
import ai.prompix.android.discover.LocalRecommendations
import ai.prompix.android.data.LocalAction
import ai.prompix.android.R
import ai.prompix.android.data.PrompixRepository
import ai.prompix.android.data.Work
import ai.prompix.android.data.FilledTemplate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

internal class WriterModel(private val state: SavedStateHandle) : ViewModel() {
    private var repository: PrompixRepository? = null
    private var work: Work? = null
    var versionName by mutableStateOf("")
        private set
    private var saved = ""
    var template by mutableStateOf<FilledTemplate?>(null)
        private set
    private var job: Job? = null
    var session by mutableStateOf<String?>(null)
        private set
    var id: String? = null
        private set
    var text by mutableStateOf("")
        private set
    var saving by mutableStateOf(false)
        private set
    var failed by mutableStateOf(false)
        private set

    suspend fun open(token: String, repo: PrompixRepository, item: Work, versionId: String?, name: String, initial: String, fields: FilledTemplate? = null, quick: Boolean = false) {
        if (session == token) return
        job?.join()
        val restoredId = if (token == state.get<String>("session")) state.get<String>("id") ?: versionId else versionId
        val version = restoredId?.let { key -> repo.library.first().versions.firstOrNull { it.id == key } }
        state["session"] = token
        id = version?.id
        state["id"] = id
        work = item
        repository = repo
        versionName = version?.name ?: name
        // Freeze editor mode and text together. A late detail response must never turn a
        // structured save into a full-text editor with a stale template behind it.
        template = if (quick) (if (version == null) fields else version.template)
            ?.takeIf { it.variables.all { field -> field.role != null } } else null
        saved = version?.text ?: initial
        text = saved
        failed = false
        session = token
    }

    // Only the current editor is retained. Instance state contains identifiers, never the prompt body.
    fun finish() {
        session = null
        state.remove<String>("session")
        state.remove<String>("id")
        id = null
        work = null
        template = null
        repository = null
        saved = ""
        text = ""
    }

    fun change(value: String) {
        text = value
        flush()
    }

    fun fill(key: String, input: String) {
        val fields = template ?: return
        val value = input.trim()
        val values = if (value.isEmpty() || value == key) fields.values - key else fields.values + (key to value)
        val updated = fields.copy(values = values)
        template = updated
        change(updated.render())
    }

    fun flush() {
        val repo = repository ?: return
        val item = work ?: return
        if (saving || text == saved) return
        saving = true
        failed = false
        job = viewModelScope.launch {
            try {
                while (text != saved) {
                    val next = text
                    val existing = id
                    val snapshot = template
                    if (snapshot != null) {
                        id = repo.saveFilledVersion(item, existing, versionName, snapshot)
                        state["id"] = id
                    } else if (existing == null) {
                        id = repo.createVersion(item, versionName, next)
                        state["id"] = id
                    } else repo.updateVersion(existing, next)
                    saved = next
                }
            } catch (e: CancellationException) { throw e }
              catch (_: Exception) { failed = true }
            finally { saving = false }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun Writer(work: Work, repo: PrompixRepository, versionId: String?, name: String, initial: String,
                    session: String, fields: FilledTemplate? = null, focus: Int = -1, onClose: (String?) -> Unit) {
    val writer = viewModel<WriterModel>(key = "active-writer") { WriterModel(createSavedStateHandle()) }
    var openFailed by remember(session) { mutableStateOf(false) }
    var attempt by remember(session) { mutableIntStateOf(0) }
    LaunchedEffect(session, attempt) {
        openFailed = false
        try { writer.open(session, repo, work, versionId, name, initial, fields, quick = focus >= 0) }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { openFailed = true }
    }
    val learning = LocalRecommendations.get(LocalContext.current)
    fun finish() {
        val updated = writer.id
        if (versionId == null && updated != null) learning.record(work, LocalAction.VERSION)
        writer.finish()
        onClose(updated)
    }
    var copied by remember(writer.text) { mutableIntStateOf(0) }
    LaunchedEffect(copied) {
        if (copied != 0) {
            kotlinx.coroutines.delay(1600)
            copied = 0
        }
    }
    val scope = rememberCoroutineScope()
    var closing by remember { mutableStateOf(false) }
    var confirmLoss by remember { mutableStateOf(false) }
    fun close() {
        if (writer.failed) confirmLoss = true else if (writer.saving) closing = true else finish()
    }
    LaunchedEffect(closing, writer.saving, writer.failed) {
        if (closing && !writer.saving) {
            closing = false
            if (writer.failed) confirmLoss = true else finish()
        }
    }
    FullPage(::close, lightSigns = MaterialTheme.colorScheme.background.luminance() < .5f) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding(), horizontalAlignment = Alignment.CenterHorizontally) {
                TopAppBar(title = { Text(if (writer.session == session) writer.versionName else name, maxLines = 1, overflow = TextOverflow.Ellipsis) }, navigationIcon = {
                    IconButton(onClick = ::close) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.reader_back)) }
                }, actions = { TextButton(onClick = ::close) { Text(stringResource(R.string.reader_done)) } })
                if (openFailed) TextButton(onClick = { attempt++ }) { Text(stringResource(R.string.reader_retry_load)) }
                val area = Modifier.widthIn(max = 680.dp).fillMaxWidth().weight(1f).padding(horizontal = 16.dp)
                val template = writer.template
                if (writer.session != session) Spacer(area)
                else if (template != null) QuickEditor(template, focus, writer, area)
                else TextField(writer.text, writer::change, area,
                    shape = RectangleShape,
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent),

                    enabled = writer.session == session, label = { Text(stringResource(R.string.reader_my_prompt)) },
                    textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Serif))
                Row(Modifier.widthIn(max = 680.dp).fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(when {
                        writer.failed -> R.string.reader_save_failed
                        writer.saving -> R.string.reader_saving
                        writer.id == null -> R.string.reader_edit_hint
                        else -> R.string.reader_saved_here
                    }), color = if (writer.failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f).semantics {
                            if (writer.failed) liveRegion = LiveRegionMode.Polite
                        })
                    if (writer.failed) TextButton(onClick = writer::flush) { Text(stringResource(R.string.reader_retry)) }
                    val context = LocalContext.current
                    val ready = writer.session == session && (!writer.saving || writer.id != null)
                    TextButton(enabled = ready && writer.text.isNotBlank(), onClick = {
                        if (copyPrompt(context, writer.text, personal = true)) {
                            copied++
                            val copiedVersion = writer.id
                            scope.launch { repo.rememberCopy(work, copiedVersion) }
                            LocalRecommendations.get(context).record(work, LocalAction.COPIED)
                        }
                    }) {
                        Text(stringResource(if (copied > 0) R.string.reader_copied else R.string.reader_copy),
                            Modifier.semantics { if (copied > 0) liveRegion = LiveRegionMode.Polite })
                    }
                }
            }
        }
    }
    if (confirmLoss) AlertDialog(onDismissRequest = { confirmLoss = false }, title = { Text(stringResource(R.string.reader_unsaved)) },
        dismissButton = { TextButton(onClick = { confirmLoss = false }) { Text(stringResource(R.string.reader_keep_editing)) } },
        confirmButton = { TextButton(onClick = ::finish) { Text(stringResource(R.string.reader_discard)) } })
}
