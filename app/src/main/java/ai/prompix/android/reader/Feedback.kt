package ai.prompix.android.reader

import androidx.compose.ui.graphics.RectangleShape
import ai.prompix.android.discover.GallerySpacing
import ai.prompix.android.discover.WordChip
import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.util.Patterns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.core.graphics.scale
import androidx.core.net.toUri
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import ai.prompix.android.R
import ai.prompix.android.data.Work
import coil3.compose.AsyncImage
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

private val feedbackClient by lazy {
    OkHttpClient.Builder().callTimeout(60, TimeUnit.SECONDS).followRedirects(false).build()
}

private fun uploadImage(resolver: ContentResolver, uri: Uri): ByteArray {
    val maxEdge = 1600
    val image: Bitmap = if (Build.VERSION.SDK_INT >= 28) {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, uri)) { decoder, info, _ ->
            val longest = maxOf(info.size.width, info.size.height)
            require(longest > 0)
            if (longest > maxEdge) decoder.setTargetSize(
                (info.size.width * (maxEdge.toDouble() / longest)).toInt().coerceAtLeast(1),
                (info.size.height * (maxEdge.toDouble() / longest)).toInt().coerceAtLeast(1))
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
    } else {
        val sizing = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, sizing) }
        require(sizing.outWidth > 0 && sizing.outHeight > 0)
        val sample = Integer.highestOneBit((maxOf(sizing.outWidth, sizing.outHeight) / maxEdge).coerceAtLeast(1))
        val raw = resolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        } ?: throw IOException()
        val longest = maxOf(raw.width, raw.height)
        if (longest <= maxEdge) raw else raw.scale((raw.width * maxEdge / longest).coerceAtLeast(1),
            (raw.height * maxEdge / longest).coerceAtLeast(1), true).also { if (it !== raw) raw.recycle() }
    }
    return try {
        ByteArrayOutputStream().use {
            check(image.compress(Bitmap.CompressFormat.JPEG, 82, it))
            require(it.size() <= 4 * 1024 * 1024)
            it.toByteArray()
        }
    } finally { image.recycle() }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FeedbackSheet(work: Work? = null, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val localeTag = LocalConfiguration.current.locales[0].toLanguageTag().take(20)
    val scope = rememberCoroutineScope()
    var id by rememberSaveable { mutableStateOf(UUID.randomUUID().toString()) }
    var kind by rememberSaveable { mutableStateOf(if (work != null) "content" else "bug") }
    var message by rememberSaveable { mutableStateOf("") }
    var contact by rememberSaveable { mutableStateOf("") }
    var images by rememberSaveable(stateSaver = listSaver<List<String>, String>(save = { it }, restore = { it.toList() })) {
        mutableStateOf<List<String>>(emptyList())
    }
    var error by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var sent by rememberSaveable { mutableStateOf(false) }
    var discard by rememberSaveable { mutableStateOf(false) }
    fun dismiss() {
        if (busy) return
        if (!sent && (message.isNotBlank() || contact.isNotBlank() || images.isNotEmpty())) discard = true else onDismiss()
    }
    fun edited() { error = 0; id = UUID.randomUUID().toString() }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(5)) { selected ->
        if (selected.isNotEmpty()) { images = (images + selected.map(Uri::toString)).distinct().take(5); edited() }
    }
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true, confirmValueChange = { value ->
        if (value == SheetValue.Hidden && !sent && (busy || message.isNotBlank() || contact.isNotBlank() || images.isNotEmpty())) {
            if (!busy) discard = true
            false
        } else true
    })
    ModalBottomSheet(onDismissRequest = ::dismiss, sheetState = sheet) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).imePadding().padding(start = 24.dp, end = 24.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)) {
            if (sent) {
                Text(stringResource(R.string.reader_feedback_received), style = MaterialTheme.typography.headlineSmall)
                if (kind == "takedown") Text(stringResource(R.string.reader_takedown_time))
                Button(onClick = onDismiss, shape = RectangleShape) { Text(stringResource(R.string.reader_done)) }
            } else {
                Text(work?.title ?: stringResource(R.string.reader_feedback), style = MaterialTheme.typography.titleLarge)
                val options = if (work == null) listOf("bug" to R.string.reader_bug, "suggestion" to R.string.reader_suggestion)
                    else listOf("content" to R.string.reader_content_issue, "takedown" to R.string.reader_takedown)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(GallerySpacing.gap)) {
                    options.forEach { (key, title) -> WordChip(stringResource(title), kind == key, enabled = !busy) { kind = key; edited() } }
                }
                OutlinedTextField(message, { if (it.length <= 5000) { message = it; edited() } }, Modifier.fillMaxWidth(),
                    enabled = !busy, minLines = 3, maxLines = 7,
                    label = { Text(stringResource(if (kind == "takedown") R.string.reader_takedown_reason else R.string.reader_message)) })
                OutlinedTextField(contact, { if (it.length <= 254) { contact = it; edited() } }, Modifier.fillMaxWidth(),
                    enabled = !busy, singleLine = true, isError = error == R.string.reader_bad_email, label = { Text(stringResource(R.string.reader_contact)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email))
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    images.forEachIndexed { index, value ->
                        Box(Modifier.size(68.dp)) {
                            AsyncImage(value, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                            FilledIconButton(shape = RectangleShape, enabled = !busy, onClick = { images = images - value; edited() },
                                modifier = Modifier.align(Alignment.TopEnd).size(48.dp)) {
                                Icon(Icons.Default.Close, stringResource(R.string.reader_remove_attachment, index + 1))
                            }
                        }
                    }
                }
                if (error != 0) Text(stringResource(error), color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton(enabled = !busy && images.size < 5, onClick = {
                        picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    }) { Text(stringResource(R.string.reader_photos)) }
                    Button(shape = RectangleShape, enabled = !busy && message.isNotBlank(), onClick = {
                        val email = contact.trim()
                        if (email.isNotEmpty() && !Patterns.EMAIL_ADDRESS.matcher(email).matches()) {
                            error = R.string.reader_bad_email
                        } else {
                            busy = true
                            error = 0
                            scope.launch {
                                try {
                                    val code = withContext(Dispatchers.IO) {
                                        val form = MultipartBody.Builder().setType(MultipartBody.FORM)
                                        mapOf("id" to id, "kind" to kind, "message" to message.trim(), "contact" to email,
                                            "contentID" to work?.id.orEmpty(), "title" to work?.title.orEmpty().take(300),
                                            "locale" to localeTag,
                                            "client" to "android").forEach { (key, value) -> form.addFormDataPart(key, value) }
                                        images.forEachIndexed { index, uri ->
                                            val data = uploadImage(context.contentResolver, uri.toUri())
                                            form.addFormDataPart("images", "image-$index.jpg", data.toRequestBody("image/jpeg".toMediaType()))
                                        }
                                        val request = Request.Builder().url("https://admin.prompix.ai/feedback").post(form.build()).build()
                                        feedbackClient.newCall(request).execute().use { response ->
                                            if (response.isSuccessful) {
                                                val source = response.body?.source() ?: throw IOException()
                                                if (source.request(1025) || JSONObject(source.readUtf8()).optString("id") != id) throw IOException()
                                            }
                                            response.code
                                        }
                                    }
                                    if (code in 200..299) sent = true
                                    else error = if (code == 429) R.string.reader_slow_down else R.string.reader_feedback_failed
                                } catch (cancelled: CancellationException) { throw cancelled }
                                  catch (_: Exception) { error = R.string.reader_feedback_failed }
                                finally { busy = false }
                            }
                        }
                    }) { Text(stringResource(if (busy) R.string.reader_sending else R.string.reader_send)) }
                }
            }
        }
    }
    if (discard) AlertDialog(onDismissRequest = { discard = false }, title = { Text(stringResource(R.string.reader_discard_feedback)) },
        dismissButton = { TextButton(onClick = { discard = false }) { Text(stringResource(R.string.reader_keep_editing)) } },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.reader_discard)) } })
}
