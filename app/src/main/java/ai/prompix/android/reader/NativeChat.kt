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
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import ai.prompix.android.R
import java.security.MessageDigest
import java.util.TimeZone
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// Only the native app named by https://chatgpt.com/.well-known/assetlinks.json may receive the text.
private const val CHAT_PACKAGE = "com.openai.chatgpt"
private const val CHAT_CERT = "B24F4BFBB3CF293F938703B9D87027C1102CC36DC4FA206910E08927DB40473C"
private const val CHAT_ROOT = "https://chatgpt.com/"

// Conservative local limit, not a promise about how much text a particular release can handle.
private const val MAX_CHAT_URL = 13_000

internal fun chatRegionAllowed(country: String, zone: String): Boolean =
    country !in setOf("CN", "HK", "MO") && zone !in setOf("Asia/Shanghai", "Asia/Urumqi",
        "Asia/Harbin", "Asia/Kashgar", "Asia/Chongqing", "Asia/Chungking", "PRC",
        "Asia/Hong_Kong", "Hongkong", "Asia/Macau", "Asia/Macao")

internal fun chatUrl(text: String): Uri? {
    if (text.isBlank() || text.length > MAX_CHAT_URL) return null
    // Android also leaves ! ' ( ) * intact. Escape those to keep only RFC 3986 unreserved characters.
    val encoded = Uri.encode(text).replace("!", "%21").replace("'", "%27")
        .replace("(", "%28").replace(")", "%29").replace("*", "%2A")
    val uri = Uri.parse(CHAT_ROOT + "?q=" + encoded)
    return uri.takeIf { it.toString().length <= MAX_CHAT_URL && it.getQueryParameter("q") == text }
}

@Suppress("DEPRECATION")
private fun signedByChatGPT(manager: PackageManager): Boolean {
    val expected = CHAT_CERT.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    if (Build.VERSION.SDK_INT >= 28) {
        return manager.hasSigningCertificate(CHAT_PACKAGE, expected, PackageManager.CERT_INPUT_SHA256)
    }
    val signature = manager.getPackageInfo(CHAT_PACKAGE, PackageManager.GET_SIGNATURES).signatures?.singleOrNull() ?: return false
    return MessageDigest.getInstance("SHA-256").digest(signature.toByteArray()).contentEquals(expected)
}

private fun chatIntent(uri: Uri) = Intent(Intent.ACTION_VIEW, uri)
    .addCategory(Intent.CATEGORY_BROWSABLE).setPackage(CHAT_PACKAGE).apply {
        if (Build.VERSION.SDK_INT >= 30) addFlags(Intent.FLAG_ACTIVITY_REQUIRE_NON_BROWSER)
    }

internal fun nativeChatTarget(context: Context): ComponentName? {
    if (!chatRegionAllowed(Resources.getSystem().configuration.locales[0].country, TimeZone.getDefault().id)) return null
    val manager = context.packageManager
    // Probe with a public test URL. Never pass private text to an implicit resolver.
    return try {
        val info = chatIntent(Uri.parse(CHAT_ROOT + "?q=test")).resolveActivityInfo(manager, PackageManager.MATCH_DEFAULT_ONLY)
        if (info == null || !info.exported || info.packageName != CHAT_PACKAGE || !signedByChatGPT(manager)) null
        else ComponentName(info.packageName, info.name)
    } catch (_: PackageManager.NameNotFoundException) { null }
      catch (_: SecurityException) { null }
}

internal fun openNativeChat(text: String, target: ComponentName?, start: (Intent) -> Unit): Boolean {
    if (target == null || target.packageName != CHAT_PACKAGE) return false
    val uri = chatUrl(text) ?: return false
    return try {
        start(chatIntent(uri).setComponent(target))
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
    target: (Context) -> ComponentName? = ::nativeChatTarget,
    start: (Intent) -> Unit = LocalContext.current::startActivity,
) {
    val context = LocalContext.current
    val title = stringResource(R.string.chat_open)
    val hint = stringResource(if (receipt.first) R.string.copies_hint else R.string.reader_copied)
    val fallback = stringResource(R.string.chat_paste)
    var confirm by remember(receipt, text) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(receipt, text) {
        val installed = withContext(Dispatchers.IO) { target(context) } != null
        if (!installed) {
            if (receipt.first) snackbar.showSnackbar(hint)
        } else if (chatUrl(text) == null) {
            snackbar.showSnackbar(fallback)
        } else if (snackbar.showSnackbar(hint, title, duration = SnackbarDuration.Long) == SnackbarResult.ActionPerformed) {
            confirm = true
        }
    }
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text(title) },
        text = { Text(stringResource(R.string.chat_consent)) },
        confirmButton = { TextButton(onClick = {
            confirm = false
            // Resolve again at confirmation. A stale offer must never fall back to a browser.
            if (!openNativeChat(text, target(context), start)) scope.launch { snackbar.showSnackbar(fallback) }
        }) { Text(stringResource(R.string.chat_continue)) } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text(stringResource(R.string.discover_cancel)) } },
    )
}
