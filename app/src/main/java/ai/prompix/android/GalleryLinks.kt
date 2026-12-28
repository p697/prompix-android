package ai.prompix.android

import ai.prompix.android.data.workIdFromLink
import ai.prompix.android.data.workIdPattern
import java.net.URI
import java.time.LocalDate

private val issuePath = Regex("/(?:zh/)?daily/([0-9]{4}-[0-9]{2}-[0-9]{2})/?")

internal fun workRoute(id: String, version: String? = null, sample: Int? = null) = buildString {
    append("work/").append(id)
    if (version != null || sample != null) append('/').append(version.orEmpty())
    if (sample != null) append('/').append(sample)
}

internal fun galleryRouteFromLink(url: String): String? {
    if (url.length > 4096) return null
    val uri = runCatching { URI(url) }.getOrNull() ?: return null
    val work = if (uri.scheme == "prompix" && uri.rawAuthority == "work")
        uri.rawPath?.removePrefix("/")?.takeIf(workIdPattern::matches) else workIdFromLink(url)
    if (work != null) {
        // A public link may select one of the site's four examples. It cannot select a private version.
        val sample = uri.rawQuery?.split('&')?.singleOrNull { it.startsWith("sample=") }
            ?.removePrefix("sample=")?.singleOrNull()?.takeIf { it in '0'..'3' && work.startsWith("fp-") }?.digitToInt()
        return workRoute(work, sample = sample)
    }
    if (uri.scheme != "https" || uri.host != "prompix.ai" || uri.userInfo != null || uri.port !in listOf(-1, 443)) return null
    val date = issuePath.matchEntire(uri.rawPath.orEmpty())?.groupValues?.get(1) ?: return null
    return runCatching { "daily/" + LocalDate.parse(date) }.getOrNull()
}
