package ai.prompix.android

import ai.prompix.android.data.workIdFromLink
import java.net.URI
import java.time.LocalDate

private val issuePath = Regex("/(?:zh/)?daily/([0-9]{4}-[0-9]{2}-[0-9]{2})/?")

internal fun galleryRouteFromLink(url: String): String? {
    workIdFromLink(url)?.let { return "work/$it" }
    val uri = runCatching { URI(url) }.getOrNull() ?: return null
    if (uri.scheme != "https" || uri.host != "prompix.ai" || uri.userInfo != null || uri.port !in listOf(-1, 443)) return null
    val date = issuePath.matchEntire(uri.rawPath.orEmpty())?.groupValues?.get(1) ?: return null
    return runCatching { "daily/" + LocalDate.parse(date) }.getOrNull()
}
