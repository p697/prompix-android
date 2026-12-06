package ai.prompix.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GalleryLinksTest {
    @Test fun opensTheSameIssueInEitherSiteLanguage() {
        assertEquals("daily/2028-02-29", galleryRouteFromLink("https://prompix.ai/zh/daily/2028-02-29"))
        assertEquals("daily/2028-02-29", galleryRouteFromLink("https://prompix.ai/daily/2028-02-29/"))
    }
    @Test fun rejectsInvalidDatesAndUnrelatedHosts() {
        assertNull(galleryRouteFromLink("https://prompix.ai/daily/2026-02-29"))
        assertNull(galleryRouteFromLink("https://example.org/daily/2028-02-29"))
        assertNull(galleryRouteFromLink("https://prompix.ai/daily/2028-02-29/note"))
    }
}
