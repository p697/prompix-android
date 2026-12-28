package ai.prompix.android.reader

import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Resources
import android.net.Uri
import android.os.Build
import androidx.compose.material3.*
import androidx.core.net.toUri
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import ai.prompix.android.R
import java.security.MessageDigest
import java.util.TimeZone
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// Published Android associations from chatgpt.com and www.doubao.com.
internal enum class ChatApp(val packageName: String, val signature: String, val prefix: String,
                            val input: String, val title: Int, val consent: Int) {
    CHATGPT("com.openai.chatgpt", "B24F4BFBB3CF293F938703B9D87027C1102CC36DC4FA206910E08927DB40473C",
        "https://chatgpt.com/?q=", "q", R.string.chat_open, R.string.chat_consent),
    DOUBAO("com.larus.nova", "FF04B47EC9DD20B79F758AF67A184926DB00AC55CFD2A01E03FBA9A1DCA9DE2A",
        "doubao://flow/chat/chat_page?open_new_conversation=1&input_text=", "input_text",
        R.string.doubao_open, R.string.doubao_consent),
}

// Conservative local limit, not a promise about how much text a particular release can handle.
private const val MAX_CHAT_URL = 13_000

internal fun regionalApp(kind: String, country: String, zone: String): ChatApp? = when {
    kind != "image" && kind != "video" -> null
    country in setOf("HK", "MO") || zone in setOf("Asia/Hong_Kong", "Hongkong", "Asia/Macau", "Asia/Macao") -> null
    country == "CN" || zone in setOf("Asia/Shanghai", "Asia/Urumqi", "Asia/Harbin",
        "Asia/Kashgar", "Asia/Chongqing", "Asia/Chungking", "PRC") -> ChatApp.DOUBAO
    country.isNotBlank() && kind == "image" -> ChatApp.CHATGPT
    else -> null
}

internal fun deviceChatApp(kind: String) = regionalApp(kind,
    Resources.getSystem().configuration.locales[0].country, TimeZone.getDefault().id)

internal fun chatUrl(text: String, app: ChatApp = ChatApp.CHATGPT): Uri? {
    if (text.isBlank() || text.length > MAX_CHAT_URL) return null
    // Android also leaves ! ' ( ) * intact. Escape those to keep only RFC 3986 unreserved characters.
    val encoded = Uri.encode(text).replace("!", "%21").replace("'", "%27")
        .replace("(", "%28").replace(")", "%29").replace("*", "%2A")
    val uri = (app.prefix + encoded).toUri()
    return uri.takeIf { it.toString().length <= MAX_CHAT_URL && it.getQueryParameter(app.input) == text }
}

@Suppress("DEPRECATION")
private fun ChatApp.trusted(manager: PackageManager): Boolean {
    val expected = signature.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    if (Build.VERSION.SDK_INT >= 28) {
        return manager.hasSigningCertificate(packageName, expected, PackageManager.CERT_INPUT_SHA256)
    }
    val signer = manager.getPackageInfo(packageName, PackageManager.GET_SIGNATURES).signatures?.singleOrNull() ?: return false
    return MessageDigest.getInstance("SHA-256").digest(signer.toByteArray()).contentEquals(expected)
}

private fun ChatApp.intent(uri: Uri) = Intent(Intent.ACTION_VIEW, uri)
    .addCategory(Intent.CATEGORY_BROWSABLE).setPackage(packageName).apply {
        if (Build.VERSION.SDK_INT >= 30) addFlags(Intent.FLAG_ACTIVITY_REQUIRE_NON_BROWSER)
    }

private fun ChatApp.target(context: Context): ComponentName? {
    val manager = context.packageManager
    // Probe with a public test URL. Never pass private text to an implicit resolver.
    return try {
        val info = intent((prefix + "test").toUri()).resolveActivityInfo(manager, PackageManager.MATCH_DEFAULT_ONLY)
        if (info == null || !info.exported || info.packageName != packageName || !trusted(manager)) null
        else ComponentName(info.packageName, info.name)
    } catch (_: PackageManager.NameNotFoundException) { null }
      catch (_: SecurityException) { null }
}

internal fun openNativeChat(text: String, target: ComponentName?, app: ChatApp = ChatApp.CHATGPT, start: (Intent) -> Unit): Boolean {
    if (target == null || target.packageName != app.packageName) return false
    val uri = chatUrl(text, app) ?: return false
    return try {
        start(app.intent(uri).setComponent(target))
        true
    } catch (_: ActivityNotFoundException) { false }
      catch (_: SecurityException) { false }
}

internal class CopyReceipt(val first: Boolean)

/** The caller discards this offer on a change of work, text, edition or version. */
@Composable
internal fun AfterCopy(
    receipt: CopyReceipt,
    text: String,
    snackbar: SnackbarHostState,
    app: ChatApp?,
    target: (Context) -> ComponentName? = { app?.target(it) },
    start: (Intent) -> Unit = LocalContext.current::startActivity,
) {
    val context = LocalContext.current
    val title = app?.let { stringResource(it.title) }
    val hint = stringResource(if (receipt.first) R.string.copies_hint else R.string.reader_copied)
    val fallback = stringResource(R.string.chat_paste)
    var confirm by remember(receipt, text, app) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(receipt, text, app) {
        val installed = withContext(Dispatchers.IO) { target(context) } != null
        if (!installed || app == null) {
            if (receipt.first) snackbar.showSnackbar(hint)
        } else if (chatUrl(text, app) == null) {
            snackbar.showSnackbar(fallback)
        } else if (snackbar.showSnackbar(hint, title, duration = SnackbarDuration.Long) == SnackbarResult.ActionPerformed) {
            confirm = true
        }
    }
    if (confirm && app != null && title != null) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text(title) },
        text = { Text(stringResource(app.consent)) },
        confirmButton = { TextButton(onClick = {
            confirm = false
            // Resolve again at confirmation. A stale offer must never fall back to a browser.
            if (!openNativeChat(text, target(context), app, start)) scope.launch { snackbar.showSnackbar(fallback) }
        }) { Text(stringResource(R.string.chat_continue)) } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text(stringResource(R.string.discover_cancel)) } },
    )
}
