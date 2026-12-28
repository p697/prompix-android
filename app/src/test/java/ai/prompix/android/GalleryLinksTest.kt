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

    @Test fun opensOnlyThePublicWorkAndNeverARequestedPrivateVersion() {
        for (id in listOf("x-post-123456789", "pc-ff33", "fp-x123456789")) {
            val query = "?via=qr&version=secret"
            assertEquals("work/$id", galleryRouteFromLink("prompix://work/$id$query"))
            assertEquals("work/$id", galleryRouteFromLink("https://prompix.ai/zh-hant/prompts/$id$query"))
        }
        assertEquals("work/fp-test//0", galleryRouteFromLink("prompix://work/fp-test?via=qr&sample=0"))
        assertEquals("work/fp-test//3", galleryRouteFromLink("https://prompix.ai/ja/prompts/fp-test?via=qr&sample=3"))
        assertEquals("work/x-post-42", galleryRouteFromLink("prompix://work/x-post-42?via=qr&sample=2"))
        for (invalid in listOf("4", "-1", "02", "1&sample=2")) {
            assertEquals("work/fp-test", galleryRouteFromLink("prompix://work/fp-test?via=qr&sample=$invalid"))
        }
        for (bad in listOf("me@work/fp-a", "work:123/fp-a", "work/../fp-a", "work/fp-a/secret",
            "work/fp-a%2Fsecret", "else/fp-a", "work/", "work/" + "x".repeat(201))) {
            assertNull(galleryRouteFromLink("prompix://$bad"))
        }
    }
}
