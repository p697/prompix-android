package ai.prompix.android.reader

import ai.prompix.android.data.FeedQuery
import ai.prompix.android.data.Work
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test

class RelatedFeedTest {
    private fun query(raw: String): FeedQuery {
        val work = Work(id = "study-one", kind = "video", raw = raw)
        return relatedFeedQuery(work, readingMetadata(work, Locale.FRENCH).facets, "fr")
    }

    @Test fun usesSimilarityForStructuredFacets() {
        val query = query("""{"facets":{"subject":["cinema"]}}""")
        assertEquals(FeedQuery(like = "study-one", locale = "fr"), query)
    }

    @Test fun fallsBackToSameKindCuratedForLegacyOrUnfacetedWorks() {
        for (source in listOf("{}", """{"tags":["cinema"]}""", """{"facets":{"subject":[],"style":[""]}}""")) {
            assertEquals(FeedQuery(kind = "video", sort = "curated", locale = "fr"), query(source))
        }
    }
}
